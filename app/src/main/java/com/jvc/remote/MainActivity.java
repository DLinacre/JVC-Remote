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
 * Supports both JVC TV families over WiFi:
 *  - Vestel "SmartCenter" sets (most JVC smart TVs in the UK/EU) via HTTP DIAL
 *  - Android TV / Google TV models via Android TV Remote v2
 * …plus IR blasting on phones that have an emitter (classic JVC IR protocol).
 */
public class MainActivity extends Activity implements AndroidTvClient.Listener {

    private enum SendResult { OK, FAIL, UNSUPPORTED, NO_IR }

    private static final String PREFS = "jvc_remote";
    private static final String KEY_HOST = "host";
    private static final String KEY_KIND = "kind";     // "vestel" | "atv"
    private static final String KEY_NAME = "name";
    private static final String KEY_MAC = "mac";
    private static final String KEY_VOL = "vol";
    private static final String KEY_IR_PROFILE = "ir_profile";
    private static final String KEY_UPDATE_DISMISSED = "update_dismissed";
    private static final String KEY_MODE = "mode";

    private static final String MODE_AUTO = "auto";
    private static final String MODE_IR = "ir";
    private static final String MODE_WIFI = "wifi";

    private static final int COLOR_OK = Color.parseColor("#35D07F");
    private static final int COLOR_BUSY = Color.parseColor("#F5C518");
    private static final int COLOR_BAD = Color.parseColor("#FF5A4E");
    private static final int COLOR_IDLE = Color.parseColor("#5A6675");

    private final ExecutorService worker = Executors.newCachedThreadPool();
    private final Handler ui = new Handler(Looper.getMainLooper());

    private SharedPreferences prefs;
    private AndroidTvClient atvClient;
    private VestelClient vestelClient;
    private IrBlaster irBlaster;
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

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        prefs = getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        lastVolume = prefs.getInt(KEY_VOL, 30);

        atvClient = new AndroidTvClient(this, this);
        irBlaster = new IrBlaster(this);

        bindViews();
        wireRemoteButtons();
        wireUtilityButtons();
        updateIrChip();
        updateModeButton();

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
            updateIdleHint();
        }

        // Sideload build — silently check for a newer release on every launch.
        checkForUpdates(false);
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

    private void wireRemoteButtons() {
        int[] ids = {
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
        String[] actions = {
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
        View.OnClickListener listener = v -> {
            Object tag = v.getTag();
            if (tag instanceof String) {
                sendAction((String) tag);
            }
        };
        for (int i = 0; i < ids.length; i++) {
            View button = findViewById(ids[i]);
            button.setTag(actions[i]);
            button.setOnClickListener(listener);
        }

        findViewById(R.id.btnSendText).setOnClickListener(v -> sendTypedText());
    }


    private void wireUtilityButtons() {
        btnConnect.setOnClickListener(v -> connectTapped());
        findViewById(R.id.btnScan).setOnClickListener(v -> scanTapped());
        findViewById(R.id.btnPair).setOnClickListener(v -> linkTapped());
        findViewById(R.id.btnWol).setOnClickListener(v -> wolTapped());
        findViewById(R.id.btnForget).setOnClickListener(v -> forgetTapped());
        findViewById(R.id.btnFindRemote).setOnClickListener(v -> findRemoteTapped());
        findViewById(R.id.btnCheckUpdates).setOnClickListener(v -> checkForUpdates(true));
        btnMode.setOnClickListener(v -> cycleModeTapped());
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
                    message = label + " isn't available on this TV type";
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
        int[] code = Keys.jvcIrCode(action, irDevice());
        if (code == null) {
            return SendResult.UNSUPPORTED;
        }
        return irBlaster.send(code[0], code[1]) ? SendResult.OK : SendResult.FAIL;
    }

    private void sendRelativeVolume(String action, int steps) {
        worker.execute(() -> {
            for (int i = 0; i < steps; i++) {
                sendAction(action);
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
        prefs.edit().remove(KEY_HOST).remove(KEY_KIND).remove(KEY_NAME).apply();
        deviceLine1.setText("No TV connected");
        deviceLine2.setText("Tap SCAN or enter your TV's IP");
        updateIdleHint();
        btnConnect.setText("CONNECT");
        tintDot(COLOR_IDLE);
        inputIp.setText("");
    }

    // ---------------- WiFi vs IR mode helpers ----------------

    private boolean isWifiActive() {
        if ("vestel".equals(connectedKind) && vestelClient != null) {
            return true;
        }
        return "atv".equals(connectedKind) && atvClient.isConnected();
    }

    private boolean irAvailable() {
        return irBlaster != null && irBlaster.isAvailable();
    }

    private int irDevice() {
        return IrProfiles.device(prefs.getInt(KEY_IR_PROFILE, 0));
    }

    private String irProfileLabel() {
        return IrProfiles.label(prefs.getInt(KEY_IR_PROFILE, 0));
    }

    /** Status line shown whenever the TV is not reachable over WiFi. */
    private void updateIdleHint() {
        if (isWifiActive()) {
            updateIrChip();
            updateModeButton();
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
        updateIrChip();
        updateModeButton();
    }

    private String currentMode() {
        String m = prefs.getString(KEY_MODE, MODE_AUTO);
        return MODE_IR.equals(m) || MODE_WIFI.equals(m) ? m : MODE_AUTO;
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
        String next = MODE_AUTO.equals(currentMode()) ? MODE_IR
                : (MODE_IR.equals(currentMode()) ? MODE_WIFI : MODE_AUTO);
        prefs.edit().putString(KEY_MODE, next).apply();
        updateModeButton();
        String toast;
        if (MODE_IR.equals(next)) {
            toast = irAvailable()
                    ? "IR mode — every button now uses infrared"
                    : "IR mode selected, but this phone has no IR blaster — nothing will be sent";
        } else if (MODE_WIFI.equals(next)) {
            toast = "WiFi mode — buttons use WiFi only";
        } else {
            toast = "Auto — WiFi when connected, IR otherwise";
        }
        Toast.makeText(this, toast, Toast.LENGTH_LONG).show();
        updateIdleHint();
    }

    // ---------------- IR setup wizard ("does this code work?") ----------------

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
        startIrWizard();
    }

    private void startIrWizard() {
        final int[] index = { IrProfiles.normalize(prefs.getInt(KEY_IR_PROFILE, 0)) };
        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle("Find your TV's IR code")
                .setMessage(wizardMessage(index[0]))
                .setPositiveButton("\u2713 It works", null)
                .setNegativeButton("\u2717 Next code", null)
                .setNeutralButton("\u21BB Repeat", null)
                .create();
        dialog.setOnShowListener(d -> {
            Button pos = dialog.getButton(AlertDialog.BUTTON_POSITIVE);
            Button neg = dialog.getButton(AlertDialog.BUTTON_NEGATIVE);
            Button neu = dialog.getButton(AlertDialog.BUTTON_NEUTRAL);
            pos.setOnClickListener(v -> {
                saveIrProfile(index[0]);
                dialog.dismiss();
                Toast.makeText(this, "IR remote set up — every button now uses this code",
                        Toast.LENGTH_LONG).show();
                updateIdleHint();
            });
            neg.setOnClickListener(v -> {
                index[0] = (index[0] + 1) % IrProfiles.count();
                dialog.setMessage(wizardMessage(index[0]));
                blastWizardPower(index[0]);
            });
            neu.setOnClickListener(v -> blastWizardPower(index[0]));
        });
        dialog.show();
        // Kick off with the most likely candidate straight away, like the
        // code-search routines on classic universal remotes.
        blastWizardPower(index[0]);
    }

    private String wizardMessage(int index) {
        return "Point the top of the phone at the TV.\n\n"
                + "Candidate " + (index + 1) + " of " + IrProfiles.count() + ":\n"
                + IrProfiles.label(index) + "\n\n"
                + "I'm sending POWER with this code. Watch the TV:\n\n"
                + "\u2713 It works — save this code\n"
                + "\u2717 Next code — try the next JVC family\n"
                + "\u21BB Repeat — send power again";
    }

    private void blastWizardPower(int index) {
        worker.execute(() -> {
            try {
                int[] code = Keys.jvcIrCode("power", IrProfiles.device(index));
                if (code != null) {
                    irBlaster.send(code[0], code[1]);
                }
            } catch (Exception ignored) {
                // IR send is best effort; the user judges by the TV
            }
        });
    }

    private void saveIrProfile(int index) {
        prefs.edit().putInt(KEY_IR_PROFILE, IrProfiles.normalize(index)).apply();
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
        deviceLine1.setText("JVC Android TV");
        deviceLine2.setText(host + "  •  linked");
        statusText.setText("✓ Connected to Android TV");
        btnConnect.setText("RECONNECT");
        tintDot(COLOR_OK);
        deviceLine1.setTag("atv");
    }

    @Override
    public void onDisconnected(String reason) {
        ui.post(() -> {
            if ("Disconnected".equals(reason)) {
                tintDot(COLOR_IDLE);
                statusText.setText("Not connected");
                deviceLine2.setText("Tap SCAN or enter your TV's IP");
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
