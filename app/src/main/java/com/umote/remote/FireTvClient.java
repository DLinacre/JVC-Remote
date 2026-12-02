package com.umote.remote;

import android.content.Context;

import com.umote.remote.adb.AdbConnection;
import com.umote.remote.adb.AdbKey;

import java.io.File;
import java.io.IOException;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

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

    private static final Map<String, Integer> KEYCODES = buildKeycodes();
    private static final Map<String, String> AMAZON_MODELS = buildModelNames();
    private static volatile AdbKey cachedAdbKey;

    private final Context context;
    private final String host;
    private final int port;
    private volatile AdbConnection connection;
    private volatile boolean everConnected = false;
    private volatile String model = "";

    public FireTvClient(Context context, String host) {
        this(context, host, DEFAULT_PORT);
    }

    public FireTvClient(Context context, String host, int port) {
        this.context = context.getApplicationContext();
        this.host = host;
        this.port = port;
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

    /** Human-friendly title for this Fire TV device (translates AFT* hardware codes). */
    public String displayTitle() {
        return friendlyModelName(model);
    }

    /** Translates cryptic Amazon hardware codes (e.g. AFTGAZL) into human-friendly names. */
    public static String friendlyModelName(String rawModel) {
        if (rawModel == null) return "Amazon Fire TV";
        String trimmed = rawModel.trim();
        if (trimmed.isEmpty()) return "Amazon Fire TV";
        String upper = trimmed.toUpperCase(java.util.Locale.ROOT);
        String mapped = AMAZON_MODELS.get(upper);
        if (mapped != null) return mapped;
        if (upper.startsWith("AMAZON ") || upper.startsWith("FIRE TV") || upper.startsWith("TOSHIBA ") || upper.startsWith("INSIGNIA ")) {
            return trimmed;
        }
        if (upper.contains("TOSHIBA")) {
            return "Toshiba Fire TV (" + trimmed + ")";
        }
        return "Fire TV (" + trimmed + ")";
    }

    public boolean isConnected() {
        return (connection != null && connection.isConnected()) || everConnected;
    }

    public boolean isLiveSocketConnected() {
        AdbConnection c = connection;
        return c != null && c.isConnected();
    }

    public void interruptPendingPairingWait() {
        AdbConnection c = connection;
        if (c != null) {
            c.interruptPairingWaitIfNotConnected();
        }
    }

    /** True when the last connect attempt may have shown the TV's allow dialog. */
    public boolean pairingPromptPossible() {
        return connection != null && connection.pairingPromptPossible();
    }

    public synchronized boolean connect() {
        if (!LocalNetwork.hasPermission()) {
            disconnect();
            everConnected = false;
            return false;
        }
        if (connection != null && connection.isConnected()) return true;
        try {
            AdbKey key = cachedAdbKey;
            if (key == null) {
                key = AdbKey.loadOrCreate(new File(context.getFilesDir(), "adb"));
                cachedAdbKey = key;
            }
            connection = new AdbConnection(host, port, key);
            connection.connect();
            everConnected = true;
            if (model.isEmpty()) {
                model = parseModelFromBanner(connection.banner());
            }
            if (model.isEmpty()) {
                try {
                    String combined = connection.shell("getprop ro.product.model; getprop ro.product.brand").trim();
                    String[] lines = combined.split("\\r?\\n");
                    String raw = lines.length > 0 ? lines[0].trim() : "";
                    String brand = lines.length > 1 ? lines[1].trim() : "";
                    if (!raw.isEmpty()) {
                        if (!brand.isEmpty()
                                && !"amazon".equalsIgnoreCase(brand)
                                && !raw.toLowerCase(java.util.Locale.ROOT).contains(brand.toLowerCase(java.util.Locale.ROOT))) {
                            model = brand + " " + raw;
                        } else {
                            model = raw;
                        }
                    }
                } catch (IOException ignored) {
                    // The shell call is optional; the handshake already succeeded.
                }
            }
            try {
                connection.warmShell();
            } catch (IOException ignored) {
                // Fallback to per-command shell if interactive shell is unavailable.
            }
            return true;
        } catch (Exception e) {
            disconnect();
            return false;
        }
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

    public synchronized void disconnect() {
        if (connection != null) connection.close();
        connection = null;
    }

    /** Human-readable reason to show when connect() returns false. */
    public String failureHint() {
        return "Fire TV did not accept the connection. On Fire TV Stick/Cube open Settings > My Fire TV > "
                + "About (on Toshiba/Smart Fire TV Edition open Settings > Device & Software > About), "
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
     * Send one remote action as an Android key event over the persistent warm
     * ADB shell stream using {@code input keyevent}.
     *
     * Note: Fire OS (Android 7/9) {@code cmd input keyevent} hits
     * {@code Binder.onShellCommand()} which returns exit code 0 without injecting
     * keys, so we always invoke {@code input keyevent} directly.
     */
    public boolean sendKey(String action) {
        Integer keycode = KEYCODES.get(action);
        if (keycode == null) return false;
        interruptPendingPairingWait();
        if ("vol_up".equals(action)) {
            return runFastShellWithRetry("(input keyevent 24; media volume --show --adj raise) >/dev/null 2>&1 &");
        }
        if ("vol_down".equals(action)) {
            return runFastShellWithRetry("(input keyevent 25; media volume --show --adj lower) >/dev/null 2>&1 &");
        }
        if ("mute".equals(action)) {
            return runFastShellWithRetry("input keyevent 164 >/dev/null 2>&1 &");
        }
        return runFastShellWithRetry("input keyevent " + keycode + " >/dev/null 2>&1 &");
    }

    /** Launch a streaming app on Fire OS via package monkey / leanback launcher intent. */
    public boolean launchApp(String app) {
        if (!LocalNetwork.hasPermission() || app == null) return false;
        interruptPendingPairingWait();
        String clean = app.trim().toLowerCase(java.util.Locale.ROOT);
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
            return false;
        }
        return runFastShellWithRetry("(" + cmd + ") >/dev/null 2>&1 &");
    }

    /** Send literal text to the focused Fire TV field. */
    public boolean sendText(String text) {
        if (!LocalNetwork.hasPermission()) return false;
        TextInputValidator.ValidationResult check = TextInputValidator.validate("firetv", text);
        if (!check.valid) return false;
        interruptPendingPairingWait();
        // `input text` uses %s for a space and runs through the device shell, so
        // keep the payload inside single quotes and escape embedded apostrophes.
        String safe = text.replace(" ", "%s").replace("'", "'\\''");
        return runFastShellWithRetry("input text '" + safe + "' >/dev/null 2>&1 &");
    }

    private synchronized boolean runFastShellWithRetry(String shellCommand) {
        for (int attempt = 0; attempt < 2; attempt++) {
            if (!connect()) return false;
            try {
                connection.sendShellLine(shellCommand);
                return true;
            } catch (IOException e) {
                // Before tearing down the TCP socket, try one-shot shell on the same socket.
                try {
                    connection.shell(shellCommand);
                    return true;
                } catch (IOException fallbackError) {
                    disconnect();
                }
            }
        }
        return false;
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
        keys.put("search", 84);
        keys.put("info", 165);
        keys.put("guide", 172);          // KEYCODE_GUIDE / live TV guide
        keys.put("epg", 172);            // KEYCODE_GUIDE
        keys.put("settings", 176);
        keys.put("source", 178);         // KEYCODE_TV_INPUT
        keys.put("hdmi", 178);           // KEYCODE_TV_INPUT
        keys.put("last_channel", 229);
        keys.put("last_ch", 229);
        keys.put("subtitle", 175);
        keys.put("audio", 222);          // KEYCODE_MEDIA_AUDIO_TRACK
        keys.put("red", 183);
        keys.put("green", 184);
        keys.put("yellow", 185);
        keys.put("blue", 186);
        for (int i = 0; i <= 9; i++) keys.put("num_" + i, 7 + i);
        return Collections.unmodifiableMap(keys);
    }
}
