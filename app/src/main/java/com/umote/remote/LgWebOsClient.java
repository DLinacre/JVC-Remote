package com.umote.remote;

import java.io.Closeable;
import java.io.IOException;
import java.net.URI;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Genuine LG webOS SSAP (Simple Service Access Protocol) controller.
 *
 * Protocol:
 *  - Primary SSAP channel: {@code wss://<host>:3001/} (pinned TLS via {@link CertStore})
 *    or {@code ws://<host>:3000/}.
 *  - Pairing: {@code type: "register"} with {@code pairingType: "PROMPT"} and
 *    existing {@code client-key} if paired. Upon user approval on the TV, the
 *    returned {@code client-key} is encrypted at rest via {@link SecureTokenStore}
 *    and the TLS server certificate is pinned in {@link CertStore}.
 *  - Input socket: {@code ssap://com.webos.service.networkinput/getPointerInputSocket}
 *    opens a secondary WebSocket for navigation buttons ({@code type:button\nname:...\n\n})
 *    and genuine 2D touchpad cursor movement ({@code type:move\ndx:...\ndy:...\ndown:0\n\n})
 *    and click ({@code type:click\n\n}).
 *  - Service URIs: {@code ssap://audio/*}, {@code ssap://media.controls/*},
 *    {@code ssap://system/turnOff}, {@code ssap://system.launcher/launch},
 *    {@code ssap://com.webos.service.ime/insertText}.
 */
public final class LgWebOsClient implements NetworkController, Closeable {

    public static final int PORT_WS = 3000;
    public static final int PORT_WSS = 3001;
    public static final String SECRET_KIND = "lg_webos";

    private static final int CONNECT_TIMEOUT_MS = 3500;
    private static final int PAIR_READ_TIMEOUT_MS = 30000;
    private static final int READ_TIMEOUT_MS = 4000;

    private static final Map<String, String> ACTION_TO_POINTER_BUTTON;
    private static final Map<String, String> ACTION_TO_SSAP_URI;
    private static final Map<String, String> APP_KEY_TO_WEBOS_ID;

    static {
        Map<String, String> btn = new LinkedHashMap<>();
        btn.put("up", "UP");
        btn.put("down", "DOWN");
        btn.put("left", "LEFT");
        btn.put("right", "RIGHT");
        btn.put("ok", "ENTER");
        btn.put("enter", "ENTER");
        btn.put("back", "BACK");
        btn.put("home", "HOME");
        btn.put("menu", "MENU");
        btn.put("settings", "MENU");
        btn.put("qmenu", "QMENU");
        btn.put("epg", "GUIDE");
        btn.put("info", "INFO");
        btn.put("exit", "EXIT");
        btn.put("vol_up", "VOLUMEUP");
        btn.put("vol_down", "VOLUMEDOWN");
        btn.put("mute", "MUTE");
        btn.put("ch_up", "CHANNELUP");
        btn.put("ch_down", "CHANNELDOWN");
        btn.put("red", "RED");
        btn.put("green", "GREEN");
        btn.put("yellow", "YELLOW");
        btn.put("blue", "BLUE");
        btn.put("rewind", "REWIND");
        btn.put("play", "PLAY");
        btn.put("play_pause", "PLAY");
        btn.put("pause", "PAUSE");
        btn.put("fast_forward", "FASTFORWARD");
        btn.put("stop", "STOP");
        btn.put("record", "RECORD");
        btn.put("subtitle", "CC");
        btn.put("audio", "AD");
        btn.put("list", "LIST");
        for (int d = 0; d <= 9; d++) {
            btn.put("num_" + d, Integer.toString(d));
        }
        ACTION_TO_POINTER_BUTTON = Collections.unmodifiableMap(btn);

        Map<String, String> uri = new LinkedHashMap<>();
        uri.put("power", "ssap://system/turnOff");
        uri.put("source", "ssap://com.webos.surfacemanager/showInputPicker");
        uri.put("vol_up", "ssap://audio/volumeUp");
        uri.put("vol_down", "ssap://audio/volumeDown");
        uri.put("ch_up", "ssap://tv/channelUp");
        uri.put("ch_down", "ssap://tv/channelDown");
        uri.put("play", "ssap://media.controls/play");
        uri.put("play_pause", "ssap://media.controls/play");
        uri.put("pause", "ssap://media.controls/pause");
        uri.put("stop", "ssap://media.controls/stop");
        uri.put("rewind", "ssap://media.controls/rewind");
        uri.put("fast_forward", "ssap://media.controls/fastForward");
        ACTION_TO_SSAP_URI = Collections.unmodifiableMap(uri);

        Map<String, String> apps = new LinkedHashMap<>();
        apps.put("netflix", "netflix");
        apps.put("youtube", "youtube.leanback.v4");
        apps.put("prime", "amazon");
        apps.put("prime_video", "amazon");
        APP_KEY_TO_WEBOS_ID = Collections.unmodifiableMap(apps);
    }

    /** Official signed webOS SSAP manifest used by LG remote clients. */
    private static final String MANIFEST_JSON =
            "{\"manifestVersion\":1,\"appVersion\":\"1.1\","
            + "\"signed\":{\"created\":\"20140509\",\"appId\":\"com.lge.test\","
            + "\"vendorId\":\"com.lge\",\"localizedAppNames\":{\"\":\"LG Remote App\"},"
            + "\"localizedVendorNames\":{\"\":\"LG Electronics\"},"
            + "\"permissions\":[\"TEST_SECURE\",\"CONTROL_INPUT_TEXT\","
            + "\"CONTROL_MOUSE_AND_KEYBOARD\",\"READ_INSTALLED_APPS\",\"READ_LGE_SDX\","
            + "\"READ_NOTIFICATIONS\",\"SEARCH\",\"WRITE_SETTINGS\",\"WRITE_NOTIFICATION_ALERT\","
            + "\"CONTROL_POWER\",\"READ_CURRENT_CHANNEL\",\"READ_RUNNING_APPS\","
            + "\"READ_UPDATE_INFO\",\"UPDATE_FROM_REMOTE_APP\",\"READ_LGE_TV_INPUT_EVENTS\","
            + "\"READ_TV_CURRENT_TIME\"],\"serial\":\"2f930e2d2cfe083771f68e4fe7bb07\"},"
            + "\"permissions\":[\"LAUNCH\",\"LAUNCH_WEBAPP\",\"APP_TO_APP\",\"CLOSE\","
            + "\"TEST_OPEN\",\"TEST_PROTECTED\",\"CONTROL_AUDIO\",\"CONTROL_DISPLAY\","
            + "\"CONTROL_INPUT_JOYSTICK\",\"CONTROL_INPUT_MEDIA_RECORDING\","
            + "\"CONTROL_INPUT_MEDIA_PLAYBACK\",\"CONTROL_INPUT_TV\",\"CONTROL_POWER\","
            + "\"READ_APP_STATUS\",\"READ_CURRENT_CHANNEL\",\"READ_INPUT_DEVICE_LIST\","
            + "\"READ_NETWORK_STATE\",\"READ_RUNNING_APPS\",\"READ_TV_CHANNEL_LIST\","
            + "\"WRITE_NOTIFICATION_TOAST\",\"READ_POWER_STATE\",\"READ_COUNTRY_INFO\","
            + "\"CONTROL_INPUT_TEXT\",\"CONTROL_MOUSE_AND_KEYBOARD\"]}";

    private final CertStore certStore;
    private final SecureTokenStore tokenStore;
    private final AtomicInteger nextRequestId = new AtomicInteger(1);

    private volatile String host = "";
    private volatile int port = PORT_WSS;
    private volatile boolean useTls = true;
    private volatile ConnectionState state = ConnectionState.DISCONNECTED;
    private volatile String lastError = "";
    private LanWebSocket ssapSocket;
    private LanWebSocket pointerSocket;

    public LgWebOsClient(CertStore certStore, SecureTokenStore tokenStore) {
        this.certStore = certStore;
        this.tokenStore = tokenStore;
    }

    public void configure(String host, int port, boolean useTls) {
        String clean = LocalNetwork.normaliseHost(host);
        if (!clean.equals(this.host) || port != this.port || useTls != this.useTls) {
            close();
            this.host = clean;
            this.port = port > 0 ? port : (useTls ? PORT_WSS : PORT_WS);
            this.useTls = useTls;
        }
    }

    public void setHost(String host) {
        configure(host, PORT_WSS, true);
    }

    public String getHost() {
        return host;
    }

    public boolean hasSavedClientKey() {
        return tokenStore != null && !host.isEmpty() && tokenStore.hasSecret(SECRET_KIND, host);
    }

    public boolean isPointerSocketReady() {
        return pointerSocket != null && pointerSocket.isOpen();
    }

    public static boolean supportsActionStatic(String action) {
        return action != null
                && (ACTION_TO_POINTER_BUTTON.containsKey(action)
                || ACTION_TO_SSAP_URI.containsKey(action));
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
            lastError = "Missing LG webOS TV IP address";
            return false;
        }
        if (ssapSocket != null && ssapSocket.isOpen() && state == ConnectionState.CONNECTED) {
            return true;
        }
        close();
        state = ConnectionState.CONNECTING;

        String clientKey = tokenStore != null ? tokenStore.loadSecret(SECRET_KIND, host) : null;
        boolean hasPin = certStore != null && certStore.pinnedFingerprint(host, port) != null;
        CertStore.PinMode pinMode = (hasPin && !allowPairingPrompt)
                ? CertStore.PinMode.REQUIRE_PIN
                : (hasPin ? CertStore.PinMode.REQUIRE_PIN : CertStore.PinMode.PAIRING);
        int readTimeout = (clientKey == null || clientKey.isEmpty() || allowPairingPrompt)
                ? PAIR_READ_TIMEOUT_MS
                : READ_TIMEOUT_MS;

        try {
            LanWebSocket ws = LanWebSocket.connect(
                    host, port, "/", useTls, certStore, pinMode,
                    CONNECT_TIMEOUT_MS, readTimeout);
            ws.sendText(buildRegisterMessage("reg_1", clientKey));

            // Read registration reply (either immediate "registered" or "response" followed by "registered")
            for (int step = 0; step < 3; step++) {
                String msg = ws.readTextMessage();
                if (msg == null) {
                    ws.close();
                    state = ConnectionState.ERROR;
                    lastError = "LG webOS closed SSAP connection before registration completed";
                    return false;
                }
                if (msg.contains("\"type\":\"error\"") || msg.contains("\"type\": \"error\"")) {
                    if (certStore != null && pinMode == CertStore.PinMode.PAIRING) {
                        certStore.discardPendingPin(host, port);
                    }
                    ws.close();
                    state = ConnectionState.PAIRING_REQUIRED;
                    lastError = "Accept the pairing prompt on your LG TV screen";
                    return false;
                }
                if (msg.contains("\"type\":\"registered\"") || msg.contains("\"type\": \"registered\"")) {
                    if (useTls && certStore != null && pinMode == CertStore.PinMode.PAIRING) {
                        certStore.commitPendingPin(host, port);
                    }
                    String newKey = extractClientKey(msg);
                    if (!newKey.isEmpty() && tokenStore != null) {
                        tokenStore.saveSecret(SECRET_KIND, host, newKey);
                    }
                    ws.setSoTimeout(READ_TIMEOUT_MS);
                    this.ssapSocket = ws;
                    this.state = ConnectionState.CONNECTED;
                    this.lastError = "";
                    openPointerSocketBestEffort();
                    return true;
                }
            }
            ws.close();
            state = ConnectionState.PAIRING_REQUIRED;
            lastError = "Timed out waiting for LG webOS pairing confirmation";
            return false;
        } catch (IOException e) {
            if (certStore != null && pinMode == CertStore.PinMode.PAIRING) {
                certStore.discardPendingPin(host, port);
            }
            state = ConnectionState.ERROR;
            lastError = "LG webOS connection failed: " + e.getMessage();
            return false;
        }
    }

    private void openPointerSocketBestEffort() {
        if (ssapSocket == null || !ssapSocket.isOpen()) return;
        try {
            String reqId = "ptr_" + nextRequestId.getAndIncrement();
            ssapSocket.sendText(buildSsapRequest(
                    reqId, "ssap://com.webos.service.networkinput/getPointerInputSocket", null));
            String reply = ssapSocket.readTextMessage();
            if (reply == null) return;
            String socketPath = extractJsonString(reply, "socketPath");
            if (socketPath.isEmpty()) return;
            URI uri = URI.create(socketPath);
            int ptrPort = uri.getPort() > 0 ? uri.getPort() : this.port;
            boolean ptrTls = "wss".equalsIgnoreCase(uri.getScheme());
            String path = uri.getRawPath();
            if (uri.getRawQuery() != null && !uri.getRawQuery().isEmpty()) {
                path += "?" + uri.getRawQuery();
            }
            if (path == null || path.isEmpty()) return;
            pointerSocket = LanWebSocket.connect(
                    host, ptrPort, path, ptrTls, certStore, CertStore.PinMode.REQUIRE_PIN,
                    CONNECT_TIMEOUT_MS, READ_TIMEOUT_MS);
        } catch (Exception ignored) {
            // Pointer socket is optional for SSAP service URI commands; capabilities()
            // will report pointerTouchpad = false if pointerSocket did not open.
        }
    }

    static String buildRegisterMessage(String id, String clientKey) {
        StringBuilder sb = new StringBuilder();
        sb.append("{\"id\":\"").append(escapeJson(id)).append("\",");
        sb.append("\"type\":\"register\",\"payload\":{");
        sb.append("\"forcePairing\":false,\"pairingType\":\"PROMPT\",");
        if (clientKey != null && !clientKey.trim().isEmpty()) {
            sb.append("\"client-key\":\"").append(escapeJson(clientKey.trim())).append("\",");
        }
        sb.append("\"manifest\":").append(MANIFEST_JSON).append("}}");
        return sb.toString();
    }

    static String buildSsapRequest(String id, String uri, String payloadJson) {
        StringBuilder sb = new StringBuilder();
        sb.append("{\"id\":\"").append(escapeJson(id)).append("\",");
        sb.append("\"type\":\"request\",");
        sb.append("\"uri\":\"").append(escapeJson(uri)).append("\"");
        if (payloadJson != null && !payloadJson.isEmpty()) {
            sb.append(",\"payload\":").append(payloadJson);
        }
        sb.append("}");
        return sb.toString();
    }

    static String formatPointerButtonFrame(String buttonName) {
        return "type:button\nname:" + buttonName + "\n\n";
    }

    static String formatPointerMoveFrame(int dx, int dy) {
        return "type:move\ndx:" + dx + "\ndy:" + dy + "\ndown:0\n\n";
    }

    static String formatPointerClickFrame() {
        return "type:click\n\n";
    }

    static String extractClientKey(String json) {
        if (json == null) return "";
        Matcher m = Pattern.compile("\"client-key\"\\s*:\\s*\"([^\"]+)\"").matcher(json);
        return m.find() ? m.group(1).trim() : "";
    }

    @Override
    public String protocolId() {
        return "lg";
    }

    @Override
    public Capabilities capabilities() {
        return ManufacturerSupport.capabilitiesFor("lg", true, isPointerSocketReady(), false);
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
        return supportsActionStatic(action);
    }

    @Override
    public synchronized boolean sendAction(String action) {
        if (!LocalNetwork.hasPermission()) {
            state = ConnectionState.ERROR;
            lastError = "Local network access permission is required";
            return false;
        }
        if (!supportsAction(action)) {
            lastError = "Action " + action + " is not supported on LG webOS";
            return false;
        }
        if (!ensureConnected()) {
            return false;
        }
        String ssapUri = ACTION_TO_SSAP_URI.get(action);
        String pointerBtn = ACTION_TO_POINTER_BUTTON.get(action);

        // Prefer pointer socket for navigation/digits/colours when open
        if (pointerBtn != null && isPointerSocketReady() && !"power".equals(action)) {
            try {
                pointerSocket.sendText(formatPointerButtonFrame(pointerBtn));
                return true;
            } catch (IOException e) {
                pointerSocket.close();
                pointerSocket = null;
            }
        }
        if (ssapUri != null) {
            return sendSsapUri(ssapUri, null);
        }
        if (pointerBtn != null) {
            openPointerSocketBestEffort();
            if (isPointerSocketReady()) {
                try {
                    pointerSocket.sendText(formatPointerButtonFrame(pointerBtn));
                    return true;
                } catch (IOException e) {
                    pointerSocket.close();
                    pointerSocket = null;
                }
            }
        }
        lastError = "LG webOS pointer input socket is not open for button " + action;
        return false;
    }

    @Override
    public synchronized boolean sendText(String text) {
        if (!LocalNetwork.hasPermission()) {
            state = ConnectionState.ERROR;
            lastError = "Local network access permission is required";
            return false;
        }
        TextInputValidator.ValidationResult check = TextInputValidator.validate("lg", text);
        if (!check.valid) {
            lastError = check.message;
            return false;
        }
        if (!ensureConnected()) {
            return false;
        }
        String payload = "{\"text\":\"" + escapeJson(text) + "\",\"replace\":0}";
        return sendSsapUri("ssap://com.webos.service.ime/insertText", payload);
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
        String webosAppId = APP_KEY_TO_WEBOS_ID.get(cleanKey);
        if (webosAppId == null) {
            webosAppId = cleanKey;
        }
        if (!ensureConnected()) {
            return false;
        }
        String payload = "{\"id\":\"" + escapeJson(webosAppId) + "\"}";
        return sendSsapUri("ssap://system.launcher/launch", payload);
    }

    @Override
    public synchronized boolean movePointer(int dx, int dy) {
        if (!LocalNetwork.hasPermission() || !isPointerSocketReady()) {
            return false;
        }
        try {
            pointerSocket.sendText(formatPointerMoveFrame(dx, dy));
            return true;
        } catch (IOException e) {
            pointerSocket.close();
            pointerSocket = null;
            return false;
        }
    }

    @Override
    public synchronized boolean clickPointer() {
        if (!LocalNetwork.hasPermission() || !isPointerSocketReady()) {
            return false;
        }
        try {
            pointerSocket.sendText(formatPointerClickFrame());
            return true;
        } catch (IOException e) {
            pointerSocket.close();
            pointerSocket = null;
            return false;
        }
    }

    private boolean sendSsapUri(String uri, String payloadJson) {
        try {
            String reqId = "req_" + nextRequestId.getAndIncrement();
            ssapSocket.sendText(buildSsapRequest(reqId, uri, payloadJson));
            String reply = ssapSocket.readTextMessage();
            if (reply != null && reply.contains("\"type\":\"error\"")) {
                lastError = "LG webOS returned an error for " + uri;
                return false;
            }
            return true;
        } catch (IOException e) {
            close();
            state = ConnectionState.ERROR;
            lastError = "LG webOS command failed: " + e.getMessage();
            return false;
        }
    }

    public void forgetPairing() {
        if (!host.isEmpty()) {
            if (tokenStore != null) tokenStore.clearSecret(SECRET_KIND, host);
            if (certStore != null) certStore.clearPin(host);
        }
        close();
    }

    private boolean ensureConnected() {
        if (ssapSocket != null && ssapSocket.isOpen() && state == ConnectionState.CONNECTED) {
            return true;
        }
        return connectOrPair(true);
    }

    @Override
    public synchronized void close() {
        if (pointerSocket != null) {
            pointerSocket.close();
            pointerSocket = null;
        }
        if (ssapSocket != null) {
            ssapSocket.close();
            ssapSocket = null;
        }
        if (state == ConnectionState.CONNECTED || state == ConnectionState.CONNECTING) {
            state = ConnectionState.DISCONNECTED;
        }
    }

    private static String extractJsonString(String json, String key) {
        if (json == null) return "";
        Matcher m = Pattern.compile("\"" + Pattern.quote(key) + "\"\\s*:\\s*\"([^\"]*)\"").matcher(json);
        return m.find() ? m.group(1).trim() : "";
    }

    private static String escapeJson(String s) {
        if (s == null) return "";
        return s.replace("\\", "\\\\")
                .replace("\"", "\\\"")
                .replace("\n", "\\n")
                .replace("\r", "\\r");
    }
}
