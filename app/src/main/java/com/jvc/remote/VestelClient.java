package com.jvc.remote;

import android.content.Context;
import android.net.wifi.WifiManager;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.HttpURLConnection;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * Client for Vestel "SmartCenter" TVs — the platform underneath most
 * JVC-branded smart sets sold in Europe/UK (Freeview Play models etc.).
 *
 * Protocol: keys are HTTPS-less HTTP POSTs of a small XML document to
 *   <appUrl>vr/remote      e.g. http://192.168.1.104:56791/apps/vr/remote
 * System apps (Netflix, YouTube) are launched by POSTing to <appUrl><appName>.
 *
 * Discovery uses SSDP (DIAL, urn:dial-multiscreen-org:service:dial:1).
 *
 * Model variance (documented in docs/PLATFORMS.md): not every Vestel-made
 * set answers on the same port — 56791/56792 (SmartCenter, common) and
 * 56789 (older SmartCenter) are probed in that order. The XML body and the
 * /apps/vr/remote path are the common SmartCenter contract; the Netflix/
 * YouTube launch used here posts to <appUrl><AppName>, which is what Vestel's
 * own DIAL description advertises. Key codes are the community-documented
 * SmartCenter DIAL set (see Keys.vestelCode) and are not verified on every
 * model year — hence 🧪, never ✅.
 */
final class VestelClient {

    static final class DiscoveryResult {
        public final String host;
        public final String appUrl;   // e.g. http://192.168.1.104:56791/apps/
        public final String name;     // friendly name from dd.xml if available
        public final String mac;      // from SSDP WAKEUP header if available

        DiscoveryResult(String host, String appUrl, String name, String mac) {
            this.host = host;
            this.appUrl = appUrl;
            this.name = name;
            this.mac = mac;
        }
    }

    private final String host;
    private final String appUrl;

    VestelClient(String host, String appUrl) {
        this.host = host;
        this.appUrl = normalizeAppUrl(appUrl);
    }

    String getHost() {
        return host;
    }

    String getAppUrl() {
        return appUrl;
    }

    // ---------- SSDP / DIAL discovery ----------

    static List<DiscoveryResult> discover(Context context, int timeoutMillis) {
        List<DiscoveryResult> results = new ArrayList<>();
        WifiManager.MulticastLock lock = null;
        try {
            WifiManager wifi = (WifiManager) context.getApplicationContext()
                    .getSystemService(Context.WIFI_SERVICE);
            if (wifi != null) {
                lock = wifi.createMulticastLock("jvc-remote");
                lock.setReferenceCounted(true);
                lock.acquire();
            }
        } catch (Exception ignored) {
            // multicast lock not strictly required on all devices
        }

        try (DatagramSocket socket = new DatagramSocket()) {
            socket.setSoTimeout(400);

            String message = "M-SEARCH * HTTP/1.1\r\n"
                    + "HOST: 239.255.255.250:1900\r\n"
                    + "MAN: \"ssdp:discover\"\r\n"
                    + "MX: 2\r\n"
                    + "ST: urn:dial-multiscreen-org:service:dial:1\r\n"
                    + "\r\n";
            byte[] payload = message.getBytes(StandardCharsets.UTF_8);
            DatagramPacket packet = new DatagramPacket(
                    payload, payload.length,
                    InetAddress.getByName("239.255.255.250"), 1900);
            socket.send(packet);

            long deadline = System.currentTimeMillis() + timeoutMillis;
            byte[] buffer = new byte[2048];
            List<String> seen = new ArrayList<>();
            while (System.currentTimeMillis() < deadline) {
                DatagramPacket reply = new DatagramPacket(buffer, buffer.length);
                try {
                    socket.receive(reply);
                } catch (java.net.SocketTimeoutException e) {
                    continue;
                }
                String body = new String(reply.getData(), 0, reply.getLength(), StandardCharsets.UTF_8);
                String host = reply.getAddress().getHostAddress();
                if (seen.contains(host)) {
                    continue;
                }
                seen.add(host);

                String location = headerValue(body, "LOCATION");
                String mac = wakeupMac(body);
                DiscoveryResult result = probeDescription(host, location, mac);
                if (result != null) {
                    results.add(result);
                }
            }
        } catch (Exception ignored) {
            // network issues surface as empty list; caller may fall back to manual IP
        } finally {
            if (lock != null && lock.isHeld()) {
                try {
                    lock.release();
                } catch (Exception ignored) { }
            }
        }
        return results;
    }

    /** Fetch the DIAL device description to obtain the Application-URL and name. */
    private static DiscoveryResult probeDescription(String host, String location, String mac) {
        if (location == null || location.isEmpty()) {
            return new DiscoveryResult(host, "http://" + host + ":56791/apps/", null, mac);
        }
        try {
            HttpURLConnection conn = (HttpURLConnection) new URL(location).openConnection();
            conn.setConnectTimeout(2200);
            conn.setReadTimeout(2200);
            conn.setRequestMethod("GET");
            int code = conn.getResponseCode();
            String appUrl = conn.getHeaderField("Application-URL");
            String name = null;
            if (code == 200) {
                byte[] data = readAll(conn.getInputStream(), 8192);
                name = extractXmlTag(new String(data, StandardCharsets.UTF_8), "friendlyName");
                if (name == null) {
                    name = extractXmlTag(new String(data, StandardCharsets.UTF_8), "modelName");
                }
            }
            conn.disconnect();
            if (appUrl == null || appUrl.isEmpty()) {
                appUrl = "http://" + host + ":56791/apps/";
            }
            return new DiscoveryResult(host, appUrl, name, mac);
        } catch (Exception e) {
            return new DiscoveryResult(host, "http://" + host + ":56791/apps/", null, mac);
        }
    }

    /** XML body sent to /apps/vr/remote. Pure — unit-tested. */
    static String buildRemoteXml(int keyCode) {
        return "<?xml version=\"1.0\" ?><remote><key code=\"" + keyCode + "\"/></remote>";
    }

    /**
     * Ports Vestel-made JVC sets listen on, in probe order.
     * 56791 — SmartCenter HTTP (most sets) · 56792 — SmartCenter alt · 56789 — older SmartCenter
     */
    static final int[] REMOTE_PORTS = {56791, 56792, 56789};

    /** Probe a manually entered IP against the documented ports, in order. */
    static String probeAppUrl(String host) {
        for (int port : REMOTE_PORTS) {
            try (Socket s = new Socket()) {
                s.connect(new InetSocketAddress(host, port), 1500);
                return "http://" + host + ":" + port + "/apps/";
            } catch (Exception ignored) {
                // try next port
            }
        }
        // nothing listening; still hand back the default so first command reports the error
        return "http://" + host + ":" + REMOTE_PORTS[0] + "/apps/";
    }

    // ---------- commands ----------

    boolean sendKey(int keyCode) {
        int code = post(appUrl + "vr/remote", buildRemoteXml(keyCode), "application/x-www-form-urlencoded");
        return code >= 200 && code < 400;
    }

    boolean launchApp(String appName) {
        int code = post(appUrl + appName, "", "application/x-www-form-urlencoded");
        return code >= 200 && code < 400;
    }

    private static int post(String urlString, String body, String contentType) {
        try {
            URL url = new URL(urlString);
            HttpURLConnection conn = (HttpURLConnection) url.openConnection();
            conn.setRequestMethod("POST");
            conn.setConnectTimeout(2200);
            conn.setReadTimeout(2500);
            conn.setDoOutput(true);
            conn.setRequestProperty("Content-Type", contentType);
            byte[] data = body.getBytes(StandardCharsets.UTF_8);
            conn.setFixedLengthStreamingMode(data.length);
            OutputStream out = conn.getOutputStream();
            out.write(data);
            out.flush();
            out.close();
            int code = conn.getResponseCode();
            // drain to free sockets
            try {
                readAll(conn.getInputStream(), 512);
            } catch (Exception ignored) { }
            conn.disconnect();
            return code;
        } catch (Exception e) {
            return -1;
        }
    }

    // ---------- helpers ----------

    private static String normalizeAppUrl(String url) {
        if (url == null || url.isEmpty()) {
            throw new IllegalArgumentException("appUrl must not be empty");
        }
        return url.endsWith("/") ? url : url + "/";
    }

    private static String headerValue(String httpResponse, String headerName) {
        for (String line : httpResponse.split("\\r?\\n")) {
            int idx = line.indexOf(':');
            if (idx <= 0) {
                continue;
            }
            if (line.substring(0, idx).trim().equalsIgnoreCase(headerName)) {
                return line.substring(idx + 1).trim();
            }
        }
        return null;
    }

    /** Vestel sets advertise a WAKEUP header like "MAC=AA:BB:CC:DD:EE:FF;Timeout=3". */
    private static String wakeupMac(String httpResponse) {
        String wakeup = headerValue(httpResponse, "WAKEUP");
        if (wakeup == null) {
            return null;
        }
        for (String part : wakeup.split(";")) {
            int idx = part.indexOf('=');
            if (idx > 0 && part.substring(0, idx).trim().equalsIgnoreCase("MAC")) {
                String mac = part.substring(idx + 1).trim();
                return WakeOnLan.isValidMac(mac) ? mac.toUpperCase() : null;
            }
        }
        return null;
    }

    private static String extractXmlTag(String xml, String tag) {
        String open = "<" + tag;
        int start = xml.indexOf(open);
        if (start < 0) {
            return null;
        }
        int tagEnd = xml.indexOf('>', start);
        if (tagEnd < 0) {
            return null;
        }
        int close = xml.indexOf("</" + tag + ">", tagEnd);
        if (close < 0) {
            return null;
        }
        String value = xml.substring(tagEnd + 1, close).trim();
        return value.isEmpty() ? null : value;
    }

    private static byte[] readAll(InputStream in, int maxBytes) {
        try {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[1024];
            int total = 0;
            int n;
            while ((n = in.read(buf)) != -1 && total < maxBytes) {
                out.write(buf, 0, n);
                total += n;
            }
            return out.toByteArray();
        } catch (Exception e) {
            return new byte[0];
        }
    }
}
