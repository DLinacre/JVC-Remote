package com.jvc.remote;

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
import java.util.concurrent.Executors;

/**
 * Combined network discovery for both JVC TV variants:
 *  - Android TV / Google TV via mDNS (_androidtvremote2._tcp, port 6466)
 *  - Vestel SmartCenter via SSDP/DIAL (239.255.255.250:1900)
 *
 * Devices are de-duplicated by IP address; Android TV tagging wins on conflict.
 */
final class DiscoveryManager {

    interface Callback {
        void onDevices(List<Device> devices);
    }

    static final class Device {
        public final String host;
        public final String name;     // may be null
        public final String kind;     // "androidtv" or "vestel" (or "dial" when unknown)
        public final String mac;      // may be null

        Device(String host, String name, String kind, String mac) {
            this.host = host;
            this.name = name;
            this.kind = kind;
            this.mac = mac;
        }

        String displayName() {
            return name != null ? name : host;
        }

        String kindLabel() {
            switch (kind) {
                case "androidtv": return "Android TV";
                case "vestel": return "JVC Smart TV (DIAL)";
                default: return "DIAL/SSDP";
            }
        }
    }

    private static final String SERVICE_TYPE = "_androidtvremote2._tcp";
    private static final long DISCOVERY_WINDOW_MS = 4000;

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
                if (nsd == null) {
                    return;
                }
                try {
                    nsd.resolveService(service, new NsdManager.ResolveListener() {
                        @Override
                        public void onResolveFailed(NsdServiceInfo s, int errorCode) { }

                        @Override
                        public void onServiceResolved(NsdServiceInfo s) {
                            android.net.nsd.NsdServiceInfo resolved = s;
                            android.net.InetAddress addr = resolved.getHost();
                            if (addr != null) {
                                String host = addr.getHostAddress();
                                devices.put(host, new Device(host,
                                        sanitizeName(resolved.getServiceName()),
                                        "androidtv", null));
                            }
                        }
                    });
                } catch (Exception ignored) {
                    // resolve races are common; the window will still expire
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

        Executors.newSingleThreadExecutor().execute(() -> {
            List<VestelClient.DiscoveryResult> ssdpResults = VestelClient.discover(context, 3000);
            for (VestelClient.DiscoveryResult r : ssdpResults) {
                devices.putIfAbsent(r.host,
                        new Device(r.host, r.name, "dial", r.mac));
            }

            mainHandler.postDelayed(() -> {
                stopQuietly(nsd, listenerHolder[0]);
                // classify DIAL results as vestel unless the host was also seen via mDNS
                List<Device> out = new ArrayList<>();
                for (Device d : new ArrayList<>(devices.values())) {
                    if ("dial".equals(d.kind)) {
                        out.add(new Device(d.host, d.name, "vestel", d.mac));
                    } else {
                        out.add(d);
                    }
                }
                callback.onDevices(out);
            }, DISCOVERY_WINDOW_MS);
        });
    }

    private static void stopQuietly(NsdManager nsd, NsdManager.DiscoveryListener listener) {
        if (nsd == null || listener == null) {
            return;
        }
        try {
            nsd.stopServiceDiscovery(listener);
        } catch (Exception ignored) { }
    }

    private static String sanitizeName(String raw) {
        if (raw == null) {
            return null;
        }
        String name = raw.replace('_', ' ').trim();
        return name.isEmpty() ? null : name;
    }
}
