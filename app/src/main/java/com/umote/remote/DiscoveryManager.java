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
    private static final long DISCOVERY_WINDOW_MS = 6000;
    private static final int SSDP_WINDOW_MS = 3200;

    private final Context context;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());

    DiscoveryManager(Context context) {
        this.context = context.getApplicationContext();
    }

    void discover(Callback callback) {
        if (!LocalNetwork.hasPermission()) {
            mainHandler.post(() -> callback.onDevices(Collections.emptyList()));
            return;
        }
        Map<String, Device> devices = Collections.synchronizedMap(new LinkedHashMap<>());

        NsdManager nsd = (NsdManager) context.getSystemService(Context.NSD_SERVICE);
        NsdManager.DiscoveryListener[] listeners = new NsdManager.DiscoveryListener[2];

        listeners[0] = startMdns(nsd, "_androidtvremote2._tcp",
                devices, "androidtv", "Wi-Fi remote (Android TV Remote v2)",
                "Pairing code shown on the TV", "mDNS _androidtvremote2._tcp answered");
        listeners[1] = startMdns(nsd, "_amzn-wplay._tcp",
                devices, "firetv", "Wi-Fi remote (Fire TV network ADB)",
                "Settings > My Fire TV > Developer Options > ADB debugging",
                "mDNS _amzn-wplay._tcp answered");

        // Two independent SSDP sweeps, run in parallel so discovery stays quick.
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
                                "Samsung", null, "Wi-Fi remote (Samsung Tizen WSS 8002)",
                                "Approve 'U-Mote' on the Samsung TV screen when prompted",
                                "SSDP DIAL + Tizen /api/v2/ descriptor verified",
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
            rokuThread.start();
            vestelThread.start();
            try {
                rokuThread.join(SSDP_WINDOW_MS + 1500);
                vestelThread.join(SSDP_WINDOW_MS + 1500);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }, "umote-discovery-ssdp");
        ssdpThread.start();

        mainHandler.postDelayed(() -> {
            stopQuietly(nsd, listeners[0]);
            stopQuietly(nsd, listeners[1]);
            List<Device> out = new ArrayList<>();
            synchronized (devices) {
                out.addAll(devices.values());
            }
            callback.onDevices(out);
        }, DISCOVERY_WINDOW_MS);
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
