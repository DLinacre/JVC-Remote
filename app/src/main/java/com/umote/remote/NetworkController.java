package com.umote.remote;

import java.util.Collections;
import java.util.List;
import java.util.Set;

/**
 * Shared network-controller contract and capability descriptor for all local
 * television protocols implemented in U-Mote.
 *
 * The UI queries {@link Capabilities} before enabling remote modes, app launch
 * buttons, touchpad mode, or text entry so unsupported controls are never
 * presented as functional.
 */
public interface NetworkController {

    enum ConnectionState {
        DISCONNECTED("Disconnected"),
        CONNECTING("Connecting"),
        PAIRING_REQUIRED("Pairing required"),
        CONNECTED("Connected"),
        CONNECTION_LOST("Connection lost"),
        RECONNECTING("Reconnecting"),
        FAILED("Failed"),
        /** Stateless HTTP/XML protocols (Roku ECP, Vestel, Sony IRCC-IP) ready when host/auth are set. */
        STATELESS_READY("Connected"),
        ERROR("Failed");

        public final String label;

        ConnectionState(String label) {
            this.label = label;
        }
    }

    enum DiscoveryMethod {
        SSDP_DIAL("SSDP + DIAL HTTP device description"),
        MDNS_AND_PORT_PROBE("TLS port 6466/6467 + SSDP"),
        ADB_PORT_PROBE("TCP port 5555 ADB handshake"),
        TIZEN_REST_AND_SSDP("Samsung REST /api/v2/ (port 8001/8002) + SSDP"),
        WEBOS_SSAP_AND_SSDP("LG webOS SSAP (port 3000/3001) + SSDP"),
        SONY_IRCC_SSDP("Sony IRCC-IP SSDP + /sony/system JSON-RPC");

        public final String description;

        DiscoveryMethod(String description) {
            this.description = description;
        }
    }

    enum PairingModel {
        NONE("No pairing required"),
        TLS_PIN_CODE("TLS client certificate + 6-digit on-screen pairing code"),
        ADB_RSA_PROMPT("RSA-2048 ADB key + on-screen 'Allow USB debugging?' prompt"),
        WS_TOKEN_PROMPT("TLS WebSocket on-screen 'Allow' prompt returning persistent token"),
        SSAP_CLIENT_KEY_PROMPT("SSAP register prompt returning persistent client-key"),
        PRE_SHARED_KEY("User-configured Pre-Shared Key (X-Auth-PSK) in TV network settings");

        public final String description;

        PairingModel(String description) {
            this.description = description;
        }
    }

    final class Capabilities {
        public final String protocolId;
        public final String displayName;
        public final DiscoveryMethod discoveryMethod;
        public final PairingModel pairingModel;
        public final Set<String> supportedActions;
        public final boolean volumeControl;
        public final boolean muteControl;
        public final boolean mediaTransport;
        public final boolean textInput;
        public final boolean appLaunch;
        public final List<String> launchableApps;
        /** True ONLY when the protocol exposes genuine 2D cursor movement + click (LG webOS pointer socket). */
        public final boolean pointerTouchpad;
        public final boolean powerOff;
        public final boolean wakeOnLan;

        public Capabilities(
                String protocolId,
                String displayName,
                DiscoveryMethod discoveryMethod,
                PairingModel pairingModel,
                Set<String> supportedActions,
                boolean volumeControl,
                boolean muteControl,
                boolean mediaTransport,
                boolean textInput,
                boolean appLaunch,
                List<String> launchableApps,
                boolean pointerTouchpad,
                boolean powerOff,
                boolean wakeOnLan) {
            this.protocolId = protocolId;
            this.displayName = displayName;
            this.discoveryMethod = discoveryMethod;
            this.pairingModel = pairingModel;
            this.supportedActions = supportedActions == null
                    ? Collections.emptySet()
                    : Collections.unmodifiableSet(supportedActions);
            this.volumeControl = volumeControl;
            this.muteControl = muteControl;
            this.mediaTransport = mediaTransport;
            this.textInput = textInput;
            this.appLaunch = appLaunch;
            this.launchableApps = launchableApps == null
                    ? Collections.emptyList()
                    : Collections.unmodifiableList(launchableApps);
            this.pointerTouchpad = pointerTouchpad;
            this.powerOff = powerOff;
            this.wakeOnLan = wakeOnLan;
        }

        public boolean supportsAction(String action) {
            return action != null && supportedActions.contains(action);
        }

        public boolean supportsApp(String appId) {
            return appLaunch && appId != null && launchableApps.contains(appId);
        }
    }

    String protocolId();

    Capabilities capabilities();

    ConnectionState connectionState();

    String lastError();

    boolean supportsAction(String action);

    boolean sendAction(String action);

    boolean sendText(String text);

    boolean launchApp(String appId);

    /** Sends relative 2D cursor delta (dx, dy) if {@link Capabilities#pointerTouchpad} is true. */
    default boolean movePointer(int dx, int dy) {
        return false;
    }

    /** Sends a pointer click if {@link Capabilities#pointerTouchpad} is true. */
    default boolean clickPointer() {
        return false;
    }
}
