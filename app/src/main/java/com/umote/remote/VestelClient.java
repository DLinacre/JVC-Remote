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
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Client for Vestel "SmartCenter" TVs — the platform underneath most
 * JVC, Toshiba, Hitachi, Bush, Finlux, Telefunken and TiVo OS smart sets
 * sold in the UK and Europe.
 *
 * Model variance across Vestel generations:
 *  - Port 56791 / 56792: SmartCenter HTTP posts XML to {@code /apps/vr/remote}
 *    (or {@code /apps/SmartCenter}).
 *  - Port 56789 / 56790: Newer Vestel MB180 / TiVo OS / JVC / Toshiba sets
 *    post XML to {@code /apps/SmartCenter} with {@code text/plain; charset=ISO-8859-1}.
 *  - HTTP 403 indicates "Virtual Remote" / "Mobile App Control" is disabled in
 *    the TV's Settings → Devices / System menu.
 */
final class VestelClient {

    /** Ports Vestel-built sets listen on, in probe order. */
    static final int[] REMOTE_PORTS = {56791, 56789, 56792, 56790};

    private static final String[] SSDP_TARGETS = {
            "urn:dial-multiscreen-org:service:dial:1",
            "urn:schemas-upnp-org:device:MediaRenderer:1",
            "urn:samsung.com:device:RemoteControlReceiver:1",
            "urn:lge-com:service:webos-second-screen:1",
            "upnp:rootdevice",
            "ssdp:all"
    };

    private static final String[] VESTEL_BRANDS = {
            "vestel", "jvc", "toshiba", "hitachi", "bush", "finlux",
            "telefunken", "medion", "techwood", "daewoo", "regal", "tivo",
            "logik", "digihome", "celcus", "luxor", "goodmans", "linsar",
            "polaroid", "blaupunkt"
    };

    static final class DiscoveryResult {
        public final String host;
        public final String appUrl;   // e.g. http://192.168.1.104:56791/apps/
        public final String name;     // friendly name from dd.xml if available
        public final String mac;      // from SSDP WAKEUP header if available
        public final String kind;     // "vestel", "firetv", "samsung", "lg", "sony"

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
    private volatile String activeEndpointUrl;
    private volatile String activeContentType;
    private volatile String lastError = "";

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

    String lastError() {
        return lastError;
    }

    /** XML body sent to /apps/vr/remote or /apps/SmartCenter. Pure — unit-tested. */
    static String buildRemoteXml(int keyCode) {
        return "<?xml version=\"1.0\" ?><remote><key code=\"" + keyCode + "\"/></remote>";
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

            InetAddress group = InetAddress.getByName("239.255.255.250");
            for (int round = 0; round < 2; round++) {
                for (String target : SSDP_TARGETS) {
                    String message = "M-SEARCH * HTTP/1.1\r\n"
                            + "HOST: 239.255.255.250:1900\r\n"
                            + "MAN: \"ssdp:discover\"\r\n"
                            + "MX: 2\r\n"
                            + "ST: " + target + "\r\n"
                            + "\r\n";
                    byte[] payload = message.getBytes(StandardCharsets.UTF_8);
                    socket.send(new DatagramPacket(payload, payload.length, group, 1900));
                }
            }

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

                String location = headerValue(body, "LOCATION");
                String mac = wakeupMac(body);
                DiscoveryResult result = probeDescription(host, location, mac);
                if (result != null) {
                    seen.add(host);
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
     * Fetch the DIAL/UPnP description and identify the platform. DIAL alone is
     * not a control protocol: Samsung, LG, Fire TV, Sony and Vestel all answer
     * it, so a device is only returned when its own description matches a
     * control path U-Mote implements.
     */
    static DiscoveryResult probeDescription(String host, String location, String mac) {
        if (location == null || location.isEmpty()) {
            return null;
        }
        try {
            URI locationUri = URI.create(location);
            if (!"http".equalsIgnoreCase(locationUri.getScheme())
                    || !LocalNetwork.sameHost(locationUri.getHost(), host)) {
                return null;
            }
            LanHttp.Response response = LanHttp.getUpnpDescription(location);
            if (response.code != 200) return null;
            String xml = response.bodyText();
            String appUrl = response.header("Application-URL");
            if (appUrl != null && !appUrl.isEmpty()) {
                URI appUri = URI.create(appUrl);
                if (!"http".equalsIgnoreCase(appUri.getScheme())
                        || !LocalNetwork.sameHost(appUri.getHost(), host)) {
                    appUrl = null;
                }
            }
            String name = extractXmlTag(xml, "friendlyName");
            if (name == null) name = extractXmlTag(xml, "modelName");
            String manufacturer = valueOrEmpty(extractXmlTag(xml, "manufacturer"));
            String model = valueOrEmpty(extractXmlTag(xml, "modelName"));
            String mfgModel = (manufacturer + " " + model).toLowerCase(Locale.ROOT);
            if (mfgModel.contains("google") || mfgModel.contains("chromecast") || mfgModel.contains("eureka")) {
                return null;
            }
            String identity = (manufacturer + " " + model + " " + valueOrEmpty(name)).toLowerCase(Locale.ROOT);

            if (identity.contains("amazon") || identity.contains("fire tv")
                    || identity.contains("firetv") || model.toUpperCase(Locale.ROOT).startsWith("AFT")) {
                String friendly;
                if (name != null && !name.isEmpty() && !name.toUpperCase(Locale.ROOT).startsWith("AFT")) {
                    if (identity.contains("toshiba") && !name.toLowerCase(Locale.ROOT).contains("toshiba")) {
                        friendly = "Toshiba Fire TV (" + name + ")";
                    } else {
                        friendly = name;
                    }
                } else if (identity.contains("toshiba")) {
                    friendly = "Toshiba Fire TV";
                } else {
                    friendly = FireTvClient.friendlyModelName(!model.isEmpty() ? model : name);
                }
                return new DiscoveryResult(host, null, friendly, mac, "firetv");
            }
            if (identity.contains("samsung")) {
                try {
                    SamsungTizenClient.DeviceInfo info = SamsungTizenClient.fetchDeviceInfo(host, 8001);
                    return new DiscoveryResult(host, null, info.name,
                            !info.wifiMac.isEmpty() ? info.wifiMac : mac, "samsung");
                } catch (Exception ignored) {
                    // Older J/H/F-series Samsung Smart TVs (or Tizen sets with 8001 disabled)
                    String samLabel = (name != null && !name.isEmpty())
                            ? name
                            : (!model.isEmpty() ? "Samsung TV (" + model + ")" : "Samsung Smart TV");
                    return new DiscoveryResult(host, null, samLabel, mac, "samsung");
                }
            }
            if (identity.contains("roku")) {
                return new DiscoveryResult(host, null,
                        name != null && !name.isEmpty() ? name : "Roku TV", mac, "roku");
            }
            if (identity.contains("lg electronics") || identity.contains("webos")
                    || xml.contains("lge-com")) {
                return new DiscoveryResult(host, null, name, mac, "lg");
            }
            if (identity.contains("sony") || xml.contains("schemas-sony-com:service:IRCC")) {
                return new DiscoveryResult(host, null, name, mac, "sony");
            }
            boolean vestelService = appUrl != null
                    && (appUrl.contains(":56791") || appUrl.contains(":56792")
                        || appUrl.contains(":56789") || appUrl.contains(":56790"));
            boolean vestelBrand = false;
            for (String brand : VESTEL_BRANDS) {
                if (identity.contains(brand)) {
                    vestelBrand = true;
                    break;
                }
            }
            if (vestelService) {
                return new DiscoveryResult(host, appUrl, name, mac, "vestel");
            }
            if (vestelBrand) {
                String openVestelUrl = findOpenVestelAppUrl(host);
                if (openVestelUrl != null) {
                    return new DiscoveryResult(host, openVestelUrl, name, mac, "vestel");
                }
                if (identity.contains("toshiba") && isTcpPortOpen(host, 5555)) {
                    String friendly = (name != null && !name.isEmpty())
                            ? (name.toLowerCase(Locale.ROOT).contains("toshiba") ? name : "Toshiba Fire TV (" + name + ")")
                            : "Toshiba Fire TV";
                    return new DiscoveryResult(host, null, friendly, mac, "firetv");
                }
            }
            return null;
        } catch (Exception e) {
            return null;
        }
    }

    /** Attempts to read the TV's friendlyName from known Vestel DIAL description endpoints. */
    static String fetchFriendlyName(String host) {
        int[] descPorts = {56790, 56792, 56789, 56791, 12345};
        for (int p : descPorts) {
            try {
                LanHttp.Response resp = LanHttp.getUpnpDescription("http://" + host + ":" + p + "/dd.xml");
                if (resp.code == 200) {
                    String xml = resp.bodyText();
                    String name = extractXmlTag(xml, "friendlyName");
                    if (name == null || name.isEmpty()) name = extractXmlTag(xml, "modelName");
                    if (name != null && !name.isEmpty()) return name;
                }
            } catch (Exception ignored) { }
        }
        return "Smart TV (JVC / Vestel)";
    }

    /**
     * Probes DIAL/UPnP description paths on the given port (such as 8009 for
     * Amazon Fire TV / Toshiba Fire TV Edition or 8008 for Cast / Android TV).
     */
    static DiscoveryResult probeDialPort(String host, int port) {
        String[] paths = {"/dd.xml", "/ssdp/device-desc.xml", "/upnp/dev/dd.xml"};
        for (String path : paths) {
            DiscoveryResult res = probeDescription(host, "http://" + host + ":" + port + path, null);
            if (res != null) {
                return res;
            }
        }
        return null;
    }

    private static String valueOrEmpty(String value) {
        return value == null ? "" : value;
    }

    static String findOpenVestelAppUrl(String host) {
        InetAddress address;
        try {
            address = LocalNetwork.resolveLocal(host);
        } catch (Exception e) {
            return null;
        }
        for (int port : REMOTE_PORTS) {
            for (int attempt = 0; attempt < 2; attempt++) {
                try (Socket s = new Socket()) {
                    s.connect(new InetSocketAddress(address, port), 800);
                    return "http://" + host + ":" + port + "/apps/";
                } catch (Exception ignored) {
                    // try again or next port
                }
            }
        }
        return null;
    }

    static boolean isTcpPortOpen(String host, int port) {
        try (Socket s = new Socket()) {
            InetAddress address = LocalNetwork.resolveLocal(host);
            s.connect(new InetSocketAddress(address, port), 800);
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    /**
     * Probe a manually entered IP across Vestel SmartCenter ports (56791, 56789,
     * 56792, 56790). Uses two attempts per port because some JVC/Vestel sets
     * drop the first TCP knock immediately after serving a description page.
     */
    static String probeAppUrl(String host) {
        try {
            LocalNetwork.resolveLocal(host);
        } catch (Exception e) {
            return null;
        }
        String openUrl = findOpenVestelAppUrl(host);
        if (openUrl != null) return openUrl;
        // Nothing listening; hand back the primary port so the first command reports the error
        return "http://" + host + ":" + REMOTE_PORTS[0] + "/apps/";
    }

    // ---------- commands ----------

    boolean sendKey(int keyCode) {
        String xml = buildRemoteXml(keyCode);

        // Fast path: reuse the endpoint that already succeeded for this TV
        String cachedUrl = activeEndpointUrl;
        String cachedType = activeContentType;
        if (cachedUrl != null && cachedType != null) {
            int code = post(cachedUrl, xml, cachedType);
            if (code >= 200 && code < 300) {
                lastError = "";
                return true;
            }
            if (code == 403) {
                lastError = "TV rejected the key (HTTP 403) — on the TV enable Settings → Devices / System → Virtual Remote";
                return false;
            }
        }

        // Build candidate endpoints: older Vestel uses /apps/vr/remote on 56791,
        // newer JVC / Toshiba / TiVo OS Vestel uses /apps/SmartCenter on 56789.
        Set<String> endpoints = new LinkedHashSet<>();
        boolean prefersSmartCenter = appUrl.contains(":56789") || appUrl.contains(":56790");
        if (prefersSmartCenter) {
            endpoints.add(appUrl + "SmartCenter");
            endpoints.add(appUrl + "vr/remote");
        } else {
            endpoints.add(appUrl + "vr/remote");
            endpoints.add(appUrl + "SmartCenter");
        }
        if (host != null && !host.isEmpty()) {
            endpoints.add("http://" + host + ":56791/apps/vr/remote");
            endpoints.add("http://" + host + ":56789/apps/SmartCenter");
            endpoints.add("http://" + host + ":56791/apps/SmartCenter");
            endpoints.add("http://" + host + ":56789/apps/vr/remote");
            endpoints.add("http://" + host + ":56792/apps/vr/remote");
            endpoints.add("http://" + host + ":56790/apps/SmartCenter");
        }

        String[] contentTypes = {
                "application/x-www-form-urlencoded",
                "text/plain; charset=ISO-8859-1"
        };

        boolean saw403 = false;
        int lastStatus = -1;
        for (String endpoint : endpoints) {
            for (String ct : contentTypes) {
                int code = post(endpoint, xml, ct);
                if (code >= 200 && code < 300) {
                    activeEndpointUrl = endpoint;
                    activeContentType = ct;
                    lastError = "";
                    return true;
                }
                if (code == 403) {
                    saw403 = true;
                }
                if (code > 0) {
                    lastStatus = code;
                    // If the server answered HTTP 404 on this path, no need to retry the same path with another content-type
                    if (code == 404) break;
                } else {
                    // Connection refused / timeout on this port — skip second content-type on same endpoint
                    break;
                }
            }
        }

        if (saw403) {
            lastError = "TV rejected the key (HTTP 403) — on the TV enable Settings → Devices / System → Virtual Remote";
        } else if (lastStatus > 0) {
            lastError = "Vestel TV returned HTTP " + lastStatus + " — check that Virtual Remote is enabled in TV Settings";
        } else {
            lastError = "Could not reach Vestel SmartCenter at " + host + " (ports 56791 / 56789)";
        }
        return false;
    }

    boolean launchApp(String appName) {
        if (appName == null || !appName.matches("[A-Za-z0-9_-]+")) return false;
        int code = post(appUrl + appName, "", "application/x-www-form-urlencoded");
        if (code >= 200 && code < 300) {
            lastError = "";
            return true;
        }
        if (host != null && !host.isEmpty()) {
            for (int port : new int[]{56791, 56789}) {
                int alt = post("http://" + host + ":" + port + "/apps/" + appName,
                        "", "application/x-www-form-urlencoded");
                if (alt >= 200 && alt < 300) {
                    lastError = "";
                    return true;
                }
            }
        }
        lastError = code == 403
                ? "TV rejected app launch (HTTP 403) — enable Virtual Remote in TV Settings"
                : "TV did not accept app launch for " + appName;
        return false;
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
