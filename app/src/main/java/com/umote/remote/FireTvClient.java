package com.umote.remote;

import android.content.Context;

import com.umote.remote.adb.AdbConnection;
import com.umote.remote.adb.AdbKey;

import java.io.File;
import java.io.IOException;
import java.net.ConnectException;
import java.net.SocketTimeoutException;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Fire TV control over the device's own network ADB service (TCP 5555).
 *
 * Fire OS does not implement the Android TV Remote protocol, so this adapter
 * uses the debugging interface that Fire TV exposes when "ADB debugging" is
 * enabled in Settings > My Fire TV > Developer Options. The first connection
 * shows an authorisation dialog on the TV; the user must choose "Always allow".
 *
 * Honest limits: `input keyevent` is executed by the Fire TV itself. Volume
 * keys normally change the TV's volume over CEC/IR when that is configured, but
 * U-Mote cannot read the resulting volume. Power may sleep the Fire TV or do
 * nothing, depending on the TV. No state is invented for either.
 */
public final class FireTvClient {

    public static final int DEFAULT_PORT = 5555;

    public interface StateListener {
        void onStateChanged(NetworkController.ConnectionState state, String message);
    }

    private static final Map<String, Integer> KEYCODES = buildKeycodes();
    private static final Map<String, String> AMAZON_MODELS = buildModelNames();
    private static volatile AdbKey cachedAdbKey;

    private final Context context;
    private final String host;
    private final int port;
    private final AdbKey injectedKey;
    private final Object connectionLock = new Object();
    private final AtomicBoolean connectingInProgress = new AtomicBoolean(false);

    private volatile AdbConnection connection;
    private volatile NetworkController.ConnectionState state =
            NetworkController.ConnectionState.DISCONNECTED;
    private volatile String lastError = "";
    private volatile String model = "";
    private volatile String nameHint = "";
    private volatile StateListener stateListener;
    private volatile String lastExecutedCommand = null;

    private int testConnectTimeoutMs = -1;
    private int testReadTimeoutMs = -1;
    private int testPairingTimeoutMs = -1;

    public FireTvClient(Context context, String host) {
        this(context, host, DEFAULT_PORT);
    }

    public FireTvClient(Context context, String host, int port) {
        this.context = context != null ? context.getApplicationContext() : null;
        this.host = host;
        this.port = port;
        this.injectedKey = null;
    }

    /** Package-private constructor for deterministic JVM unit tests without Android Context. */
    FireTvClient(String host, int port, AdbKey key) {
        this.context = null;
        this.host = host;
        this.port = port;
        this.injectedKey = key;
    }

    void setTimeoutsForTest(int connectMs, int readMs, int pairingMs) {
        this.testConnectTimeoutMs = connectMs;
        this.testReadTimeoutMs = readMs;
        this.testPairingTimeoutMs = pairingMs;
        AdbConnection c = this.connection;
        if (c != null) {
            c.setTimeoutsForTest(connectMs, readMs, pairingMs);
        }
    }

    public void setStateListener(StateListener listener) {
        this.stateListener = listener;
    }

    public String host() {
        return host;
    }

    public int port() {
        return port;
    }

    public String model() {
        return model;
    }

    public NetworkController.ConnectionState connectionState() {
        AdbConnection c = this.connection;
        if (state == NetworkController.ConnectionState.CONNECTED
                && (c == null || !c.isConnected())) {
            return NetworkController.ConnectionState.CONNECTION_LOST;
        }
        return state;
    }

    public String lastError() {
        return lastError;
    }

    String lastExecutedCommand() {
        return lastExecutedCommand;
    }

    public void setNameHint(String hint) {
        if (hint != null && !hint.trim().isEmpty()) {
            this.nameHint = hint.trim();
        }
    }

    /** Human-friendly title for this Fire TV device (translates AFT* hardware codes). */
    public String displayTitle() {
        String resolved = friendlyModelName(model);
        String hint = this.nameHint;
        if (hint != null && !hint.isEmpty()
                && !hint.equalsIgnoreCase("Amazon Fire TV")
                && !hint.equalsIgnoreCase("Amazon / Toshiba Fire TV")
                && !hint.equalsIgnoreCase("Amazon / JVC / Toshiba Fire TV")
                && !hint.equalsIgnoreCase("Fire TV")) {
            if (model == null || model.isEmpty()
                    || hint.toLowerCase(Locale.ROOT).contains("jvc")
                    || hint.toLowerCase(Locale.ROOT).contains("bush")
                    || hint.toLowerCase(Locale.ROOT).contains("hitachi")) {
                return hint;
            }
        }
        return resolved;
    }

    /** Translates cryptic Amazon hardware codes (e.g. AFTGAZL) into human-friendly names. */
    public static String friendlyModelName(String rawModel) {
        if (rawModel == null) return "Amazon Fire TV";
        String trimmed = rawModel.trim();
        if (trimmed.isEmpty()) return "Amazon Fire TV";
        String upper = trimmed.toUpperCase(Locale.ROOT);
        String mapped = AMAZON_MODELS.get(upper);
        if (mapped != null) return mapped;
        if (upper.startsWith("AMAZON ")
                || upper.startsWith("FIRE TV")
                || upper.startsWith("JVC ")
                || upper.startsWith("TOSHIBA ")
                || upper.startsWith("BUSH ")
                || upper.startsWith("INSIGNIA ")) {
            return trimmed;
        }
        if (upper.contains("JVC") || upper.startsWith("LT-")) {
            return "JVC Fire TV (" + trimmed + ")";
        }
        if (upper.contains("TOSHIBA")) {
            return "Toshiba Fire TV (" + trimmed + ")";
        }
        if (upper.contains("BUSH")) {
            return "Bush Fire TV (" + trimmed + ")";
        }
        return "Fire TV (" + trimmed + ")";
    }

    /**
     * True only when an authenticated ADB session is actively open.
     * Never returns true merely because a {@link FireTvClient} instance exists
     * or was connected in the past.
     */
    public boolean isConnected() {
        AdbConnection c = this.connection;
        return state == NetworkController.ConnectionState.CONNECTED
                && c != null
                && c.isConnected();
    }

    /** True when the last connect attempt may have shown the TV's allow dialog. */
    public boolean pairingPromptPossible() {
        AdbConnection c = this.connection;
        return state == NetworkController.ConnectionState.PAIRING_REQUIRED
                || (c != null && c.pairingPromptPossible());
    }

    public boolean connect() {
        return connectInternal(false);
    }

    private boolean connectInternal(boolean isReconnect) {
        if (!LocalNetwork.hasPermission()) {
            disconnect();
            String msg = "Local network permission is required to connect to Fire TV.";
            lastError = msg;
            updateState(NetworkController.ConnectionState.FAILED, msg);
            return false;
        }
        synchronized (connectionLock) {
            if (isConnected()) {
                return true;
            }
            connectingInProgress.set(true);
            AdbConnection candidate = null;
            try {
                if (connection != null) {
                    connection.close();
                    connection = null;
                }
                NetworkController.ConnectionState initialState =
                        (isReconnect
                                || state == NetworkController.ConnectionState.CONNECTION_LOST
                                || state == NetworkController.ConnectionState.RECONNECTING)
                        ? NetworkController.ConnectionState.RECONNECTING
                        : NetworkController.ConnectionState.CONNECTING;
                updateState(initialState,
                        (initialState == NetworkController.ConnectionState.RECONNECTING
                                ? "Reconnecting to Fire TV at "
                                : "Connecting to Fire TV at ") + host + "…");

                AdbKey key = resolveKey();
                candidate = new AdbConnection(host, port, key);
                if (testConnectTimeoutMs > 0) {
                    candidate.setTimeoutsForTest(
                            testConnectTimeoutMs, testReadTimeoutMs, testPairingTimeoutMs);
                }
                this.connection = candidate;
                candidate.connect(() -> {
                    String pairMsg = "Pairing required — approve 'Allow USB debugging?' (tick 'Always allow') on the Fire TV screen.";
                    lastError = pairMsg;
                    updateState(NetworkController.ConnectionState.PAIRING_REQUIRED, pairMsg);
                });

                if (model.isEmpty()) {
                    model = parseModelFromBanner(candidate.banner());
                }
                if (model.isEmpty()) {
                    try {
                        String combined = candidate.shell(
                                "getprop ro.product.model; getprop ro.product.brand").trim();
                        String[] lines = combined.split("\\r?\\n");
                        String raw = lines.length > 0 ? lines[0].trim() : "";
                        String brand = lines.length > 1 ? lines[1].trim() : "";
                        if (!raw.isEmpty()) {
                            if (!brand.isEmpty()
                                    && !"amazon".equalsIgnoreCase(brand)
                                    && !raw.toLowerCase(Locale.ROOT).contains(brand.toLowerCase(Locale.ROOT))) {
                                model = brand + " " + raw;
                            } else {
                                model = raw;
                            }
                        }
                    } catch (IOException ignored) {
                        // The shell call is optional; if it closed the socket, verify below.
                    }
                }
                if (!candidate.isConnected()) {
                    candidate.connect();
                }
                lastError = "";
                updateState(NetworkController.ConnectionState.CONNECTED,
                        "Connected — " + displayTitle());
                return true;
            } catch (Exception e) {
                boolean pairing = candidate != null && candidate.pairingPromptPossible();
                if (candidate != null) {
                    candidate.close();
                }
                connection = null;
                if (pairing) {
                    String pairMsg = "Pairing required — on the Fire TV screen tick 'Always allow from this computer' and select Allow, then tap RECONNECT.";
                    lastError = pairMsg;
                    updateState(NetworkController.ConnectionState.PAIRING_REQUIRED, pairMsg);
                } else {
                    String reason = describeConnectException(host, port, e);
                    lastError = reason;
                    updateState(NetworkController.ConnectionState.FAILED, reason);
                }
                return false;
            } finally {
                connectingInProgress.set(false);
            }
        }
    }

    private AdbKey resolveKey() throws Exception {
        if (injectedKey != null) {
            return injectedKey;
        }
        AdbKey key = cachedAdbKey;
        if (key == null) {
            if (context != null) {
                key = AdbKey.loadOrCreate(new File(context.getFilesDir(), "adb"));
            } else {
                key = AdbKey.generate();
            }
            cachedAdbKey = key;
        }
        return key;
    }

    static String describeConnectException(String host, int port, Exception e) {
        if (e instanceof ConnectException) {
            return "Fire TV at " + host + " refused ADB on port " + port
                    + " — turn on ADB Debugging in Settings > My Fire TV > Developer Options.";
        }
        if (e instanceof SocketTimeoutException) {
            return "Fire TV at " + host + " did not respond on TCP port " + port
                    + " — make sure the TV is awake, on the same Wi-Fi, and ADB Debugging is enabled.";
        }
        String msg = e != null ? e.getMessage() : null;
        if (msg != null && !msg.trim().isEmpty()) {
            return msg.trim();
        }
        return "Fire TV at " + host + " did not accept the ADB connection.";
    }

    static String parseModelFromBanner(String banner) {
        if (banner == null || banner.isEmpty()) return "";
        int idx = banner.indexOf("ro.product.model=");
        if (idx < 0) return "";
        int start = idx + "ro.product.model=".length();
        int end = banner.indexOf(';', start);
        if (end < 0) end = banner.length();
        return banner.substring(start, end).trim();
    }

    public void disconnect() {
        synchronized (connectionLock) {
            if (connection != null) {
                connection.close();
                connection = null;
            }
            updateState(NetworkController.ConnectionState.DISCONNECTED, "Disconnected");
        }
    }

    private void updateState(NetworkController.ConnectionState nextState, String message) {
        this.state = nextState;
        StateListener listener = this.stateListener;
        if (listener != null) {
            listener.onStateChanged(nextState, message);
        }
    }

    /** Human-readable reason to show when connect() or sendKey() returns false. */
    public String failureHint() {
        if (lastError != null && !lastError.trim().isEmpty()) {
            return lastError;
        }
        return "Fire TV did not accept the connection. On Fire TV Stick/Cube open Settings > My Fire TV > "
                + "About (on JVC / Toshiba / Smart Fire TV Edition open Settings > Device & Software > About), "
                + "tap the TV/device name 7 times to unlock Developer Options, turn on ADB debugging, "
                + "and choose 'Always allow from this computer' on the TV screen.";
    }

    public boolean supports(String action) {
        return KEYCODES.containsKey(action)
                || "netflix".equals(action)
                || "youtube".equals(action)
                || "stremio".equals(action)
                || "smarttube".equals(action);
    }

    public static Map<String, Integer> keycodes() {
        return KEYCODES;
    }

    /**
     * Send one remote action as an Android key event using {@code input keyevent <code>}
     * and wait for shell stream completion and exit status 0.
     *
     * Volume keycodes (24, 25) are strictly sent only for {@code vol_up} and {@code vol_down}.
     */
    public boolean sendKey(String action) {
        Integer keycode = KEYCODES.get(action);
        if (keycode == null) {
            lastError = "Action not supported on Fire TV: " + action;
            return false;
        }
        return executeShellCommand("input keyevent " + keycode);
    }

    /** Launch a streaming app on Fire OS via package monkey / leanback launcher intent. */
    public boolean launchApp(String app) {
        if (!LocalNetwork.hasPermission() || app == null) {
            lastError = "Local network permission is required.";
            return false;
        }
        String clean = app.trim().toLowerCase(Locale.ROOT);
        String cmd;
        if ("netflix".equals(clean)) {
            cmd = "monkey -p com.netflix.ninja -c android.intent.category.LAUNCHER 1";
        } else if ("youtube".equals(clean)) {
            cmd = "monkey -p com.amazon.firetv.youtube -c android.intent.category.LAUNCHER 1 "
                    + "|| monkey -p com.google.android.youtube.tv -c android.intent.category.LAUNCHER 1 "
                    + "|| monkey -p com.liskovsoft.smarttubetv.beta -c android.intent.category.LAUNCHER 1 "
                    + "|| monkey -p com.liskovsoft.smarttubetv -c android.intent.category.LAUNCHER 1";
        } else if ("stremio".equals(clean)) {
            cmd = "monkey -p com.stremio.one -c android.intent.category.LAUNCHER 1 "
                    + "|| monkey -p com.stremio.tv -c android.intent.category.LAUNCHER 1 "
                    + "|| monkey -p com.stremio -c android.intent.category.LAUNCHER 1 "
                    + "|| am start -a android.intent.action.MAIN -c android.intent.category.LEANBACK_LAUNCHER -n com.stremio.one/com.stremio.MainActivity";
        } else if ("smarttube".equals(clean)) {
            cmd = "monkey -p com.liskovsoft.smarttubetv.beta -c android.intent.category.LAUNCHER 1 "
                    + "|| monkey -p com.liskovsoft.smarttubetv -c android.intent.category.LAUNCHER 1 "
                    + "|| monkey -p org.smarttube.beta -c android.intent.category.LAUNCHER 1 "
                    + "|| monkey -p org.smarttube.stable -c android.intent.category.LAUNCHER 1";
        } else {
            lastError = "Unsupported app shortcut: " + app;
            return false;
        }
        return executeShellCommand(cmd);
    }

    /** Send literal text to the focused Fire TV field. */
    public boolean sendText(String text) {
        if (!LocalNetwork.hasPermission()) {
            lastError = "Local network permission is required.";
            return false;
        }
        TextInputValidator.ValidationResult check = TextInputValidator.validate("firetv", text);
        if (!check.valid) {
            lastError = check.message;
            return false;
        }
        // `input text` uses %s for a space and runs through the device shell, so
        // keep the payload inside single quotes and escape embedded apostrophes.
        String safe = text.replace(" ", "%s").replace("'", "'\\''");
        return executeShellCommand("input text '" + safe + "'");
    }

    /**
     * Executes a shell command with completion and exit-status verification:
     * - Serializes all socket access on {@code connectionLock} so competing sockets
     *   are never opened.
     * - If an active connection was lost before the command could be sent, transitions
     *   through {@code CONNECTION_LOST -> RECONNECTING}, reconnects once, and sends
     *   the command.
     * - If a command was already sent and timed out waiting for completion
     *   ({@link AdbConnection.ShellTimeoutException}), closes the connection and
     *   does NOT re-send the command, preventing duplicate key execution.
     */
    private boolean executeShellCommand(String shellCommand) {
        if (!LocalNetwork.hasPermission()) {
            disconnect();
            String msg = "Local network permission is required to control Fire TV.";
            lastError = msg;
            updateState(NetworkController.ConnectionState.FAILED, msg);
            return false;
        }
        if (connectingInProgress.get() && !isConnected()) {
            if (state == NetworkController.ConnectionState.PAIRING_REQUIRED) {
                lastError = "Pairing required — approve 'Allow USB debugging?' on the Fire TV screen.";
            } else {
                lastError = "Still connecting to Fire TV at " + host + "…";
            }
            return false;
        }
        synchronized (connectionLock) {
            boolean wasConnected = (state == NetworkController.ConnectionState.CONNECTED);
            if (!isConnected()) {
                if (wasConnected) {
                    updateState(NetworkController.ConnectionState.CONNECTION_LOST,
                            "Connection lost to Fire TV at " + host);
                }
                if (!connectInternal(wasConnected)) {
                    return false;
                }
            }

            try {
                lastExecutedCommand = shellCommand;
                AdbConnection.ShellResult result = connection.shellWithExitStatus(shellCommand);
                if (result.isSuccess()) {
                    lastError = "";
                    if (state != NetworkController.ConnectionState.CONNECTED) {
                        updateState(NetworkController.ConnectionState.CONNECTED,
                                "Connected — " + displayTitle());
                    }
                    return true;
                }
                lastError = "Fire TV command failed (exit " + result.exitCode + ")"
                        + (result.output.isEmpty() ? "" : ": " + result.output);
                return false;
            } catch (AdbConnection.ShellTimeoutException timeoutErr) {
                // The command was already sent over the socket and timed out waiting
                // for completion. Close the dead connection and do NOT re-send to
                // prevent duplicate key execution after a timeout.
                if (connection != null) {
                    connection.close();
                    connection = null;
                }
                String msg = "Connection lost — Fire TV timed out completing command";
                lastError = msg;
                updateState(NetworkController.ConnectionState.CONNECTION_LOST, msg);
                return false;
            } catch (AdbConnection.ShellNotSentException notSentErr) {
                // Socket broke before the command was sent: transition through
                // CONNECTION_LOST -> RECONNECTING and retry once on a fresh connection.
                if (connection != null) {
                    connection.close();
                    connection = null;
                }
                updateState(NetworkController.ConnectionState.CONNECTION_LOST,
                        "Connection lost to Fire TV at " + host);
                if (!connectInternal(true)) {
                    return false;
                }
                try {
                    lastExecutedCommand = shellCommand;
                    AdbConnection.ShellResult retryResult =
                            connection.shellWithExitStatus(shellCommand);
                    if (retryResult.isSuccess()) {
                        lastError = "";
                        updateState(NetworkController.ConnectionState.CONNECTED,
                                "Connected — " + displayTitle());
                        return true;
                    }
                    lastError = "Fire TV command failed (exit " + retryResult.exitCode + ")"
                            + (retryResult.output.isEmpty() ? "" : ": " + retryResult.output);
                    return false;
                } catch (IOException retryErr) {
                    if (connection != null) {
                        connection.close();
                        connection = null;
                    }
                    String msg = retryErr.getMessage() != null
                            ? retryErr.getMessage()
                            : "Fire TV connection failed during command retry";
                    lastError = msg;
                    updateState(NetworkController.ConnectionState.FAILED, msg);
                    return false;
                }
            } catch (IOException ioErr) {
                if (connection != null) {
                    connection.close();
                    connection = null;
                }
                String msg = ioErr.getMessage() != null
                        ? ioErr.getMessage()
                        : "Connection lost to Fire TV";
                lastError = msg;
                updateState(NetworkController.ConnectionState.CONNECTION_LOST, msg);
                return false;
            }
        }
    }

    private static Map<String, String> buildModelNames() {
        Map<String, String> m = new LinkedHashMap<>();
        m.put("AFTGAZL", "Amazon Fire TV Cube (3rd Gen)");
        m.put("AFTR", "Amazon Fire TV Cube (2nd Gen)");
        m.put("AFTN", "Amazon Fire TV (3rd Gen / Cube 1st Gen)");
        m.put("AFTKRT", "Amazon Fire TV Stick 4K Max (2nd Gen)");
        m.put("AFTKA", "Amazon Fire TV Stick 4K Max");
        m.put("AFTKM", "Amazon Fire TV Stick 4K (2nd Gen)");
        m.put("AFTMM", "Amazon Fire TV Stick 4K");
        m.put("AFTSSS", "Amazon Fire TV Stick (3rd Gen)");
        m.put("AFTSS", "Amazon Fire TV Stick Lite");
        m.put("AFTT", "Amazon Fire TV Stick (2nd Gen)");
        m.put("AFTM", "Amazon Fire TV Stick (1st Gen)");
        m.put("AFTS", "Amazon Fire TV (2nd Gen)");
        m.put("AFTB", "Amazon Fire TV (1st Gen)");
        m.put("AFTJMST12", "Amazon Fire TV Omni Series");
        m.put("AFTWMST22", "Amazon Fire TV Omni QLED");
        m.put("AFTDEC012", "Amazon Fire TV 4-Series");
        m.put("AFTTB", "Toshiba Fire TV Edition");
        m.put("AFTBAMR311", "Toshiba 4K Fire TV Edition");
        m.put("AFTEAMR311", "Toshiba 4K Fire TV Edition");
        m.put("AFTKMST12", "Toshiba / Insignia Fire TV Edition");
        return Collections.unmodifiableMap(m);
    }

    private static Map<String, Integer> buildKeycodes() {
        Map<String, Integer> keys = new LinkedHashMap<>();
        keys.put("power", 26);          // KEYCODE_POWER; sleeps the Fire TV / CEC TV
        keys.put("sleep", 223);         // KEYCODE_SLEEP
        keys.put("up", 19);
        keys.put("down", 20);
        keys.put("left", 21);
        keys.put("right", 22);
        keys.put("ok", 23);
        keys.put("enter", 66);
        keys.put("back", 4);
        keys.put("exit", 4);            // KEYCODE_BACK exits current overlay/screen on Fire OS
        keys.put("home", 3);
        keys.put("menu", 82);
        keys.put("vol_up", 24);
        keys.put("vol_down", 25);
        keys.put("mute", 164);
        keys.put("ch_up", 166);
        keys.put("ch_down", 167);
        keys.put("play_pause", 85);
        keys.put("play", 126);
        keys.put("pause", 127);
        keys.put("stop", 86);
        keys.put("rewind", 89);
        keys.put("fast_forward", 90);
        keys.put("record", 130);        // KEYCODE_MEDIA_RECORD
        keys.put("search", 84);
        keys.put("info", 165);
        keys.put("guide", 172);         // KEYCODE_GUIDE / live TV guide
        keys.put("epg", 172);           // KEYCODE_GUIDE
        keys.put("settings", 176);
        keys.put("source", 178);        // KEYCODE_TV_INPUT
        keys.put("hdmi", 178);          // KEYCODE_TV_INPUT
        keys.put("last_channel", 229);
        keys.put("last_ch", 229);
        keys.put("subtitle", 175);
        keys.put("audio", 222);         // KEYCODE_MEDIA_AUDIO_TRACK
        keys.put("red", 183);
        keys.put("green", 184);
        keys.put("yellow", 185);
        keys.put("blue", 186);
        for (int i = 0; i <= 9; i++) keys.put("num_" + i, 7 + i);
        return Collections.unmodifiableMap(keys);
    }
}
