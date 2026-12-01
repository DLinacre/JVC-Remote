package com.umote.remote;

import java.io.IOException;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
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
        KEYS.put("menu", "Info");
        KEYS.put("info", "Info");
        KEYS.put("exit", "Back");
        KEYS.put("vol_up", "VolumeUp");
        KEYS.put("vol_down", "VolumeDown");
        KEYS.put("mute", "VolumeMute");
        KEYS.put("ch_up", "ChannelUp");
        KEYS.put("ch_down", "ChannelDown");
        KEYS.put("play", "Play");
        KEYS.put("play_pause", "Play");
        KEYS.put("pause", "Play");
        KEYS.put("stop", "Back");
        KEYS.put("rewind", "Rev");
        KEYS.put("fast_forward", "Fwd");
        KEYS.put("search", "Search");
        KEYS.put("source", "InputHDMI1");
        KEYS.put("hdmi", "InputHDMI1");
        KEYS.put("netflix", "Home");
        KEYS.put("youtube", "Home");
        KEYS.put("num_0", "Lit_0");
        KEYS.put("num_1", "Lit_1");
        KEYS.put("num_2", "Lit_2");
        KEYS.put("num_3", "Lit_3");
        KEYS.put("num_4", "Lit_4");
        KEYS.put("num_5", "Lit_5");
        KEYS.put("num_6", "Lit_6");
        KEYS.put("num_7", "Lit_7");
        KEYS.put("num_8", "Lit_8");
        KEYS.put("num_9", "Lit_9");
    }

    private final String host;
    private volatile boolean reachable;
    private volatile String deviceName;
    private volatile String modelName;

    RokuClient(String host) {
        this.host = host;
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
            modelName = xmlTag(xml, "model-name");
            if (modelName == null) modelName = xmlTag(xml, "model-number");
            reachable = true;
            return true;
        } catch (IOException e) {
            reachable = false;
            return false;
        }
    }

    boolean supports(String action) {
        return KEYS.containsKey(action);
    }

    /** Blocking; call from a worker thread. */
    boolean sendKey(String action) {
        String key = KEYS.get(action);
        if (key == null) return false;
        try {
            LanHttp.Response response = LanHttp.post(
                    "http://" + host + ":" + PORT + "/keypress/" + key,
                    new byte[0], "text/plain");
            return response.code >= 200 && response.code < 300;
        } catch (IOException e) {
            reachable = false;
            return false;
        }
    }

    /** Literal single characters; ECP uses Lit_<char>. */
    boolean sendLiteral(String text) {
        if (text == null || text.isEmpty()) return false;
        boolean ok = true;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            String name;
            if (c == ' ') name = "Lit_%20";
            else name = "Lit_" + c;
            try {
                LanHttp.Response response = LanHttp.post(
                        "http://" + host + ":" + PORT + "/keypress/" + name,
                        new byte[0], "text/plain");
                ok &= response.code >= 200 && response.code < 300;
            } catch (IOException e) {
                reachable = false;
                return false;
            }
        }
        return ok;
    }

    void disconnect() {
        reachable = false;
    }

    /**
     * SSDP sweep for Roku ECP players. Every reply is verified with
     * /query/device-info, so a stray UPnP reply is never presented as a Roku.
     */
    static List<RokuClient> discover(int timeoutMillis) {
        List<RokuClient> found = new ArrayList<>();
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
            socket.send(new DatagramPacket(payload, payload.length,
                    InetAddress.getByName("239.255.255.250"), 1900));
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
