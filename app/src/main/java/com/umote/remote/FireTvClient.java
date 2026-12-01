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

    private final Context context;
    private final String host;
    private final int port;
    private AdbConnection connection;
    private String model = "";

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

    public boolean isConnected() {
        return connection != null && connection.isConnected();
    }

    /** True when the last connect attempt may have shown the TV's allow dialog. */
    public boolean pairingPromptPossible() {
        return connection != null && connection.pairingPromptPossible();
    }

    public synchronized boolean connect() {
        if (!LocalNetwork.hasPermission()) {
            disconnect();
            return false;
        }
        if (isConnected()) return true;
        try {
            AdbKey key = AdbKey.loadOrCreate(new File(context.getFilesDir(), "adb"));
            connection = new AdbConnection(host, port, key);
            connection.connect();
            try {
                model = connection.shell("getprop ro.product.model").trim();
            } catch (IOException ignored) {
                // The shell call is optional; the handshake already succeeded.
            }
            return true;
        } catch (Exception e) {
            disconnect();
            return false;
        }
    }

    public synchronized void disconnect() {
        if (connection != null) connection.close();
        connection = null;
    }

    /** Human-readable reason to show when connect() returns false. */
    public String failureHint() {
        return "Fire TV did not accept the connection. On the TV open Settings > My Fire TV > "
                + "About, tap the device name seven times to unlock Developer Options, then turn on "
                + "ADB debugging and keep the TV awake. If a dialog appeared on the TV, choose "
                + "Always allow and Allow, then reconnect.";
    }

    public boolean supports(String action) {
        return KEYCODES.containsKey(action);
    }

    public static Map<String, Integer> keycodes() {
        return KEYCODES;
    }

    /**
     * Send one remote action as an Android key event. Returns false when the
     * action has no honest mapping or the command did not reach the TV.
     */
    public synchronized boolean sendKey(String action) {
        Integer keycode = KEYCODES.get(action);
        if (keycode == null) return false;
        if (!connect()) return false;
        try {
            connection.shell("input keyevent " + keycode);
            return true;
        } catch (IOException e) {
            disconnect();
            return false;
        }
    }

    /** Send literal text to the focused Fire TV field. */
    public synchronized boolean sendText(String text) {
        if (!LocalNetwork.hasPermission()) return false;
        TextInputValidator.ValidationResult check = TextInputValidator.validate("firetv", text);
        if (!check.valid) return false;
        if (!connect()) return false;
        // `input text` uses %s for a space and runs through the device shell, so
        // keep the payload inside single quotes and escape embedded apostrophes.
        String safe = text.replace(" ", "%s").replace("'", "'\\''");
        try {
            connection.shell("input text '" + safe + "'");
            return true;
        } catch (IOException e) {
            disconnect();
            return false;
        }
    }

    private static Map<String, Integer> buildKeycodes() {
        Map<String, Integer> keys = new LinkedHashMap<>();
        keys.put("power", 26);          // KEYCODE_POWER; sleeps the Fire TV where supported
        keys.put("up", 19);
        keys.put("down", 20);
        keys.put("left", 21);
        keys.put("right", 22);
        keys.put("ok", 23);
        keys.put("back", 4);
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
        keys.put("settings", 176);
        keys.put("source", 178);         // KEYCODE_TV_INPUT
        keys.put("last_channel", 229);
        keys.put("subtitle", 175);
        keys.put("red", 183);
        keys.put("green", 184);
        keys.put("yellow", 185);
        keys.put("blue", 186);
        for (int i = 0; i <= 9; i++) keys.put("num_" + i, 7 + i);
        return Collections.unmodifiableMap(keys);
    }
}
