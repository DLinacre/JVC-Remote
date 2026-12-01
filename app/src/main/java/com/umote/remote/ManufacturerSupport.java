package com.umote.remote;

import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Canonical capability definitions for every supported network controller and
 * factual support records for investigated television manufacturers.
 *
 * U-Mote never claims compatibility with a proprietary network protocol unless
 * a documented, verifiable local protocol implementation exists.
 */
public final class ManufacturerSupport {

    public enum SupportStatus {
        SUPPORTED_NETWORK,
        PLATFORM_DEPENDENT,
        IR_ONLY_UNSUPPORTED_NATIVE_NETWORK
    }

    public static final class ManufacturerEntry {
        public final String id;
        public final String manufacturer;
        public final SupportStatus status;
        public final List<String> supportedProtocols;
        public final String notes;

        public ManufacturerEntry(
                String id,
                String manufacturer,
                SupportStatus status,
                List<String> supportedProtocols,
                String notes) {
            this.id = id;
            this.manufacturer = manufacturer;
            this.status = status;
            this.supportedProtocols = Collections.unmodifiableList(supportedProtocols);
            this.notes = notes;
        }
    }

    private static final List<String> COMMON_STREAMING_APPS = Collections.unmodifiableList(
            Arrays.asList("netflix", "youtube", "stremio", "smarttube", "prime"));

    private static final Map<String, ManufacturerEntry> ENTRIES;

    static {
        Map<String, ManufacturerEntry> map = new LinkedHashMap<>();
        put(map, new ManufacturerEntry(
                "google_android_tv",
                "Android TV / Google TV",
                SupportStatus.SUPPORTED_NETWORK,
                 Arrays.asList("atv", "ir"),
                "Supported over Android TV Remote v2 (TLS port 6466/6467 with Keystore-protected client certificate and pinned server cert)."));
        put(map, new ManufacturerEntry(
                "roku",
                "Roku / Roku TV",
                SupportStatus.SUPPORTED_NETWORK,
                Arrays.asList("roku", "ir"),
                "Supported over Roku External Control Protocol (HTTP port 8060, SSDP ST roku:ecp)."));
        put(map, new ManufacturerEntry(
                "vestel",
                "Vestel SmartCenter (JVC, Bush, Finlux, Hitachi, Toshiba, Telefunken, Techwood)",
                SupportStatus.SUPPORTED_NETWORK,
                Arrays.asList("vestel", "ir"),
                "Supported over Vestel DIAL VirtualRemote XML (port 56791/56792)."));
        put(map, new ManufacturerEntry(
                "amazon_fire_tv",
                "Amazon Fire TV / Fire TV Edition",
                SupportStatus.SUPPORTED_NETWORK,
                Arrays.asList("firetv", "ir"),
                "Supported over authenticated ADB TCP port 5555 with Keystore-protected RSA-2048 key."));
        put(map, new ManufacturerEntry(
                "samsung_tizen",
                "Samsung (Tizen 2016+)",
                SupportStatus.SUPPORTED_NETWORK,
                Arrays.asList("samsung", "ir"),
                "Supported over Samsung SmartView WebSocket API (/api/v2/channels/samsung.remote.control on WSS port 8002 with pinned TLS certificate and persistent Keystore-encrypted token, or legacy WS port 8001). Pre-2016 port-55000 sets are unsupported on network and use IR."));
        put(map, new ManufacturerEntry(
                "lg_webos",
                "LG (webOS)",
                SupportStatus.SUPPORTED_NETWORK,
                Arrays.asList("lg", "ir"),
                "Supported over LG webOS SSAP (WSS port 3001 with pinned TLS certificate / WS port 3000, persistent Keystore-encrypted client-key, and getPointerInputSocket for buttons and 2D cursor touchpad). Pre-webOS NetCast sets use IR."));
        put(map, new ManufacturerEntry(
                "sony_bravia",
                "Sony BRAVIA",
                SupportStatus.SUPPORTED_NETWORK,
                Arrays.asList("sony", "atv", "ir"),
                "Supported over official Sony BRAVIA IP Control (IRCC-IP SOAP /sony/ircc and JSON-RPC /sony/system, /sony/audio, /sony/avContent, /sony/appControl with Keystore-encrypted X-Auth-PSK) as well as Android TV Remote v2 on port 6466."));
        put(map, new ManufacturerEntry(
                "hisense",
                "Hisense",
                SupportStatus.PLATFORM_DEPENDENT,
                Arrays.asList("atv", "roku", "firetv", "ir"),
                "Hisense Android TV/Google TV, Roku TV, Fire TV, and IR models are supported. Proprietary Hisense VIDAA MQTT-over-TLS (port 36669) is marked UNSUPPORTED because it requires undocumented broker certificates and vendor HMAC keys."));
        put(map, new ManufacturerEntry(
                "philips",
                "Philips",
                SupportStatus.PLATFORM_DEPENDENT,
                Arrays.asList("atv", "ir"),
                "Philips Android TV/Google TV and RC5/RC6 IR models are supported. Proprietary JointSPACE v6 (port 1925/1926 Digest auth with embedded vendor secret) and Saphi/Titan OS local control are marked UNSUPPORTED."));
        put(map, new ManufacturerEntry(
                "panasonic",
                "Panasonic",
                SupportStatus.PLATFORM_DEPENDENT,
                Arrays.asList("atv", "firetv", "ir"),
                "Panasonic Android TV, Fire TV, and 48-bit Kaseikyo IR models are supported. Encrypted post-2018 Viera SOAP (port 55000 AES-CBC/HMAC session key) is marked UNSUPPORTED without verified vendor keys."));
        put(map, new ManufacturerEntry(
                "toshiba",
                "Toshiba",
                SupportStatus.PLATFORM_DEPENDENT,
                Arrays.asList("vestel", "firetv", "atv", "ir"),
                "Toshiba Vestel SmartCenter (UK/EU), Fire TV Edition, Android TV, and NEC IR models are supported. Proprietary non-Vestel/non-Android VIDAA/Regza network control is marked UNSUPPORTED."));
        put(map, new ManufacturerEntry(
                "tcl",
                "TCL",
                SupportStatus.PLATFORM_DEPENDENT,
                Arrays.asList("roku", "atv", "firetv", "ir"),
                "TCL Roku TV, Android TV/Google TV, Fire TV, and IR models are supported. Proprietary non-Roku/non-Android RT41/RT51 network control is marked UNSUPPORTED."));
        put(map, new ManufacturerEntry(
                "sharp",
                "Sharp",
                SupportStatus.PLATFORM_DEPENDENT,
                Arrays.asList("atv", "roku", "ir"),
                "Sharp Android TV, Roku TV, and Sharp 15-bit IR models are supported. Legacy Aquos IP Control (TCP port 10002, disabled by default in hotel menu) is marked UNSUPPORTED."));
        put(map, new ManufacturerEntry(
                "hitachi",
                "Hitachi",
                SupportStatus.PLATFORM_DEPENDENT,
                Arrays.asList("vestel", "atv", "roku", "ir"),
                "Hitachi Vestel SmartCenter (UK/EU), Android TV, Roku TV, and NEC IR models are supported. Non-Vestel/non-Android/non-Roku native network control is marked UNSUPPORTED."));
        put(map, new ManufacturerEntry(
                "vizio",
                "Vizio",
                SupportStatus.IR_ONLY_UNSUPPORTED_NATIVE_NETWORK,
                Collections.singletonList("ir"),
                "Vizio NEC IR profiles are supported. Proprietary SmartCast HTTPS API (port 7345/9000) is marked UNSUPPORTED due to undocumented pairing/certificate requirements."));
        ENTRIES = Collections.unmodifiableMap(map);
    }

    private ManufacturerSupport() { }

    private static void put(Map<String, ManufacturerEntry> map, ManufacturerEntry entry) {
        map.put(entry.id, entry);
    }

    public static Map<String, ManufacturerEntry> allManufacturers() {
        return ENTRIES;
    }

    public static ManufacturerEntry getManufacturer(String id) {
        return id == null ? null : ENTRIES.get(id.toLowerCase(Locale.ROOT));
    }

    public static boolean isSupportedNetworkProtocol(String protocol) {
        if (protocol == null) return false;
        switch (protocol.trim().toLowerCase(Locale.ROOT)) {
            case "atv":
            case "roku":
            case "vestel":
            case "firetv":
            case "samsung":
            case "lg":
            case "sony":
                return true;
            default:
                return false;
        }
    }

    /**
     * Returns the honest {@link NetworkController.Capabilities} descriptor for a
     * protocol and its runtime state (for example, whether Samsung discovered
     * launchable app IDs or whether Sony has a PSK configured).
     */
    public static NetworkController.Capabilities capabilitiesFor(
            String protocol,
            boolean samsungAppLaunchAvailable,
            boolean lgPointerAvailable,
            boolean sonyPskConfigured) {
        String clean = protocol == null ? "" : protocol.trim().toLowerCase(Locale.ROOT);
        Set<String> allActions = new LinkedHashSet<>();
        allActions.addAll(Arrays.asList(RemoteActions.MAIN));
        allActions.addAll(Arrays.asList(RemoteActions.MORE));

        switch (clean) {
            case "atv": {
                Set<String> atvActions = new LinkedHashSet<>();
                for (String action : allActions) {
                    if (Keys.androidTvCode(action) != null || COMMON_STREAMING_APPS.contains(action)) {
                        atvActions.add(action);
                    }
                }
                return new NetworkController.Capabilities(
                        "atv",
                        "Android TV Remote v2",
                        NetworkController.DiscoveryMethod.MDNS_AND_PORT_PROBE,
                        NetworkController.PairingModel.TLS_PIN_CODE,
                        atvActions,
                        true, true, true, true, true,
                        COMMON_STREAMING_APPS,
                        false,
                        true, true);
            }

            case "roku": {
                Set<String> rokuActions = new LinkedHashSet<>(RokuClient.supportedKeyActions());
                return new NetworkController.Capabilities(
                        "roku",
                        "Roku ECP",
                        NetworkController.DiscoveryMethod.SSDP_DIAL,
                        NetworkController.PairingModel.NONE,
                        rokuActions,
                        true, true, true, true, true,
                        Arrays.asList("netflix", "youtube"),
                        false,
                        true, true);
            }

            case "vestel": {
                Set<String> vestelActions = new LinkedHashSet<>();
                for (String action : allActions) {
                    if (Keys.vestelCode(action) != null) {
                        vestelActions.add(action);
                    }
                }
                return new NetworkController.Capabilities(
                        "vestel",
                        "Vestel SmartCenter",
                        NetworkController.DiscoveryMethod.SSDP_DIAL,
                        NetworkController.PairingModel.NONE,
                        vestelActions,
                        true, true, true,
                        false, // Vestel VirtualRemote XML has no text-entry endpoint
                        true,
                        Arrays.asList("netflix", "youtube"),
                        false,
                        true, true);
            }

            case "firetv": {
                Set<String> fireActions = new LinkedHashSet<>(FireTvClient.keycodes().keySet());
                fireActions.add("netflix");
                fireActions.add("youtube");
                fireActions.add("stremio");
                fireActions.add("smarttube");
                return new NetworkController.Capabilities(
                        "firetv",
                        "Fire TV ADB",
                        NetworkController.DiscoveryMethod.ADB_PORT_PROBE,
                        NetworkController.PairingModel.ADB_RSA_PROMPT,
                        fireActions,
                        true, true, true, true,
                        true,
                        Arrays.asList("netflix", "youtube", "stremio", "smarttube"),
                        false,
                        true, true);
            }

            case "samsung": {
                Set<String> samActions = new LinkedHashSet<>();
                for (String action : allActions) {
                    if (SamsungTizenClient.keyForAction(action) != null) {
                        samActions.add(action);
                    }
                }
                return new NetworkController.Capabilities(
                        "samsung",
                        "Samsung Tizen SmartView",
                        NetworkController.DiscoveryMethod.TIZEN_REST_AND_SSDP,
                        NetworkController.PairingModel.WS_TOKEN_PROMPT,
                        samActions,
                        true, true, true, true,
                        samsungAppLaunchAvailable,
                        samsungAppLaunchAvailable ? COMMON_STREAMING_APPS : Collections.<String>emptyList(),
                        false,
                        true, true);
            }

            case "lg": {
                Set<String> lgActions = new LinkedHashSet<>();
                for (String action : allActions) {
                    if (LgWebOsClient.supportsActionStatic(action)) {
                        lgActions.add(action);
                    }
                }
                return new NetworkController.Capabilities(
                        "lg",
                        "LG webOS SSAP",
                        NetworkController.DiscoveryMethod.WEBOS_SSAP_AND_SSDP,
                        NetworkController.PairingModel.SSAP_CLIENT_KEY_PROMPT,
                        lgActions,
                        true, true, true, true, true,
                        COMMON_STREAMING_APPS,
                        lgPointerAvailable,
                        true, true);
            }

            case "sony": {
                Set<String> sonyActions = new LinkedHashSet<>();
                for (String action : allActions) {
                    if (SonyBraviaClient.defaultIrccForAction(action) != null) {
                        sonyActions.add(action);
                    }
                }
                return new NetworkController.Capabilities(
                        "sony",
                        "Sony BRAVIA IP Control",
                        NetworkController.DiscoveryMethod.SONY_IRCC_SSDP,
                        NetworkController.PairingModel.PRE_SHARED_KEY,
                        sonyActions,
                        true, true, true,
                        sonyPskConfigured,
                        sonyPskConfigured,
                        sonyPskConfigured ? COMMON_STREAMING_APPS : Collections.<String>emptyList(),
                        false,
                        true, true);
            }

            default:
                return new NetworkController.Capabilities(
                        clean.isEmpty() ? "ir" : clean,
                        "Universal Infrared",
                        NetworkController.DiscoveryMethod.SSDP_DIAL,
                        NetworkController.PairingModel.NONE,
                        allActions,
                        true, true, true,
                        false, false, Collections.<String>emptyList(),
                        false, true, false);
        }
    }
}
