package com.umote.remote;

import android.content.Context;
import android.net.nsd.NsdManager;
import android.net.nsd.NsdServiceInfo;
import android.os.Handler;
import android.os.Looper;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Network discovery for the television families U-Mote can actually control.
 *
 *  - Android TV / Google TV: mDNS _androidtvremote2._tcp (pairing, then TLS remote)
 *  - Fire TV: mDNS _amzn-wplay._tcp + DIAL classification, controlled over the
 *    Fire TV's own network ADB service (the owner must enable ADB debugging)
 *  - Roku: SSDP roku:ecp, verified through /query/device-info
 *  - Vestel-built Smart TVs: SSDP DIAL, controlled through the /vr/remote endpoint
 *
 * Other manufacturers are deliberately not listed just because they answer
 * SSDP/DIAL: discovery must correspond to a control path that is implemented
 * and tested. Manual IP entry remains available for networks where multicast is
 * blocked. Results are de-duplicated by address, with Android TV winning.
 */
final class DiscoveryManager {

    interface Callback {
        void onDevices(List<Device> devices);
    }

    static final class Device {
        public final String host;
        public final String name;       // friendly name, may be null
        public final String kind;       // androidtv | roku | vestel | firetv
        public final String mac;        // may be null
        public final String brand;      // may be null
        public final String model;      // may be null
        public final String method;     // human-readable control method
        public final String requirement; // what the user may need to enable
        public final String evidence;   // protocol fact that produced this result
        public final String appUrl;     // Vestel DIAL application URL, may be null

        Device(String host, String name, String kind, String mac) {
            this(host, name, kind, mac, null, null, null, null, null, null);
        }

        Device(String host, String name, String kind, String mac, String brand,
               String model, String method, String requirement, String evidence,
               String appUrl) {
            this.host = host;
            this.name = name;
            this.kind = kind;
            this.mac = mac;
            this.brand = brand;
            this.model = model;
            this.method = method;
            this.requirement = requirement;
            this.evidence = evidence;
            this.appUrl = appUrl;
        }

        String displayName() {
            String baseName = (name != null && !name.trim().isEmpty()) ? name.trim() : null;
            String cleanBrand = (brand != null && !brand.trim().isEmpty()) ? brand.trim() : null;
            String cleanModel = (model != null && !model.trim().isEmpty()) ? model.trim() : null;

            boolean specificOemBrand = cleanBrand != null
                    && !"Amazon".equalsIgnoreCase(cleanBrand)
                    && !"Google".equalsIgnoreCase(cleanBrand)
                    && !"Roku".equalsIgnoreCase(cleanBrand)
                    && !"Vestel".equalsIgnoreCase(cleanBrand)
                    && !"JVC / Vestel".equalsIgnoreCase(cleanBrand);

            if (baseName != null) {
                String result = baseName;
                if (specificOemBrand
                        && !result.toLowerCase(java.util.Locale.ROOT)
                                .contains(cleanBrand.toLowerCase(java.util.Locale.ROOT))) {
                    result = cleanBrand + " \u00B7 " + result;
                }
                if (cleanModel != null
                        && !cleanModel.toUpperCase(java.util.Locale.ROOT).startsWith("AFT")
                        && !result.toLowerCase(java.util.Locale.ROOT)
                                .contains(cleanModel.toLowerCase(java.util.Locale.ROOT))) {
                    result = result + " (" + cleanModel + ")";
                }
                return result;
            }
            if (cleanBrand != null && cleanModel != null) return cleanBrand + " " + cleanModel;
            if (cleanBrand != null) return cleanBrand;
            return host;
        }

        String kindLabel() {
            boolean isJvc = (brand != null && brand.toLowerCase(java.util.Locale.ROOT).contains("jvc"))
                    || (name != null && name.toLowerCase(java.util.Locale.ROOT).contains("jvc"))
                    || (model != null && model.toUpperCase(java.util.Locale.ROOT).startsWith("LT-"));
            switch (kind) {
                case "androidtv":
                case "atv":
                    return isJvc ? "JVC Android TV" : "Android TV / Google TV";
                case "roku":
                    return isJvc ? "JVC Roku TV" : "Roku";
                case "vestel":
                    return isJvc ? "JVC Smart TV (SmartCenter)" : "JVC / Vestel Smart TV";
                case "firetv":
                    return isJvc ? "JVC Fire TV Edition" : "Amazon Fire TV";
                case "samsung": return "Samsung Smart TV (Tizen)";
                case "lg": return "LG webOS Smart TV";
                case "sony": return "Sony BRAVIA TV";
                default: return "TV";
            }
        }

        String detailLine() {
            StringBuilder text = new StringBuilder(displayName());
            text.append("  —  ").append(kindLabel());
            if (model != null && (name == null || !name.contains(model))) {
                text.append(" (").append(model).append(')');
            }
            text.append("  ·  ").append(host);
            if (method != null) text.append("  ·  ").append(method);
            return text.toString();
        }
    }

    private static final String SERVICE_TYPE = "_androidtvremote2._tcp";
    private static final long DISCOVERY_WINDOW_MS = 4500;
    private static final int SSDP_WINDOW_MS = 2500;

    private final Context context;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());

    DiscoveryManager(Context context) {
        this.context = context.getApplicationContext();
    }

    void discover(Callback callback) {
        discoverProgressive(null, callback);
    }

    void discoverProgressive(final Callback partialCallback, final Callback finalCallback) {
        if (!LocalNetwork.hasPermission()) {
            mainHandler.post(() -> {
                if (finalCallback != null) finalCallback.onDevices(Collections.emptyList());
            });
            return;
        }
        final Map<String, Device> devices = Collections.synchronizedMap(new LinkedHashMap<>());
        final java.util.concurrent.atomic.AtomicBoolean finished =
                new java.util.concurrent.atomic.AtomicBoolean(false);
        final int[] lastReportedSignature = {0};

        final NsdManager nsd = (NsdManager) context.getSystemService(Context.NSD_SERVICE);
        final NsdManager.DiscoveryListener[] listeners = new NsdManager.DiscoveryListener[2];
        final java.util.concurrent.ConcurrentLinkedQueue<PendingMdnsResolve> mdnsQueue =
                new java.util.concurrent.ConcurrentLinkedQueue<>();
        final java.util.concurrent.atomic.AtomicBoolean mdnsResolving =
                new java.util.concurrent.atomic.AtomicBoolean(false);

        listeners[0] = startMdns(nsd, "_androidtvremote2._tcp",
                devices, mdnsQueue, mdnsResolving,
                "androidtv", "Wi-Fi remote (Android TV Remote v2)",
                "Pairing code shown on the TV", "mDNS _androidtvremote2._tcp answered");
        listeners[1] = startMdns(nsd, "_amzn-wplay._tcp",
                devices, mdnsQueue, mdnsResolving,
                "firetv", "Wi-Fi remote (Fire TV network ADB)",
                "Settings > My Fire TV > Developer Options > ADB debugging",
                "mDNS _amzn-wplay._tcp answered");

        final Runnable finishNow = () -> {
            if (!finished.compareAndSet(false, true)) return;
            stopQuietly(nsd, listeners[0]);
            stopQuietly(nsd, listeners[1]);
            List<Device> out;
            synchronized (devices) {
                out = filterDevices(devices.values());
            }
            if (finalCallback != null) {
                finalCallback.onDevices(out);
            }
        };

        if (partialCallback != null) {
            final Runnable progressTick = new Runnable() {
                @Override
                public void run() {
                    if (finished.get()) return;
                    List<Device> snapshot = null;
                    synchronized (devices) {
                        int sig = devicesSnapshotSignature(devices.values());
                        if (sig != lastReportedSignature[0] && !devices.isEmpty()) {
                            lastReportedSignature[0] = sig;
                            snapshot = filterDevices(devices.values());
                        }
                    }
                    if (snapshot != null && !snapshot.isEmpty()) {
                        partialCallback.onDevices(snapshot);
                    }
                    if (!finished.get()) {
                        mainHandler.postDelayed(this, 450L);
                    }
                }
            };
            mainHandler.postDelayed(progressTick, 450L);
        }

        // Two independent SSDP sweeps + subnet probe, run in parallel so discovery stays quick.
        Thread ssdpThread = new Thread(() -> {
            Thread rokuThread = new Thread(() -> {
                for (RokuClient client : RokuClient.discover(SSDP_WINDOW_MS)) {
                    String model = client.getModelName();
                    String vendor = client.getVendorName();
                    String brand = (vendor != null && !vendor.isEmpty()) ? vendor : "Roku";
                    mergeDevice(devices, new Device(
                            client.getHost(), client.getDisplayTitle(), "roku",
                            client.getMacAddress(),
                            brand, model, "Wi-Fi remote (Roku ECP)",
                            "Settings → System → Advanced → Control by mobile apps",
                            "SSDP roku:ecp verified by /query/device-info", null));
                }
            }, "umote-discovery-roku");
            Thread vestelThread = new Thread(() -> {
                for (VestelClient.DiscoveryResult r : VestelClient.discover(context, SSDP_WINDOW_MS)) {
                    registerDialDiscoveryResult(r, devices);
                }
            }, "umote-discovery-dial");
            Thread subnetThread = new Thread(() -> sweepLocalSubnet(devices), "umote-discovery-subnet");
            rokuThread.start();
            vestelThread.start();
            subnetThread.start();
            try {
                rokuThread.join(SSDP_WINDOW_MS + 900);
                vestelThread.join(SSDP_WINDOW_MS + 1200);
                subnetThread.join(DISCOVERY_WINDOW_MS - 200);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            mainHandler.post(finishNow);
        }, "umote-discovery-ssdp");
        ssdpThread.start();

        mainHandler.postDelayed(finishNow, DISCOVERY_WINDOW_MS);
    }

    private static int devicesSnapshotSignature(java.util.Collection<Device> list) {
        int h = 1;
        for (Device d : list) {
            h = 31 * h + (d.host != null ? d.host.hashCode() : 0);
            h = 31 * h + (d.displayName() != null ? d.displayName().hashCode() : 0);
            h = 31 * h + (d.kind != null ? d.kind.hashCode() : 0);
        }
        return h;
    }

    private static void registerDialDiscoveryResult(
            VestelClient.DiscoveryResult r, Map<String, Device> devices) {
        if (r == null || r.host == null) return;
        if ("firetv".equals(r.kind)) {
            boolean adbOpen = knockTcp(r.host, 5555, 250) == 1;
            String brand = r.brand != null ? r.brand : "Amazon";
            boolean isJvcOrOem = "JVC".equalsIgnoreCase(brand)
                    || "Toshiba".equalsIgnoreCase(brand)
                    || "Bush".equalsIgnoreCase(brand);
            String req = adbOpen
                    ? "Tap to connect and select 'Always allow' on the TV screen"
                    : (isJvcOrOem
                            ? "ADB is off — tap for 30-sec steps (Settings > Device & Software > About)"
                            : "ADB is off — tap for 30-sec steps (Settings > My Fire TV > Developer Options)");
            mergeDevice(devices, new Device(r.host, r.name, "firetv", r.mac,
                    brand, r.model,
                    adbOpen ? "Wi-Fi remote (Fire TV ADB Ready \u2713)" : "Wi-Fi remote (Fire TV network ADB)",
                    req,
                    adbOpen ? "ADB port 5555 verified open" : "DIAL description identifies a Fire TV",
                    null));
        } else if ("androidtv".equals(r.kind)) {
            String brand = r.brand != null ? r.brand : "Google";
            mergeDevice(devices, new Device(r.host, r.name, "androidtv", r.mac,
                    brand, r.model, "Wi-Fi remote (Android TV Remote v2)",
                    "Enter the 6-character pairing code shown on the TV",
                    "SSDP DIAL + Android TV Remote port 6466 verified",
                    null));
        } else if ("samsung".equals(r.kind)) {
            mergeDevice(devices, new Device(r.host, r.name, "samsung", r.mac,
                    "Samsung", r.model, "Wi-Fi remote (Samsung Tizen / SmartView)",
                    "Approve 'U-Mote' on the Samsung TV screen when prompted",
                    "SSDP DIAL + Samsung descriptor verified",
                    null));
        } else if ("roku".equals(r.kind)) {
            String brand = r.brand != null ? r.brand : "Roku";
            mergeDevice(devices, new Device(r.host, r.name, "roku", r.mac,
                    brand, r.model, "Wi-Fi remote (Roku ECP)",
                    "Settings → System → Advanced → Control by mobile apps",
                    "SSDP DIAL description identifies a Roku TV",
                    null));
        } else if ("lg".equals(r.kind)) {
            mergeDevice(devices, new Device(r.host, r.name, "lg", r.mac,
                    "LG", r.model, "Wi-Fi remote (LG webOS SSAP 3001/3000)",
                    "Enable LG Connect Apps and accept the pairing prompt on the TV",
                    "SSDP DIAL description identifies an LG webOS TV",
                    null));
        } else if ("sony".equals(r.kind)) {
            mergeDevice(devices, new Device(r.host, r.name, "sony", r.mac,
                    "Sony", r.model, "Wi-Fi remote (Sony BRAVIA IRCC-IP / REST)",
                    "Enable Simple IP Control and set Pre-Shared Key (PSK) on the TV",
                    "SSDP DIAL / IRCC service description identifies a Sony BRAVIA TV",
                    null));
        } else {
            String brand = r.brand != null ? r.brand : "JVC / Vestel";
            mergeDevice(devices, new Device(r.host, r.name, "vestel", r.mac,
                    brand, r.model, "Wi-Fi remote (SmartCenter DIAL + vr/remote)",
                    "Ensure Virtual Remote is enabled in TV Settings (Settings → System → More)",
                    "SSDP DIAL description with Application-URL", r.appUrl));
        }
    }

    /**
     * Merges a newly discovered candidate into the device map so that fast generic
     * subnet port probes ("Android TV / Google TV", "Amazon / Toshiba Fire TV")
     * never block richer brand/model/friendlyName metadata from SSDP/DIAL or mDNS.
     */
    static void mergeDevice(Map<String, Device> devices, Device candidate) {
        if (candidate == null || candidate.host == null) return;
        synchronized (devices) {
            Device existing = devices.get(candidate.host);
            if (existing == null) {
                devices.put(candidate.host, candidate);
                return;
            }
            String bestName = chooseBetterName(existing.name, candidate.name);
            String bestBrand = chooseBetterBrand(existing.brand, candidate.brand);
            String bestModel = (existing.model != null && !existing.model.isEmpty())
                    ? existing.model : candidate.model;
            String bestMac = (existing.mac != null && !existing.mac.isEmpty())
                    ? existing.mac : candidate.mac;
            String bestAppUrl = (existing.appUrl != null && !existing.appUrl.isEmpty())
                    ? existing.appUrl : candidate.appUrl;

            // Prefer concrete active control protocols if one was generic
            String bestKind = existing.kind;
            String bestMethod = existing.method;
            String bestReq = existing.requirement;
            String bestEvidence = existing.evidence;
            if ("vestel".equals(existing.kind)
                    && ("firetv".equals(candidate.kind)
                        || "androidtv".equals(candidate.kind)
                        || "roku".equals(candidate.kind))
                    && existing.appUrl != null && existing.appUrl.endsWith(":56791/apps/")
                    && (candidate.evidence != null && candidate.evidence.contains("port"))) {
                bestKind = candidate.kind;
                bestMethod = candidate.method;
                bestReq = candidate.requirement;
                bestEvidence = candidate.evidence;
            } else if (candidate.method != null && candidate.method.contains("\u2713")) {
                bestMethod = candidate.method;
                bestReq = candidate.requirement;
                bestEvidence = candidate.evidence;
            }

            devices.put(candidate.host, new Device(
                    candidate.host, bestName, bestKind, bestMac,
                    bestBrand, bestModel, bestMethod, bestReq, bestEvidence, bestAppUrl));
        }
    }

    private static String chooseBetterName(String a, String b) {
        if (a == null || a.trim().isEmpty()) return b;
        if (b == null || b.trim().isEmpty()) return a;
        boolean aGeneric = isGenericDeviceName(a);
        boolean bGeneric = isGenericDeviceName(b);
        if (aGeneric && !bGeneric) return b;
        if (!aGeneric && bGeneric) return a;
        // Prefer the name that explicitly mentions JVC or a specific model
        if (!a.toLowerCase(java.util.Locale.ROOT).contains("jvc")
                && b.toLowerCase(java.util.Locale.ROOT).contains("jvc")) {
            return b;
        }
        return b.length() > a.length() ? b : a;
    }

    private static String chooseBetterBrand(String a, String b) {
        if (a == null || a.trim().isEmpty()) return b;
        if (b == null || b.trim().isEmpty()) return a;
        boolean aGeneric = "Amazon".equalsIgnoreCase(a)
                || "Google".equalsIgnoreCase(a)
                || "Vestel".equalsIgnoreCase(a)
                || "JVC / Vestel".equalsIgnoreCase(a)
                || "Roku".equalsIgnoreCase(a);
        boolean bGeneric = "Amazon".equalsIgnoreCase(b)
                || "Google".equalsIgnoreCase(b)
                || "Vestel".equalsIgnoreCase(b)
                || "JVC / Vestel".equalsIgnoreCase(b)
                || "Roku".equalsIgnoreCase(b);
        if (aGeneric && !bGeneric) return b;
        return a;
    }

    private static boolean isGenericDeviceName(String name) {
        if (name == null) return true;
        String n = name.trim().toLowerCase(java.util.Locale.ROOT);
        return n.isEmpty()
                || n.equals("android tv / google tv")
                || n.equals("android tv")
                || n.equals("google tv")
                || n.equals("amazon / toshiba fire tv")
                || n.equals("amazon / jvc / toshiba fire tv")
                || n.equals("amazon fire tv")
                || n.equals("fire tv")
                || n.equals("smart tv (jvc / vestel)")
                || n.equals("vestel-built smart tv")
                || n.equals("smart tv")
                || n.equals("roku")
                || n.equals("roku tv")
                || n.startsWith("amzn.dmgr:");
    }

    private static final class PendingMdnsResolve {
        final NsdServiceInfo service;
        final String kind;
        final String method;
        final String requirement;
        final String evidence;
        int attempts;

        PendingMdnsResolve(NsdServiceInfo service, String kind, String method,
                           String requirement, String evidence) {
            this.service = service;
            this.kind = kind;
            this.method = method;
            this.requirement = requirement;
            this.evidence = evidence;
        }
    }

    /**
     * One mDNS browse. Android's NsdManager allows only one active discovery per
     * listener, and only one active resolveService() call at a time across the
     * NsdManager instance. In a shared house with multiple TVs answering mDNS
     * simultaneously, we queue resolveService() calls sequentially so none are
     * dropped with FAILURE_ALREADY_ACTIVE (errorCode 3).
     */
    private static NsdManager.DiscoveryListener startMdns(
            final NsdManager nsd, String serviceType, final Map<String, Device> devices,
            final java.util.concurrent.ConcurrentLinkedQueue<PendingMdnsResolve> queue,
            final java.util.concurrent.atomic.AtomicBoolean resolving,
            final String kind, final String method, final String requirement, final String evidence) {
        NsdManager.DiscoveryListener[] holder = new NsdManager.DiscoveryListener[1];
        NsdManager.DiscoveryListener listener = new NsdManager.DiscoveryListener() {
            @Override
            public void onDiscoveryStarted(String type) { }

            @Override
            public void onStartDiscoveryFailed(String type, int errorCode) {
                stopQuietly(nsd, holder[0]);
            }

            @Override
            public void onDiscoveryStopped(String type) { }

            @Override
            public void onStopDiscoveryFailed(String type, int errorCode) { }

            @Override
            public void onServiceFound(NsdServiceInfo service) {
                if (nsd == null || service == null) return;
                queue.add(new PendingMdnsResolve(service, kind, method, requirement, evidence));
                drainMdnsQueue(nsd, devices, queue, resolving);
            }

            @Override
            public void onServiceLost(NsdServiceInfo service) { }
        };
        holder[0] = listener;
        if (nsd != null) {
            try {
                nsd.discoverServices(serviceType, NsdManager.PROTOCOL_DNS_SD, listener);
            } catch (Exception ignored) {
                // proceed with SSDP and the other service type
            }
        }
        return listener;
    }

    private static void drainMdnsQueue(
            final NsdManager nsd,
            final Map<String, Device> devices,
            final java.util.concurrent.ConcurrentLinkedQueue<PendingMdnsResolve> queue,
            final java.util.concurrent.atomic.AtomicBoolean resolving) {
        if (nsd == null) return;
        if (!resolving.compareAndSet(false, true)) return;
        final PendingMdnsResolve next = queue.poll();
        if (next == null) {
            resolving.set(false);
            return;
        }
        try {
            nsd.resolveService(next.service, new NsdManager.ResolveListener() {
                @Override
                public void onResolveFailed(NsdServiceInfo s, int errorCode) {
                    if (errorCode == NsdManager.FAILURE_ALREADY_ACTIVE && next.attempts < 3) {
                        next.attempts++;
                        queue.add(next);
                    }
                    resolving.set(false);
                    drainMdnsQueue(nsd, devices, queue, resolving);
                }

                @Override
                public void onServiceResolved(NsdServiceInfo s) {
                    try {
                        java.net.InetAddress addr = s.getHost();
                        if (addr != null) {
                            final String host = addr.getHostAddress();
                            String label = sanitizeName(s.getServiceName());
                            if ("firetv".equals(next.kind) && label != null
                                    && label.toUpperCase(java.util.Locale.ROOT).startsWith("AFT")) {
                                label = FireTvClient.friendlyModelName(label);
                            }
                            String brand = "firetv".equals(next.kind) ? "Amazon" : null;
                            if (label != null && label.toLowerCase(java.util.Locale.ROOT).contains("jvc")) {
                                brand = "JVC";
                            }
                            mergeDevice(devices, new Device(host, label, next.kind, null,
                                    brand, null, next.method, next.requirement, next.evidence, null));
                            // Enrich in background from DIAL :8009 / :8008 so a JVC Fire TV or
                            // JVC Android TV gets its real manufacturer, model, and friendlyName.
                            new Thread(() -> enrichDeviceFromDial(host, devices),
                                    "umote-mdns-enrich").start();
                        }
                    } finally {
                        resolving.set(false);
                        drainMdnsQueue(nsd, devices, queue, resolving);
                    }
                }
            });
        } catch (Exception e) {
            resolving.set(false);
            drainMdnsQueue(nsd, devices, queue, resolving);
        }
    }

    private static void enrichDeviceFromDial(String host, Map<String, Device> devices) {
        int[] dialPorts = {8009, 8008, 56790, 12345};
        for (int p : dialPorts) {
            if (knockTcp(host, p, 250) == 1) {
                VestelClient.DiscoveryResult dial = VestelClient.probeDialPort(host, p);
                if (dial != null) {
                    registerDialDiscoveryResult(dial, devices);
                    return;
                }
            }
        }
    }

    private static void stopQuietly(NsdManager nsd, NsdManager.DiscoveryListener listener) {
        if (nsd == null || listener == null) return;
        try {
            nsd.stopServiceDiscovery(listener);
        } catch (Exception ignored) { }
    }

    private static String sanitizeName(String raw) {
        if (raw == null) return null;
        String name = raw.replace('_', ' ').trim();
        return name.isEmpty() ? null : name;
    }

    /**
     * Unicast TCP /24 subnet sweep so Smart TVs on the LAN (including upstairs TVs
     * behind mesh nodes, Wi-Fi extenders, or band-isolated routers that drop SSDP/mDNS
     * multicast) are reliably discovered.
     */
    private static void sweepLocalSubnet(final Map<String, Device> devices) {
        if (!LocalNetwork.hasPermission()) return;
        List<String> localIps = localIpv4Addresses();
        if (localIps.isEmpty()) return;
        String myIp = localIps.get(0);
        int lastDot = myIp.lastIndexOf('.');
        if (lastDot <= 0) return;
        final String prefix = myIp.substring(0, lastDot + 1);

        // Prioritize IPs already present in the kernel ARP cache (if readable) first,
        // followed by the rest of the /24 subnet.
        java.util.LinkedHashSet<String> orderedIps = new java.util.LinkedHashSet<>();
        for (String arpIp : readArpTableIps(prefix)) {
            if (!arpIp.equals(myIp)) {
                orderedIps.add(arpIp);
            }
        }
        for (int hostNum = 1; hostNum <= 254; hostNum++) {
            String ip = prefix + hostNum;
            if (!ip.equals(myIp)) {
                orderedIps.add(ip);
            }
        }

        java.util.concurrent.ExecutorService pool =
                java.util.concurrent.Executors.newFixedThreadPool(64);
        for (final String ip : orderedIps) {
            pool.execute(() -> probeSubnetIp(ip, devices));
        }
        pool.shutdown();
        try {
            pool.awaitTermination(4000, java.util.concurrent.TimeUnit.MILLISECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } finally {
            pool.shutdownNow();
        }
    }

    private static List<String> readArpTableIps(String subnetPrefix) {
        List<String> ips = new ArrayList<>();
        java.io.File arpFile = new java.io.File("/proc/net/arp");
        if (!arpFile.isFile() || !arpFile.canRead()) return ips;
        try (java.io.BufferedReader br = new java.io.BufferedReader(new java.io.FileReader(arpFile))) {
            String line;
            while ((line = br.readLine()) != null) {
                String trimmed = line.trim();
                if (trimmed.isEmpty() || trimmed.startsWith("IP ")) continue;
                int space = trimmed.indexOf(' ');
                if (space > 0) {
                    String ip = trimmed.substring(0, space).trim();
                    if (ip.startsWith(subnetPrefix)) {
                        ips.add(ip);
                    }
                }
            }
        } catch (Exception ignored) { }
        return ips;
    }

    /**
     * Returns 1 if port is open, 0 if host is alive (sent TCP RST), -1 on timeout/unreachable.
     */
    private static int knockTcp(String ip, int port, int timeoutMs) {
        try (java.net.Socket s = new java.net.Socket()) {
            s.connect(new java.net.InetSocketAddress(ip, port), timeoutMs);
            return 1;
        } catch (java.net.ConnectException e) {
            // Connection refused (TCP RST): proves a live device is at this IP!
            return 0;
        } catch (Exception e) {
            return -1;
        }
    }

    /**
     * Filters discovered entries using actual protocol and device-description evidence,
     * never IP-address suffixes. Preserves all genuine TVs and Fire TVs (including
     * Fire TVs where ADB port 5555 has not been enabled yet).
     */
    static List<Device> filterDevices(java.util.Collection<Device> raw) {
        List<Device> out = new ArrayList<>();
        if (raw == null) return out;
        for (Device d : raw) {
            if (d == null || d.host == null || d.host.trim().isEmpty()) {
                continue;
            }
            if (isNonTvEvidence(d)) {
                continue;
            }
            out.add(d);
        }
        return out;
    }

    static boolean isNonTvEvidence(Device d) {
        if (d == null) return true;
        String combined = ((d.name != null ? d.name : "") + " "
                + (d.brand != null ? d.brand : "") + " "
                + (d.model != null ? d.model : "") + " "
                + (d.evidence != null ? d.evidence : "")).toLowerCase( java.util.Locale.ROOT);
        return combined.contains("chromecast")
                || combined.contains("eureka")
                || combined.contains("google home")
                || combined.contains("nest mini")
                || combined.contains("nest audio")
                || combined.contains("echo dot")
                || combined.contains("echo studio");
    }

    private static void probeSubnetIp(String ip, Map<String, Device> devices) {
        boolean hostAlive = false;

        // 1. Probe primary Smart TV / Fire TV / JVC / Toshiba / Samsung / Vestel / Roku / Android TV ports.
        //    170ms timeout handles shared-house Wi-Fi congestion and 100ms DTIM power-save intervals.
        int[] primary = {5555, 8001, 56791, 56789, 56790, 8060, 6466};
        for (int p : primary) {
            int r = knockTcp(ip, p, 170);
            if (r == 1) {
                registerOpenPort(ip, p, devices);
                if (devices.containsKey(ip)) return;
            }
            if (r == 0) hostAlive = true;
        }

        if (!hostAlive) return;

        // 2. If host sent TCP RST (alive on LAN), check secondary TV control & verified DIAL description ports.
        //    Ports 8009 and 12345 are verified via XML description (Chromecast/speakers return null).
        int[] secondary = {55000, 8002, 3000, 3001, 56792, 12345, 6467, 8009, 1986};
        for (int p : secondary) {
            if (knockTcp(ip, p, 170) == 1) {
                registerOpenPort(ip, p, devices);
                if (devices.containsKey(ip)) return;
            }
        }
    }

    private static void registerOpenPort(String ip, int port, Map<String, Device> devices) {
        switch (port) {
            case 8001:
            case 8002:
            case 55000: {
                String name = "Samsung Smart TV";
                String model = null;
                String mac = null;
                try {
                    SamsungTizenClient.DeviceInfo info = SamsungTizenClient.fetchDeviceInfo(ip, 8001);
                    if (info.name != null && !info.name.isEmpty()) name = info.name;
                    if (info.modelName != null && !info.modelName.isEmpty()) model = info.modelName;
                    if (info.wifiMac != null && !info.wifiMac.isEmpty()) mac = info.wifiMac;
                } catch (Exception ignored) { }
                mergeDevice(devices, new Device(
                        ip, name, "samsung", mac, "Samsung", model,
                        port == 55000
                                ? "Wi-Fi remote (Samsung Legacy TCP 55000)"
                                : "Wi-Fi remote (Samsung Tizen SmartView)",
                        "Approve 'U-Mote' on the Samsung TV screen when prompted",
                        "Subnet probe matched Samsung remote port " + port, null));
                break;
            }
            case 56791:
            case 56789:
            case 56792:
            case 56790:
            case 1986: {
                VestelClient.DiscoveryResult dial = null;
                int[] descPorts = {56790, 56792, 56789, 56791, 12345};
                for (int dp : descPorts) {
                    dial = VestelClient.probeDialPort(ip, dp);
                    if (dial != null) break;
                }
                String name = (dial != null && dial.name != null && !dial.name.isEmpty())
                        ? dial.name : VestelClient.fetchFriendlyName(ip);
                String brand = (dial != null && dial.brand != null) ? dial.brand : "JVC / Vestel";
                String model = (dial != null) ? dial.model : null;
                String mac = (dial != null) ? dial.mac : null;
                int appPort = (port == 1986) ? 56791 : port;
                String appUrl = "http://" + ip + ":" + appPort + "/apps/";
                mergeDevice(devices, new Device(
                        ip, name, "vestel", mac, brand, model,
                        "Wi-Fi remote (SmartCenter HTTP " + port + ")",
                        "Ensure Virtual Remote is enabled in TV Settings (Settings → System → More)",
                        "Subnet probe matched JVC / Vestel SmartCenter port " + port, appUrl));
                break;
            }
            case 12345:
            case 8009: {
                // Only register 8009 / 12345 when the XML description proves a supported TV
                // (JVC Fire TV Edition, Amazon/Toshiba Fire TV, or JVC/Vestel Smart TV).
                // Chromecasts and smart speakers return null in probeDialPort.
                VestelClient.DiscoveryResult dial = VestelClient.probeDialPort(ip, port);
                if (dial != null) {
                    registerDialDiscoveryResult(dial, devices);
                }
                break;
            }
            case 8060: {
                RokuClient roku = new RokuClient(ip);
                if (roku.connect()) {
                    String vendor = roku.getVendorName();
                    String brand = (vendor != null && !vendor.isEmpty()) ? vendor : "Roku";
                    mergeDevice(devices, new Device(
                            ip, roku.getDisplayTitle(), "roku", roku.getMacAddress(),
                            brand, roku.getModelName(),
                            "Wi-Fi remote (Roku ECP)",
                            "Settings → System → Advanced → Control by mobile apps",
                            "Subnet probe verified Roku /query/device-info", null));
                }
                break;
            }
            case 3000:
            case 3001: {
                mergeDevice(devices, new Device(
                        ip, "LG webOS Smart TV", "lg", null, "LG", null,
                        "Wi-Fi remote (LG webOS SSAP " + port + ")",
                        "Accept the pairing prompt on the LG TV screen",
                        "Subnet probe matched LG webOS SSAP port " + port, null));
                break;
            }
            case 6466:
            case 6467: {
                String atvName = "Android TV / Google TV";
                String atvBrand = "Google";
                String atvModel = null;
                String atvMac = null;
                try {
                    VestelClient.DiscoveryResult dial = VestelClient.probeDialPort(ip, 8008);
                    if (dial == null) {
                        dial = VestelClient.probeDialPort(ip, 8009);
                    }
                    if (dial != null) {
                        if (dial.name != null && !dial.name.isEmpty()) atvName = dial.name;
                        if (dial.brand != null && !dial.brand.isEmpty()) atvBrand = dial.brand;
                        if (dial.model != null && !dial.model.isEmpty()) atvModel = dial.model;
                        if (dial.mac != null && !dial.mac.isEmpty()) atvMac = dial.mac;
                    }
                } catch (Exception ignored) { }
                mergeDevice(devices, new Device(
                        ip, atvName, "androidtv", atvMac, atvBrand, atvModel,
                        "Wi-Fi remote (Android TV Remote v2)",
                        "Enter the 6-character pairing code shown on the TV",
                        "Subnet probe matched Android TV Remote port " + port, null));
                break;
            }
            case 5555: {
                Device existing = devices.get(ip);
                String fireName = (existing != null && existing.name != null && !existing.name.isEmpty())
                        ? existing.name
                        : "Amazon / JVC / Toshiba Fire TV";
                String fireBrand = (existing != null && existing.brand != null && !existing.brand.isEmpty())
                        ? existing.brand : "Amazon";
                String fireModel = (existing != null) ? existing.model : null;
                String fireMac = (existing != null) ? existing.mac : null;
                try {
                    VestelClient.DiscoveryResult dial = VestelClient.probeDialPort(ip, 8009);
                    if (dial == null) {
                        dial = VestelClient.probeDialPort(ip, 8008);
                    }
                    if (dial != null) {
                        if (dial.name != null && !dial.name.isEmpty()) fireName = dial.name;
                        if (dial.brand != null && !dial.brand.isEmpty()) fireBrand = dial.brand;
                        if (dial.model != null && !dial.model.isEmpty()) fireModel = dial.model;
                        if (dial.mac != null && !dial.mac.isEmpty()) fireMac = dial.mac;
                    }
                } catch (Exception ignored) { }
                mergeDevice(devices, new Device(
                        ip, fireName, "firetv", fireMac, fireBrand, fireModel,
                        "Wi-Fi remote (Fire TV ADB Ready \u2713)",
                        "Approve USB/ADB debugging on the Fire TV screen",
                        "Subnet probe matched ADB port 5555", null));
                break;
            }
            default:
                break;
        }
    }

    static List<String> localIpv4Addresses() {
        List<String> out = new ArrayList<>();
        try {
            java.util.Enumeration<java.net.NetworkInterface> nifs =
                    java.net.NetworkInterface.getNetworkInterfaces();
            while (nifs != null && nifs.hasMoreElements()) {
                java.net.NetworkInterface nif = nifs.nextElement();
                if (!nif.isUp() || nif.isLoopback()) continue;
                java.util.Enumeration<java.net.InetAddress> addrs = nif.getInetAddresses();
                while (addrs.hasMoreElements()) {
                    java.net.InetAddress a = addrs.nextElement();
                    if (a instanceof java.net.Inet4Address && a.isSiteLocalAddress()) {
                        out.add(a.getHostAddress());
                    }
                }
            }
        } catch (Exception ignored) { }
        return out;
    }
}
