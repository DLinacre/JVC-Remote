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
 *  - Roku: SSDP roku:ecp, verified through /query/device-info
 *  - JVC / Vestel Smart TVs: SSDP DIAL, controlled through the /vr/remote endpoint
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
        public final String kind;       // androidtv | roku | vestel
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
                case "androidtv": return "Android TV / Google TV";
                case "roku": return "Roku";
                case "vestel": return "JVC / Vestel Smart TV";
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
        Map<String, Device> devices = Collections.synchronizedMap(new LinkedHashMap<>());

        NsdManager nsd = (NsdManager) context.getSystemService(Context.NSD_SERVICE);
        NsdManager.DiscoveryListener[] listenerHolder = new NsdManager.DiscoveryListener[1];

        NsdManager.DiscoveryListener nsdListener = new NsdManager.DiscoveryListener() {
            @Override
            public void onDiscoveryStarted(String serviceType) { }

            @Override
            public void onStartDiscoveryFailed(String serviceType, int errorCode) {
                stopQuietly(nsd, listenerHolder[0]);
            }

            @Override
            public void onDiscoveryStopped(String serviceType) { }

            @Override
            public void onStopDiscoveryFailed(String serviceType, int errorCode) { }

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
                            devices.putIfAbsent(host, new Device(host, label, "androidtv",
                                    null, null, null, "Wi-Fi remote (Android TV Remote v2)",
                                    "Pairing code shown on the TV",
                                    "mDNS _androidtvremote2._tcp answered", null));
                        }
                    });
                } catch (Exception ignored) {
                    // resolve races are common; the window will expire
                }
            }

            @Override
            public void onServiceLost(NsdServiceInfo service) { }
        };
        listenerHolder[0] = nsdListener;

        if (nsd != null) {
            try {
                nsd.discoverServices(SERVICE_TYPE, NsdManager.PROTOCOL_DNS_SD, nsdListener);
            } catch (Exception ignored) {
                // proceed with SSDP only
            }
        }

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
                    devices.putIfAbsent(r.host, new Device(r.host, r.name, "vestel", r.mac,
                            "JVC / Vestel", null, "Wi-Fi remote (DIAL + vr/remote)",
                            "TV must be on the same network",
                            "SSDP DIAL description with Application-URL", r.appUrl));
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
            stopQuietly(nsd, listenerHolder[0]);
            List<Device> out = new ArrayList<>();
            synchronized (devices) {
                out.addAll(devices.values());
            }
            callback.onDevices(out);
        }, DISCOVERY_WINDOW_MS);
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
}
