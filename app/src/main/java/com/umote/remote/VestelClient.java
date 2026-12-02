package com.umote.remote;

import android.content.Context;
import android.net.wifi.WifiManager;

import java.io.OutputStream;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

/**
 * Client for Vestel "SmartCenter" TVs — the platform underneath most
 * JVC, Toshiba, Hitachi, Bush, Finlux, Telefunken and TiVo OS smart sets
 * sold in the UK and Europe.
 *
 * Model variance across Vestel generations:
 *  - Port 56791 / 56792: SmartCenter HTTP posts XML to {@code /apps/vr/remote}
 *    (or {@code /apps/SmartCenter}).
 *  - Port 56789 / 56790 / 12345: Newer Vestel MB180 / TiVo OS / JVC / Toshiba sets
 *    post XML to {@code /apps/SmartCenter} with {@code text/plain; charset=ISO-8859-1}.
 *  - Port 1986: Legacy Vestel MB90–MB120 TCP remote socket.
 *  - HTTP 403 indicates "Virtual Remote" / "Mobile App Control" is disabled in
 *    the TV's Settings → Devices / System menu.
 */
final class VestelClient {

    /** Ports Vestel-built sets listen on, in probe order. */
    static final int[] REMOTE_PORTS = {56791, 56789, 56792, 56790};
    static final int LEGACY_TCP_PORT = 1986;

    private static final String[] SSDP_TARGETS = {
            "urn:dial-multiscreen-org:service:dial:1",
            "urn:samsung.com:device:RemoteControlReceiver:1",
            "urn:lge-com:service:webos-second-screen:1",
            "urn:schemas-sony-com:service:ScalarWebAPI:1",
            "urn:schemas-upnp-org:device:MediaRenderer:1",
            "upnp:rootdevice",
            "ssdp:all"
    };

    private static final String[] VESTEL_BRANDS = {
            "vestel", "jvc", "toshiba", "hitachi", "bush", "finlux",
            "telefunken", "medion", "techwood", "daewoo", "regal", "tivo",
            "logik", "digihome", "celcus", "luxor", "goodmans", "linsar",
            "polaroid", "blaupunkt", "alba", "cello", "electriq", "walker",
            "nordmende", "ok.", "peaq", "procaster", "andersson"
    };

    static final class DiscoveryResult {
        public final String host;
        public final String appUrl;   // e.g. http://192.168.1.104:56791/apps/
        public final String name;     // friendly name from dd.xml if available
        public final String mac;      // from SSDP WAKEUP header if available
        public final String kind;     // "vestel", "firetv", "androidtv", "roku", "samsung", "lg", "sony"
        public final String brand;    // e.g. "JVC", "Toshiba", "Bush", "Vestel", "Amazon"
        public final String model;    // e.g. "LT-43CF890"

        DiscoveryResult(String host, String appUrl, String name, String mac, String kind) {
            this(host, appUrl, name, mac, kind, null, null);
        }

        DiscoveryResult(String host, String appUrl, String name, String mac, String kind,
                        String brand, String model) {
            this.host = host;
            this.appUrl = appUrl;
            this.name = name;
            this.mac = mac;
            this.kind = kind;
            this.brand = brand;
            this.model = model;
        }
    }

    private static final class CandidateHost {
        final String host;
        final List<String> locations = new ArrayList<>();
        String mac;

        CandidateHost(String host) {
            this.host = host;
        }

        void addLocation(String loc) {
            if (loc == null || loc.isEmpty() || locations.contains(loc)) {
                return;
            }
            String lower = loc.toLowerCase(Locale.ROOT);
            boolean isDialPriority = lower.contains(":8009")
                    || lower.contains(":56790")
                    || lower.contains(":56792")
                    || lower.contains(":56789")
                    || lower.contains(":56791")
                    || lower.contains(":12345")
                    || lower.contains("dd.xml")
                    || lower.contains("dial");
            if (isDialPriority) {
                locations.add(0, loc);
            } else {
                locations.add(loc);
            }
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

        Map<String, CandidateHost> candidates = new LinkedHashMap<>();
        try (DatagramSocket socket = new DatagramSocket()) {
            try {
                socket.setReceiveBufferSize(64 * 1024);
            } catch (Exception ignored) { }
            socket.setSoTimeout(220);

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
                    try {
                        socket.send(new DatagramPacket(payload, payload.length, group, 1900));
                    } catch (Exception ignored) { }
                }
            }

            // Drain all SSDP UDP responses across the full window WITHOUT blocking
            // on HTTP/TCP inside the receive loop, so multi-TV shared houses never
            // drop later responders while probing earlier ones.
            long deadline = System.currentTimeMillis() + timeoutMillis;
            byte[] buffer = new byte[2048];
            while (System.currentTimeMillis() < deadline) {
                DatagramPacket reply = new DatagramPacket(buffer, buffer.length);
                try {
                    socket.receive(reply);
                } catch (java.net.SocketTimeoutException e) {
                    continue;
                }
                if (!LocalNetwork.isLocalAddress(reply.getAddress())) {
                    continue;
                }
                String body = new String(reply.getData(), 0, reply.getLength(), StandardCharsets.UTF_8);
                String host = reply.getAddress().getHostAddress();
                CandidateHost candidate = candidates.get(host);
                if (candidate == null) {
                    candidate = new CandidateHost(host);
                    candidates.put(host, candidate);
                }
                String location = headerValue(body, "LOCATION");
                candidate.addLocation(location);
                String mac = wakeupMac(body);
                if (mac != null && candidate.mac == null) {
                    candidate.mac = mac;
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

        if (candidates.isEmpty()) {
            return results;
        }

        // Probe all responding hosts in parallel so a shared house with 5-15 devices
        // finishes probing all of them concurrently.
        int poolSize = Math.min(Math.max(candidates.size(), 1), 12);
        ExecutorService pool = Executors.newFixedThreadPool(poolSize);
        List<Future<DiscoveryResult>> futures = new ArrayList<>();
        for (final CandidateHost cand : candidates.values()) {
            futures.add(pool.submit(new Callable<DiscoveryResult>() {
                @Override
                public DiscoveryResult call() {
                    return probeCandidateHost(cand);
                }
            }));
        }
        pool.shutdown();
        try {
            pool.awaitTermination(2200, TimeUnit.MILLISECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        for (Future<DiscoveryResult> f : futures) {
            if (f.isDone()) {
                try {
                    DiscoveryResult r = f.get();
                    if (r != null) {
                        results.add(r);
                    }
                } catch (Exception ignored) { }
            }
        }
        pool.shutdownNow();
        return results;
    }

    private static DiscoveryResult probeCandidateHost(CandidateHost cand) {
        for (String loc : cand.locations) {
            DiscoveryResult r = probeDescription(cand.host, loc, cand.mac);
            if (r != null) {
                return r;
            }
        }
        // If the host answered SSDP with a non-DIAL UPnP rootdevice URL (e.g. DLNA),
        // also check standard DIAL ports 8009 (Fire TV / JVC Fire TV), 56790 & 12345 (JVC / Vestel).
        int[] dialFallbackPorts = {8009, 56790, 56792, 12345};
        for (int p : dialFallbackPorts) {
            if (isTcpPortOpen(cand.host, p, 300)) {
                DiscoveryResult r = probeDialPort(cand.host, p);
                if (r != null) {
                    return cand.mac != null && r.mac == null
                            ? new DiscoveryResult(r.host, r.appUrl, r.name, cand.mac, r.kind, r.brand, r.model)
                            : r;
                }
            }
        }
        return null;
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
            String xmlLower = xml.toLowerCase(Locale.ROOT);
            // Ignore routers / InternetGatewayDevice UPnP responses
            if (xmlLower.contains("internetgatewaydevice")
                    || xmlLower.contains("wanconnectiondevice")
                    || xmlLower.contains("wanpppconnection")) {
                return null;
            }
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
            String modelDesc = valueOrEmpty(extractXmlTag(xml, "modelDescription"));
            String mfgModel = (manufacturer + " " + model + " " + modelDesc).toLowerCase(Locale.ROOT);
            if (mfgModel.contains("chromecast")
                    || mfgModel.contains("eureka")
                    || mfgModel.contains("google home")
                    || mfgModel.contains("google nest")
                    || mfgModel.contains("nest audio")
                    || mfgModel.contains("nest mini")
                    || mfgModel.contains("home mini")) {
                return null;
            }
            if (mfgModel.contains("google")) {
                // Standalone Chromecast dongles do not have Android TV Remote v2 port 6466 open,
                // whereas JVC / Sony / TCL / Google TV sets running Android TV Remote v2 do.
                if (isTcpPortOpen(host, 6466, 350)) {
                    String detectedBrand = detectBrand(manufacturer, model, name, modelDesc);
                    String friendly = formatBrandFriendlyName(
                            detectedBrand != null ? detectedBrand : "Google TV",
                            name, model, "Android TV");
                    return new DiscoveryResult(host, null, friendly, mac, "androidtv",
                            detectedBrand != null ? detectedBrand : "Google",
                            model.isEmpty() ? null : model);
                }
                return null;
            }

            String identity = (manufacturer + " " + model + " " + valueOrEmpty(name) + " " + modelDesc)
                    .toLowerCase(Locale.ROOT);
            String detectedBrand = detectBrand(manufacturer, model, name, modelDesc);
            String cleanModel = model.isEmpty() ? null : model;

            // Check explicit Fire TV / JVC Fire TV Edition / Toshiba Fire TV Edition models
            boolean explicitFireTv = identity.contains("amazon")
                    || identity.contains("fire tv")
                    || identity.contains("firetv")
                    || model.toUpperCase(Locale.ROOT).startsWith("AFT")
                    || isJvcFireTvModel(model)
                    || isJvcFireTvModel(name);
            if (explicitFireTv) {
                String fireBrand = detectedBrand != null ? detectedBrand : "Amazon";
                String friendly;
                if (name != null && !name.isEmpty() && !name.toUpperCase(Locale.ROOT).startsWith("AFT")) {
                    if (!"Amazon".equalsIgnoreCase(fireBrand)
                            && !name.toLowerCase(Locale.ROOT).contains(fireBrand.toLowerCase(Locale.ROOT))) {
                        friendly = fireBrand + " Fire TV (" + name + ")";
                    } else {
                        friendly = name;
                    }
                } else if (!"Amazon".equalsIgnoreCase(fireBrand)) {
                    friendly = fireBrand + " Fire TV"
                            + (cleanModel != null && !cleanModel.toUpperCase(Locale.ROOT).startsWith("AFT")
                                    ? " (" + cleanModel + ")" : "");
                } else {
                    friendly = FireTvClient.friendlyModelName(!model.isEmpty() ? model : name);
                }
                return new DiscoveryResult(host, null, friendly, mac, "firetv", fireBrand, cleanModel);
            }

            if (identity.contains("samsung")) {
                try {
                    SamsungTizenClient.DeviceInfo info = SamsungTizenClient.fetchDeviceInfo(host, 8001);
                    return new DiscoveryResult(host, null, info.name,
                            !info.wifiMac.isEmpty() ? info.wifiMac : mac, "samsung", "Samsung",
                            !info.modelName.isEmpty() ? info.modelName : cleanModel);
                } catch (Exception ignored) {
                    String samLabel = (name != null && !name.isEmpty())
                            ? name
                            : (!model.isEmpty() ? "Samsung TV (" + model + ")" : "Samsung Smart TV");
                    return new DiscoveryResult(host, null, samLabel, mac, "samsung", "Samsung", cleanModel);
                }
            }
            if (identity.contains("roku")) {
                String rokuBrand = detectedBrand != null ? detectedBrand : "Roku";
                String friendly = formatBrandFriendlyName(rokuBrand, name, cleanModel, "Roku TV");
                return new DiscoveryResult(host, null, friendly, mac, "roku", rokuBrand, cleanModel);
            }
            if (identity.contains("lg electronics") || identity.contains("webos")
                    || xml.contains("lge-com")) {
                String lgName = formatBrandFriendlyName("LG", name, cleanModel, "LG webOS TV");
                return new DiscoveryResult(host, null, lgName, mac, "lg", "LG", cleanModel);
            }
            if (identity.contains("sony") || xml.contains("schemas-sony-com:service:IRCC")) {
                String sonyName = formatBrandFriendlyName("Sony", name, cleanModel, "Sony BRAVIA");
                return new DiscoveryResult(host, null, sonyName, mac, "sony", "Sony", cleanModel);
            }

            boolean vestelService = (appUrl != null
                    && (appUrl.contains(":56791") || appUrl.contains(":56792")
                        || appUrl.contains(":56789") || appUrl.contains(":56790")
                        || appUrl.contains(":12345")))
                    || locationUri.getPort() == 56790
                    || locationUri.getPort() == 56792
                    || locationUri.getPort() == 56789
                    || locationUri.getPort() == 56791
                    || locationUri.getPort() == 12345;
            boolean vestelBrand = "JVC".equalsIgnoreCase(detectedBrand);
            if (!vestelBrand) {
                for (String brand : VESTEL_BRANDS) {
                    if (identity.contains(brand)) {
                        vestelBrand = true;
                        break;
                    }
                }
            }
            String brandLabel = detectedBrand != null ? detectedBrand : "JVC / Vestel";

            if (vestelService) {
                String resolvedUrl = (appUrl != null && !appUrl.isEmpty())
                        ? appUrl
                        : "http://" + host + ":56791/apps/";
                String friendly = formatBrandFriendlyName(detectedBrand, name, cleanModel, "Smart TV");
                return new DiscoveryResult(host, resolvedUrl, friendly, mac, "vestel", brandLabel, cleanModel);
            }

            if (vestelBrand) {
                String openVestelUrl = findOpenVestelAppUrl(host);
                if (openVestelUrl != null) {
                    String friendly = formatBrandFriendlyName(detectedBrand, name, cleanModel, "Smart TV");
                    return new DiscoveryResult(host, openVestelUrl, friendly, mac, "vestel", brandLabel, cleanModel);
                }
                // Check if this JVC / Toshiba / Bush / Hitachi / Vestel TV is actually a
                // Fire TV Edition (ADB port 5555 open, or DIAL description served on Fire OS port 8009),
                // an Android TV (port 6466 open), or a Roku TV (port 8060 open).
                boolean dialOn8009 = locationUri.getPort() == 8009
                        || (appUrl != null && appUrl.contains(":8009"));
                if (dialOn8009 || isTcpPortOpen(host, 5555, 350)) {
                    String fb = detectedBrand != null ? detectedBrand : "JVC";
                    String friendly = formatBrandFriendlyName(fb, name, cleanModel, "Fire TV");
                    return new DiscoveryResult(host, null, friendly, mac, "firetv", fb, cleanModel);
                }
                if (isTcpPortOpen(host, 6466, 350) || isTcpPortOpen(host, 6467, 350)) {
                    String fb = detectedBrand != null ? detectedBrand : "JVC";
                    String friendly = formatBrandFriendlyName(fb, name, cleanModel, "Android TV");
                    return new DiscoveryResult(host, null, friendly, mac, "androidtv", fb, cleanModel);
                }
                if (isTcpPortOpen(host, 8060, 350)) {
                    String fb = detectedBrand != null ? detectedBrand : "JVC";
                    String friendly = formatBrandFriendlyName(fb, name, cleanModel, "Roku TV");
                    return new DiscoveryResult(host, null, friendly, mac, "roku", fb, cleanModel);
                }
                // Otherwise it is a JVC / Vestel SmartCenter TV (possibly with Virtual Remote
                // not yet enabled in TV settings or using default port 56791): always include
                // it so the owner can see and connect to their JVC TV.
                String fallbackAppUrl = (appUrl != null && !appUrl.isEmpty())
                        ? appUrl
                        : "http://" + host + ":56791/apps/";
                String friendly = formatBrandFriendlyName(detectedBrand, name, cleanModel, "Smart TV");
                return new DiscoveryResult(host, fallbackAppUrl, friendly, mac, "vestel", brandLabel, cleanModel);
            }

            // Also check if another TV brand (e.g. Hisense, TCL, Philips, Panasonic, Sharp)
            // answered DIAL on port 8009 (Fire TV) or has Android TV (6466) / Fire TV (5555) open.
            if (detectedBrand != null) {
                if (locationUri.getPort() == 8009 || isTcpPortOpen(host, 5555, 350)) {
                    String friendly = formatBrandFriendlyName(detectedBrand, name, cleanModel, "Fire TV");
                    return new DiscoveryResult(host, null, friendly, mac, "firetv", detectedBrand, cleanModel);
                }
                if (isTcpPortOpen(host, 6466, 350)) {
                    String friendly = formatBrandFriendlyName(detectedBrand, name, cleanModel, "Android TV");
                    return new DiscoveryResult(host, null, friendly, mac, "androidtv", detectedBrand, cleanModel);
                }
            }
            return null;
        } catch (Exception e) {
            return null;
        }
    }

    /**
     * Detects JVC Fire TV Edition model numbers (such as UK Currys JVC LT-32CF600,
     * LT-40CF890, LT-43CF890, LT-50CF890, LT-55CF890, LT-65CF890, LT-43CF700, etc.).
     */
    static boolean isJvcFireTvModel(String raw) {
        if (raw == null || raw.isEmpty()) return false;
        String u = raw.trim().toUpperCase(Locale.ROOT);
        if (u.startsWith("LT-") && u.contains("CF")) {
            return true;
        }
        return u.contains("JVC") && u.contains("FIRE");
    }

    /** Extracts the canonical TV manufacturer/brand from UPnP/DIAL XML fields. */
    static String detectBrand(String manufacturer, String model, String friendlyName, String modelDesc) {
        String combined = (valueOrEmpty(manufacturer) + " " + valueOrEmpty(model) + " "
                + valueOrEmpty(friendlyName) + " " + valueOrEmpty(modelDesc)).toLowerCase(Locale.ROOT);
        String modelUpper = valueOrEmpty(model).trim().toUpperCase(Locale.ROOT);
        String nameUpper = valueOrEmpty(friendlyName).trim().toUpperCase(Locale.ROOT);
        if (combined.contains("jvc") || modelUpper.startsWith("LT-") || nameUpper.startsWith("LT-")) {
            return "JVC";
        }
        if (combined.contains("toshiba")) return "Toshiba";
        if (combined.contains("bush")) return "Bush";
        if (combined.contains("hitachi")) return "Hitachi";
        if (combined.contains("finlux")) return "Finlux";
        if (combined.contains("telefunken")) return "Telefunken";
        if (combined.contains("techwood")) return "Techwood";
        if (combined.contains("insignia")) return "Insignia";
        if (combined.contains("hisense")) return "Hisense";
        if (combined.contains("panasonic")) return "Panasonic";
        if (combined.contains("philips")) return "Philips";
        if (combined.contains("sharp")) return "Sharp";
        if (combined.contains("tcl")) return "TCL";
        if (combined.contains("samsung")) return "Samsung";
        if (combined.contains("lg electronics") || combined.contains("webos")) return "LG";
        if (combined.contains("sony") || combined.contains("bravia")) return "Sony";
        if (combined.contains("vestel") || combined.contains("tivo")) return "Vestel";
        if (combined.contains("roku")) return "Roku";
        if (combined.contains("amazon") || combined.contains("fire tv") || combined.contains("firetv")
                || modelUpper.startsWith("AFT")) {
            return "Amazon";
        }
        return null;
    }

    /**
     * Ensures that if we know the TV's brand (especially JVC in a shared house with
     * multiple TVs), the display name clearly includes the brand without altering
     * names that already contain it.
     */
    static String formatBrandFriendlyName(String brand, String friendlyName, String model, String fallbackSuffix) {
        String cleanName = friendlyName != null ? friendlyName.trim() : "";
        String cleanBrand = brand != null ? brand.trim() : "";
        String cleanModel = model != null ? model.trim() : "";

        if (!cleanName.isEmpty()) {
            if (cleanBrand.isEmpty()
                    || "Vestel".equalsIgnoreCase(cleanBrand)
                    || "JVC / Vestel".equalsIgnoreCase(cleanBrand)
                    || "Amazon".equalsIgnoreCase(cleanBrand)
                    || cleanName.toLowerCase(Locale.ROOT).contains(cleanBrand.toLowerCase(Locale.ROOT))) {
                return cleanName;
            }
            // If friendlyName is generic (e.g. "Smart TV", "Fire TV", "Living Room TV"),
            // prefix the brand so the user can tell which TV is the JVC / Toshiba / Bush set.
            if (cleanName.equalsIgnoreCase("Smart TV")
                    || cleanName.equalsIgnoreCase("Fire TV")
                    || cleanName.equalsIgnoreCase("Android TV")
                    || cleanName.equalsIgnoreCase("TV")) {
                return cleanBrand + " " + cleanName
                        + (!cleanModel.isEmpty() && !cleanName.contains(cleanModel) ? " (" + cleanModel + ")" : "");
            }
            return cleanBrand + " " + fallbackSuffix + " (" + cleanName + ")";
        }
        if (!cleanBrand.isEmpty() && !"JVC / Vestel".equalsIgnoreCase(cleanBrand)) {
            return cleanBrand + " " + fallbackSuffix
                    + (!cleanModel.isEmpty() ? " (" + cleanModel + ")" : "");
        }
        return !cleanModel.isEmpty() ? fallbackSuffix + " (" + cleanModel + ")" : fallbackSuffix;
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
                    String model = extractXmlTag(xml, "modelName");
                    String mfg = extractXmlTag(xml, "manufacturer");
                    String desc = extractXmlTag(xml, "modelDescription");
                    String brand = detectBrand(mfg, model, name, desc);
                    if (name == null || name.isEmpty()) name = model;
                    if (name != null && !name.isEmpty()) {
                        return formatBrandFriendlyName(brand, name, model, "Smart TV");
                    }
                }
            } catch (Exception ignored) { }
        }
        return "Smart TV (JVC / Vestel)";
    }

    /**
     * Probes DIAL/UPnP description paths on the given port (such as 8009 for
     * Amazon Fire TV / JVC Fire TV / Toshiba Fire TV Edition or 8008 for Cast / Android TV).
     */
    static DiscoveryResult probeDialPort(String host, int port) {
        String[] paths = {"/dd.xml", "/ssdp/device-desc.xml", "/upnp/dev/dd.xml", "/description.xml"};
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
                    s.connect(new InetSocketAddress(address, port), 350);
                    return "http://" + host + ":" + port + "/apps/";
                } catch (Exception ignored) {
                    // try again or next port
                }
            }
        }
        return null;
    }

    static boolean isTcpPortOpen(String host, int port) {
        return isTcpPortOpen(host, port, 600);
    }

    static boolean isTcpPortOpen(String host, int port, int timeoutMs) {
        try (Socket s = new Socket()) {
            InetAddress address = LocalNetwork.resolveLocal(host);
            s.connect(new InetSocketAddress(address, port), timeoutMs);
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    static boolean isAnyRemotePortOpen(String host) {
        if (findOpenVestelAppUrl(host) != null) {
            return true;
        }
        return isTcpPortOpen(host, 12345, 350) || isTcpPortOpen(host, LEGACY_TCP_PORT, 350);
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
        if (isTcpPortOpen(host, 12345, 350)) {
            return "http://" + host + ":12345/apps/";
        }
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
        // newer JVC / Toshiba / TiVo OS Vestel uses /apps/SmartCenter on 56789 or 12345.
        Set<String> endpoints = new LinkedHashSet<>();
        boolean prefersSmartCenter = appUrl.contains(":56789")
                || appUrl.contains(":56790")
                || appUrl.contains(":12345");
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
            endpoints.add("http://" + host + ":12345/apps/SmartCenter");
            endpoints.add("http://" + host + ":12345/apps/vr/remote");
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

        // Fallback for older MB90–MB120 JVC / Vestel Smart TVs that listen on legacy TCP port 1986
        if (!saw403 && lastStatus < 0 && host != null && !host.isEmpty()
                && sendLegacyTcpKey(host, keyCode, xml)) {
            lastError = "";
            return true;
        }

        if (saw403) {
            lastError = "TV rejected the key (HTTP 403) — on the TV enable Settings → Devices / System → Virtual Remote";
        } else if (lastStatus > 0) {
            lastError = "Vestel TV returned HTTP " + lastStatus + " — check that Virtual Remote is enabled in TV Settings";
        } else {
            lastError = "Could not reach JVC / Vestel SmartCenter at " + host
                    + " — on the TV open Settings → System → More → Virtual Remote and set it to Enabled";
        }
        return false;
    }

    private static boolean sendLegacyTcpKey(String host, int keyCode, String xml) {
        try {
            InetAddress address = LocalNetwork.resolveLocal(host);
            if (!LocalNetwork.isAllowedPort(LEGACY_TCP_PORT, address)) {
                return false;
            }
            try (Socket s = new Socket()) {
                s.connect(new InetSocketAddress(address, LEGACY_TCP_PORT), 400);
                s.setSoTimeout(600);
                OutputStream out = s.getOutputStream();
                String payload = "key=" + keyCode + "\r\n" + xml + "\r\n";
                out.write(payload.getBytes(StandardCharsets.UTF_8));
                out.flush();
                return true;
            }
        } catch (Exception e) {
            return false;
        }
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
