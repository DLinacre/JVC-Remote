package com.umote.remote;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Genuine Sony BRAVIA IP Control client implementing Sony's official IRCC-IP
 * SOAP endpoint ({@code POST /sony/ircc}) and JSON-RPC REST services
 * ({@code /sony/system}, {@code /sony/audio}, {@code /sony/avContent},
 * {@code /sony/appControl}).
 *
 * Security & Authentication:
 *  - Pre-Shared Key ({@code X-Auth-PSK}) is stored encrypted at rest via
 *    {@link SecureTokenStore} (AndroidKeyStore AES-256-GCM) and is never
 *    written to logs or diagnostics.
 *  - Only official Sony BRAVIA IP Control endpoints and IRCC base64 command
 *    codes (learned from {@code getRemoteControllerInfo} or Sony's published
 *    standard BRAVIA IRCC table) are transmitted; no guessed endpoints are
 *    ever called.
 */
public final class SonyBraviaClient implements NetworkController {

    public static final int DEFAULT_PORT = 80;
    public static final String SECRET_KIND = "sony_bravia";
    public static final String SSDP_ST_IRCC = "urn:schemas-sony-com:service:IRCC:1";
    private static final String SOAP_ACTION_HEADER =
            "\"urn:schemas-sony-com:service:IRCC:1#X_SendIRCC\"";

    /** Official Sony BRAVIA standard IRCC base64 command codes. */
    private static final Map<String, String> DEFAULT_ACTION_TO_IRCC;
    /** Mapping from U-Mote action to Sony's getRemoteControllerInfo button name. */
    private static final Map<String, String> ACTION_TO_SONY_NAME;
    /** Known Sony BRAVIA Android TV / Smart TV application URIs for setActiveApp. */
    private static final Map<String, String> APP_KEY_TO_URI;

    static {
        Map<String, String> ircc = new LinkedHashMap<>();
        ircc.put("power", "AAAAAQAAAAEAAAAVAw==");         // TvPower
        ircc.put("source", "AAAAAQAAAAEAAAAlAw==");        // Input
        ircc.put("up", "AAAAAQAAAAEAAAB0Aw==");            // Up
        ircc.put("down", "AAAAAQAAAAEAAAB1Aw==");          // Down
        ircc.put("left", "AAAAAQAAAAEAAAA0Aw==");          // Left
        ircc.put("right", "AAAAAQAAAAEAAAAzAw==");         // Right
        ircc.put("ok", "AAAAAQAAAAEAAABlAw==");            // Confirm
        ircc.put("enter", "AAAAAQAAAAEAAABlAw==");         // Confirm
        ircc.put("back", "AAAAAgAAAJcAAAAjAw==");          // Return
        ircc.put("home", "AAAAAQAAAAEAAABgAw==");          // Home
        ircc.put("menu", "AAAAAgAAAJcAAAA2Aw==");          // Options / ActionMenu
        ircc.put("settings", "AAAAAgAAAJcAAAA2Aw==");      // Options / ActionMenu
        ircc.put("epg", "AAAAAgAAAKQAAABbAw==");           // EPG
        ircc.put("info", "AAAAAQAAAAEAAAA6Aw==");          // Display
        ircc.put("exit", "AAAAAQAAAAEAAABjAw==");          // Exit
        ircc.put("vol_up", "AAAAAQAAAAEAAAASAw==");        // VolumeUp
        ircc.put("vol_down", "AAAAAQAAAAEAAAATAw==");      // VolumeDown
        ircc.put("mute", "AAAAAQAAAAEAAAAUAw==");          // Mute
        ircc.put("ch_up", "AAAAAQAAAAEAAAAQAw==");         // ChannelUp
        ircc.put("ch_down", "AAAAAQAAAAEAAAARAw==");       // ChannelDown
        ircc.put("last_channel", "AAAAAQAAAAEAAAA7Aw==");  // Jump
        ircc.put("red", "AAAAAgAAAJcAAAAlAw==");           // Red
        ircc.put("green", "AAAAAgAAAJcAAAAmAw==");         // Green
        ircc.put("yellow", "AAAAAgAAAJcAAAAnAw==");        // Yellow
        ircc.put("blue", "AAAAAgAAAJcAAAAkAw==");          // Blue
        ircc.put("rewind", "AAAAAgAAAJcAAAAbAw==");        // Rewind
        ircc.put("play", "AAAAAgAAAJcAAAAaAw==");          // Play
        ircc.put("play_pause", "AAAAAgAAAJcAAAAaAw==");    // Play
        ircc.put("pause", "AAAAAgAAAJcAAAAZAw==");         // Pause
        ircc.put("fast_forward", "AAAAAgAAAJcAAAAcAw==");  // Forward
        ircc.put("stop", "AAAAAgAAAJcAAAAYAw==");          // Stop
        ircc.put("record", "AAAAAgAAAJcAAAAgAw==");        // Rec
        ircc.put("subtitle", "AAAAAgAAAJcAAAAoAw==");      // SubTitle
        ircc.put("audio", "AAAAAQAAAAEAAAAXAw==");         // Audio
        ircc.put("sleep", "AAAAAQAAAAEAAAAvAw==");         // Sleep
        ircc.put("num_1", "AAAAAQAAAAEAAAAAAw==");
        ircc.put("num_2", "AAAAAQAAAAEAAAABAw==");
        ircc.put("num_3", "AAAAAQAAAAEAAAACAw==");
        ircc.put("num_4", "AAAAAQAAAAEAAAADAw==");
        ircc.put("num_5", "AAAAAQAAAAEAAAAEAw==");
        ircc.put("num_6", "AAAAAQAAAAEAAAAFAw==");
        ircc.put("num_7", "AAAAAQAAAAEAAAAGAw==");
        ircc.put("num_8", "AAAAAQAAAAEAAAAHAw==");
        ircc.put("num_9", "AAAAAQAAAAEAAAAIAw==");
        ircc.put("num_0", "AAAAAQAAAAEAAAAJAw==");
        DEFAULT_ACTION_TO_IRCC = Collections.unmodifiableMap(ircc);

        Map<String, String> names = new LinkedHashMap<>();
        names.put("power", "TvPower");
        names.put("source", "Input");
        names.put("up", "Up");
        names.put("down", "Down");
        names.put("left", "Left");
        names.put("right", "Right");
        names.put("ok", "Confirm");
        names.put("enter", "Confirm");
        names.put("back", "Return");
        names.put("home", "Home");
        names.put("menu", "Options");
        names.put("settings", "Options");
        names.put("epg", "EPG");
        names.put("info", "Display");
        names.put("exit", "Exit");
        names.put("vol_up", "VolumeUp");
        names.put("vol_down", "VolumeDown");
        names.put("mute", "Mute");
        names.put("ch_up", "ChannelUp");
        names.put("ch_down", "ChannelDown");
        names.put("last_channel", "Jump");
        names.put("red", "Red");
        names.put("green", "Green");
        names.put("yellow", "Yellow");
        names.put("blue", "Blue");
        names.put("rewind", "Rewind");
        names.put("play", "Play");
        names.put("play_pause", "Play");
        names.put("pause", "Pause");
        names.put("fast_forward", "Forward");
        names.put("stop", "Stop");
        names.put("record", "Rec");
        names.put("subtitle", "SubTitle");
        names.put("audio", "Audio");
        names.put("sleep", "Sleep");
        for (int d = 0; d <= 9; d++) {
            names.put("num_" + d, "Num" + d);
        }
        ACTION_TO_SONY_NAME = Collections.unmodifiableMap(names);

        Map<String, String> apps = new LinkedHashMap<>();
        apps.put("netflix", "com.sony.dtv.com.netflix.ninja.com.netflix.ninja.MainActivity");
        apps.put("youtube", "com.sony.dtv.com.google.android.youtube.tv.com.google.android.apps.youtube.tv.activity.ShellActivity");
        apps.put("prime", "com.sony.dtv.com.amazon.amazonvideo.livingroom.com.amazon.ignition.IgnitionActivity");
        apps.put("prime_video", "com.sony.dtv.com.amazon.amazonvideo.livingroom.com.amazon.ignition.IgnitionActivity");
        APP_KEY_TO_URI = Collections.unmodifiableMap(apps);
    }

    public static final class SystemInfo {
        public final String model;
        public final String product;
        public final String macAddr;

        public SystemInfo(String model, String product, String macAddr) {
            this.model = model;
            this.product = product;
            this.macAddr = macAddr;
        }
    }

    private final SecureTokenStore tokenStore;
    private volatile String host = "";
    private volatile int port = DEFAULT_PORT;
    private volatile String macAddress = "";
    private volatile String modelName = "";
    private volatile ConnectionState state = ConnectionState.DISCONNECTED;
    private volatile String lastError = "";
    private final Map<String, String> learnedIrccBySonyName = new LinkedHashMap<>();

    public SonyBraviaClient(SecureTokenStore tokenStore) {
        this.tokenStore = tokenStore;
    }

    public void configure(String host, int port) {
        String clean = LocalNetwork.normaliseHost(host);
        if (!clean.equals(this.host) || (port > 0 && port != this.port)) {
            this.host = clean;
            this.port = port > 0 ? port : DEFAULT_PORT;
            this.learnedIrccBySonyName.clear();
        }
        updateConnectionState();
    }

    public void setHost(String host) {
        configure(host, DEFAULT_PORT);
    }

    public String getHost() {
        return host;
    }

    public String getMacAddress() {
        return macAddress;
    }

    public String getModelName() {
        return modelName;
    }

    public boolean hasPsk() {
        return tokenStore != null && !host.isEmpty() && tokenStore.hasSecret(SECRET_KIND, host);
    }

    public boolean savePsk(String psk) {
        if (tokenStore == null || host.isEmpty()) return false;
        boolean ok = tokenStore.saveSecret(SECRET_KIND, host, psk == null ? "" : psk.trim());
        updateConnectionState();
        return ok;
    }

    public void clearPsk() {
        if (tokenStore != null && !host.isEmpty()) {
            tokenStore.clearSecret(SECRET_KIND, host);
        }
        updateConnectionState();
    }

    private void updateConnectionState() {
        if (host.isEmpty()) {
            state = ConnectionState.DISCONNECTED;
        } else if (hasPsk()) {
            state = ConnectionState.STATELESS_READY;
            lastError = "";
        } else {
            state = ConnectionState.PAIRING_REQUIRED;
            lastError = "Configure Sony BRAVIA Pre-Shared Key (PSK) to enable IP Control";
        }
    }

    public static String defaultIrccForAction(String action) {
        return action == null ? null : DEFAULT_ACTION_TO_IRCC.get(action);
    }

    /** Queries {@code POST /sony/system} {@code getSystemInformation}. */
    public SystemInfo fetchSystemInformation() throws IOException {
        LocalNetwork.requirePermission();
        String body = "{\"method\":\"getSystemInformation\",\"id\":1,\"params\":[],\"version\":\"1.0\"}";
        LanHttp.Response resp = postJsonRpc("/sony/system", body);
        if (resp.code == 403) {
            state = ConnectionState.PAIRING_REQUIRED;
            lastError = "Sony BRAVIA rejected X-Auth-PSK (HTTP 403); verify the Pre-Shared Key on the TV";
            throw new IOException(lastError);
        }
        if (!resp.isSuccess()) {
            throw new IOException("Sony /sony/system returned HTTP " + resp.code);
        }
        SystemInfo info = parseSystemInfoJson(resp.bodyText());
        if (!info.model.isEmpty()) this.modelName = info.model;
        if (!info.macAddr.isEmpty()) this.macAddress = info.macAddr;
        return info;
    }

    public static SystemInfo parseSystemInfoJson(String json) throws IOException {
        if (json == null || !json.contains("\"result\"")) {
            throw new IOException("Not a valid Sony getSystemInformation response");
        }
        String model = extractJsonString(json, "model");
        String product = extractJsonString(json, "product");
        String mac = extractJsonString(json, "macAddr");
        return new SystemInfo(
                model,
                product,
                WakeOnLan.isValidMac(mac) ? mac : "");
    }

    /** Queries {@code getRemoteControllerInfo} to learn model-specific IRCC codes. */
    public synchronized int refreshRemoteControllerInfo() {
        if (!LocalNetwork.hasPermission() || host.isEmpty()) return 0;
        try {
            String body = "{\"method\":\"getRemoteControllerInfo\",\"id\":10,\"params\":[],\"version\":\"1.0\"}";
            LanHttp.Response resp = postJsonRpc("/sony/system", body);
            if (!resp.isSuccess()) return 0;
            Map<String, String> parsed = parseRemoteControllerInfoJson(resp.bodyText());
            learnedIrccBySonyName.putAll(parsed);
            return parsed.size();
        } catch (IOException e) {
            return 0;
        }
    }

    public static Map<String, String> parseRemoteControllerInfoJson(String json) {
        Map<String, String> out = new LinkedHashMap<>();
        if (json == null) return out;
        Matcher m = Pattern.compile(
                "\"name\"\\s*:\\s*\"([^\"]+)\"\\s*,\\s*\"value\"\\s*:\\s*\"([^\"]+)\"")
                .matcher(json);
        while (m.find()) {
            out.put(m.group(1).trim(), m.group(2).trim());
        }
        return out;
    }

    public static String buildIrccSoapEnvelope(String irccBase64) {
        return "<?xml version=\"1.0\" encoding=\"utf-8\"?>"
                + "<s:Envelope xmlns:s=\"http://schemas.xmlsoap.org/soap/envelope/\" "
                + "s:encodingStyle=\"http://schemas.xmlsoap.org/soap/encoding/\">"
                + "<s:Body>"
                + "<u:X_SendIRCC xmlns:u=\"urn:schemas-sony-com:service:IRCC:1\">"
                + "<IRCCCode>" + escapeXml(irccBase64) + "</IRCCCode>"
                + "</u:X_SendIRCC>"
                + "</s:Body>"
                + "</s:Envelope>";
    }

    @Override
    public String protocolId() {
        return "sony";
    }

    @Override
    public Capabilities capabilities() {
        return ManufacturerSupport.capabilitiesFor("sony", false, false, hasPsk());
    }

    @Override
    public ConnectionState connectionState() {
        return state;
    }

    @Override
    public String lastError() {
        return lastError;
    }

    @Override
    public boolean supportsAction(String action) {
        return irccCodeForAction(action) != null;
    }

    public synchronized String irccCodeForAction(String action) {
        if (action == null) return null;
        String sonyName = ACTION_TO_SONY_NAME.get(action);
        if (sonyName != null) {
            String learned = learnedIrccBySonyName.get(sonyName);
            if (learned != null && !learned.isEmpty()) {
                return learned;
            }
        }
        return DEFAULT_ACTION_TO_IRCC.get(action);
    }

    @Override
    public synchronized boolean sendAction(String action) {
        if (!LocalNetwork.hasPermission()) {
            state = ConnectionState.ERROR;
            lastError = "Local network access permission is required";
            return false;
        }
        if (host.isEmpty()) {
            state = ConnectionState.ERROR;
            lastError = "Missing Sony BRAVIA IP address";
            return false;
        }
        String ircc = irccCodeForAction(action);
        if (ircc == null) {
            lastError = "Action " + action + " is not supported on Sony BRAVIA";
            return false;
        }
        String soap = buildIrccSoapEnvelope(ircc);
        Map<String, String> headers = new LinkedHashMap<>();
        headers.put("SOAPACTION", SOAP_ACTION_HEADER);
        String psk = tokenStore != null ? tokenStore.loadSecret(SECRET_KIND, host) : null;
        if (psk != null && !psk.isEmpty()) {
            headers.put("X-Auth-PSK", psk);
        }
        try {
            LanHttp.Response resp = LanHttp.post(
                    "http://" + host + ":" + port + "/sony/ircc",
                    soap.getBytes(StandardCharsets.UTF_8),
                    "text/xml; charset=UTF-8",
                    headers);
            if (resp.code == 403) {
                state = ConnectionState.PAIRING_REQUIRED;
                lastError = "Sony BRAVIA requires a valid Pre-Shared Key (X-Auth-PSK)";
                return false;
            }
            if (!resp.isSuccess()) {
                state = ConnectionState.ERROR;
                lastError = "Sony /sony/ircc returned HTTP " + resp.code;
                return false;
            }
            state = ConnectionState.STATELESS_READY;
            lastError = "";
            return true;
        } catch (IOException e) {
            state = ConnectionState.ERROR;
            lastError = "Sony IRCC request failed: " + e.getMessage();
            return false;
        }
    }

    @Override
    public synchronized boolean sendText(String text) {
        if (!LocalNetwork.hasPermission()) {
            state = ConnectionState.ERROR;
            lastError = "Local network access permission is required";
            return false;
        }
        TextInputValidator.ValidationResult check = TextInputValidator.validate("sony", text);
        if (!check.valid) {
            lastError = check.message;
            return false;
        }
        if (!hasPsk()) {
            state = ConnectionState.PAIRING_REQUIRED;
            lastError = "Sony BRAVIA text entry requires a Pre-Shared Key (X-Auth-PSK)";
            return false;
        }
        String json = "{\"method\":\"setTextForm\",\"id\":1,\"params\":[\""
                + escapeJson(text) + "\"],\"version\":\"1.0\"}";
        try {
            LanHttp.Response resp = postJsonRpc("/sony/appControl", json);
            if (resp.code == 403) {
                state = ConnectionState.PAIRING_REQUIRED;
                lastError = "Sony BRAVIA rejected Pre-Shared Key (HTTP 403)";
                return false;
            }
            if (!resp.isSuccess() || resp.bodyText().contains("\"error\"")) {
                lastError = "Sony TV rejected text entry (ensure an on-screen text field is focused)";
                return false;
            }
            return true;
        } catch (IOException e) {
            state = ConnectionState.ERROR;
            lastError = "Sony text entry failed: " + e.getMessage();
            return false;
        }
    }

    @Override
    public synchronized boolean launchApp(String appKey) {
        if (!LocalNetwork.hasPermission()) {
            state = ConnectionState.ERROR;
            lastError = "Local network access permission is required";
            return false;
        }
        if (!hasPsk()) {
            state = ConnectionState.PAIRING_REQUIRED;
            lastError = "Sony BRAVIA app launch requires a Pre-Shared Key (X-Auth-PSK)";
            return false;
        }
        if (appKey == null) return false;
        String cleanKey = appKey.trim().toLowerCase(Locale.ROOT);
        String uri = APP_KEY_TO_URI.get(cleanKey);
        if (uri == null) {
            lastError = "App '" + appKey + "' is not configured for Sony BRAVIA appControl";
            return false;
        }
        String json = "{\"method\":\"setActiveApp\",\"id\":1,\"params\":[{\"uri\":\""
                + escapeJson(uri) + "\"}],\"version\":\"1.0\"}";
        try {
            LanHttp.Response resp = postJsonRpc("/sony/appControl", json);
            if (resp.code == 403) {
                state = ConnectionState.PAIRING_REQUIRED;
                lastError = "Sony BRAVIA rejected Pre-Shared Key (HTTP 403)";
                return false;
            }
            if (!resp.isSuccess() || resp.bodyText().contains("\"error\"")) {
                lastError = "Sony BRAVIA could not launch " + appKey;
                return false;
            }
            return true;
        } catch (IOException e) {
            state = ConnectionState.ERROR;
            lastError = "Sony app launch failed: " + e.getMessage();
            return false;
        }
    }

    private LanHttp.Response postJsonRpc(String path, String jsonBody) throws IOException {
        Map<String, String> headers = new LinkedHashMap<>();
        String psk = tokenStore != null ? tokenStore.loadSecret(SECRET_KIND, host) : null;
        if (psk != null && !psk.isEmpty()) {
            headers.put("X-Auth-PSK", psk);
        }
        return LanHttp.post(
                "http://" + host + ":" + port + path,
                jsonBody.getBytes(StandardCharsets.UTF_8),
                "application/json; charset=UTF-8",
                headers);
    }

    private static String extractJsonString(String json, String key) {
        if (json == null) return "";
        Matcher m = Pattern.compile("\"" + Pattern.quote(key) + "\"\\s*:\\s*\"([^\"]*)\"").matcher(json);
        return m.find() ? m.group(1).trim() : "";
    }

    private static String escapeXml(String s) {
        if (s == null) return "";
        return s.replace("&", "&amp;")
                .replace("<", "&lt;")
                .replace(">", "&gt;")
                .replace("\"", "&quot;")
                .replace("'", "&apos;");
    }

    private static String escapeJson(String s) {
        if (s == null) return "";
        return s.replace("\\", "\\\\")
                .replace("\"", "\\\"")
                .replace("\n", "\\n")
                .replace("\r", "\\r");
    }
}
