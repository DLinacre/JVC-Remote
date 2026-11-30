package com.jvc.remote;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.ListView;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;

import com.jvc.remote.ir.IrCodeDatabase;
import com.jvc.remote.ir.IrProfile;
import com.jvc.remote.ir.IrProtocols;
import com.jvc.remote.ir.IrResult;
import com.jvc.remote.ir.IrTransmitter;

import java.net.InetSocketAddress;
import java.net.Socket;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * JVC Remote — control JVC TVs from your phone.
 *
 * Infrared is the primary control path: it works with the TV switched on or
 * off, needs no WiFi and no internet, and is the default on first launch
 * (phones with an IR blaster). WiFi is an optional, fully independent second
 * path — use either one, or both:
 *  - Vestel "SmartCenter" sets (most JVC smart TVs in the UK/EU) via HTTP DIAL
 *  - Android TV / Google TV models via Android TV Remote v2
 *
 * IR transmitting uses the documented JVC families (16-bit classic protocol
 * with hardware-captured timing, Philips RC5 for 4K sets, and Samsung 32-bit
 * for the LT-49HW97U). Only codes present in the selected profile are ever
 * emitted, and Android can never confirm that the TV understood a command.
 */
public class MainActivity extends Activity implements AndroidTvClient.Listener {

    private enum SendResult { OK, FAIL, UNSUPPORTED, NO_IR }

    private static final String PREFS = "jvc_remote";
    private static final String KEY_HOST = "host";
    private static final String KEY_KIND = "kind";     // "vestel" | "atv"
    private static final String KEY_NAME = "name";
    private static final String KEY_MAC = "mac";
    private static final String KEY_VOL = "vol";
    private static final String KEY_IR_PROFILE = "ir_profile";       // legacy (int index), migrated on first launch
    private static final String KEY_IR_PROFILE_ID = "ir_profile_id";
    private static final String KEY_FIRST_RUN_DONE = "first_run_done";
    private static final String KEY_FIRST_RUN_NET_DONE = "first_run_net_done";
    private static final String KEY_TV_PROFILES = "tv_profiles";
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
    private static final String[] REMOTE_ACTIONS = {
            "power", "source", "epg", "info", "subtitle",
            "vol_up", "vol_down", "mute",
            "ch_up", "ch_down", "last_channel",
            "up", "down", "left", "right", "ok",
            "back", "home", "menu", "exit",
            "num_0", "num_1", "num_2", "num_3", "num_4",
            "num_5", "num_6", "num_7", "num_8", "num_9",
            "search", "settings",
            "rewind", "play_pause", "stop", "fast_forward", "record",
            "red", "green", "yellow", "blue",
            "netflix", "youtube",
    };

    private static final int COLOR_OK = Color.parseColor("#35D07F");
    private static final int COLOR_BUSY = Color.parseColor("#F5C518");
    private static final int COLOR_BAD = Color.parseColor("#FF5A4E");
    private static final int COLOR_IDLE = Color.parseColor("#5A6675");

    private final ExecutorService worker = Executors.newCachedThreadPool();
    private final Handler ui = new Handler(Looper.getMainLooper());

    private SharedPreferences prefs;
    private AndroidTvClient atvClient;
    private VestelClient vestelClient;
    private IrTransmitter irTx;
    private volatile String connectedKind = null;   // null | "vestel" | "atv"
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

    private int lastVolume = 30;

    private static final java.util.Set<String> HOLDABLE = new java.util.HashSet<>(java.util.Arrays.asList(
            "vol_up", "vol_down", "ch_up", "ch_down", "up", "down", "left", "right"));
    private final android.os.Handler repeatHandler = new android.os.Handler(android.os.Looper.getMainLooper());
    private Runnable repeatTick;
    private String repeatAction;
    private String repeatActionLast;
    private long repeatFiredAt = 0L;
    private String lastTapAction;
    private long lastTapAt = 0L;
    private static final long TAP_DEBOUNCE_MS = 220L;
    private static final long TAP_AFTER_HOLD_MS = 500L; // covers the 450ms arm delay

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        prefs = getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        lastVolume = prefs.getInt(KEY_VOL, 30);

        atvClient = new AndroidTvClient(this, this);
        irTx = new IrTransmitter(this);
        migrateLegacyIrProfile();

        bindViews();
        wireRemoteButtons();
        wireUtilityButtons();
        updateIrChip();
        updateModeButton();
        refreshIrKeyAvailability();

        seekVolume.setProgress(lastVolume);
        seekVolume.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) { }

            @Override
            public void onStartTrackingTouch(SeekBar seekBar) { }

            @Override
            public void onStopTrackingTouch(SeekBar seekBar) {
                int newValue = seekBar.getProgress();
                int delta = newValue - lastVolume;
                lastVolume = newValue;
                prefs.edit().putInt(KEY_VOL, newValue).apply();
                if (delta != 0) {
                    int steps = Math.min(Math.abs(delta) / 2, 12);
                    if (steps == 0) {
                        steps = 1;
                    }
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
            connectTo(savedHost, prefs.getString(KEY_KIND, null), true);
        } else {
            // No known TV — if we have saved profiles, offer the most recent one.
            List<TvProfiles.Profile> profiles = loadTvProfiles();
            if (!profiles.isEmpty()) {
                TvProfiles.Profile latest = profiles.get(0);
                inputIp.setText(latest.host);
                connectTo(latest.host, "atv".equals(latest.kind) ? "atv" : "vestel", true);
            } else {
                updateIdleHint();
            }
        }

        // Sideload build — silently check for a newer release on every launch.
        checkForUpdates(false);

        // First run only: detect IR and offer a one-tap guided test (never auto-confirms).
        // Network discovery is intentionally chained to the *next* launch so the two
        // first-run dialogs never stack in one session; SCAN is always available.
        ui.postDelayed(this::firstRunEntry, 350);
    }

    private void firstRunEntry() {
        if (!prefs.getBoolean(KEY_FIRST_RUN_DONE, false)) {
            maybeShowFirstRunSetup();
        } else {
            maybeShowFirstRunDiscovery();
        }
    }

    @Override
    protected void onDestroy() {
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

    /** Hold-to-repeat: send once, then after a short delay keep sending until release. */
    private void startRepeat(String action) {
        stopRepeat();
        repeatAction = action;
        repeatActionLast = action;
        repeatFiredAt = System.currentTimeMillis();
        sendAction(action, true);
        repeatFiredAt = System.currentTimeMillis();
        repeatTick = new Runnable() {
            @Override
            public void run() {
                sendAction(action, true);
                repeatFiredAt = System.currentTimeMillis();
                repeatHandler.postDelayed(this, 150);
            }
        };
        repeatHandler.postDelayed(repeatTick, 450);
    }

    private void stopRepeat() {
        if (repeatTick != null) {
            repeatHandler.removeCallbacks(repeatTick);
        }
        repeatTick = null;
        repeatAction = null;
    }

    private void wireRemoteButtons() {
        View.OnClickListener listener = v -> {
            Object tag = v.getTag();
            if (tag instanceof String) {
                String action = (String) tag;
                long now = System.currentTimeMillis();
                if (HOLDABLE.contains(action) && action.equals(repeatActionLast) && now - repeatFiredAt < TAP_AFTER_HOLD_MS) {
                    return; // the touch stream already sent it
                }
                sendAction(action, false);
            }
        };
        for (int i = 0; i < REMOTE_BUTTON_IDS.length; i++) {
            View button = findViewById(REMOTE_BUTTON_IDS[i]);
            button.setTag(REMOTE_ACTIONS[i]);
            button.setOnClickListener(listener);
            if (HOLDABLE.contains(REMOTE_ACTIONS[i])) {
                button.setOnTouchListener((v, event) -> {
                    String action = (String) v.getTag();
                    if (event.getAction() == android.view.MotionEvent.ACTION_DOWN) {
                        startRepeat(action);
                        v.setPressed(true);
                    } else if (event.getAction() == android.view.MotionEvent.ACTION_UP
                            || event.getAction() == android.view.MotionEvent.ACTION_CANCEL) {
                        stopRepeat();
                        v.setPressed(false);
                    }
                    return false; // let the click listener fire for the tap
                });
                button.setLongClickable(true);
            }
        }

        findViewById(R.id.btnSendText).setOnClickListener(v -> sendTypedText());
        findViewById(R.id.btnSource).setOnLongClickListener(v -> {
            showInputPicker();
            return true;
        });
    }

    /** Long-press SOURCE → explicit input picker (IR: only inputs the profile maps). */
    private void showInputPicker() {
        final IrProfile p = currentIrProfile();
        final boolean irPath = irPathActive();
        if (!irPath) {
            // WiFi DIAL/Android TV have no per-input select — SOURCE cycles.
            sendAction("source", false);
            Toast.makeText(this, "WiFi source cycles inputs — tap until you reach it", Toast.LENGTH_SHORT).show();
            return;
        }
        final String[] labels = {"TV (Tuner)", "HDMI (Digital in)", "Video1 (AV)"};
        final String[] actions = {"tv", "hdmi", "video"};
        boolean[] enabled = new boolean[3];
        for (int i = 0; i < 3; i++) {
            enabled[i] = !irPath || p.supports(actions[i]);
        }
        new AlertDialog.Builder(this)
                .setTitle("Choose input")
                .setItems(labels, (d, which) -> {
                    if (!enabled[which]) {
                        Toast.makeText(this, "This IR profile has no code for that input", Toast.LENGTH_SHORT).show();
                        return;
                    }
                    sendAction(actions[which], true);
                })
                .setNeutralButton("Just toggle source", (d, w) -> sendAction("source", false))
                .setNegativeButton("Cancel", null)
                .show();
    }


    private void wireUtilityButtons() {
        btnConnect.setOnClickListener(v -> connectTapped());
        // (button availability is refreshed from updateIdleHint / onConnected / onDisconnected)
        findViewById(R.id.btnScan).setOnClickListener(v -> scanTapped());
        findViewById(R.id.btnMyTvs).setOnClickListener(v -> showSavedTvs());
        findViewById(R.id.btnPair).setOnClickListener(v -> linkTapped());
        findViewById(R.id.btnWol).setOnClickListener(v -> wolTapped());
        findViewById(R.id.btnForget).setOnClickListener(v -> forgetTapped());
        findViewById(R.id.btnFindRemote).setOnClickListener(v -> findRemoteTapped());
        findViewById(R.id.btnCheckUpdates).setOnClickListener(v -> checkForUpdates(true));
        btnMode.setOnClickListener(v -> cycleModeTapped());
        findViewById(R.id.btnDiagnostics).setOnClickListener(v -> showDiagnostics());
    }


    // ---------------- connection logic ----------------

    private void connectTapped() {
        String host = inputIp.getText().toString().trim();
        if (host.isEmpty()) {
            Toast.makeText(this, "Enter your TV's IP address first (or tap SCAN)", Toast.LENGTH_LONG).show();
            return;
        }
        connectTo(host, null, false);
    }

    private void connectTo(String host, String kindHint, boolean silent) {
        setStatus("Connecting to " + host + "…", COLOR_BUSY, true);
        worker.execute(() -> {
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
                rememberTv(host, "vestel", prefs.getString(KEY_NAME, null), prefs.getString(KEY_MAC, null));
                postStatus("Connected — JVC Smart TV (DIAL) at " + host, COLOR_OK, true,
                        () -> updateConnectedUi(host, "JVC Smart TV (DIAL)", host));
            } else { // atv
                connectedHost = host;
                connectedKind = "atv";
                persistDevice(host, "atv", prefs.getString(KEY_NAME, null));
                atvClient.connect(host); // callbacks update the UI
            }
        });
    }

    /** Probe well-known ports; returns "atv", "vestel" or null. */
    private String detectKind(String host) {
        if (isPortOpen(host, 6466)) {
            return "atv"; // Android TV Remote v2 remote service
        }
        if (isPortOpen(host, 56791) || isPortOpen(host, 56792)) {
            return "vestel"; // Vestel SmartCenter remote service
        }
        return null;
    }

    private static boolean isPortOpen(String host, int port) {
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
        sendAction(action, false);
    }

    /**
     * @param force true for programmatic sends (hold-to-repeat, seek volume);
     *              false for UI taps, which are debounced so an accidental
     *              double-tap can't fire e.g. POWER twice.
     */
    private void sendAction(String action, boolean force) {
        if (!force) {
            long now = System.currentTimeMillis();
            if (action.equals(lastTapAction) && now - lastTapAt < TAP_DEBOUNCE_MS) {
                return; // swallowed accidental double-tap
            }
            lastTapAction = action;
            lastTapAt = now;
        }
        worker.execute(() -> {
            String label = Keys.label(action);
            boolean isApp = "netflix".equals(action) || "youtube".equals(action);
            boolean wifiAvailable = isWifiActive();
            String mode = currentMode();
            boolean useWifi;
            if (MODE_WIFI.equals(mode)) {
                useWifi = true;
            } else if (MODE_IR.equals(mode)) {
                useWifi = false;
            } else {
                useWifi = wifiAvailable; // AUTO: WiFi when linked, IR otherwise
            }

            if (MODE_WIFI.equals(mode) && !wifiAvailable) {
                postStatus("WiFi mode but not connected — tap SCAN (or cycle MODE)",
                        COLOR_BUSY, false, null);
                return;
            }
            if (isApp && !useWifi) {
                postStatus("\u2717 " + label + " — app shortcuts need WiFi (IR can't launch apps)",
                        COLOR_BUSY, false, null);
                return;
            }

            SendResult result;
            boolean viaIr = false;
            if (isApp) {
                result = sendApp(action) ? SendResult.OK : SendResult.FAIL;
            } else if (useWifi && "vestel".equals(connectedKind) && vestelClient != null) {
                Integer code = Keys.vestelCode(action);
                result = code == null ? SendResult.UNSUPPORTED
                        : (vestelClient.sendKey(code) ? SendResult.OK : SendResult.FAIL);
            } else if (useWifi && "atv".equals(connectedKind) && atvClient.isConnected()) {
                Integer code = Keys.androidTvCode(action);
                result = code == null ? SendResult.UNSUPPORTED
                        : (atvClient.sendKey(code) ? SendResult.OK : SendResult.FAIL);
            } else {
                result = sendIr(action);
                viaIr = true;
            }

            String message;
            int color;
            switch (result) {
                case OK:
                    message = "\u2713 " + label + " sent" + (viaIr ? " (IR)" : "");
                    color = COLOR_OK;
                    break;
                case UNSUPPORTED:
                    message = label + " isn't mapped in this TV's profile";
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
        });
    }

    private boolean sendApp(String app) {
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
        if (action.equals("netflix") || action.equals("youtube")) {
            return SendResult.FAIL; // handled in sendAction
        }
        if (!irAvailable()) {
            return SendResult.NO_IR;
        }
        IrProfile profile = currentIrProfile();
        Integer command = profile.command(action);
        if (command == null) {
            return SendResult.UNSUPPORTED; // profile has no mapping — never invent a code
        }
        int[] pattern;
        try {
            pattern = IrProtocols.encode(profile, command);
        } catch (IllegalArgumentException e) {
            return SendResult.FAIL;
        }
        return irTx.send(profile.carrier, pattern) == IrResult.OK ? SendResult.OK : SendResult.FAIL;
    }

    private void sendRelativeVolume(String action, int steps) {
        worker.execute(() -> {
            for (int i = 0; i < steps; i++) {
                sendAction(action, true);
            }
        });
    }

    private void sendTypedText() {
        EditText input = findViewById(R.id.inputText);
        String text = input.getText().toString();
        if (text.isEmpty()) {
            return;
        }
        if (!"atv".equals(connectedKind) || !atvClient.isConnected()) {
            Toast.makeText(this, "Text input works on Android TV only", Toast.LENGTH_SHORT).show();
            return;
        }
        atvClient.sendText(text);
        input.setText("");
        statusText.setText("✓ Text sent to TV");
    }

    // ---------------- scan / pair / wol / forget ----------------

    private void scanTapped() {
        inputIp.clearFocus();
        Toast.makeText(this, "Scanning your WiFi for a JVC TV…", Toast.LENGTH_SHORT).show();
        new DiscoveryManager(this).discover(devices -> ui.post(() -> showDevicePicker(devices)));
    }

    private void showDevicePicker(List<DiscoveryManager.Device> devices) {
        if (devices.isEmpty()) {
            new AlertDialog.Builder(this)
                    .setTitle("No TVs found")
                    .setMessage("Make sure your TV is powered on and on the same WiFi network, "
                            + "then try again.\n\nIf it still doesn't appear, enter the TV's IP "
                            + "address manually (find it in the TV's Network / About settings).")
                    .setPositiveButton("OK", null)
                    .show();
            return;
        }
        List<String> labels = new ArrayList<>();
        for (DiscoveryManager.Device d : devices) {
            labels.add(d.displayName() + "  —  " + d.kindLabel() + "  (" + d.host + ")");
        }
        ListView list = new ListView(this);
        list.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_list_item_1, labels));

        final DiscoveryManager.Device[] chosen = {null};
        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle("Found " + devices.size() + " device(s)")
                .setView(list)
                .setNegativeButton("Cancel", null)
                .show();
        list.setOnItemClickListener((parent, view, position, id) -> {
            chosen[0] = devices.get(position);
            DiscoveryManager.Device d = chosen[0];
            if (d.mac != null) {
                prefs.edit().putString(KEY_MAC, d.mac).apply();
            }
            if (d.name != null) {
                prefs.edit().putString(KEY_NAME, d.name).apply();
            }
            prefs.edit().putString(KEY_KIND, "androidtv".equals(d.kind) ? "atv" : "vestel").apply();
            inputIp.setText(d.host);
            dialog.dismiss();
            connectTo(d.host, "androidtv".equals(d.kind) ? "atv" : "vestel", false);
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
        pendingPairingHost = host;
        Toast.makeText(this, "Linking with " + host + "…", Toast.LENGTH_SHORT).show();
        atvClient.startPairing(host, "JVC Remote");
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
                    boolean sent = WakeOnLan.send(value);
                    Toast.makeText(this, sent ? "Wake-on-LAN packet sent" : "Send failed", Toast.LENGTH_LONG).show();
                })
                .show();
    }

    private void forgetTapped() {
        vestelClient = null;
        connectedKind = null;
        connectedHost = null;
        atvClient.disconnect();
        String oldHost = prefs.getString(KEY_HOST, null);
        if (oldHost != null) {
            forgetSavedTv(oldHost);
        }
        prefs.edit().remove(KEY_HOST).remove(KEY_KIND).remove(KEY_NAME).apply();
        deviceLine1.setText("No TV connected");
        deviceLine2.setText("Tap SCAN or enter your TV's IP");
        updateIdleHint();
        btnConnect.setText("CONNECT");
        tintDot(COLOR_IDLE);
        inputIp.setText("");
    }

    // ---------------- WiFi vs IR mode helpers ----------------

    /** True when remote buttons will be sent over IR (IR mode, or AUTO without WiFi). */
    private boolean irPathActive() {
        String mode = currentMode();
        if (MODE_IR.equals(mode)) {
            return true;
        }
        return MODE_AUTO.equals(mode) && !isWifiActive();
    }

    /**
     * Dim and disable keys the selected IR profile cannot send — an unmapped
     * key must never fake a transmission. In WiFi mode every key stays enabled.
     */
    private void refreshIrKeyAvailability() {
        IrProfile profile = currentIrProfile();
        boolean restrict = irPathActive();
        for (int i = 0; i < REMOTE_BUTTON_IDS.length; i++) {
            View button = findViewById(REMOTE_BUTTON_IDS[i]);
            if (button == null) {
                continue;
            }
            String action = REMOTE_ACTIONS[i];
            boolean appShortcut = "netflix".equals(action) || "youtube".equals(action);
            boolean supported;
            if (appShortcut) {
                supported = !restrict; // IR cannot launch apps
            } else {
                supported = !restrict || profile.supports(action);
            }
            button.setEnabled(supported);
            button.setAlpha(supported ? 1.0f : 0.35f);
        }
    }

    private boolean isWifiActive() {
        if ("vestel".equals(connectedKind) && vestelClient != null) {
            return true;
        }
        return "atv".equals(connectedKind) && atvClient.isConnected();
    }

    private boolean irAvailable() {
        return irTx != null && irTx.isAvailable();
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
        refreshIrKeyAvailability();
    }

    // ---------------- saved TV profiles ----------------

    private List<TvProfiles.Profile> loadTvProfiles() {
        return TvProfiles.parse(prefs.getString(KEY_TV_PROFILES, null));
    }

    private void rememberTv(String host, String kind, String name, String mac) {
        List<TvProfiles.Profile> updated = TvProfiles.upsert(
                loadTvProfiles(), host, kind, name, mac, System.currentTimeMillis());
        prefs.edit().putString(KEY_TV_PROFILES, TvProfiles.serialize(updated)).apply();
    }

    private void forgetSavedTv(String host) {
        List<TvProfiles.Profile> updated = TvProfiles.remove(loadTvProfiles(), host);
        prefs.edit().putString(KEY_TV_PROFILES, TvProfiles.serialize(updated)).apply();
    }

    private void showSavedTvs() {
        final List<TvProfiles.Profile> profiles = loadTvProfiles();
        if (profiles.isEmpty()) {
            new AlertDialog.Builder(this)
                    .setTitle("No saved TVs yet")
                    .setMessage("Connect to a TV once (SCAN or type its IP) and it will be remembered here — automatically.")
                    .setPositiveButton("OK", null)
                    .show();
            return;
        }
        final String[] labels = new String[profiles.size()];
        for (int i = 0; i < profiles.size(); i++) {
            TvProfiles.Profile p = profiles.get(i);
            labels[i] = p.displayName() + "  —  " + p.kindLabel() + "  (" + p.host + ")";
        }
        new AlertDialog.Builder(this)
                .setTitle("Your saved TVs")
                .setItems(labels, (d, which) -> {
                    TvProfiles.Profile p = profiles.get(which);
                    inputIp.setText(p.host);
                    connectTo(p.host, "atv".equals(p.kind) ? "atv" : "vestel", false);
                })
                .setNeutralButton("Forget one…", (d, w) -> showForgetSavedTv(profiles))
                .setNegativeButton("Close", null)
                .show();
    }

    private void showForgetSavedTv(final List<TvProfiles.Profile> profiles) {
        final String[] labels = new String[profiles.size()];
        for (int i = 0; i < profiles.size(); i++) {
            labels[i] = profiles.get(i).displayName() + "  (" + profiles.get(i).host + ")";
        }
        new AlertDialog.Builder(this)
                .setTitle("Forget which TV?")
                .setItems(labels, (d, which) -> {
                    TvProfiles.Profile p = profiles.get(which);
                    forgetSavedTv(p.host);
                    Toast.makeText(this, "Forgot " + p.displayName(), Toast.LENGTH_SHORT).show();
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    /** Map the legacy int-index profile preference (pre-1.3) onto profile ids. */
    private void migrateLegacyIrProfile() {
        if (prefs.getString(KEY_IR_PROFILE_ID, null) != null) {
            return;
        }
        if (!prefs.contains(KEY_IR_PROFILE)) {
            return;
        }
        int legacy = prefs.getInt(KEY_IR_PROFILE, -1);
        String id;
        switch (legacy) {
            case 0: id = "jvc_16bit_0x03"; break;
            case 1: id = "jvc_16bit_0x0f"; break;
            case 2: id = "jvc_16bit_0x01"; break;
            case 3: id = "jvc_16bit_0x02"; break;
            case 4: id = "jvc_16bit_0x04"; break;
            default: id = null; break;
        }
        if (id != null) {
            prefs.edit().putString(KEY_IR_PROFILE_ID, id).apply();
        }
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
            deviceLine2.setText(irAvailable()
                    ? "IR mode — point the phone at the TV"
                    : "IR mode — this phone has no IR blaster");
            statusText.setText(irAvailable()
                    ? "Infrared only — controlling via IR (" + irProfileLabel() + ")"
                    : "IR mode forced — no IR hardware detected");
        } else if (irAvailable()) {
            deviceLine2.setText("IR mode — point the phone at the TV. No WiFi needed.");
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

    // ---------------- IR setup wizard + diagnostics (never auto-confirms) ----------------

    /** SAFE codes used by the code search: never POWER, never anything destructive. */
    private void sendWizardVolume(IrProfile profile) {
        Integer volUp = profile.command("vol_up");
        if (volUp == null) {
            return;
        }
        try {
            irTx.send(profile.carrier, IrProtocols.encode(profile, volUp));
        } catch (IllegalArgumentException ignored) {
            // best effort — the user judges by the TV
        }
    }

    private void findRemoteTapped() {
        if (!irAvailable()) {
            new AlertDialog.Builder(this)
                    .setTitle("No IR blaster detected")
                    .setMessage("This phone can't emit infrared, so IR setup isn't possible.\n\n"
                            + "What you can do instead:\n"
                            + "• Tap SCAN — the app finds JVC TVs on WiFi automatically\n"
                            + "• Or enter your TV's IP address manually\n\n"
                            + "IR control needs a phone with a built-in IR blaster (many Xiaomi, "
                            + "Huawei, TCL, Redmi and older Samsung/LG phones have one).")
                    .setPositiveButton("OK", null)
                    .show();
            return;
        }
        startSafeCodeSearch();
    }

    /**
     * Universal-remote style code search that can never switch the TV off:
     * it sends VOLUME + only. A profile is saved ONLY when the user taps
     * "TV responded" — nothing is ever auto-confirmed.
     */
    private void startSafeCodeSearch() {
        final List<IrProfile> candidates = IrCodeDatabase.codeSearchOrder();
        if (candidates.isEmpty()) {
            Toast.makeText(this, "No IR profiles are available on this build", Toast.LENGTH_LONG).show();
            return;
        }
        int startIndex = 0;
        IrProfile current = currentIrProfile();
        for (int i = 0; i < candidates.size(); i++) {
            if (candidates.get(i).id.equals(current.id)) {
                startIndex = i;
                break;
            }
        }
        final int[] index = {startIndex};
        final AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle("Find your TV's IR code")
                .setMessage(codeSearchMessage(candidates, index[0]))
                .setPositiveButton("\u2713 TV responded", null)
                .setNegativeButton("\u2717 Try next code", null)
                .setNeutralButton("\u21BB Send again", null)
                .create();
        dialog.setOnShowListener(d -> {
            Button pos = dialog.getButton(AlertDialog.BUTTON_POSITIVE);
            Button neg = dialog.getButton(AlertDialog.BUTTON_NEGATIVE);
            Button neu = dialog.getButton(AlertDialog.BUTTON_NEUTRAL);
            pos.setOnClickListener(v -> {
                IrProfile saved = candidates.get(index[0]);
                saveIrProfile(saved.id);
                dialog.dismiss();
                updateIdleHint();
                Toast.makeText(this, "Saved: " + saved.label, Toast.LENGTH_LONG).show();
            });
            neg.setOnClickListener(v -> {
                index[0] = (index[0] + 1) % candidates.size();
                dialog.setMessage(codeSearchMessage(candidates, index[0]));
                blastSearch(candidates.get(index[0]));
            });
            neu.setOnClickListener(v -> blastSearch(candidates.get(index[0])));
        });
        dialog.show();
        blastSearch(candidates.get(index[0])); // safe: VOLUME + only
    }

    private void blastSearch(IrProfile profile) {
        worker.execute(() -> {
            try {
                sendWizardVolume(profile);
            } catch (Exception ignored) {
                // best effort — the user judges by the TV
            }
        });
    }

    private String codeSearchMessage(List<IrProfile> candidates, int index) {
        IrProfile p = candidates.get(index);
        return "Point the top of the phone at the TV.\n\n"
                + "This wizard sends VOLUME + only — it will never touch power or input.\n\n"
                + "Code " + (index + 1) + " of " + candidates.size() + ":\n"
                + p.label + "\n"
                + "Evidence: " + p.status.label() + "\n\n"
                + "Watch the on-screen volume bar:\n"
                + "\u2713 TV responded — save this code\n"
                + "\u2717 Try next code — test the next family\n"
                + "\u21BB Send again — repeat the volume burst";
    }

    // ---------------- first-run setup (detect → test → ask) ----------------

    private void markFirstRunDone() {
        prefs.edit().putBoolean(KEY_FIRST_RUN_DONE, true).apply();
    }

    /** Second first-run step: look for TVs on the network (once, silently). */
    private void maybeShowFirstRunDiscovery() {
        if (prefs.getBoolean(KEY_FIRST_RUN_NET_DONE, false) || isFinishing()) {
            return;
        }
        prefs.edit().putBoolean(KEY_FIRST_RUN_NET_DONE, true).apply(); // once — SCAN is always available
        new DiscoveryManager(this).discover(devices -> ui.post(() -> {
            if (isFinishing()) {
                return;
            }
            if (devices.isEmpty()) {
                return; // nothing found — the manual IP field and SCAN remain on screen
            }
            StringBuilder sb = new StringBuilder();
            for (DiscoveryManager.Device d : devices) {
                sb.append("• ").append(d.displayName()).append(" — ").append(d.kindLabel())
                        .append(" (").append(d.host).append(")\n");
            }
            new AlertDialog.Builder(this)
                    .setTitle("Found " + devices.size() + " TV(s) on your WiFi")
                    .setMessage(sb + "\nLink one for WiFi control? IR works without any of this.")
                    .setPositiveButton("Choose a TV", (d, w) -> showDevicePicker(devices))
                    .setNegativeButton("Not now", null)
                    .show();
        }));
    }

    private void maybeShowFirstRunSetup() {
        if (prefs.getBoolean(KEY_FIRST_RUN_DONE, false) || isFinishing()) {
            return;
        }
        if (!irAvailable()) {
            new AlertDialog.Builder(this)
                    .setTitle("IR not available on this phone")
                    .setMessage("Infrared isn't usable on this device, so IR control can't be set up.\n\n"
                            + irTx.capabilities().report()
                            + "\nWiFi still works: tap SCAN to find your TV on the network. "
                            + "IR setup would need a phone with an IR blaster.")
                    .setPositiveButton("OK", (d, w) -> markFirstRunDone())
                    .setOnCancelListener(d -> { /* leave the flag unset — ask again next launch */ })
                    .show();
            return;
        }
        IrProfile p = currentIrProfile();
        new AlertDialog.Builder(this)
                .setTitle("Set up infrared?")
                .setMessage("Your phone can send IR:\n\n"
                        + irTx.capabilities().report()
                        + "\nSend one VOLUME + burst to test it? "
                        + "Nothing is saved until you say the TV responded.")
                .setPositiveButton("Send test", (d, w) -> {
                    markFirstRunDone();
                    worker.execute(() -> sendIr("vol_up"));
                    askFirstRunResult(p);
                })
                .setNegativeButton("Skip for now", (d, w) -> markFirstRunDone())
                .setOnCancelListener(d -> { /* flag left unset — ask again next launch */ })
                .show();
    }

    private void askFirstRunResult(IrProfile p) {
        new AlertDialog.Builder(this)
                .setTitle("Did the TV respond?")
                .setMessage("A VOLUME + burst was sent using:\n" + p.label
                        + "\n\nCheck the TV's on-screen volume bar.")
                .setPositiveButton("Yes — save this code", (d, w) -> {
                    saveIrProfile(p.id);
                    updateIdleHint();
                    Toast.makeText(this, "Saved: " + p.label, Toast.LENGTH_LONG).show();
                })
                .setNegativeButton("No — try other codes", (d, w) -> startSafeCodeSearch())
                .setNeutralButton("Not now", (d, w) -> { /* nothing saved */ })
                .show();
    }

    // ---------------- diagnostics ----------------

    private void showDiagnostics() {
        IrProfile p = currentIrProfile();
        StringBuilder sb = new StringBuilder(512);
        sb.append("— IR hardware (detected now) —\n").append(irTx.capabilities().report());
        sb.append("\n— Selected IR profile —\n").append(p.label).append('\n');
        sb.append("Evidence: ").append(p.status.label()).append('\n');
        sb.append("Source: ").append(p.source).append('\n');
        sb.append("Protocol: ").append(IrProtocols.protocolName(p))
                .append(" · carrier ").append(p.carrier).append(" Hz\n");
        sb.append("Keys mapped: ").append(p.commands.size()).append('\n');
        sb.append("\n— What Android last said —\n")
                .append(irTx.lastResult()).append(": ").append(irTx.lastDetail()).append('\n');
        sb.append("\nHonest limit: a successful send only proves Android accepted the frame. "
                + "No app can ask the TV whether it understood — the TV is the final judge. "
                + "If VOLUME + did nothing, use FIND MY TV to try the other code families.");
        new AlertDialog.Builder(this)
                .setTitle("IR diagnostics")
                .setMessage(sb.toString())
                .setPositiveButton("Send VOLUME + test", (d, w) -> {
                    worker.execute(() -> {
                        SendResult r = sendIr("vol_up");
                        postStatus(r == SendResult.OK
                                ? "\u2713 VOLUME + sent (IR) — check the TV"
                                : "VOLUME + was not sent — see DIAGNOSTICS",
                                r == SendResult.OK ? COLOR_OK : COLOR_BAD, false, null);
                    });
                })
                .setNeutralButton("Code search", (d, w) -> startSafeCodeSearch())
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
                        Toast.makeText(this, "Open https://jvc-remote.vercel.app in your browser",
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
        rememberTv(host, "atv", prefs.getString(KEY_NAME, null), prefs.getString(KEY_MAC, null));
        deviceLine1.setText("JVC Android TV");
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
        rememberTv(host, "atv", prefs.getString(KEY_NAME, null), prefs.getString(KEY_MAC, null));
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
