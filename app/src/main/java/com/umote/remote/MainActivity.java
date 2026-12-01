package com.umote.remote;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.MotionEvent;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;

import com.umote.remote.ir.IrCodeDatabase;
import com.umote.remote.ir.IrProfile;
import com.umote.remote.ir.IrProfileMigration;
import com.umote.remote.ir.IrProtocols;
import com.umote.remote.ir.IrResult;
import com.umote.remote.ir.IrTransmitter;
import com.umote.remote.ir.UniversalIrDatabase;

import java.io.IOException;
import java.io.InputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * U-Mote — one remote for every TV.
 *
 * Infrared is the primary control path: it works with the TV switched on or
 * off, needs no WiFi and no internet, and is the default on first launch
 * (phones with an IR blaster). WiFi is an optional, fully independent second
 * path — use either one, or both:
 *  - Roku players via the External Control Protocol (ECP)
 *  - TVs with a compatible Vestel SmartCenter/DIAL implementation
 *  - Android TV / Google TV models via Android TV Remote v2
 *  - Amazon Fire TV via its own network ADB service (ADB debugging enabled)
 *
 * IR offers a universal browser built from every TV map in Flipper-IRDB
 * (CC0-1.0), grouped by brand, plus curated maps with stronger evidence labels.
 * No manufacturer is selected implicitly: until the owner chooses a TV, the IR
 * keys are disabled. Only codes present in the selected map are emitted, and
 * Android can never confirm that the TV understood a command.
 */
public class MainActivity extends Activity implements AndroidTvClient.Listener {

    private enum SendResult { OK, FAIL, UNSUPPORTED, NO_IR }

    private static final String PREFS = "umote";
    private static final String KEY_HOST = "host";
    private static final String KEY_KIND = "kind";     // "vestel" | "atv" | "roku"
    private static final String KEY_NAME = "name";
    private static final String KEY_ACTIVE_DEVICE = "active_device_id";
    private static final String KEY_MAC = "mac";
    private static final String KEY_IR_PROFILE = "ir_profile";       // legacy (int index), migrated on first launch
    private static final String KEY_IR_PROFILE_ID = "ir_profile_id";
    private static final String KEY_FIRST_RUN_DONE = "first_run_done";
    private static final String KEY_UPDATE_DISMISSED = "update_dismissed";
    private static final String KEY_MODE = "mode";

    private static final String MODE_AUTO = "auto";
    private static final String MODE_IR = "ir";
    private static final String MODE_WIFI = "wifi";

    private static final int[] REMOTE_BUTTON_IDS = {
            R.id.btnPowerTop, R.id.btnSource, R.id.btnEpg, R.id.btnInfo, R.id.btnSubtitle,
            R.id.btnVolUp, R.id.btnVolDown, R.id.btnMute,
            R.id.btnChUp, R.id.btnChDown, R.id.btnLastCh,
            R.id.btnUp, R.id.btnDown, R.id.btnLeft, R.id.btnRight, R.id.btnOk,
            R.id.btnBack, R.id.btnHome, R.id.btnMenu, R.id.btnExit,
            R.id.btnNum0, R.id.btnNum1, R.id.btnNum2, R.id.btnNum3, R.id.btnNum4,
            R.id.btnNum5, R.id.btnNum6, R.id.btnNum7, R.id.btnNum8, R.id.btnNum9,
            R.id.btnSearch, R.id.btnSettings,
            R.id.btnRewind, R.id.btnPlayPause, R.id.btnStop, R.id.btnFastForward, R.id.btnRecord,
            R.id.btnRed, R.id.btnGreen, R.id.btnYellow, R.id.btnBlue,
            R.id.btnNetflix, R.id.btnYoutube,
    };
    private static final String[] REMOTE_ACTIONS = RemoteActions.MAIN;

    private static final int COLOR_OK = Color.parseColor("#35D07F");
    private static final int COLOR_BUSY = Color.parseColor("#F5C518");
    private static final int COLOR_BAD = Color.parseColor("#FF5A4E");
    private static final int COLOR_IDLE = Color.parseColor("#5A6675");

    private static final long REPEAT_INITIAL_DELAY_MS = 450L;
    private static final long REPEAT_INTERVAL_MS = 150L;

    private final ExecutorService worker = Executors.newCachedThreadPool();
    private final Handler ui = new Handler(Looper.getMainLooper());
    private Runnable repeatTick;
    private boolean repeatFired;
    private boolean suppressNextClick;

    private SharedPreferences prefs;
    private AndroidTvClient atvClient;
    private VestelClient vestelClient;
    private RokuClient rokuClient;
    private FireTvClient fireTvClient;
    private DeviceStore deviceStore;
    private String activeDeviceId;
    private IrTransmitter irTx;
    private volatile String connectedKind = null;   // null | "vestel" | "atv" | "roku" | "firetv"
    private static final int REQUEST_LOCAL_NETWORK = 407;
    private Runnable pendingNetworkAction;
    private volatile String connectedHost = null;
    private String pendingPairingHost = null;
    private AlertDialog pairingDialog;

    private ImageView statusDot;
    private TextView irChip;
    private TextView deviceLine1;
    private TextView deviceLine2;
    private TextView statusText;
    private EditText inputIp;
    private Button btnConnect;
    private Button btnMode;
    private SeekBar seekVolume;

    /** Centre of the relative volume slider; it is not a TV volume reading. */
    private static final int VOLUME_NUDGE_CENTER = 10;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        prefs = getSharedPreferences(PREFS, Context.MODE_PRIVATE);

        atvClient = new AndroidTvClient(this, this);
        irTx = new IrTransmitter(this);
        deviceStore = new DeviceStore(this);
        activeDeviceId = prefs.getString(KEY_ACTIVE_DEVICE, null);
        loadUniversalDatabase();
        migrateLegacyIrProfile();

        bindViews();
        wireRemoteButtons();
        wireUtilityButtons();
        updateIrChip();
        updateModeButton();
        refreshIrKeyAvailability();

        // A relative nudge, not a volume state: U-Mote cannot read TV volume over
        // IR or CEC, so the thumb snaps back to the middle after each gesture.
        seekVolume.setMax(VOLUME_NUDGE_CENTER * 2);
        seekVolume.setProgress(VOLUME_NUDGE_CENTER);
        seekVolume.setContentDescription("Volume nudge; drag right for louder, left for quieter");
        seekVolume.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) { }

            @Override
            public void onStartTrackingTouch(SeekBar seekBar) { }

            @Override
            public void onStopTrackingTouch(SeekBar seekBar) {
                int delta = seekBar.getProgress() - VOLUME_NUDGE_CENTER;
                seekBar.setProgress(VOLUME_NUDGE_CENTER);
                if (delta != 0) {
                    int steps = Math.min(Math.abs(delta), 12);
                    sendRelativeVolume(delta > 0 ? "vol_up" : "vol_down", steps);
                }
            }
        });

        inputIp.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId == EditorInfo.IME_ACTION_DONE || actionId == EditorInfo.IME_NULL) {
                connectTapped();
                return true;
            }
            return false;
        });

        String savedHost = prefs.getString(KEY_HOST, null);
        if (savedHost != null) {
            inputIp.setText(savedHost);
            // Network access may have been revoked since the last launch.
            if (hasLocalNetworkAccess()) {
                connectTo(savedHost, prefs.getString(KEY_KIND, null), true);
            } else {
                updateIdleHint();
            }
        } else {
            updateIdleHint();
        }

        // Sideload build — silently check for a newer release on every launch.
        checkForUpdates(false);

        // First run only: detect IR and offer a one-tap guided test (never auto-confirms).
        ui.postDelayed(this::maybeShowFirstRunSetup, 350);
    }

    @Override
    protected void onPause() {
        stopRepeat();
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        stopRepeat();
        atvClient.shutdown();
        worker.shutdownNow();
        super.onDestroy();
    }

    // ---------------- view wiring ----------------

    private void bindViews() {
        statusDot = findViewById(R.id.statusDot);
        irChip = findViewById(R.id.irChip);
        deviceLine1 = findViewById(R.id.deviceLine1);
        deviceLine2 = findViewById(R.id.deviceLine2);
        statusText = findViewById(R.id.statusText);
        inputIp = findViewById(R.id.inputIp);
        btnConnect = findViewById(R.id.btnConnect);
        btnMode = findViewById(R.id.btnMode);
        seekVolume = findViewById(R.id.seekVolume);
    }

    private void startRepeat(View view, String action) {
        stopRepeat();
        repeatFired = false;
        tapFeedback(view);
        sendAction(action);
        repeatTick = new Runnable() {
            @Override
            public void run() {
                repeatFired = true;
                sendAction(action);
                ui.postDelayed(this, REPEAT_INTERVAL_MS);
            }
        };
        ui.postDelayed(repeatTick, REPEAT_INITIAL_DELAY_MS);
    }

    private void stopRepeat() {
        if (repeatTick != null) {
            ui.removeCallbacks(repeatTick);
            repeatTick = null;
        }
    }

    private void wireRemoteButtons() {
        View.OnClickListener listener = v -> {
            if (suppressNextClick) {
                suppressNextClick = false;
                return;
            }
            Object tag = v.getTag();
            if (tag instanceof String) {
                tapFeedback(v);
                sendAction((String) tag);
            }
        };
        for (int i = 0; i < REMOTE_BUTTON_IDS.length; i++) {
            View button = findViewById(REMOTE_BUTTON_IDS[i]);
            String action = REMOTE_ACTIONS[i];
            button.setTag(action);
            button.setOnClickListener(listener);
            if (RemoteActions.isHoldable(action)) {
                button.setOnTouchListener((v, event) -> {
                    int ev = event.getActionMasked();
                    if (ev == MotionEvent.ACTION_DOWN) {
                        v.setPressed(true);
                        startRepeat(v, action);
                        return true;
                    }
                    if (ev == MotionEvent.ACTION_UP) {
                        v.setPressed(false);
                        boolean repeated = repeatFired;
                        stopRepeat();
                        if (!repeated) {
                            suppressNextClick = true;
                            v.performClick();
                        }
                        return true;
                    }
                    if (ev == MotionEvent.ACTION_CANCEL) {
                        v.setPressed(false);
                        stopRepeat();
                        return true;
                    }
                    return false;
                });
            }
        }

        findViewById(R.id.btnSendText).setOnClickListener(v -> sendTypedText());
    }


    private void wireUtilityButtons() {
        btnConnect.setOnClickListener(v -> connectTapped());
        // (button availability is refreshed from updateIdleHint / onConnected / onDisconnected)
        findViewById(R.id.btnScan).setOnClickListener(v -> scanTapped());
        findViewById(R.id.btnPair).setOnClickListener(v -> linkTapped());
        findViewById(R.id.btnWol).setOnClickListener(v -> wolTapped());
        findViewById(R.id.btnForget).setOnClickListener(v -> forgetTapped());
        findViewById(R.id.btnFindRemote).setOnClickListener(v -> findRemoteTapped());
        findViewById(R.id.btnCheckUpdates).setOnClickListener(v -> checkForUpdates(true));
        findViewById(R.id.btnRemotes).setOnClickListener(v -> showRemotePicker());
        findViewById(R.id.btnMoreKeys).setOnClickListener(v -> showMoreKeys());
        findViewById(R.id.btnTestVolume).setOnClickListener(v -> testCurrentVolume());
        findViewById(R.id.btnAbout).setOnClickListener(v -> showAbout());
        findViewById(R.id.btnDevices).setOnClickListener(v -> showDevices());
        btnMode.setOnClickListener(v -> cycleModeTapped());
        findViewById(R.id.btnDiagnostics).setOnClickListener(v -> showDiagnostics());
    }

    private static void tapFeedback(View view) {
        try {
            view.performHapticFeedback(android.view.HapticFeedbackConstants.VIRTUAL_KEY);
        } catch (RuntimeException ignored) {
            // haptics are a nicety; never let them break a key press
        }
    }


    // ---------------- connection logic ----------------

    private void connectTapped() {
        String host = inputIp.getText().toString().trim();
        if (host.isEmpty()) {
            Toast.makeText(this, "Enter your TV's IP address first (or tap SCAN)", Toast.LENGTH_LONG).show();
            return;
        }
        withLocalNetworkAccess(() -> connectTo(host, null, false));
    }

    private void connectTo(String rawHost, String kindHint, boolean silent) {
        if (!hasLocalNetworkAccess()) {
            postStatus("Grant local network access to reach a TV over WiFi",
                    COLOR_BAD, false, null);
            return;
        }
        String cleanHost = normaliseManualHost(rawHost);
        if (cleanHost == null) {
            postStatus("Enter the TV's private IP address, e.g. 192.168.1.50",
                    COLOR_BAD, false, null);
            return;
        }
        final String host = cleanHost;
        setStatus("Connecting to " + host + "…", COLOR_BUSY, true);
        worker.execute(() -> {
            if (fireTvClient != null && !host.equals(connectedHost)) {
                fireTvClient.disconnect();
                fireTvClient = null;
            }
            String kind = kindHint;
            if (kind == null) {
                kind = detectKind(host);
            }
            final String resolvedKind = kind;
            if (resolvedKind == null) {
                postStatus("TV not reachable at " + host + " — is it on and on WiFi?", COLOR_BAD, false, null);
                return;
            }
            if ("vestel".equals(resolvedKind)) {
                String appUrl = VestelClient.probeAppUrl(host);
                vestelClient = new VestelClient(host, appUrl);
                connectedKind = "vestel";
                connectedHost = host;
                persistDevice(host, "vestel", prefs.getString(KEY_NAME, null));
                postStatus("Connected — Vestel-built Smart TV at " + host, COLOR_OK, true,
                        () -> {
                            updateConnectedUi(host, "Vestel-built Smart TV", host);
                            tintDot(COLOR_OK);
                        });
            } else if ("roku".equals(resolvedKind)) {
                RokuClient roku = new RokuClient(host);
                if (!roku.connect()) {
                    postStatus("Roku found at " + host + " but ECP did not answer. "
                            + "Enable Settings → System → Advanced → Control by mobile apps.",
                            COLOR_BAD, false, null);
                    return;
                }
                rokuClient = roku;
                connectedKind = "roku";
                connectedHost = host;
                persistDevice(host, "roku", roku.getDeviceName());
                String label = roku.getDeviceName() != null ? roku.getDeviceName() : "Roku";
                String model = roku.getModelName();
                String title = model != null ? label + " (" + model + ")" : label;
                postStatus("Connected — " + title, COLOR_OK, true, () -> {
                    updateConnectedUi(host, title, host);
                    tintDot(COLOR_OK);
                });
            } else if ("firetv".equals(resolvedKind)) {
                postStatus("Connecting to Fire TV… If the TV shows \"Allow USB debugging?\", "
                        + "choose Always allow, then Allow.", COLOR_BUSY, true, null);
                FireTvClient fire = new FireTvClient(this, host);
                if (!fire.connect()) {
                    postStatus(fire.failureHint(), COLOR_BAD, false, null);
                    return;
                }
                fireTvClient = fire;
                connectedKind = "firetv";
                connectedHost = host;
                String model = fire.model();
                String title = model == null || model.isEmpty() ? "Fire TV" : "Fire TV (" + model + ")";
                persistDevice(host, "firetv", title);
                postStatus("Connected — " + title, COLOR_OK, true, () -> {
                    updateConnectedUi(host, title, host);
                    tintDot(COLOR_OK);
                });
            } else { // atv
                connectedHost = host;
                connectedKind = "atv";
                persistDevice(host, "atv", prefs.getString(KEY_NAME, null));
                atvClient.connect(host); // callbacks update the UI
            }
        });
    }

    /** Probe well-known ports; returns "atv", "vestel", "roku", "firetv" or null. */
    private String detectKind(String host) {
        if (isPortOpen(host, 6466)) {
            return "atv"; // Android TV Remote v2 remote service
        }
        if (isPortOpen(host, 56791) || isPortOpen(host, 56792)) {
            return "vestel"; // Vestel SmartCenter remote service
        }
        if (isPortOpen(host, RokuClient.PORT)) {
            return "roku"; // Roku ECP; verified by connect() before being trusted
        }
        if (isPortOpen(host, FireTvClient.DEFAULT_PORT)) {
            return "firetv"; // Fire OS network ADB; handshake proves it is really ADB
        }
        return null;
    }

    /** Only a bare private/link-local IP or local hostname; never a public URL. */
    private static String normaliseManualHost(String raw) {
        if (raw == null) return null;
        String host = raw.trim();
        if (host.startsWith("[") && host.endsWith("]")) {
            host = host.substring(1, host.length() - 1);
        }
        if (host.isEmpty() || host.indexOf('/') >= 0 || host.indexOf('@') >= 0
                || host.indexOf(' ') >= 0 || host.contains("://")) {
            return null;
        }
        return LocalNetwork.isLocalHost(host) ? host : null;
    }

    private static boolean isPortOpen(String host, int port) {
        if (!LocalNetwork.isLocalHost(host)) return false;
        try (Socket socket = new Socket()) {
            socket.connect(new InetSocketAddress(host, port), 1500);
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    private void persistDevice(String host, String kind, String name) {
        SharedPreferences.Editor editor = prefs.edit()
                .putString(KEY_HOST, host)
                .putString(KEY_KIND, kind);
        if (name != null) {
            editor.putString(KEY_NAME, name);
        }
        DeviceStore.Entry entry = deviceStore.upsert(host, kind, name, null);
        activeDeviceId = entry.id;
        editor.putString(KEY_ACTIVE_DEVICE, entry.id).apply();
        editor.apply();
    }

    private void updateConnectedUi(String host, String title, String subtitle) {
        deviceLine1.setText(title);
        deviceLine2.setText(subtitle + "  •  ready");
        btnConnect.setText("RECONNECT");
        refreshIrKeyAvailability();
    }

    private void setStatus(String message, int dotColor, boolean busy) {
        deviceLine2.setText(message);
        tintDot(dotColor);
        statusText.setText(message);
    }

    private void postStatus(String message, int dotColor, boolean busy, Runnable extra) {
        ui.post(() -> {
            setStatus(message, dotColor, busy);
            if (extra != null) {
                extra.run();
            }
        });
    }

    private void tintDot(int color) {
        statusDot.setColorFilter(color, android.graphics.PorterDuff.Mode.SRC_IN);
    }

    // ---------------- remote actions ----------------

    private void sendAction(String action) {
        worker.execute(() -> performAction(action, true, false));
    }

    /** Extra keys are IR-profile functions, so they explicitly use the IR path. */
    private void sendIrAction(String action) {
        worker.execute(() -> performAction(action, true, true));
    }

    private SendResult performAction(String action, boolean announce) {
        return performAction(action, announce, false);
    }

    /**
     * Sends one action and optionally reports it. Runs on a worker thread.
     * Never invents a key: an action the selected profile does not map is
     * reported as unsupported and nothing is transmitted.
     */
    private SendResult performAction(String action, boolean announce, boolean forceIr) {
        try {
            return dispatchAction(action, announce, forceIr);
        } catch (RuntimeException e) {
            if (announce) {
                postStatus("\u2717 " + RemoteActions.label(currentIrProfile(), action) + " — internal error ("
                                + e.getClass().getSimpleName() + ")",
                        COLOR_BAD, false, null);
            }
            return SendResult.FAIL;
        }
    }

    /** Does the actual routing; callers get a contained failure via performAction(). */
    private SendResult dispatchAction(String action, boolean announce, boolean forceIr) {
        String label = RemoteActions.label(currentIrProfile(), action);
        boolean isApp = "netflix".equals(action) || "youtube".equals(action);
        boolean wifiAvailable = isWifiActive();
        String mode = currentMode();
        boolean useWifi;
        if (forceIr) {
            useWifi = false;
        } else if (MODE_WIFI.equals(mode)) {
            useWifi = true;
        } else if (MODE_IR.equals(mode)) {
            useWifi = false;
        } else {
            useWifi = wifiAvailable; // AUTO: WiFi when linked, IR otherwise
        }

        if (useWifi && !hasLocalNetworkAccess()) {
            if (announce) {
                postStatus("Local network access was revoked — tap SCAN to allow it again",
                        COLOR_BAD, false, null);
                ui.post(this::scanTapped);
            }
            return SendResult.FAIL;
        }
        if (!forceIr && MODE_WIFI.equals(mode) && !wifiAvailable) {
            if (announce) {
                postStatus("WiFi mode but not connected — tap SCAN (or cycle MODE)",
                        COLOR_BUSY, false, null);
            }
            return SendResult.FAIL;
        }
        if (isApp && !useWifi && !currentIrProfile().supports(action)) {
            if (announce) {
                postStatus("\u2717 " + label + " — no app-launch key in this remote", COLOR_BUSY, false, null);
            }
            return SendResult.FAIL;
        }

        SendResult result;
        boolean viaIr = false;
        if (isApp && useWifi) {
            result = sendApp(action) ? SendResult.OK : SendResult.FAIL;
        } else if (isApp) {
            result = sendIr(action);
            viaIr = true;
        } else if (useWifi && "vestel".equals(connectedKind) && vestelClient != null) {
            Integer code = Keys.vestelCode(action);
            result = code == null ? SendResult.UNSUPPORTED
                    : (vestelClient.sendKey(code) ? SendResult.OK : SendResult.FAIL);
        } else if (useWifi && "atv".equals(connectedKind) && atvClient.isConnected()) {
            Integer code = Keys.androidTvCode(action);
            result = code == null ? SendResult.UNSUPPORTED
                    : (atvClient.sendKey(code) ? SendResult.OK : SendResult.FAIL);
        } else if (useWifi && "roku".equals(connectedKind) && rokuClient != null
                && rokuClient.isConnected()) {
            result = rokuClient.sendKey(action) ? SendResult.OK : SendResult.FAIL;
        } else if (useWifi && "firetv".equals(connectedKind) && fireTvClient != null) {
            result = fireTvClient.sendKey(action) ? SendResult.OK : SendResult.FAIL;
        } else {
            result = sendIr(action);
            viaIr = true;
        }

        if (announce) {
            String message;
            int color;
            switch (result) {
                case OK:
                    message = "\u2713 " + label + " sent" + (viaIr ? " (IR)" : "");
                    color = COLOR_OK;
                    break;
                case UNSUPPORTED:
                    message = label + " isn't mapped in this remote's profile";
                    color = COLOR_BUSY;
                    break;
                case NO_IR:
                    message = "No IR blaster on this phone — connect to the TV over WiFi instead";
                    color = COLOR_BAD;
                    break;
                default:
                    message = "\u2717 " + label + " — not sent" + (viaIr ? " (IR)" : "");
                    color = COLOR_BAD;
            }
            postStatus(message, color, false, null);
        }
        return result;
    }

    private boolean sendApp(String app) {
        if ("roku".equals(connectedKind) && rokuClient != null) {
            // Only channels the Roku itself listed are launched, by their real id.
            return rokuClient.launchApp(app);
        }
        if ("firetv".equals(connectedKind)) {
            return false; // Fire TV launcher intents vary by model; never guess a deep link
        }
        if ("vestel".equals(connectedKind) && vestelClient != null) {
            return vestelClient.launchApp("netflix".equals(app) ? "Netflix" : "YouTube");
        }
        if ("atv".equals(connectedKind) && atvClient.isConnected()) {
            String link = "netflix".equals(app)
                    ? "market://launch?id=com.netflix.ninja"
                    : "market://launch?id=com.google.android.youtube.tv";
            atvClient.launchApp(link);
            return true;
        }
        return false; // IR can't launch apps
    }

    private SendResult sendIr(String action) {
        return sendIrFor(currentIrProfile(), action);
    }

    /** Sends one action with an explicit profile; used by setup so the tested map is the one reported. */
    private SendResult sendIrFor(IrProfile profile, String action) {
        if (!irAvailable()) {
            return SendResult.NO_IR;
        }
        if (!profile.supports(action)) {
            return SendResult.UNSUPPORTED; // profile has no mapping — never invent a code
        }
        int[] pattern;
        try {
            // Uses the per-key custom code captured for this action, not a guessed address.
            pattern = IrProtocols.encode(profile, action);
        } catch (IllegalArgumentException e) {
            return SendResult.FAIL;
        }
        return irTx.send(IrProtocols.carrierFor(profile, action), pattern) == IrResult.OK
                ? SendResult.OK : SendResult.FAIL;
    }

    private void sendRelativeVolume(String action, int steps) {
        worker.execute(() -> {
            // Sequential on this worker: no nested tasks, no reordering, one status line.
            for (int i = 0; i < steps; i++) {
                performAction(action, i == steps - 1);
            }
        });
    }

    private void sendTypedText() {
        EditText input = findViewById(R.id.inputText);
        String text = input.getText().toString();
        if (text.isEmpty()) {
            return;
        }
        if ("roku".equals(connectedKind) && rokuClient != null && rokuClient.isConnected()) {
            worker.execute(() -> {
                boolean ok = rokuClient.sendLiteral(text);
                postStatus(ok ? "✓ Text sent to Roku" : "Text was not accepted by the Roku",
                        ok ? COLOR_OK : COLOR_BAD, false, null);
            });
            input.setText("");
            return;
        }
        if ("firetv".equals(connectedKind) && fireTvClient != null) {
            worker.execute(() -> {
                boolean ok = fireTvClient.sendText(text);
                postStatus(ok ? "\u2713 Text sent" : "Fire TV did not accept the text",
                        ok ? COLOR_OK : COLOR_BAD, false, null);
            });
            return;
        }
        if (!"atv".equals(connectedKind) || !atvClient.isConnected()) {
            Toast.makeText(this, "Text input works on Android TV and Roku", Toast.LENGTH_SHORT).show();
            return;
        }
        atvClient.sendText(text);
        input.setText("");
        statusText.setText("✓ Text sent to TV");
    }

    // ---------------- scan / pair / wol / forget ----------------

    private void scanTapped() {
        withLocalNetworkAccess(() -> {
            inputIp.clearFocus();
            Toast.makeText(this, "Looking for TVs on your WiFi…", Toast.LENGTH_SHORT).show();
            new DiscoveryManager(this).discover(devices -> ui.post(() -> showDevicePicker(devices)));
        });
    }

    /**
     * Android 17 (API 37) makes local-network access a runtime permission. The
     * app targets API 34 today, so this is a no-op on every current release, but
     * asking at the moment of use keeps discovery working if the target is
     * raised. There is no prompt on older Android versions.
     */
    private boolean hasLocalNetworkAccess() {
        if (Build.VERSION.SDK_INT < 37) return true;
        return checkSelfPermission("android.permission.ACCESS_LOCAL_NETWORK")
                == PackageManager.PERMISSION_GRANTED;
    }

    private void withLocalNetworkAccess(Runnable action) {
        if (hasLocalNetworkAccess()) {
            action.run();
            return;
        }
        if (Build.VERSION.SDK_INT < 37) {
            action.run();
            return;
        }
        pendingNetworkAction = action;
        requestPermissions(new String[]{"android.permission.ACCESS_LOCAL_NETWORK"},
                REQUEST_LOCAL_NETWORK);
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions,
                                           int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode != REQUEST_LOCAL_NETWORK) return;
        Runnable action = pendingNetworkAction;
        pendingNetworkAction = null;
        boolean granted = grantResults.length > 0
                && grantResults[0] == PackageManager.PERMISSION_GRANTED;
        if (granted && action != null) {
            action.run();
            return;
        }
        new AlertDialog.Builder(this)
                .setTitle("Local network access needed")
                .setMessage("Android needs permission to find TVs on your WiFi. "
                        + "You can grant it in Settings → Apps → U-Mote → Permissions, "
                        + "or keep using infrared, which needs no network permission.")
                .setPositiveButton("Open settings", (d, w) -> {
                    try {
                        startActivity(new Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                Uri.parse("package:" + getPackageName())));
                    } catch (Exception ignored) { }
                })
                .setNegativeButton("Use infrared", null)
                .show();
    }

    /** Saved TVs, names, rooms and remembered IR profiles; no cloud sync. */
    private void showDevices() {
        List<DeviceStore.Entry> entries = deviceStore.all();
        if (entries.isEmpty()) {
            new AlertDialog.Builder(this)
                    .setTitle("No saved TVs yet")
                    .setMessage("Connect or pair a TV once and it will appear here with its "
                            + "name, room and code set.")
                    .setPositiveButton("Find my TV", (d, w) -> scanTapped())
                    .setNegativeButton("Use infrared", (d, w) -> {
                        prefs.edit().putString(KEY_MODE, MODE_IR).apply();
                        updateModeButton();
                        if (irAvailable()) maybeShowIrSetup(); else showNoIrDialog();
                    })
                    .show();
            return;
        }
        List<String> labels = new ArrayList<>();
        for (DeviceStore.Entry e : entries) {
            String active = e.id.equals(activeDeviceId) ? "● " : "";
            labels.add(active + e.title() + "\n" + e.subtitle());
        }
        ListView list = new ListView(this);
        list.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_list_item_1, labels));
        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle("My devices")
                .setView(list)
                .setPositiveButton("Add TV", (d, w) -> scanTapped())
                .setNeutralButton("Use infrared", (d, w) -> {
                    prefs.edit().putString(KEY_MODE, MODE_IR).apply();
                    updateModeButton();
                    updateIdleHint();
                })
                .setNegativeButton("Close", null)
                .show();
        list.setOnItemClickListener((parent, view, position, id) -> {
            DeviceStore.Entry e = entries.get(position);
            dialog.dismiss();
            activeDeviceId = e.id;
            inputIp.setText(e.host);
            prefs.edit().putString(KEY_ACTIVE_DEVICE, e.id).apply();
            if (e.irProfileId != null) {
                prefs.edit().putString(KEY_IR_PROFILE_ID, e.irProfileId).apply();
            }
            withLocalNetworkAccess(() -> connectTo(e.host, e.kind, false));
        });
        list.setOnItemLongClickListener((parent, view, position, id) -> {
            DeviceStore.Entry e = entries.get(position);
            showDeviceActions(dialog, e);
            return true;
        });
    }

    private void showDeviceActions(AlertDialog parent, DeviceStore.Entry entry) {
        String[] actions = {"Rename TV", "Set room", "Forget this TV"};
        new AlertDialog.Builder(this)
                .setTitle(entry.title())
                .setItems(actions, (d, which) -> {
                    if (which == 0 || which == 1) {
                        EditText input = new EditText(this);
                        input.setSingleLine(true);
                        input.setText(which == 0 ? entry.name : entry.room);
                        input.setHint(which == 0 ? "e.g. Living room TV" : "e.g. Lounge");
                        new AlertDialog.Builder(this)
                                .setTitle(which == 0 ? "Rename TV" : "Room")
                                .setView(input)
                                .setPositiveButton("Save", (bd, bw) -> {
                                    String value = input.getText().toString().trim();
                                    if (which == 0) deviceStore.rename(entry.id, value);
                                    else deviceStore.setRoom(entry.id, value);
                                    parent.dismiss();
                                    showDevices();
                                })
                                .setNegativeButton("Cancel", null)
                                .show();
                        return;
                    }
                    new AlertDialog.Builder(this)
                            .setTitle("Forget " + entry.title() + "?")
                            .setMessage("This removes the saved TV and its pinned certificate. "
                                    + "The TV itself is not changed. You can pair it again later.")
                            .setPositiveButton("Forget", (fd, fw) -> {
                                deviceStore.remove(entry.id);
                                atvClient.clearPin(entry.host);
                                if (entry.id.equals(activeDeviceId)) {
                                    forgetTapped();
                                }
                                parent.dismiss();
                                showDevices();
                            })
                            .setNegativeButton("Cancel", null)
                            .show();
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    /** Friendly fallback that always offers a next step instead of a dead end. */
    private void showNotFoundDialog() {
        String[] choices = {
                "Scan again",
                "Use infrared instead",
                "Enter my TV's IP address",
                "Troubleshooting"
        };
        new AlertDialog.Builder(this)
                .setTitle("We couldn't find your TV.")
                .setMessage("This doesn't mean your TV is unsupported. Make sure it is switched "
                        + "on and joined to the same Wi-Fi network as this phone (guest networks "
                        + "and isolated Wi-Fi often block discovery).")
                .setItems(choices, (d, which) -> {
                    switch (which) {
                        case 0:
                            scanTapped();
                            break;
                        case 1:
                            prefs.edit().putString(KEY_MODE, MODE_IR).apply();
                            updateModeButton();
                            if (irAvailable()) {
                                maybeShowIrSetup();
                            } else {
                                showNoIrDialog();
                            }
                            break;
                        case 2:
                            inputIp.requestFocus();
                            Toast.makeText(this, "Find the address in the TV's Network settings",
                                    Toast.LENGTH_LONG).show();
                            break;
                        default:
                            showTroubleshootingDialog();
                    }
                })
                .setNegativeButton("Close", null)
                .show();
    }

    private void showTroubleshootingDialog() {
        new AlertDialog.Builder(this)
                .setTitle("Troubleshooting")
                .setMessage("1. Put the phone and TV on the same normal Wi-Fi network.\n\n"
                        + "2. Android TV / Google TV: keep the TV awake and accept the pairing "
                        + "code when it appears.\n\n"
                        + "3. Roku: Settings → System → Advanced → Control by mobile apps must "
                        + "allow network access.\n\n"
                        + "4. Vestel-built TV: enable the TV's mobile-app / remote control setting.\n\n"
                        + "5. Fire TV: Settings > My Fire TV > Developer Options > ADB debugging "
                        + "must be on. Choose Always allow when the TV asks.\n\n"
                        + "6. Some routers block multicast discovery. Enter the TV's IP address "
                        + "manually instead — the address is in the TV's Network / About screen.\n\n"
                        + "7. If the TV has no network control, use infrared on a phone with an "
                        + "IR blaster.")
                .setPositiveButton("Try scan again", (d, w) -> scanTapped())
                .setNegativeButton("Close", null)
                .show();
    }

    private void showDevicePicker(List<DiscoveryManager.Device> devices) {
        if (devices.isEmpty()) {
            showNotFoundDialog();
            return;
        }
        List<String> labels = new ArrayList<>();
        for (DiscoveryManager.Device d : devices) {
            labels.add(d.detailLine());
        }
        ListView list = new ListView(this);
        list.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_list_item_1, labels));

        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle("Found " + devices.size() + " device(s)")
                .setView(list)
                .setNegativeButton("Cancel", null)
                .show();
        list.setOnItemClickListener((parent, view, position, id) -> {
            DiscoveryManager.Device d = devices.get(position);
            StringBuilder detail = new StringBuilder(d.kindLabel());
            detail.append("\n").append(d.host);
            if (d.method != null) detail.append("\n\nControl: ").append(d.method);
            if (d.requirement != null) detail.append("\n\nBefore connecting: ").append(d.requirement);
            if (d.evidence != null) detail.append("\n\nFound because: ").append(d.evidence);
            new AlertDialog.Builder(this)
                    .setTitle(d.displayName())
                    .setMessage(detail.toString())
                    .setPositiveButton("Connect", (cd, cw) -> {
                        if (d.mac != null) {
                            prefs.edit().putString(KEY_MAC, d.mac).apply();
                        }
                        if (d.name != null) {
                            prefs.edit().putString(KEY_NAME, d.name).apply();
                        }
                        String kind = "androidtv".equals(d.kind) ? "atv" : d.kind;
                        prefs.edit().putString(KEY_KIND, kind).apply();
                        inputIp.setText(d.host);
                        dialog.dismiss();
                        withLocalNetworkAccess(() -> connectTo(d.host, kind, false));
                    })
                    .setNegativeButton("Cancel", null)
                    .show();
        });
    }

    private void linkTapped() {
        final String host = inputIp.getText().toString().trim().isEmpty()
                ? prefs.getString(KEY_HOST, null)
                : inputIp.getText().toString().trim();
        if (host == null) {
            Toast.makeText(this, "Enter the TV's IP address first (or tap SCAN)", Toast.LENGTH_LONG).show();
            return;
        }
        String cleanHost = normaliseManualHost(host);
        if (cleanHost == null) {
            Toast.makeText(this, "Enter the TV's private IP address, e.g. 192.168.1.50",
                    Toast.LENGTH_LONG).show();
            return;
        }
        final String pairHost = cleanHost;
        pendingPairingHost = pairHost;
        withLocalNetworkAccess(() -> {
            Toast.makeText(this, "Linking with " + pairHost + "…", Toast.LENGTH_SHORT).show();
            atvClient.startPairing(pairHost, "U-Mote");
        });
    }

    private void showPairingCodeDialog() {
        dismissPairingDialog();
        final EditText codeInput = new EditText(this);
        codeInput.setHint("e.g. a1b2c3");
        codeInput.setSingleLine(true);
        codeInput.setInputType(android.text.InputType.TYPE_CLASS_TEXT);
        codeInput.setPadding(40, 20, 40, 20);
        pairingDialog = new AlertDialog.Builder(this)
                .setTitle("Enter the code shown on your TV")
                .setMessage("Your TV should now be displaying a 6-digit code.\nType it in below to link this phone.")
                .setView(codeInput)
                .setNegativeButton("Cancel", (d, w) -> atvClient.cancelPairing())
                .setPositiveButton("Pair", null) // wired below so the dialog doesn't auto-dismiss
                .create();
        pairingDialog.setOnShowListener(d -> {
            Button pair = pairingDialog.getButton(AlertDialog.BUTTON_POSITIVE);
            pair.setOnClickListener(v -> {
                String code = codeInput.getText().toString().trim();
                atvClient.submitPairingCode(code);
                pair.setEnabled(false);
                pair.setText("Pairing…");
            });
        });
        pairingDialog.show();
    }

    private void dismissPairingDialog() {
        if (pairingDialog != null && pairingDialog.isShowing()) {
            pairingDialog.dismiss();
        }
        pairingDialog = null;
    }

    private void wolTapped() {
        if (!hasLocalNetworkAccess()) {
            withLocalNetworkAccess(this::wolTapped);
            return;
        }
        String mac = prefs.getString(KEY_MAC, null);
        if (mac != null) {
            boolean sent = WakeOnLan.send(mac);
            Toast.makeText(this, sent
                    ? "Wake-on-LAN packet sent to " + mac
                    : "Could not send Wake-on-LAN packet", Toast.LENGTH_LONG).show();
            return;
        }
        // ask for the MAC once
        final EditText macInput = new EditText(this);
        macInput.setHint("AA:BB:CC:DD:EE:FF");
        macInput.setSingleLine(true);
        macInput.setPadding(40, 20, 40, 20);
        new AlertDialog.Builder(this)
                .setTitle("TV's MAC address")
                .setMessage("Enter your TV's MAC address (Settings → Network) to enable Wake-on-LAN.")
                .setView(macInput)
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Save & send", (d, w) -> {
                    String value = macInput.getText().toString().trim();
                    if (!WakeOnLan.isValidMac(value)) {
                        Toast.makeText(this, "That does not look like a MAC address", Toast.LENGTH_LONG).show();
                        return;
                    }
                    prefs.edit().putString(KEY_MAC, value.toUpperCase(Locale.US)).apply();
                    if (!hasLocalNetworkAccess()) {
                        withLocalNetworkAccess(this::wolTapped);
                        return;
                    }
                    boolean sent = WakeOnLan.send(value);
                    Toast.makeText(this, sent ? "Wake-on-LAN packet sent" : "Send failed", Toast.LENGTH_LONG).show();
                })
                .show();
    }

    private void forgetTapped() {
        String oldHost = connectedHost;
        vestelClient = null;
        rokuClient = null;
        if (fireTvClient != null) fireTvClient.disconnect();
        fireTvClient = null;
        connectedKind = null;
        connectedHost = null;
        atvClient.disconnect();
        if (oldHost != null) {
            // Forgetting a TV also forgets its pinned certificate, so a replacement
            // TV at the same address is not locked out by the old pin.
            atvClient.clearPin(oldHost);
        }
        if (activeDeviceId != null) {
            deviceStore.remove(activeDeviceId);
            activeDeviceId = null;
        }
        prefs.edit().remove(KEY_HOST).remove(KEY_KIND).remove(KEY_NAME)
                .remove(KEY_ACTIVE_DEVICE).apply();
        deviceLine1.setText("No TV connected");
        deviceLine2.setText("Tap SCAN or enter your TV's IP");
        updateIdleHint();
        btnConnect.setText("CONNECT");
        tintDot(COLOR_IDLE);
        inputIp.setText("");
    }

    // ---------------- WiFi vs IR mode helpers ----------------

    /**
     * Dim and disable keys the active path cannot send. An unavailable or
     * unmapped key must never look pressable: the button's enabled state is
     * the same decision performAction() will make when it runs.
     */
    private void refreshIrKeyAvailability() {
        IrProfile profile = currentIrProfile();
        String mode = currentMode();
        boolean wifiUp = isWifiActive();
        boolean wifiModeWithoutLink = MODE_WIFI.equals(mode) && !wifiUp;
        boolean irRoute = MODE_IR.equals(mode) || (MODE_AUTO.equals(mode) && !wifiUp);
        for (int i = 0; i < REMOTE_BUTTON_IDS.length; i++) {
            View button = findViewById(REMOTE_BUTTON_IDS[i]);
            if (button == null) {
                continue;
            }
            String action = REMOTE_ACTIONS[i];
            boolean appShortcut = "netflix".equals(action) || "youtube".equals(action);
            boolean supported;
            if (wifiModeWithoutLink) {
                supported = false; // nothing can be sent until SCAN/LINK succeeds
            } else if (appShortcut) {
                // IR cannot launch apps. Roku only offers shortcuts for channels
                // it actually reported in /query/apps.
                supported = wifiUp && ("atv".equals(connectedKind) || "vestel".equals(connectedKind)
                        || ("roku".equals(connectedKind) && rokuClient != null
                            && rokuClient.supports(action)));
            } else if (irRoute) {
                supported = irAvailable() && profile.supports(action);
            } else {
                supported = wifiSupports(action);
            }
            button.setEnabled(supported);
            button.setAlpha(supported ? 1.0f : 0.35f);
        }
        if (seekVolume != null) {
            boolean volumeAvailable = !wifiModeWithoutLink
                    && (irRoute ? (irAvailable() && profile.supports("vol_up"))
                                : wifiSupports("vol_up"));
            seekVolume.setEnabled(volumeAvailable);
            seekVolume.setAlpha(volumeAvailable ? 1.0f : 0.35f);
        }
    }

    /** Whether the linked WiFi client maps this action, so the pad matches the router. */
    private boolean wifiSupports(String action) {
        if ("vestel".equals(connectedKind)) {
            return Keys.vestelCode(action) != null;
        }
        if ("atv".equals(connectedKind) && atvClient.isConnected()) {
            return Keys.androidTvCode(action) != null;
        }
        if ("roku".equals(connectedKind) && rokuClient != null && rokuClient.isConnected()) {
            return rokuClient.supports(action);
        }
        if ("firetv".equals(connectedKind) && fireTvClient != null) {
            return fireTvClient.supports(action);
        }
        return false;
    }

    private boolean isWifiActive() {
        if ("vestel".equals(connectedKind) && vestelClient != null) {
            return true;
        }
        if ("roku".equals(connectedKind) && rokuClient != null) {
            return rokuClient.isConnected();
        }
        if ("firetv".equals(connectedKind) && fireTvClient != null) {
            return fireTvClient.isConnected();
        }
        return "atv".equals(connectedKind) && atvClient.isConnected();
    }

    private boolean irAvailable() {
        return irTx != null && irTx.isAvailable();
    }

    /** Loads the packaged Flipper-IRDB maps; a failure leaves the curated maps usable. */
    private void loadUniversalDatabase() {
        try (InputStream input = getAssets().open(UniversalIrDatabase.ASSET)) {
            IrCodeDatabase.loadUniversal(input);
        } catch (IOException | RuntimeException e) {
            // Never block first run on the optional universal catalogue.
        }
    }

    private IrProfile currentIrProfile() {
        return IrCodeDatabase.byId(prefs.getString(KEY_IR_PROFILE_ID, null));
    }

    private String irProfileLabel() {
        return currentIrProfile().label;
    }

    /** Persist the selected IR profile id and refresh dependent UI. */
    private void saveIrProfile(String profileId) {
        prefs.edit().putString(KEY_IR_PROFILE_ID, profileId).apply();
        if (activeDeviceId != null) deviceStore.setIrProfile(activeDeviceId, profileId);
        refreshIrKeyAvailability();
    }

    /** Migrate saved IDs safely; discard retired profiles that used copied command maps. */
    private void migrateLegacyIrProfile() {
        String persistedId = prefs.getString(KEY_IR_PROFILE_ID, null);
        if (persistedId != null) {
            String knownId = IrProfileMigration.retainKnownProfileId(persistedId);
            if (knownId != null) return;
            prefs.edit().remove(KEY_IR_PROFILE_ID).apply();
        }
        if (!prefs.contains(KEY_IR_PROFILE)) return;
        int legacy = prefs.getInt(KEY_IR_PROFILE, -1);
        String migratedId = IrProfileMigration.fromLegacyIndex(legacy);
        android.content.SharedPreferences.Editor editor = prefs.edit().remove(KEY_IR_PROFILE);
        if (migratedId != null) editor.putString(KEY_IR_PROFILE_ID, migratedId);
        editor.apply();
    }

    /** Status line shown whenever the TV is not reachable over WiFi. */
    private void updateIdleHint() {
        updateIrChip();
        updateModeButton();
        refreshIrKeyAvailability();
        if (isWifiActive()) {
            return; // don't overwrite the connected state line
        }
        String mode = currentMode();
        deviceLine1.setText("No TV connected");
        if (MODE_WIFI.equals(mode)) {
            deviceLine2.setText("WiFi mode — tap SCAN to find your TV");
            statusText.setText("WiFi only — tap SCAN or enter your TV's IP");
        } else if (MODE_IR.equals(mode)) {
            boolean chosen = !IrCodeDatabase.isNoProfile(currentIrProfile());
            deviceLine2.setText(!irAvailable()
                    ? "IR mode — this phone has no IR blaster"
                    : (chosen ? "IR mode — point at the TV · MORE KEYS for extras"
                              : "IR mode — tap FIND REMOTE to choose your TV"));
            statusText.setText(!irAvailable()
                    ? "IR mode — no IR transmitter on this phone"
                    : (chosen ? "Infrared only — controlling via IR (" + irProfileLabel() + ")"
                              : "No TV chosen — tap FIND REMOTE"));
        } else if (irAvailable()) {
            deviceLine2.setText("IR ready — point at the TV · REMOTES to change code set");
            statusText.setText("IR ready — controlling via infrared (" + irProfileLabel() + ")");
        } else {
            deviceLine2.setText("Tap SCAN or enter your TV's IP");
            statusText.setText("Not connected — WiFi needed, or a phone with an IR blaster");
        }
        tintDot(COLOR_IDLE);
    }

    private String currentMode() {
        String m = prefs.getString(KEY_MODE, MODE_IR); // IR is the default; WiFi is optional
        return MODE_IR.equals(m) || MODE_WIFI.equals(m) || MODE_AUTO.equals(m) ? m : MODE_IR;
    }

    private void updateIrChip() {
        if (irChip == null) {
            return;
        }
        if (irAvailable()) {
            irChip.setText("IR \u2713");
            irChip.setTextColor(COLOR_OK);
        } else {
            irChip.setText("NO IR");
            irChip.setTextColor(COLOR_IDLE);
        }
    }

    private void updateModeButton() {
        if (btnMode != null) {
            btnMode.setText("MODE: " + currentMode().toUpperCase(Locale.US));
        }
    }

    private void cycleModeTapped() {
        String next = MODE_IR.equals(currentMode()) ? MODE_WIFI
                : (MODE_WIFI.equals(currentMode()) ? MODE_AUTO : MODE_IR);
        prefs.edit().putString(KEY_MODE, next).apply();
        updateModeButton();
        String toast;
        if (MODE_IR.equals(next)) {
            toast = irAvailable()
                    ? "IR mode — every mapped button uses infrared (default)"
                    : "IR mode selected, but this phone has no IR blaster — nothing will be sent";
        } else if (MODE_WIFI.equals(next)) {
            toast = "WiFi mode — buttons use WiFi only";
        } else {
            toast = "Auto — WiFi when connected, IR otherwise";
        }
        Toast.makeText(this, toast, Toast.LENGTH_LONG).show();
        updateIdleHint();
        refreshIrKeyAvailability();
    }

    // ---------------- IR setup + diagnostics (never auto-confirms) ----------------

    /** The FIND REMOTE button opens the explicit brand browser; no brand is assumed. */
    private void findRemoteTapped() {
        if (!irAvailable()) {
            showNoIrDialog();
            return;
        }
        showRemotePicker();
    }

    // ---------------- first-run setup (detect → test → ask) ----------------

    private void markFirstRunDone() {
        prefs.edit().putBoolean(KEY_FIRST_RUN_DONE, true).apply();
    }

    private void maybeShowFirstRunSetup() {
        if (prefs.getBoolean(KEY_FIRST_RUN_DONE, false) || isFinishing()) {
            return;
        }
        showWelcomeDialog();
    }

    /**
     * The first screen is a choice, not a dashboard: find the TV on Wi-Fi or use
     * infrared. Both paths stay available afterwards from the main screen.
     */
    private void showWelcomeDialog() {
        View content = getLayoutInflater().inflate(R.layout.dialog_welcome, null, false);
        final AlertDialog dialog = new AlertDialog.Builder(this)
                .setView(content)
                .setCancelable(false)
                .create();
        content.findViewById(R.id.welcomeFindTv).setOnClickListener(v -> {
            markFirstRunDone();
            dialog.dismiss();
            scanTapped();
        });
        content.findViewById(R.id.welcomeUseIr).setOnClickListener(v -> {
            markFirstRunDone();
            dialog.dismiss();
            prefs.edit().putString(KEY_MODE, MODE_IR).apply();
            updateModeButton();
            if (!irAvailable()) {
                showNoIrDialog();
            } else {
                maybeShowIrSetup();
            }
        });
        content.findViewById(R.id.welcomeSkip).setOnClickListener(v -> {
            markFirstRunDone();
            dialog.dismiss();
            Toast.makeText(this, "You can tap FIND MY TV or REMOTES at any time",
                    Toast.LENGTH_LONG).show();
        });
        dialog.show();
    }

    /** Explicit, non-scary path for phones that genuinely have no IR emitter. */
    private void showNoIrDialog() {
        new AlertDialog.Builder(this)
                .setTitle("No infrared transmitter")
                .setMessage("Your phone doesn't have a built-in infrared transmitter, so it "
                        + "can't send IR. That's normal on most recent phones.\n\n"
                        + "Wi-Fi control still works for Android TV / Google TV, Roku, Fire TV "
                        + "and Vestel-built TVs that are on the same network.")
                .setPositiveButton("Find my TV", (d, w) -> scanTapped())
                .setNegativeButton("Not now", null)
                .show();
    }

    private void maybeShowIrSetup() {
        if (!irAvailable()) {
            showNoIrDialog();
            return;
        }
        IrProfile profile = currentIrProfile();
        AlertDialog.Builder builder = new AlertDialog.Builder(this)
                .setTitle(IrCodeDatabase.isNoProfile(profile) ? "Choose your TV" : "Infrared ready")
                .setMessage("Your phone can send IR:\n\n"
                        + irTx.capabilities().report()
                        + "\n\nChoose your TV's brand and model. Every map shows where its codes "
                        + "came from before you commit, and the app sends a Volume + test before "
                        + "saving it.")
                .setPositiveButton(IrCodeDatabase.isNoProfile(profile)
                                ? "Choose my TV" : "Send VOLUME + test",
                        (d, w) -> {
                            markFirstRunDone();
                            if (IrCodeDatabase.isNoProfile(profile)) {
                                showRemotePicker();
                            } else {
                                testVolumeFor(profile);
                            }
                        })
                .setNegativeButton(IrCodeDatabase.isNoProfile(profile) ? "Skip for now" : "Choose another TV",
                        (d, w) -> {
                            markFirstRunDone();
                            if (!IrCodeDatabase.isNoProfile(profile)) showRemotePicker();
                        })
                .setOnCancelListener(d -> { /* flag left unset — ask again next launch */ });
        builder.show();
    }

    // ---------------- remote picker / extra keys / about ----------------

    /** Two-step browser: brand, then the Flipper-IRDB remote maps for that brand. */
    private void showRemotePicker() {
        final List<IrProfile> profiles = IrCodeDatabase.available();
        final Map<String, List<IrProfile>> groups = new java.util.TreeMap<>();
        for (IrProfile p : profiles) {
            String brand = brandOf(p);
            List<IrProfile> list = groups.get(brand);
            if (list == null) {
                list = new ArrayList<>();
                groups.put(brand, list);
            }
            list.add(p);
        }

        final List<String> brands = new ArrayList<>();
        final List<List<IrProfile>> brandProfiles = new ArrayList<>();
        // Alphabetical; no brand is preselected or promoted.
        for (Map.Entry<String, List<IrProfile>> entry : groups.entrySet()) {
            brands.add(entry.getKey());
            brandProfiles.add(entry.getValue());
        }

        final List<String> titles = new ArrayList<>();
        final List<String> subtitles = new ArrayList<>();
        final List<String> visibleBrands = new ArrayList<>();
        final List<List<IrProfile>> visibleProfiles = new ArrayList<>();

        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        EditText search = new EditText(this);
        search.setHint("Search brands (e.g. Samsung, LG, Sony)");
        search.setSingleLine(true);
        search.setInputType(android.text.InputType.TYPE_CLASS_TEXT);
        layout.addView(search);
        ListView list = new ListView(this);
        int listHeight = (int) (360 * getResources().getDisplayMetrics().density);
        layout.addView(list, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, listHeight));
        final TwoLineAdapter adapter = new TwoLineAdapter(titles, subtitles);
        list.setAdapter(adapter);

        Runnable refill = () -> {
            String query = search.getText().toString().trim().toLowerCase(Locale.US);
            titles.clear();
            subtitles.clear();
            visibleBrands.clear();
            visibleProfiles.clear();
            for (int i = 0; i < brands.size(); i++) {
                String brand = brands.get(i);
                if (!query.isEmpty() && !brand.toLowerCase(Locale.US).contains(query)) continue;
                int count = brandProfiles.get(i).size();
                titles.add(brand);
                subtitles.add(count + (count == 1 ? " remote map" : " remote maps"));
                visibleBrands.add(brand);
                visibleProfiles.add(brandProfiles.get(i));
            }
            adapter.notifyDataSetChanged();
        };
        refill.run();
        search.addTextChangedListener(new android.text.TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) { }
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) { refill.run(); }
            @Override public void afterTextChanged(android.text.Editable s) { }
        });

        AlertDialog brandsDialog = new AlertDialog.Builder(this)
                .setTitle("Choose your TV brand")
                .setView(layout)
                .setNegativeButton("Cancel", null)
                .create();
        list.setOnItemClickListener((parent, view, position, id) -> {
            brandsDialog.dismiss();
            showRemotePickerForBrand(visibleBrands.get(position), visibleProfiles.get(position));
        });
        brandsDialog.show();
    }

    private void showRemotePickerForBrand(String brand, final List<IrProfile> profiles) {
        List<String> titles = new ArrayList<>();
        List<String> subtitles = new ArrayList<>();
        String currentId = currentIrProfile().id;
        for (IrProfile p : profiles) {
            titles.add((p.id.equals(currentId) ? "\u25CF  " : "\u25CB  ") + p.label);
            StringBuilder line = new StringBuilder();
            if (p.status == IrProfile.Status.PHYSICALLY_VERIFIED) {
                line.append("physically verified");
            } else if (p.status == IrProfile.Status.CAPTURED_IMPLEMENTED_TESTED) {
                line.append("captured protocol");
            } else if (p.status == IrProfile.Status.SOURCED_IMPLEMENTED_TESTED) {
                line.append("Flipper-IRDB community map");
            } else {
                line.append("unverified");
            }
            line.append(" \u00B7 ").append(p.commands.size()).append(" keys");
            if (p.commandProtocols.size() > 0) {
                line.append(" \u00B7 mixed protocols");
            }
            if (!p.supports("vol_up")) {
                line.append(" \u00B7 no volume key");
            }
            subtitles.add(line.toString());
        }
        new AlertDialog.Builder(this)
                .setTitle("REMOTES \u00B7 " + brand)
                .setAdapter(new TwoLineAdapter(titles, subtitles),
                        (dialog, which) -> chooseProfile(profiles.get(which)))
                .setNegativeButton("Back", (dialog, which) -> showRemotePicker())
                .show();
    }

    /** Source folder is the brand in Flipper-IRDB; no brand receives special treatment. */
    private static String brandOf(IrProfile profile) {
        String source = profile.source == null ? "" : profile.source;
        int start = source.indexOf("TVs/");
        if (start >= 0) {
            int end = source.indexOf('/', start + 4);
            if (end > start + 4) {
                return source.substring(start + 4, end).replace('_', ' ')
                        .replaceAll("(?<=[a-z])(?=[A-Z])", " ");
            }
        }
        int space = profile.label.indexOf(' ');
        return space > 0 ? profile.label.substring(0, space) : "Other";
    }

    /**
     * Shows the map's evidence before anything is saved. A map with Volume Up is
     * tested first and saved only after the owner confirms the TV responded; a
     * map without Volume Up offers an explicit "save without testing" choice.
     */
    private void chooseProfile(IrProfile profile) {
        String message = profile.label + "\n\n"
                + profile.status.label() + "\n"
                + profile.commands.size() + " keys mapped"
                + (profile.distinctAddressCount() > 1
                        ? " across " + profile.distinctAddressCount() + " address values." : ".")
                + "\n\n" + profile.notes;
        AlertDialog.Builder builder = new AlertDialog.Builder(this)
                .setTitle("Use this remote?")
                .setMessage(message);
        boolean canTest = irAvailable() && profile.supports("vol_up");
        if (canTest) {
            builder.setPositiveButton("Send VOLUME + test",
                            (dialog, which) -> testVolumeThenConfirm(profile))
                    .setNegativeButton("Save without testing",
                            (dialog, which) -> saveChosenProfile(profile));
        } else {
            builder.setPositiveButton("Use this remote",
                            (dialog, which) -> saveChosenProfile(profile))
                    .setNegativeButton("Cancel", null);
        }
        builder.show();
    }

    private void saveChosenProfile(IrProfile profile) {
        saveIrProfile(profile.id);
        updateIdleHint();
        Toast.makeText(this, "Using " + profile.label, Toast.LENGTH_SHORT).show();
    }

    /**
     * One harmless Volume Up burst, then an explicit confirmation. Nothing is
     * saved unless the owner says the TV responded.
     */
    private void testVolumeThenConfirm(IrProfile profile) {
        postStatus("Sending VOLUME + test (" + profile.label + ")…", COLOR_BUSY, true, null);
        worker.execute(() -> {
            SendResult result = sendIrFor(profile, "vol_up");
            ui.post(() -> {
                if (result != SendResult.OK) {
                    postStatus("✗ Test not sent (" + result + ") — see DIAGNOSTICS",
                            COLOR_BAD, false, null);
                    new AlertDialog.Builder(this)
                            .setTitle("Test could not be sent")
                            .setMessage("The IR transmitter did not accept the pattern. Check "
                                    + "DIAGNOSTICS, then choose another remote.")
                            .setPositiveButton("Choose another", (d, w) -> showRemotePicker())
                            .setNegativeButton("Cancel", null)
                            .show();
                    return;
                }
                new AlertDialog.Builder(this)
                        .setTitle("Did the TV respond?")
                        .setMessage("A VOLUME + burst was sent using:\n" + profile.label
                                + "\n\nCheck the TV's on-screen volume bar. U-Mote never saves "
                                + "a code only because it transmitted one.")
                        .setPositiveButton("Yes — save this remote", (d, w) -> saveChosenProfile(profile))
                        .setNegativeButton("No — choose another", (d, w) -> showRemotePicker())
                        .setNeutralButton("Not now", null)
                        .show();
            });
        });
    }

    private void testCurrentVolume() {
        IrProfile profile = currentIrProfile();
        if (!irAvailable()) {
            new AlertDialog.Builder(this)
                    .setTitle("No IR blaster detected")
                    .setMessage("This phone cannot emit infrared, so there is nothing to test. "
                            + "Use SCAN or LINK TV for the Wi-Fi paths instead.")
                    .setPositiveButton("OK", null)
                    .show();
            return;
        }
        if (IrCodeDatabase.isNoProfile(profile)) {
            new AlertDialog.Builder(this)
                    .setTitle("Choose your TV first")
                    .setMessage("No remote is selected yet, so there is no code to test. Pick your "
                            + "TV's brand and model and U-Mote will offer a Volume + test.")
                    .setPositiveButton("Choose my TV", (d, w) -> showRemotePicker())
                    .setNegativeButton("Cancel", null)
                    .show();
            return;
        }
        if (!profile.supports("vol_up")) {
            new AlertDialog.Builder(this)
                    .setTitle("No volume key in this map")
                    .setMessage(profile.label + " does not include a sourced Volume Up command, "
                            + "so a safe test cannot be sent. Choose another remote with REMOTES.")
                    .setPositiveButton("Choose remote", (d, w) -> showRemotePicker())
                    .setNegativeButton("Cancel", null)
                    .show();
            return;
        }
        testVolumeFor(profile);
    }

    /** Sends only the harmless Volume Up test for a profile; never power. */
    private void testVolumeFor(IrProfile profile) {
        if (profile == null || !profile.supports("vol_up")) return;
        postStatus("Sending VOLUME + test (" + profile.label + ")\u2026", COLOR_BUSY, true, null);
        worker.execute(() -> {
            try {
                IrResult result = irTx.send(IrProtocols.carrierFor(profile, "vol_up"),
                        IrProtocols.encode(profile, "vol_up"));
                postStatus(result == IrResult.OK
                                ? "\u2713 VOLUME + sent (IR) — check the TV's volume bar"
                                : "\u2717 Test not sent — see DIAGNOSTICS",
                        result == IrResult.OK ? COLOR_OK : COLOR_BAD, false, null);
            } catch (IllegalArgumentException e) {
                postStatus("\u2717 Test could not be encoded — see DIAGNOSTICS", COLOR_BAD, false, null);
            }
        });
    }

    /** Profile-driven sheet for keys that do not have a dedicated button. */
    private void showMoreKeys() {
        if (IrCodeDatabase.isNoProfile(currentIrProfile())) {
            new AlertDialog.Builder(this)
                    .setTitle("Choose your TV first")
                    .setMessage("These extra keys come from the selected remote. Choose your TV's "
                            + "brand and model first; U-Mote will not send another TV's codes.")
                    .setPositiveButton("Choose my TV", (d, w) -> showRemotePicker())
                    .setNegativeButton("Cancel", null)
                    .show();
            return;
        }
        if (!irAvailable()) {
            new AlertDialog.Builder(this)
                    .setTitle("No IR blaster detected")
                    .setMessage("These extra keys are infrared functions from the selected remote. "
                            + "This phone cannot emit IR, so there is nothing to send.\n\n"
                            + "Use SCAN or LINK TV for the Wi-Fi paths; their supported keys are on the main pad.")
                    .setPositiveButton("OK", null)
                    .show();
            return;
        }
        final IrProfile profile = currentIrProfile();
        final List<String> actions = RemoteActions.moreKeysFor(profile);
        if (actions.isEmpty()) {
            new AlertDialog.Builder(this)
                    .setTitle("No extra keys")
                    .setMessage(profile.label + " does not map any action beyond the main pad. "
                            + "Pick another remote with REMOTES.")
                    .setPositiveButton("OK", null)
                    .show();
            return;
        }
        List<String> titles = new ArrayList<>();
        List<String> subtitles = new ArrayList<>();
        for (String action : actions) {
            titles.add(RemoteActions.label(profile, action));
            subtitles.add(RemoteActions.detail(profile, action));
        }
        final ListView list = new ListView(this);
        list.setAdapter(new TwoLineAdapter(titles, subtitles));
        final AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle("More keys (IR) \u00B7 " + profile.label)
                .setView(list)
                .setNegativeButton("Close", null)
                .create();
        list.setOnItemClickListener((parent, view, position, id) -> {
            tapFeedback(view);
            String action = actions.get(position);
            sendIrAction(action);
            Toast.makeText(this, RemoteActions.label(profile, action) + " \u2192 " + profile.label,
                    Toast.LENGTH_SHORT).show();
        });
        dialog.show();
    }

    private void showAbout() {
        int captured = 0;
        int sourced = 0;
        for (IrProfile p : IrCodeDatabase.all()) {
            if (p.status == IrProfile.Status.CAPTURED_IMPLEMENTED_TESTED) captured++;
            if (p.status == IrProfile.Status.SOURCED_IMPLEMENTED_TESTED) sourced++;
        }
        int universal = IrCodeDatabase.universal().size();
        String message = "U-Mote v" + BuildConfig.VERSION_NAME + "\n\n"
                + "One remote for every TV. Infrared is the primary path: no Wi-Fi, account or "
                + "pairing is needed. Android TV, Fire TV, Roku and Vestel-built TVs also work over Wi-Fi.\n\n"
                + captured + " curated capture-based, " + sourced + " curated database-sourced, and "
                + universal + " Flipper-IRDB community remote maps. No brand is selected for you. "
                + "The setup test sends Volume Up only; Power is never used for setup.\n\n"
                + "IR is one-way. A successful send only proves Android accepted the pattern; "
                + "the TV is the final judge. No physical TV verification is claimed.\n\n"
                + "Sources: named manufacturer protocol documents, Flipper-IRDB (CC0-1.0), "
                + "and the LIRC remotes database. Details are in docs/REMOTES.md.";
        new AlertDialog.Builder(this)
                .setTitle("About U-Mote")
                .setMessage(message)
                .setPositiveButton("Website", (d, w) -> openUrl("https://u-mote.vercel.app"))
                .setNeutralButton("GitHub", (d, w) -> openUrl("https://github.com/DLinacre/u-mote"))
                .setNegativeButton("Close", null)
                .show();
    }

    private void openUrl(String url) {
        try {
            startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
        } catch (Exception e) {
            Toast.makeText(this, url, Toast.LENGTH_LONG).show();
        }
    }

    /** Simple two-line list adapter used by the remote picker and extra-key sheet. */
    private final class TwoLineAdapter extends android.widget.BaseAdapter {
        private final List<String> titles;
        private final List<String> subtitles;

        TwoLineAdapter(List<String> titles, List<String> subtitles) {
            this.titles = titles;
            this.subtitles = subtitles;
        }

        @Override
        public int getCount() {
            return titles.size();
        }

        @Override
        public Object getItem(int position) {
            return titles.get(position);
        }

        @Override
        public long getItemId(int position) {
            return position;
        }

        @Override
        public View getView(int position, View convertView, android.view.ViewGroup parent) {
            View view = convertView;
            if (view == null) {
                view = getLayoutInflater().inflate(android.R.layout.simple_list_item_2, parent, false);
            }
            TextView title = view.findViewById(android.R.id.text1);
            TextView subtitle = view.findViewById(android.R.id.text2);
            title.setText(titles.get(position));
            subtitle.setText(subtitles.get(position));
            return view;
        }
    }

    // ---------------- diagnostics ----------------

    private void showDiagnostics() {
        IrProfile p = currentIrProfile();
        StringBuilder sb = new StringBuilder(1024);
        sb.append("— IR hardware (detected now) —\n").append(irTx.capabilities().report());
        sb.append("\n— Selected remote —\n").append(p.label).append('\n');
        sb.append("Evidence: ").append(p.status.label()).append('\n');
        String source = p.source;
        int url = source.indexOf("http");
        if (url > 0) source = source.substring(0, url);
        int separator = source.indexOf(" | ");
        if (separator > 0) source = source.substring(0, separator);
        sb.append("Source: ").append(source.trim()).append('\n');
        sb.append("Protocol: ").append(IrProtocols.protocolName(p))
                .append(p.commandProtocols.isEmpty() ? "" : " (+ per-key overrides)")
                .append(" · carrier ").append(p.carrier).append(" Hz\n");
        int captured = 0;
        for (String action : p.commands.keySet()) {
            if (p.evidenceFor(action).contains("capture")) captured++;
        }
        sb.append("Keys mapped: ").append(p.commands.size())
                .append(" (").append(captured).append(" from hardware capture, ")
                .append(p.commands.size() - captured).append(" from named remote databases, ")
                .append("all encoder-tested, none physically tested for U-Mote)\n");
        sb.append("Custom/address bytes: 0x").append(RemoteActions.hex(p.address));
        for (Integer override : new java.util.LinkedHashSet<>(p.commandAddresses.values())) {
            sb.append(", 0x").append(RemoteActions.hex(override));
        }
        sb.append('\n');
        sb.append("Automatic search: ")
                .append(p.isSafeSearchCandidate() ? "Volume Up only" : "not eligible")
                .append('\n');
        sb.append("Mode: ").append(currentMode().toUpperCase(Locale.US))
                .append(isWifiActive() ? " · Wi-Fi linked" : " · Wi-Fi not linked").append('\n');
        sb.append("\n— What Android last said —\n")
                .append(irTx.lastResult()).append(": ").append(irTx.lastDetail()).append('\n');
        sb.append("\nHonest limit: a successful send only proves Android accepted the frame. "
                + "No app can ask the TV whether it understood — the TV is the final judge. "
                + "If VOLUME + did nothing, use REMOTES or FIND MY TV to try another code set.");
        new AlertDialog.Builder(this)
                .setTitle("IR diagnostics")
                .setMessage(sb.toString())
                .setPositiveButton("Send VOLUME + test", (d, w) -> testCurrentVolume())
                .setNeutralButton("More keys", (d, w) -> showMoreKeys())
                .setNegativeButton("Close", null)
                .show();
    }


    // ---------------- update check ----------------

    private void checkForUpdates(boolean userInitiated) {
        UpdateChecker.check(BuildConfig.VERSION_CODE, (status, info) -> {
            if (status == UpdateChecker.STATUS_AVAILABLE) {
                if (!userInitiated && info != null
                        && prefs.getInt(KEY_UPDATE_DISMISSED, 0) >= info.versionCode) {
                    return; // already declined this release
                }
                showUpdateDialog(info);
            } else if (userInitiated) {
                if (status == UpdateChecker.STATUS_UP_TO_DATE) {
                    Toast.makeText(this, "You're on the latest version (v" + BuildConfig.VERSION_NAME + ")",
                            Toast.LENGTH_LONG).show();
                } else {
                    Toast.makeText(this, "Couldn't check for updates (offline?)", Toast.LENGTH_LONG).show();
                }
            }
        });
    }

    private void showUpdateDialog(UpdateChecker.Info info) {
        String name = info.versionName == null || info.versionName.isEmpty()
                ? String.valueOf(info.versionCode) : info.versionName;
        String notes = info.notes == null || info.notes.isEmpty() ? "" : info.notes + "\n\n";
        new AlertDialog.Builder(this)
                .setTitle("Update available — v" + name)
                .setMessage("You're on v" + BuildConfig.VERSION_NAME + ".\n\n" + notes
                        + "Tap Update to download the new APK — it installs over the current app "
                        + "and keeps your pairing.")
                .setPositiveButton("Update", (d, w) -> {
                    prefs.edit().putInt(KEY_UPDATE_DISMISSED, info.versionCode).apply();
                    String url = info.downloadUrl != null ? info.downloadUrl : UpdateChecker.APK_FALLBACK_URL;
                    try {
                        startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
                    } catch (Exception e) {
                        Toast.makeText(this, "Open https://u-mote.vercel.app in your browser",
                                Toast.LENGTH_LONG).show();
                    }
                })
                .setNegativeButton("Later", (d, w) ->
                        prefs.edit().putInt(KEY_UPDATE_DISMISSED, info.versionCode).apply())
                .show();
    }

    // ---------------- AndroidTvClient.Listener ----------------

    @Override
    public void onConnected() {
        // called on the main thread
        String mac = atvClient.getMacAddress();
        if (mac != null) {
            prefs.edit().putString(KEY_MAC, mac).apply();
        }
        String host = connectedHost != null ? connectedHost : prefs.getString(KEY_HOST, "?");
        deviceLine1.setText("Android TV");
        deviceLine2.setText(host + "  •  linked");
        statusText.setText("✓ Connected to Android TV");
        btnConnect.setText("RECONNECT");
        tintDot(COLOR_OK);
        deviceLine1.setTag("atv");
        refreshIrKeyAvailability();
    }

    @Override
    public void onDisconnected(String reason) {
        ui.post(() -> {
            if ("Disconnected".equals(reason)) {
                tintDot(COLOR_IDLE);
                statusText.setText("Not connected");
                deviceLine2.setText("Tap SCAN or enter your TV's IP");
                refreshIrKeyAvailability();
                return;
            }
            tintDot(COLOR_BAD);
            deviceLine2.setText(reason);
            statusText.setText(reason.contains("Cannot reach")
                    ? reason + " — tap LINK TV to pair (Android TV)"
                    : reason);
        });
    }

    @Override
    public void onPairingCodeRequested() {
        showPairingCodeDialog();
    }

    @Override
    public void onPairingSucceeded() {
        dismissPairingDialog();
        String host = pendingPairingHost;
        persistDevice(host, "atv", null);
        connectedHost = host;
        connectedKind = "atv";
        Toast.makeText(this, "TV linked! Connecting…", Toast.LENGTH_SHORT).show();
        statusText.setText("✓ TV linked — connecting…");
        atvClient.connect(host);
    }

    @Override
    public void onPairingFailed(String reason) {
        dismissPairingDialog();
        Toast.makeText(this, reason, Toast.LENGTH_LONG).show();
        statusText.setText("Link failed: " + reason);
        tintDot(COLOR_BAD);
    }
}
