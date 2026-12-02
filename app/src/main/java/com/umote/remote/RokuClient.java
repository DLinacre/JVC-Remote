package com.umote.remote;

import java.io.IOException;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Roku External Control Protocol (ECP) client.
 *
 * Roku exposes ECP on port 8060. Key presses are plain HTTP:
 *   POST /keypress/Home
 * and device details are at /query/device-info. Some Roku models require
 * Settings → System → Advanced → Control by mobile apps to be enabled; this
 * client reports a clear failure rather than pretending the TV accepted a key.
 *
 * ECP is a local, unauthenticated control protocol by design. U-Mote does not
 * send credentials and does not follow redirects.
 */
final class RokuClient {

    static final int PORT = 8060;
    static final String KIND = "roku";

    private static final Map<String, String> KEYS = new LinkedHashMap<>();
    static {
        KEYS.put("power", "Power");
        KEYS.put("up", "Up");
        KEYS.put("down", "Down");
        KEYS.put("left", "Left");
        KEYS.put("right", "Right");
        KEYS.put("ok", "Select");
        KEYS.put("back", "Back");
        KEYS.put("home", "Home");
        KEYS.put("info", "Info");
        KEYS.put("vol_up", "VolumeUp");
        KEYS.put("vol_down", "VolumeDown");
        KEYS.put("mute", "VolumeMute");
        KEYS.put("ch_up", "ChannelUp");
        KEYS.put("ch_down", "ChannelDown");
        KEYS.put("play", "Play");
        KEYS.put("play_pause", "Play");
        KEYS.put("rewind", "Rev");
        KEYS.put("fast_forward", "Fwd");
        KEYS.put("search", "Search");
    }

    /** Roku ECP has no input-selection, stop, or numeric-keypad key. */
    private static final Map<String, String> APP_ACTIONS = new LinkedHashMap<>();
    static {
        APP_ACTIONS.put("netflix", "Netflix");
        APP_ACTIONS.put("youtube", "YouTube");
    }

    private final String host;
    private volatile boolean reachable;
    private volatile String deviceName;
    private volatile String modelName;
    private volatile String vendorName;
    private volatile String macAddress;
    private volatile boolean tv;
    private volatile Map<String, String> apps = new LinkedHashMap<>();
    private volatile String lastError = "";

    RokuClient(String host) {
        this.host = host;
    }

    String lastError() {
        return lastError;
    }

    String getHost() {
        return host;
    }

    String getDeviceName() {
        return deviceName;
    }

    String getModelName() {
        return modelName;
    }

    String getVendorName() {
        return vendorName;
    }

    String getMacAddress() {
        return macAddress;
    }

    /**
     * Brand-aware display name so a JVC Roku TV or TCL/Hisense Roku TV in a
     * multi-TV household clearly displays its manufacturer.
     */
    String getDisplayTitle() {
        String name = deviceName != null ? deviceName.trim() : "";
        String vendor = vendorName != null ? vendorName.trim() : "";
        if (!vendor.isEmpty() && !"Roku".equalsIgnoreCase(vendor)) {
            if (name.isEmpty()) {
                return vendor + " Roku TV";
            }
            if (!name.toLowerCase(Locale.ROOT).contains(vendor.toLowerCase(Locale.ROOT))) {
                return vendor + " Roku TV (" + name + ")";
            }
        }
        return !name.isEmpty() ? name : (tv ? "Roku TV" : "Roku");
    }

    boolean isTv() {
        return tv;
    }

    boolean isConnected() {
        return reachable;
    }

    /** Verify this really is a Roku ECP endpoint and read its model name. */
    boolean connect() {
        try {
            LanHttp.Response response = LanHttp.get("http://" + host + ":" + PORT
                    + "/query/device-info");
            if (response.code != 200) {
                reachable = false;
                return false;
            }
            String xml = response.bodyText();
            deviceName = xmlTag(xml, "friendly-device-name");
            if (deviceName == null) deviceName = xmlTag(xml, "user-device-name");
            if (deviceName == null) deviceName = xmlTag(xml, "default-device-name");
            modelName = xmlTag(xml, "model-name");
            if (modelName == null) modelName = xmlTag(xml, "model-number");
            vendorName = xmlTag(xml, "vendor-name");
            String mac = xmlTag(xml, "wifi-mac");
            if (mac == null) mac = xmlTag(xml, "ethernet-mac");
            if (mac != null && WakeOnLan.isValidMac(mac)) {
                macAddress = mac.toUpperCase(Locale.ROOT);
            }
            String isTv = xmlTag(xml, "is-tv");
            String supportsTv = xmlTag(xml, "supports-tv");
            tv = "true".equalsIgnoreCase(isTv) || "true".equalsIgnoreCase(supportsTv);
            loadApps();
            reachable = true;
            return true;
        } catch (IOException e) {
            reachable = false;
            return false;
        }
    }

    boolean supports(String action) {
        if (APP_ACTIONS.containsKey(action)) {
            return apps.containsKey(APP_ACTIONS.get(action).toLowerCase(Locale.US));
        }
        if (isVolumeAction(action) && !tv) return false;
        return KEYS.containsKey(action);
    }

    private static boolean isVolumeAction(String action) {
        return "vol_up".equals(action) || "vol_down".equals(action)
                || "mute".equals(action) || "ch_up".equals(action)
                || "ch_down".equals(action);
    }

    private void loadApps() {
        Map<String, String> found = new LinkedHashMap<>();
        try {
            LanHttp.Response response = LanHttp.get("http://" + host + ":" + PORT
                    + "/query/apps");
            if (response.code == 200) {
                parseApps(response.bodyText(), found);
            }
        } catch (IOException ignored) {
            // App launch is optional; keys still work without the app list.
        }
        apps = found;
    }

    static void parseApps(String xml, Map<String, String> target) {
        int cursor = 0;
        while (true) {
            int start = xml.indexOf("<app ", cursor);
            if (start < 0) break;
            int openEnd = xml.indexOf('>', start);
            int close = xml.indexOf("</app>", openEnd + 1);
            if (openEnd < 0 || close < 0) break;
            String attrs = xml.substring(start + 5, openEnd);
            String id = attribute(attrs, "id");
            String name = xml.substring(openEnd + 1, close).trim();
            if (id != null && !id.isEmpty() && !name.isEmpty()) {
                target.put(name.toLowerCase(Locale.US), id);
            }
            cursor = close + 6;
        }
    }

    private static String attribute(String attrs, String name) {
        for (String part : attrs.split("\\s+")) {
            int eq = part.indexOf('=');
            if (eq > 0 && part.substring(0, eq).equalsIgnoreCase(name)) {
                String value = part.substring(eq + 1).trim();
                if (value.length() >= 2 && value.startsWith("\"") && value.endsWith("\"")) {
                    value = value.substring(1, value.length() - 1);
                }
                return value;
            }
        }
        return null;
    }

    /** Launch only an app the Roku itself reported, using its real channel id. */
    boolean launchApp(String action) {
        String wanted = APP_ACTIONS.get(action);
        if (wanted == null) return false;
        String id = apps.get(wanted.toLowerCase(Locale.US));
        if (id == null || !id.matches("[0-9]+")) return false;
        try {
            LanHttp.Response response = LanHttp.post(
                    "http://" + host + ":" + PORT + "/launch/" + id,
                    new byte[0], "text/plain");
            if (response.isSuccess()) {
                lastError = "";
                return true;
            }
            if (response.code == 403) {
                lastError = "Roku rejected app launch (HTTP 403) — enable Settings → System → Advanced → Control by mobile apps → Permissive";
            } else {
                lastError = "Roku returned HTTP " + response.code;
            }
            return false;
        } catch (IOException e) {
            lastError = e.getMessage() != null ? e.getMessage() : "Could not reach Roku at " + host;
            reachable = false;
            return false;
        }
    }

    /** Blocking; call from a worker thread. */
    boolean sendKey(String action) {
        String key = KEYS.get(action);
        if (key == null) return false;
        try {
            LanHttp.Response response = LanHttp.post(
                    "http://" + host + ":" + PORT + "/keypress/" + key,
                    new byte[0], "text/plain");
            if (response.isSuccess()) {
                lastError = "";
                return true;
            }
            if (response.code == 403) {
                lastError = "Roku rejected the key (HTTP 403) — enable Settings → System → Advanced → Control by mobile apps → Permissive";
            } else {
                lastError = "Roku returned HTTP " + response.code;
            }
            return false;
        } catch (IOException e) {
            lastError = e.getMessage() != null ? e.getMessage() : "Could not reach Roku at " + host;
            reachable = false;
            return false;
        }
    }

    /** Literal characters; ECP uses Lit_<percent-encoded UTF-8 character>. */
    boolean sendLiteral(String text) {
        if (text == null || text.isEmpty() || text.length() > 64) return false;
        boolean ok = true;
        for (int i = 0; i < text.length(); i++) {
            String name = literalKey(text.charAt(i));
            if (name == null) return false;
            try {
                LanHttp.Response response = LanHttp.post(
                        "http://" + host + ":" + PORT + "/keypress/" + name,
                        new byte[0], "text/plain");
                ok &= response.isSuccess();
            } catch (IOException e) {
                reachable = false;
                return false;
            }
        }
        return ok;
    }

    static String literalKey(char c) {
        if (c < 0x20 || c > 0x7e) return null; // Roku Lit_ keys are printable ASCII
        StringBuilder encoded = new StringBuilder("Lit_");
        byte b = (byte) c;
        if ((b >= 'a' && b <= 'z') || (b >= 'A' && b <= 'Z')
                || (b >= '0' && b <= '9') || "-._~!$&'()*+,;=:@".indexOf(b) >= 0) {
            encoded.append((char) b);
        } else {
            // Space, %, #, ?, /, and controls must be escaped in the path.
            encoded.append('%').append(String.format(Locale.US, "%02X", b & 0xff));
        }
        return encoded.toString();
    }

    void disconnect() {
        reachable = false;
        apps = new LinkedHashMap<>();
    }

    static Set<String> supportedKeyActions() {
        return Collections.unmodifiableSet(KEYS.keySet());
    }

    /**
     * SSDP sweep for Roku ECP players. Every reply is verified with
     * /query/device-info, so a stray UPnP reply is never presented as a Roku.
     */
    static List<RokuClient> discover(int timeoutMillis) {
        List<RokuClient> found = new ArrayList<>();
        if (!LocalNetwork.hasPermission()) return found;
        Set<String> hosts = new LinkedHashSet<>();
        try (DatagramSocket socket = new DatagramSocket()) {
            socket.setSoTimeout(350);
            String message = "M-SEARCH * HTTP/1.1\r\n"
                    + "HOST: 239.255.255.250:1900\r\n"
                    + "MAN: \"ssdp:discover\"\r\n"
                    + "MX: 2\r\n"
                    + "ST: roku:ecp\r\n"
                    + "\r\n";
            byte[] payload = message.getBytes(StandardCharsets.UTF_8);
            InetAddress group = InetAddress.getByName("239.255.255.250");
            for (int round = 0; round < 2; round++) {
                try {
                    socket.send(new DatagramPacket(payload, payload.length, group, 1900));
                } catch (Exception ignored) { }
            }
            long deadline = System.currentTimeMillis() + timeoutMillis;
            byte[] buffer = new byte[2048];
            while (System.currentTimeMillis() < deadline) {
                DatagramPacket reply = new DatagramPacket(buffer, buffer.length);
                try {
                    socket.receive(reply);
                } catch (java.net.SocketTimeoutException e) {
                    continue;
                }
                String body = new String(reply.getData(), 0, reply.getLength(),
                        StandardCharsets.UTF_8);
                // Only trust a reply that identifies Roku ECP in its headers.
                String combined = body.toUpperCase(Locale.US);
                if (!combined.contains("ROKU") && !combined.contains("ECP")) continue;
                if (!LocalNetwork.isLocalAddress(reply.getAddress())) continue;
                hosts.add(reply.getAddress().getHostAddress());
            }
        } catch (Exception ignored) {
            return found;
        }
        for (String host : hosts) {
            RokuClient client = new RokuClient(host);
            if (client.connect()) found.add(client);
        }
        return found;
    }

    private static String xmlTag(String xml, String tag) {
        String open = "<" + tag + ">";
        int start = xml.indexOf(open);
        if (start < 0) return null;
        int end = xml.indexOf("</" + tag + ">", start);
        if (end < 0) return null;
        String value = xml.substring(start + open.length(), end).trim();
        return value.isEmpty() ? null : value;
    }

    static String labelFor(String action) {
        String key = KEYS.get(action);
        return key == null ? null : key.toLowerCase(Locale.US);
    }
}
