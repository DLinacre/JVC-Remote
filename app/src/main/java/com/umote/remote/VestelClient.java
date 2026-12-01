package com.umote.remote;

import android.content.Context;
import android.net.wifi.WifiManager;

import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Client for Vestel "SmartCenter" TVs — the platform underneath most
 * JVC-branded smart sets sold in Europe/UK (Freeview Play models etc.).
 *
 * Protocol: keys are HTTPS-less HTTP POSTs of a small XML document to
 *   <appUrl>vr/remote      e.g. http://192.168.1.104:56791/apps/vr/remote
 * System apps (Netflix, YouTube) are launched by POSTing to <appUrl><appName>.
 *
 * Discovery uses SSDP (DIAL, urn:dial-multiscreen-org:service:dial:1).
 */
final class VestelClient {

    static final class DiscoveryResult {
        public final String host;
        public final String appUrl;   // e.g. http://192.168.1.104:56791/apps/
        public final String name;     // friendly name from dd.xml if available
        public final String mac;      // from SSDP WAKEUP header if available
        public final String kind;     // "vestel" or "firetv"; other DIAL devices are ignored

        DiscoveryResult(String host, String appUrl, String name, String mac, String kind) {
            this.host = host;
            this.appUrl = appUrl;
            this.name = name;
            this.mac = mac;
            this.kind = kind;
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
        if (!LocalNetwork.hasPermission()) {
            return results;
        }
        WifiManager.MulticastLock lock = null;
        try {
            WifiManager wifi = (WifiManager) context.getApplicationContext()
                    .getSystemService(Context.WIFI_SERVICE);
            if (wifi != null) {
                lock = wifi.createMulticastLock("umote-discovery");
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

    /**
     * Fetch the DIAL description and identify the platform. DIAL alone is not a
     * control protocol: Samsung, LG, Fire TV and many others answer it too, so a
     * device is only returned when its own description matches a control path
     * U-Mote implements (Vestel vr/remote or Fire TV ADB).
     */
    private static DiscoveryResult probeDescription(String host, String location, String mac) {
        if (location == null || location.isEmpty()) {
            return null;
        }
        try {
            URI locationUri = URI.create(location);
            if (!"http".equalsIgnoreCase(locationUri.getScheme())
                    || !LocalNetwork.sameHost(locationUri.getHost(), host)) {
                return null;
            }
            LanHttp.Response response = LanHttp.get(location);
            if (response.code != 200) return null;
            String xml = response.bodyText();
            String appUrl = response.header("Application-URL");
            if (appUrl != null && !appUrl.isEmpty()) {
                URI appUri = URI.create(appUrl);
                if (!"http".equalsIgnoreCase(appUri.getScheme())
                        || !LocalNetwork.sameHost(appUri.getHost(), host)) {
                    return null;
                }
            }
            String name = extractXmlTag(xml, "friendlyName");
            if (name == null) name = extractXmlTag(xml, "modelName");
            String manufacturer = valueOrEmpty(extractXmlTag(xml, "manufacturer"));
            String model = valueOrEmpty(extractXmlTag(xml, "modelName"));
            String identity = (manufacturer + " " + model + " " + valueOrEmpty(name)).toLowerCase(Locale.ROOT);

            if (identity.contains("amazon") || identity.contains("fire tv")
                    || identity.contains("firetv")) {
                return new DiscoveryResult(host, null, name, mac, "firetv");
            }
            if (identity.contains("samsung")) {
                try {
                    SamsungTizenClient.DeviceInfo info = SamsungTizenClient.fetchDeviceInfo(host, 8001);
                    return new DiscoveryResult(host, null, info.name,
                            !info.wifiMac.isEmpty() ? info.wifiMac : mac, "samsung");
                } catch (Exception ignored) {
                    // Only report Samsung sets that answer Tizen /api/v2/
                }
            }
            if (identity.contains("lg electronics") || identity.contains("webos")
                    || xml.contains("lge-com")) {
                return new DiscoveryResult(host, null, name, mac, "lg");
            }
            if (identity.contains("sony") || xml.contains("schemas-sony-com:service:IRCC")) {
                return new DiscoveryResult(host, null, name, mac, "sony");
            }
            boolean vestelService = appUrl != null
                    && (appUrl.contains(":56791") || appUrl.contains(":56792"));
            if (identity.contains("vestel") || identity.contains("jvc")
                    || identity.contains("toshiba") || identity.contains("hitachi")
                    || vestelService) {
                if (appUrl == null || appUrl.isEmpty()) {
                    appUrl = "http://" + host + ":56791/apps/";
                }
                return new DiscoveryResult(host, appUrl, name, mac, "vestel");
            }
            return null;
        } catch (Exception e) {
            return null;
        }
    }

    private static String valueOrEmpty(String value) {
        return value == null ? "" : value;
    }

    /** Probe a manually entered IP: prefer port 56791 (remote), fall back to 56792. */
    static String probeAppUrl(String host) {
        InetAddress address;
        try {
            address = LocalNetwork.resolveLocal(host);
        } catch (Exception e) {
            return null;
        }
        for (int port : new int[]{56791, 56792}) {
            try (Socket s = new Socket()) {
                s.connect(new InetSocketAddress(address, port), 1500);
                return "http://" + host + ":" + port + "/apps/";
            } catch (Exception ignored) {
                // try next port
            }
        }
        // nothing listening; still hand back the default so first command reports the error
        return "http://" + host + ":56791/apps/";
    }

    // ---------- commands ----------

    boolean sendKey(int keyCode) {
        String xml = "<?xml version=\"1.0\" ?><remote><key code=\"" + keyCode + "\"/></remote>";
        int code = post(appUrl + "vr/remote", xml, "application/x-www-form-urlencoded");
        return code >= 200 && code < 300;
    }

    boolean launchApp(String appName) {
        if (appName == null || !appName.matches("[A-Za-z0-9_-]+")) return false;
        int code = post(appUrl + appName, "", "application/x-www-form-urlencoded");
        return code >= 200 && code < 300;
    }

    private static int post(String urlString, String body, String contentType) {
        try {
            return LanHttp.post(urlString, body.getBytes(StandardCharsets.UTF_8), contentType).code;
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
                return WakeOnLan.isValidMac(mac) ? mac.toUpperCase(Locale.ROOT) : null;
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
}
