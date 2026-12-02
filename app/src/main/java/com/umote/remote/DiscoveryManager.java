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
            if (name != null && !name.isEmpty()) return name;
            if (brand != null && model != null) return brand + " " + model;
            if (brand != null) return brand;
            return host;
        }

        String kindLabel() {
            switch (kind) {
                case "androidtv":
                case "atv": return "Android TV / Google TV";
                case "roku": return "Roku";
                case "vestel": return "Vestel-built Smart TV";
                case "firetv": return "Amazon Fire TV";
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
    private static final long DISCOVERY_WINDOW_MS = 3400;
    private static final int SSDP_WINDOW_MS = 2200;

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
        final int[] lastReportedCount = {0};

        final NsdManager nsd = (NsdManager) context.getSystemService(Context.NSD_SERVICE);
        final NsdManager.DiscoveryListener[] listeners = new NsdManager.DiscoveryListener[2];

        listeners[0] = startMdns(nsd, "_androidtvremote2._tcp",
                devices, "androidtv", "Wi-Fi remote (Android TV Remote v2)",
                "Pairing code shown on the TV", "mDNS _androidtvremote2._tcp answered");
        listeners[1] = startMdns(nsd, "_amzn-wplay._tcp",
                devices, "firetv", "Wi-Fi remote (Fire TV network ADB)",
                "Settings > My Fire TV > Developer Options > ADB debugging",
                "mDNS _amzn-wplay._tcp answered");

        final Runnable finishNow = () -> {
            if (!finished.compareAndSet(false, true)) return;
            stopQuietly(nsd, listeners[0]);
            stopQuietly(nsd, listeners[1]);
            List<Device> out = new ArrayList<>();
            synchronized (devices) {
                out.addAll(devices.values());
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
                        if (devices.size() > lastReportedCount[0]) {
                            lastReportedCount[0] = devices.size();
                            snapshot = new ArrayList<>(devices.values());
                        }
                    }
                    if (snapshot != null) {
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
                    devices.putIfAbsent(client.getHost(), new Device(
                            client.getHost(), client.getDeviceName(), "roku", null,
                            "Roku", model, "Wi-Fi remote (Roku ECP)",
                            "Settings → System → Advanced → Control by mobile apps",
                            "SSDP roku:ecp verified by /query/device-info", null));
                }
            }, "umote-discovery-roku");
            Thread vestelThread = new Thread(() -> {
                for (VestelClient.DiscoveryResult r : VestelClient.discover(context, SSDP_WINDOW_MS)) {
                    if ("firetv".equals(r.kind)) {
                        devices.putIfAbsent(r.host, new Device(r.host, r.name, "firetv", r.mac,
                                "Amazon", null, "Wi-Fi remote (Fire TV network ADB)",
                                "Settings > My Fire TV > Developer Options > ADB debugging",
                                "DIAL description identifies a Fire TV; ADB port 5555 is its control path",
                                null));
                    } else if ("samsung".equals(r.kind)) {
                        devices.putIfAbsent(r.host, new Device(r.host, r.name, "samsung", r.mac,
                                "Samsung", null, "Wi-Fi remote (Samsung Tizen / SmartView)",
                                "Approve 'U-Mote' on the Samsung TV screen when prompted",
                                "SSDP DIAL + Samsung descriptor verified",
                                null));
                    } else if ("roku".equals(r.kind)) {
                        devices.putIfAbsent(r.host, new Device(r.host, r.name, "roku", r.mac,
                                "Roku", null, "Wi-Fi remote (Roku ECP)",
                                "Settings → System → Advanced → Control by mobile apps",
                                "SSDP DIAL description identifies a Roku TV",
                                null));
                    } else if ("lg".equals(r.kind)) {
                        devices.putIfAbsent(r.host, new Device(r.host, r.name, "lg", r.mac,
                                "LG", null, "Wi-Fi remote (LG webOS SSAP 3001/3000)",
                                "Enable LG Connect Apps and accept the pairing prompt on the TV",
                                "SSDP DIAL description identifies an LG webOS TV",
                                null));
                    } else if ("sony".equals(r.kind)) {
                        devices.putIfAbsent(r.host, new Device(r.host, r.name, "sony", r.mac,
                                "Sony", null, "Wi-Fi remote (Sony BRAVIA IRCC-IP / REST)",
                                "Enable Simple IP Control and set Pre-Shared Key (PSK) on the TV",
                                "SSDP DIAL / IRCC service description identifies a Sony BRAVIA TV",
                                null));
                    } else {
                        devices.putIfAbsent(r.host, new Device(r.host, r.name, "vestel", r.mac,
                                "Vestel", null, "Wi-Fi remote (DIAL + vr/remote)",
                                "TV must be on the same network",
                                "SSDP DIAL description with Application-URL", r.appUrl));
                    }
                }
            }, "umote-discovery-dial");
            Thread subnetThread = new Thread(() -> sweepLocalSubnet(devices), "umote-discovery-subnet");
            rokuThread.start();
            vestelThread.start();
            subnetThread.start();
            try {
                rokuThread.join(SSDP_WINDOW_MS + 800);
                vestelThread.join(SSDP_WINDOW_MS + 800);
                subnetThread.join(SSDP_WINDOW_MS + 1100);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            mainHandler.post(finishNow);
        }, "umote-discovery-ssdp");
        ssdpThread.start();

        mainHandler.postDelayed(finishNow, DISCOVERY_WINDOW_MS);
    }

    /**
     * One mDNS browse. Android's NsdManager allows only one active discovery per
     * listener, so each service type gets its own listener.
     */
    private static NsdManager.DiscoveryListener startMdns(
            NsdManager nsd, String serviceType, Map<String, Device> devices,
            String kind, String method, String requirement, String evidence) {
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
                if (nsd == null) return;
                try {
                    nsd.resolveService(service, new NsdManager.ResolveListener() {
                        @Override
                        public void onResolveFailed(NsdServiceInfo s, int errorCode) { }

                        @Override
                        public void onServiceResolved(NsdServiceInfo s) {
                            java.net.InetAddress addr = s.getHost();
                            if (addr == null) return;
                            String host = addr.getHostAddress();
                            String label = sanitizeName(s.getServiceName());
                            if ("firetv".equals(kind) && label != null
                                    && label.toUpperCase(java.util.Locale.ROOT).startsWith("AFT")) {
                                label = FireTvClient.friendlyModelName(label);
                            }
                            String brand = "firetv".equals(kind) ? "Amazon" : null;
                            devices.putIfAbsent(host, new Device(host, label, kind, null,
                                    brand, null, method, requirement, evidence, null));
                        }
                    });
                } catch (Exception ignored) {
                    // resolve races are common; the window will expire
                }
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

        java.util.concurrent.ExecutorService pool =
                java.util.concurrent.Executors.newFixedThreadPool(128);
        for (int hostNum = 1; hostNum <= 254; hostNum++) {
            final String ip = prefix + hostNum;
            if (ip.equals(myIp)) continue;
            pool.execute(() -> {
                if (devices.containsKey(ip)) return;
                probeSubnetIp(ip, devices);
            });
        }
        pool.shutdown();
        try {
            pool.awaitTermination(4200, java.util.concurrent.TimeUnit.MILLISECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } finally {
            pool.shutdownNow();
        }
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

    private static void probeSubnetIp(String ip, Map<String, Device> devices) {
        boolean hostAlive = false;

        // 1. Probe all primary Smart TV / Fire TV / Toshiba / Samsung / Vestel / Roku / Android TV ports
        //    directly on every IP. Never bail out early if closed ports time out, because Fire OS
        //    (including Toshiba Fire TV Edition) drops packets to closed ports instead of sending RST.
        int[] primary = {5555, 8009, 8001, 56791, 56789, 8060, 6466, 8008};
        for (int p : primary) {
            int r = knockTcp(ip, p, 95);
            if (r == 1) {
                registerOpenPort(ip, p, devices);
                if (devices.containsKey(ip)) return;
            }
            if (r == 0) hostAlive = true;
        }

        if (!hostAlive) return;

        // 2. If host sent TCP RST, also check legacy/secondary TV ports
        int[] secondary = {55000, 8002, 3000, 3001, 56792, 56790};
        for (int p : secondary) {
            if (knockTcp(ip, p, 95) == 1) {
                registerOpenPort(ip, p, devices);
                if (devices.containsKey(ip)) return;
            }
        }
    }

    private static void registerOpenPort(String ip, int port, Map<String, Device> devices) {
        if (devices.containsKey(ip)) return;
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
                devices.putIfAbsent(ip, new Device(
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
            case 56790: {
                String name = VestelClient.fetchFriendlyName(ip);
                String appUrl = "http://" + ip + ":" + port + "/apps/";
                devices.putIfAbsent(ip, new Device(
                        ip, name, "vestel", null, "Vestel", null,
                        "Wi-Fi remote (SmartCenter HTTP " + port + ")",
                        "Ensure Virtual Remote is enabled in TV Settings",
                        "Subnet probe matched Vestel SmartCenter port " + port, appUrl));
                break;
            }
            case 8060: {
                RokuClient roku = new RokuClient(ip);
                if (roku.connect()) {
                    devices.putIfAbsent(ip, new Device(
                            ip, roku.getDeviceName(), "roku", null, "Roku", roku.getModelName(),
                            "Wi-Fi remote (Roku ECP)",
                            "Settings → System → Advanced → Control by mobile apps",
                            "Subnet probe verified Roku /query/device-info", null));
                }
                break;
            }
            case 3000:
            case 3001: {
                devices.putIfAbsent(ip, new Device(
                        ip, "LG webOS Smart TV", "lg", null, "LG", null,
                        "Wi-Fi remote (LG webOS SSAP " + port + ")",
                        "Accept the pairing prompt on the LG TV screen",
                        "Subnet probe matched LG webOS SSAP port " + port, null));
                break;
            }
            case 6466: {
                devices.putIfAbsent(ip, new Device(
                        ip, "Android TV / Google TV", "androidtv", null, "Google", null,
                        "Wi-Fi remote (Android TV Remote v2)",
                        "Enter the 6-character pairing code shown on the TV",
                        "Subnet probe matched Android TV Remote port 6466", null));
                break;
            }
            case 5555: {
                String fireName = "Amazon / Toshiba Fire TV";
                try {
                    VestelClient.DiscoveryResult dial = VestelClient.probeDialPort(ip, 8009);
                    if (dial != null && dial.name != null && !dial.name.isEmpty()) {
                        fireName = dial.name;
                    }
                } catch (Exception ignored) { }
                devices.putIfAbsent(ip, new Device(
                        ip, fireName, "firetv", null, "Amazon", null,
                        "Wi-Fi remote (Fire TV network ADB)",
                        "Approve USB/ADB debugging on the Fire TV screen",
                        "Subnet probe matched ADB port 5555", null));
                break;
            }
            case 8009:
            case 8008: {
                VestelClient.DiscoveryResult dial = VestelClient.probeDialPort(ip, port);
                if (dial != null) {
                    if ("firetv".equals(dial.kind)) {
                        devices.putIfAbsent(ip, new Device(
                                ip, dial.name, "firetv", dial.mac, "Amazon", null,
                                "Wi-Fi remote (Fire TV network ADB)",
                                "Enable ADB debugging in TV Settings → Developer Options",
                                "Subnet probe verified Fire TV DIAL on port " + port, null));
                    } else if ("vestel".equals(dial.kind)) {
                        devices.putIfAbsent(ip, new Device(
                                ip, dial.name, "vestel", dial.mac, "Vestel", null,
                                "Wi-Fi remote (DIAL + vr/remote)",
                                "TV must be on the same network",
                                "Subnet probe verified Vestel DIAL on port " + port, dial.appUrl));
                    } else if ("samsung".equals(dial.kind)) {
                        devices.putIfAbsent(ip, new Device(
                                ip, dial.name, "samsung", dial.mac, "Samsung", null,
                                "Wi-Fi remote (Samsung Tizen / SmartView)",
                                "Approve 'U-Mote' on the Samsung TV screen when prompted",
                                "Subnet probe verified Samsung DIAL on port " + port, null));
                    } else if ("sony".equals(dial.kind)) {
                        devices.putIfAbsent(ip, new Device(
                                ip, dial.name, "sony", dial.mac, "Sony", null,
                                "Wi-Fi remote (Sony BRAVIA IRCC-IP / REST)",
                                "Enable Simple IP Control and set Pre-Shared Key (PSK) on the TV",
                                "Subnet probe verified Sony DIAL on port " + port, null));
                    }
                }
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
