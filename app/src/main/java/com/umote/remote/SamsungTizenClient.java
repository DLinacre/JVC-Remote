package com.umote.remote;

import java.io.ByteArrayOutputStream;
import java.io.Closeable;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Genuine Samsung Tizen SmartView remote controller (2016+ Tizen TVs).
 *
 * Protocol:
 *  - Discovery / metadata: {@code GET http://<host>:8001/api/v2/}
 *  - Control channel: {@code wss://<host>:8002/api/v2/channels/samsung.remote.control?name=<b64>&token=<token>}
 *    (or {@code ws://<host>:8001/...} when {@code TokenAuthSupport} is explicitly false).
 *  - TLS verification: Server certificate is pinned in {@link CertStore} upon
 *    receiving {@code ms.channel.connect} after the user approves the on-screen
 *    pairing prompt; subsequent connections require the pinned certificate.
 *  - Token storage: Persistent pairing token is stored encrypted via
 *    {@link SecureTokenStore} (AndroidKeyStore AES-256-GCM) and never logged.
 *  - Legacy pre-2016 Samsung sets (TCP port 55000) are not Tizen WebSocket TVs
 *    and are explicitly reported as unsupported over the network (use IR).
 */
public final class SamsungTizenClient implements NetworkController, Closeable {

    public static final int PORT_WS = 8001;
    public static final int PORT_WSS = 8002;
    public static final int PORT_LEGACY = 55000;
    public static final String SECRET_KIND = "samsung_tizen";

    private static final String CLIENT_NAME_B64 =
            CertStore.base64Encode("U-Mote".getBytes(StandardCharsets.UTF_8));
    private static final int CONNECT_TIMEOUT_MS = 3500;
    private static final int PAIR_READ_TIMEOUT_MS = 25000;
    private static final int READ_TIMEOUT_MS = 4000;

    private static final Map<String, String> ACTION_TO_KEY;

    static {
        Map<String, String> m = new LinkedHashMap<>();
        m.put("power", "KEY_POWER");
        m.put("source", "KEY_SOURCE");
        m.put("up", "KEY_UP");
        m.put("down", "KEY_DOWN");
        m.put("left", "KEY_LEFT");
        m.put("right", "KEY_RIGHT");
        m.put("ok", "KEY_ENTER");
        m.put("enter", "KEY_ENTER");
        m.put("back", "KEY_RETURN");
        m.put("home", "KEY_HOME");
        m.put("menu", "KEY_MENU");
        m.put("settings", "KEY_MENU");
        m.put("epg", "KEY_GUIDE");
        m.put("info", "KEY_INFO");
        m.put("exit", "KEY_EXIT");
        m.put("vol_up", "KEY_VOLUP");
        m.put("vol_down", "KEY_VOLDOWN");
        m.put("mute", "KEY_MUTE");
        m.put("ch_up", "KEY_CHUP");
        m.put("ch_down", "KEY_CHDOWN");
        m.put("last_channel", "KEY_PRECH");
        m.put("red", "KEY_RED");
        m.put("green", "KEY_GREEN");
        m.put("yellow", "KEY_YELLOW");
        m.put("blue", "KEY_BLUE");
        m.put("rewind", "KEY_REWIND");
        m.put("play", "KEY_PLAY");
        m.put("play_pause", "KEY_PLAY");
        m.put("pause", "KEY_PAUSE");
        m.put("fast_forward", "KEY_FF");
        m.put("stop", "KEY_STOP");
        m.put("record", "KEY_REC");
        m.put("subtitle", "KEY_SUB_TITLE");
        m.put("audio", "KEY_MTS");
        m.put("sleep", "KEY_SLEEP");
        m.put("list", "KEY_CH_LIST");
        for (int d = 0; d <= 9; d++) {
            m.put("num_" + d, "KEY_" + d);
        }
        ACTION_TO_KEY = Collections.unmodifiableMap(m);
    }

    /** Verified Tizen SmartHub application IDs used by REST /api/v2/applications/<id>. */
    private static final Map<String, String[]> APP_IDS;

    static {
        Map<String, String[]> apps = new LinkedHashMap<>();
        apps.put("netflix", new String[]{"3201907018807", "11101200001"});
        apps.put("youtube", new String[]{"111299001912"});
        apps.put("prime", new String[]{"3201910019365"});
        apps.put("prime_video", new String[]{"3201910019365"});
        APP_IDS = Collections.unmodifiableMap(apps);
    }

    public static final class DeviceInfo {
        public final String name;
        public final String modelName;
        public final String wifiMac;
        public final String powerState;
        public final boolean tokenAuthSupport;

        public DeviceInfo(String name, String modelName, String wifiMac,
                          String powerState, boolean tokenAuthSupport) {
            this.name = name;
            this.modelName = modelName;
            this.wifiMac = wifiMac;
            this.powerState = powerState;
            this.tokenAuthSupport = tokenAuthSupport;
        }
    }

    private final CertStore certStore;
    private final SecureTokenStore tokenStore;
    private volatile String host = "";
    private volatile int wsPort = PORT_WSS;
    private volatile boolean useTls = true;
    private volatile String macAddress = "";
    private volatile String modelName = "";
    private volatile ConnectionState state = ConnectionState.DISCONNECTED;
    private volatile String lastError = "";
    private volatile boolean appLaunchSupported = true;
    private LanWebSocket webSocket;
    private final Map<String, String> discoveredApps = new LinkedHashMap<>();

    public SamsungTizenClient(CertStore certStore, SecureTokenStore tokenStore) {
        this.certStore = certStore;
        this.tokenStore = tokenStore;
    }

    public void configure(String host, int port, boolean useTls) {
        String clean = LocalNetwork.normaliseHost(host);
        if (!clean.equals(this.host) || port != this.wsPort || useTls != this.useTls) {
            close();
            this.host = clean;
            this.wsPort = port > 0 ? port : (useTls ? PORT_WSS : PORT_WS);
            this.useTls = useTls;
        }
    }

    public void setHost(String host) {
        configure(host, PORT_WSS, true);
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

    public boolean hasSavedToken() {
        return tokenStore != null && !host.isEmpty() && tokenStore.hasSecret(SECRET_KIND, host);
    }

    public static String keyForAction(String action) {
        return action == null ? null : ACTION_TO_KEY.get(action);
    }

    /** Queries {@code GET http://<host>:8001/api/v2/} to inspect a Samsung Tizen TV. */
    public static DeviceInfo fetchDeviceInfo(String host, int httpPort) throws IOException {
        LocalNetwork.requirePermission();
        int port = httpPort > 0 ? httpPort : PORT_WS;
        LanHttp.Response resp = LanHttp.get("http://" + host + ":" + port + "/api/v2/");
        if (!resp.isSuccess()) {
            throw new IOException("Samsung /api/v2/ returned HTTP " + resp.code);
        }
        return parseDeviceInfoJson(resp.bodyText());
    }

    public static DeviceInfo parseDeviceInfoJson(String json) throws IOException {
        if (json == null || !json.contains("\"device\"")) {
            throw new IOException("Response is not a Samsung Tizen /api/v2/ descriptor");
        }
        String name = extractJsonString(json, "name");
        String model = extractJsonString(json, "modelName");
        String mac = extractJsonString(json, "wifiMac");
        String power = extractJsonString(json, "PowerState");
        String tokenAuth = extractJsonString(json, "TokenAuthSupport");
        boolean supportsToken = !"false".equalsIgnoreCase(tokenAuth);
        return new DeviceInfo(
                name.isEmpty() ? "Samsung Tizen TV" : name,
                model,
                WakeOnLan.isValidMac(mac) ? mac : "",
                power,
                supportsToken);
    }

    public synchronized boolean connectOrPair(boolean allowPairingPrompt) {
        try {
            LocalNetwork.requirePermission();
        } catch (IOException e) {
            state = ConnectionState.ERROR;
            lastError = e.getMessage();
            return false;
        }
        if (host.isEmpty()) {
            state = ConnectionState.ERROR;
            lastError = "Missing Samsung TV IP address";
            return false;
        }
        if (wsPort == PORT_LEGACY && state == ConnectionState.CONNECTED) {
            return true;
        }
        if (webSocket != null && webSocket.isOpen() && state == ConnectionState.CONNECTED) {
            return true;
        }
        close();
        state = ConnectionState.CONNECTING;

        if (wsPort == PORT_LEGACY) {
            return connectLegacy();
        }

        try {
            DeviceInfo info = fetchDeviceInfo(host, wsPort == PORT_WSS ? PORT_WS : wsPort);
            if (!info.wifiMac.isEmpty()) macAddress = info.wifiMac;
            if (!info.modelName.isEmpty()) modelName = info.modelName;
            if (!info.tokenAuthSupport && wsPort == PORT_WSS) {
                wsPort = PORT_WS;
                useTls = false;
            }
        } catch (IOException ignored) {
            // /api/v2/ HTTP metadata is optional if WebSocket port is already configured.
        }

        String token = tokenStore != null ? tokenStore.loadSecret(SECRET_KIND, host) : null;
        boolean hasPin = certStore != null && certStore.pinnedFingerprint(host, wsPort) != null;
        CertStore.PinMode pinMode = (hasPin && !allowPairingPrompt)
                ? CertStore.PinMode.REQUIRE_PIN
                : (hasPin ? CertStore.PinMode.REQUIRE_PIN : CertStore.PinMode.PAIRING);

        String path = buildControlPath(token);
        int readTimeout = (token == null || token.isEmpty() || allowPairingPrompt)
                ? PAIR_READ_TIMEOUT_MS
                : READ_TIMEOUT_MS;

        try {
            LanWebSocket ws = LanWebSocket.connect(
                    host, wsPort, path, useTls, certStore, pinMode,
                    CONNECT_TIMEOUT_MS, readTimeout);
            String eventMsg = ws.readTextMessage();
            if (eventMsg == null) {
                ws.close();
                state = ConnectionState.ERROR;
                lastError = "Samsung TV closed the control channel before completing handshake";
                return false;
            }
            if (eventMsg.contains("ms.channel.unauthorized") || eventMsg.contains("ms.channel.timeOut")) {
                if (certStore != null) certStore.discardPendingPin(host, wsPort);
                ws.close();
                state = ConnectionState.PAIRING_REQUIRED;
                lastError = "Approve 'U-Mote' on your Samsung TV screen to allow remote control";
                return false;
            }
            if (!eventMsg.contains("ms.channel.connect")) {
                ws.close();
                state = ConnectionState.ERROR;
                lastError = "Unexpected Samsung handshake response";
                return false;
            }
            if (useTls && certStore != null && pinMode == CertStore.PinMode.PAIRING) {
                certStore.commitPendingPin(host, wsPort);
            }
            String newToken = extractTokenFromConnectEvent(eventMsg);
            if (!newToken.isEmpty() && tokenStore != null) {
                tokenStore.saveSecret(SECRET_KIND, host, newToken);
            }
            ws.setSoTimeout(READ_TIMEOUT_MS);
            this.webSocket = ws;
            this.state = ConnectionState.CONNECTED;
            this.lastError = "";
            return true;
        } catch (IOException e) {
            if (certStore != null && pinMode == CertStore.PinMode.PAIRING) {
                certStore.discardPendingPin(host, wsPort);
            }
            state = ConnectionState.ERROR;
            lastError = "Samsung Tizen connection failed: " + e.getMessage();
            return false;
        }
    }

    static String buildControlPath(String token) {
        StringBuilder sb = new StringBuilder("/api/v2/channels/samsung.remote.control?name=");
        sb.append(CLIENT_NAME_B64);
        if (token != null && !token.trim().isEmpty()) {
            sb.append("&token=").append(urlEncodeToken(token.trim()));
        }
        return sb.toString();
    }

    static String extractTokenFromConnectEvent(String json) {
        if (json == null) return "";
        Matcher m = Pattern.compile("\"token\"\\s*:\\s*\"([^\"]+)\"").matcher(json);
        return m.find() ? m.group(1).trim() : "";
    }

    static String buildKeyPayload(String keyCode, String cmdType) {
        String safeCmd = (cmdType == null || cmdType.isEmpty()) ? "Click" : escapeJson(cmdType);
        return "{\"method\":\"ms.remote.control\",\"params\":{"
                + "\"Cmd\":\"" + safeCmd + "\","
                + "\"DataOfCmd\":\"" + escapeJson(keyCode) + "\","
                + "\"Option\":\"false\","
                + "\"TypeOfRemote\":\"SendRemoteKey\"}}";
    }

    static String buildTextPayload(String text) {
        String b64 = CertStore.base64Encode(text.getBytes(StandardCharsets.UTF_8));
        return "{\"method\":\"ms.remote.control\",\"params\":{"
                + "\"Cmd\":\"" + b64 + "\","
                + "\"TypeOfRemote\":\"SendInputString\"}}";
    }

    static String buildAppLaunchPayload(String appId) {
        return "{\"method\":\"ms.channel.emit\",\"params\":{"
                + "\"event\":\"ed.apps.launch\","
                + "\"to\":\"host\","
                + "\"data\":{\"action_type\":\"NATIVE_LAUNCH\",\"appId\":\"" + escapeJson(appId) + "\"}}}";
    }

    @Override
    public String protocolId() {
        return "samsung";
    }

    @Override
    public Capabilities capabilities() {
        return ManufacturerSupport.capabilitiesFor("samsung", appLaunchSupported, false, false);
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
        return keyForAction(action) != null;
    }

    @Override
    public synchronized boolean sendAction(String action) {
        return sendKeyCommand(action, "Click");
    }

    public synchronized boolean sendKeyPress(String action) {
        return sendKeyCommand(action, "Press");
    }

    public synchronized boolean sendKeyRelease(String action) {
        return sendKeyCommand(action, "Release");
    }

    private synchronized boolean sendKeyCommand(String action, String cmdType) {
        if (!LocalNetwork.hasPermission()) {
            state = ConnectionState.ERROR;
            lastError = "Local network access permission is required";
            return false;
        }
        String key = keyForAction(action);
        if (key == null) {
            lastError = "Action " + action + " is not supported on Samsung Tizen";
            return false;
        }
        if (!ensureConnected()) {
            return false;
        }
        if (wsPort == PORT_LEGACY) {
            return sendLegacyKey(key);
        }
        try {
            webSocket.sendText(buildKeyPayload(key, cmdType));
            return true;
        } catch (IOException e) {
            close();
            if (connectOrPair(false)) {
                try {
                    webSocket.sendText(buildKeyPayload(key, cmdType));
                    return true;
                } catch (IOException retryErr) {
                    close();
                }
            }
            state = ConnectionState.ERROR;
            lastError = "Failed to send Samsung key: " + e.getMessage();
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
        TextInputValidator.ValidationResult check = TextInputValidator.validate("samsung", text);
        if (!check.valid) {
            lastError = check.message;
            return false;
        }
        if (!ensureConnected()) {
            return false;
        }
        try {
            webSocket.sendText(buildTextPayload(text));
            return true;
        } catch (IOException e) {
            close();
            state = ConnectionState.ERROR;
            lastError = "Failed to send text to Samsung TV: " + e.getMessage();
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
        if (appKey == null) return false;
        String cleanKey = appKey.trim().toLowerCase(Locale.ROOT);
        String[] candidates = APP_IDS.get(cleanKey);
        if (candidates == null || candidates.length == 0) {
            String custom = discoveredApps.get(cleanKey);
            if (custom != null) {
                candidates = new String[]{custom};
            } else {
                lastError = "App '" + appKey + "' is not available on Samsung Tizen";
                return false;
            }
        }

        // First try the documented REST endpoint POST http://<host>:8001/api/v2/applications/<appId>
        int restPort = wsPort == PORT_WSS ? PORT_WS : wsPort;
        for (String appId : candidates) {
            try {
                LanHttp.Response resp = LanHttp.post(
                        "http://" + host + ":" + restPort + "/api/v2/applications/" + appId,
                        new byte[0], "application/json");
                if (resp.isSuccess()) {
                    return true;
                }
            } catch (IOException ignored) { }
        }

        // Fallback to WebSocket ed.apps.launch on the active channel
        if (ensureConnected()) {
            try {
                webSocket.sendText(buildAppLaunchPayload(candidates[0]));
                return true;
            } catch (IOException e) {
                close();
            }
        }
        lastError = "Samsung TV rejected app launch for " + appKey + " (firmware may restrict third-party app launch)";
        return false;
    }

    public void forgetPairing() {
        if (!host.isEmpty()) {
            if (tokenStore != null) tokenStore.clearSecret(SECRET_KIND, host);
            if (certStore != null) certStore.clearPin(host);
        }
        close();
    }

    private boolean ensureConnected() {
        if (wsPort == PORT_LEGACY && state == ConnectionState.CONNECTED) {
            return true;
        }
        if (webSocket != null && webSocket.isOpen() && state == ConnectionState.CONNECTED) {
            return true;
        }
        return connectOrPair(true);
    }

    /**
     * Samsung Legacy Network Remote TCP protocol (port 55000) used by 2010–2015
     * Samsung Smart TVs (C, D, E, F, H, and J5 series such as UE40J5200 / UE40J5500).
     */
    private boolean connectLegacy() {
        try {
            InetAddress addr = LocalNetwork.resolveLocal(host);
            try (Socket s = new Socket()) {
                s.connect(new InetSocketAddress(addr, PORT_LEGACY), CONNECT_TIMEOUT_MS);
                s.setSoTimeout(8000);
                OutputStream out = s.getOutputStream();
                InputStream in = s.getInputStream();
                out.write(buildLegacyAuthPacket());
                out.flush();
                byte[] reply = new byte[128];
                int n = in.read(reply);
                if (n <= 0) {
                    state = ConnectionState.ERROR;
                    lastError = "Samsung TV (port 55000) closed connection during pairing";
                    return false;
                }
            }
            if (modelName.isEmpty()) modelName = "Smart TV";
            state = ConnectionState.CONNECTED;
            lastError = "";
            return true;
        } catch (IOException e) {
            state = ConnectionState.ERROR;
            lastError = "Samsung Legacy (port 55000) connection failed: " + e.getMessage();
            return false;
        }
    }

    private boolean sendLegacyKey(String keyCode) {
        try {
            InetAddress addr = LocalNetwork.resolveLocal(host);
            try (Socket s = new Socket()) {
                s.connect(new InetSocketAddress(addr, PORT_LEGACY), CONNECT_TIMEOUT_MS);
                s.setSoTimeout(READ_TIMEOUT_MS);
                OutputStream out = s.getOutputStream();
                out.write(buildLegacyAuthPacket());
                out.write(buildLegacyKeyPacket(keyCode));
                out.flush();
                lastError = "";
                return true;
            }
        } catch (IOException e) {
            lastError = "Failed to send Samsung key on port 55000: " + e.getMessage();
            return false;
        }
    }

    static byte[] buildLegacyAuthPacket() throws IOException {
        ByteArrayOutputStream payload = new ByteArrayOutputStream();
        payload.write(0x64);
        payload.write(0x00);
        writeLegacyChunk(payload, CertStore.base64Encode("127.0.0.1".getBytes(StandardCharsets.UTF_8)));
        writeLegacyChunk(payload, CertStore.base64Encode("u-mote".getBytes(StandardCharsets.UTF_8)));
        writeLegacyChunk(payload, CertStore.base64Encode("U-Mote".getBytes(StandardCharsets.UTF_8)));
        return wrapLegacyPacket(0x00, payload.toByteArray());
    }

    static byte[] buildLegacyKeyPacket(String keyCode) throws IOException {
        ByteArrayOutputStream payload = new ByteArrayOutputStream();
        payload.write(0x00);
        payload.write(0x00);
        payload.write(0x00);
        writeLegacyChunk(payload, CertStore.base64Encode(keyCode.getBytes(StandardCharsets.UTF_8)));
        return wrapLegacyPacket(0x00, payload.toByteArray());
    }

    private static byte[] wrapLegacyPacket(int headerByte, byte[] payload) throws IOException {
        ByteArrayOutputStream pkt = new ByteArrayOutputStream();
        pkt.write(headerByte);
        writeLegacyChunk(pkt, "iphone.iapp.samsung");
        pkt.write(payload.length & 0xFF);
        pkt.write((payload.length >> 8) & 0xFF);
        pkt.write(payload);
        return pkt.toByteArray();
    }

    private static void writeLegacyChunk(ByteArrayOutputStream out, String s) throws IOException {
        byte[] bytes = s.getBytes(StandardCharsets.UTF_8);
        out.write(bytes.length & 0xFF);
        out.write((bytes.length >> 8) & 0xFF);
        out.write(bytes);
    }

    @Override
    public synchronized void close() {
        if (webSocket != null) {
            webSocket.close();
            webSocket = null;
        }
        if (state == ConnectionState.CONNECTED || state == ConnectionState.CONNECTING) {
            state = ConnectionState.DISCONNECTED;
        }
    }

    private static String extractJsonString(String json, String key) {
        Matcher m = Pattern.compile("\"" + Pattern.quote(key) + "\"\\s*:\\s*\"([^\"]*)\"").matcher(json);
        return m.find() ? m.group(1).trim() : "";
    }

    private static String urlEncodeToken(String token) {
        StringBuilder out = new StringBuilder(token.length());
        for (int i = 0; i < token.length(); i++) {
            char c = token.charAt(i);
            if ((c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z')
                    || (c >= '0' && c <= '9') || c == '-' || c == '_' || c == '.') {
                out.append(c);
            } else {
                out.append(String.format(Locale.US, "%%%02X", (int) c));
            }
        }
        return out.toString();
    }

    private static String escapeJson(String s) {
        if (s == null) return "";
        return s.replace("\\", "\\\\").replace("\"", "\\\"");
    }
}
