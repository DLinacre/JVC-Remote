package com.umote.remote;

import java.io.IOException;
import java.net.Inet4Address;
import java.net.Inet6Address;
import java.net.InetAddress;
import java.util.Collections;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;

/**
 * Centralised address and permission policy for every local-TV network path.
 *
 * A television URL must resolve only to a private, link-local or loopback
 * address, must use a port that a supported TV service actually uses, and must
 * pass the active Android 17 (API 37) {@code ACCESS_LOCAL_NETWORK} permission
 * gate immediately before running. Hostnames are resolved once and the
 * validated address is used for the socket, so a DNS answer cannot change
 * between the check and the connection.
 *
 * This is deliberately stricter than "it connected": a malicious SSDP/DIAL
 * reply must not be able to turn U-Mote into a public-internet HTTP client, and
 * a revoked local-network permission must stop every LAN operation immediately.
 */
public final class LocalNetwork {

    /** Centralised callback checking Android 17 (API 37) ACCESS_LOCAL_NETWORK. */
    public interface PermissionChecker {
        boolean hasLocalNetworkAccess();
    }

    /** Thrown when a local-network operation runs while ACCESS_LOCAL_NETWORK is denied/revoked. */
    public static final class PermissionDeniedException extends IOException {
        public PermissionDeniedException() {
            super("Local network access permission (ACCESS_LOCAL_NETWORK) is denied or was revoked");
        }
    }

    /** Ports used by the TV protocols U-Mote implements. */
    public static final Set<Integer> TV_PORTS;

    static {
        Set<Integer> ports = new HashSet<>();
        Collections.addAll(ports,
                80,                 // DIAL descriptions, Sony IRCC-IP, Samsung
                1986,               // Vestel legacy TCP command port
                2869, 2870,         // DLNA / UPnP media renderer descriptions
                3000, 3001,         // LG webOS SSAP (ws / wss)
                5555,               // Fire TV ADB
                6466, 6467,         // Android TV Remote v2
                7676, 7677, 7678, 7681, // Samsung UPnP / Vestel WebSocket
                8001, 8002,         // Samsung Tizen (ws / wss)
                8008, 8009, 8080,   // DIAL / Cast descriptions
                8060,               // Roku ECP
                8443,               // Cast TLS
                9080, 9119, 9197,   // DIAL & Samsung DMR variants
                12345,              // JVC / Vestel MB180 Vewd DIAL description
                49152, 49153, 49154,// Standard UPnP description ports
                49155, 49156, 49157, 49158,
                52235, 52323, 55000,// Samsung UPnP / Sony UPnP / legacy remote ports
                56789, 56790,       // Vestel / JVC / TiVo OS SmartCenter & dd.xml
                56791, 56792);      // Vestel SmartCenter & dd.xml
        TV_PORTS = Collections.unmodifiableSet(ports);
    }

    private static volatile PermissionChecker permissionChecker = () -> true;

    private LocalNetwork() { }

    /**
     * Installs the centralised runtime permission checker (wired by MainActivity
     * on startup and replaceable by unit tests).
     */
    public static void setPermissionChecker(PermissionChecker checker) {
        permissionChecker = checker != null ? checker : () -> true;
    }

    /** Returns true only when the app currently holds local-network permission. */
    public static boolean hasPermission() {
        PermissionChecker checker = permissionChecker;
        return checker == null || checker.hasLocalNetworkAccess();
    }

    /** Enforces local-network permission immediately before a network operation runs. */
    public static void requirePermission() throws PermissionDeniedException {
        if (!hasPermission()) {
            throw new PermissionDeniedException();
        }
    }

    public static boolean isLocalAddress(InetAddress address) {
        if (address == null || address.isAnyLocalAddress() || address.isMulticastAddress()) {
            return false;
        }
        if (address.isLoopbackAddress() || address.isLinkLocalAddress()
                || address.isSiteLocalAddress()) {
            return true;
        }
        if (address instanceof Inet6Address) {
            byte[] bytes = address.getAddress();
            // IPv6 unique local addresses fc00::/7 are not "site local" in Java.
            return bytes.length == 16 && (bytes[0] & 0xfe) == 0xfc;
        }
        return address instanceof Inet4Address && isPrivateIpv4(address.getAddress());
    }

    private static boolean isPrivateIpv4(byte[] bytes) {
        int a = bytes[0] & 0xff;
        int b = bytes[1] & 0xff;
        return a == 10
                || (a == 172 && b >= 16 && b <= 31)
                || (a == 192 && b == 168);
    }

    /** Loopback is unrestricted so local tests and an engineer's own TV simulator work. */
    public static boolean isAllowedPort(int port, InetAddress address) {
        if (port < 1 || port > 65535 || address == null) return false;
        return address.isLoopbackAddress() || TV_PORTS.contains(port);
    }

    /**
     * Enforces {@link #requirePermission()}, resolves a host once, and requires
     * every answer to be local. Returns the address that must be used for the
     * socket, not the original hostname.
     */
    public static InetAddress resolveLocal(String host) throws IOException {
        requirePermission();
        return resolveLocalAddressOnly(host);
    }

    /** Pure address resolution without permission side-effects, used for UI input validation. */
    public static InetAddress resolveLocalAddressOnly(String host) throws IOException {
        String clean = normaliseHost(host);
        if (clean.isEmpty()) throw new IOException("Missing local address");
        if (clean.indexOf('%') >= 0) throw new IOException("IPv6 zones are not accepted");
        InetAddress[] addresses;
        try {
            addresses = InetAddress.getAllByName(clean);
        } catch (Exception e) {
            throw new IOException("Cannot resolve local address", e);
        }
        if (addresses.length == 0) throw new IOException("No address for local host");
        for (InetAddress address : addresses) {
            if (!isLocalAddress(address)) {
                throw new IOException("Refusing a non-local address for " + clean);
            }
        }
        return addresses[0];
    }

    public static boolean isLocalHost(String host) {
        try {
            resolveLocalAddressOnly(host);
            return true;
        } catch (IOException e) {
            return false;
        }
    }

    public static String normaliseHost(String host) {
        String clean = host == null ? "" : host.trim().toLowerCase(Locale.ROOT);
        if (clean.startsWith("[") && clean.endsWith("]")) {
            clean = clean.substring(1, clean.length() - 1);
        }
        while (clean.endsWith(".")) clean = clean.substring(0, clean.length() - 1);
        return clean;
    }

    /** Compare a URL's host to the SSDP/DIAL responder without DNS tricks. */
    public static boolean sameHost(String urlHost, String responderHost) {
        String left = normaliseHost(urlHost);
        String right = normaliseHost(responderHost);
        if (left.isEmpty() || right.isEmpty()) return false;
        if (left.equals(right)) return true;
        try {
            InetAddress a = resolveLocalAddressOnly(left);
            InetAddress b = resolveLocalAddressOnly(right);
            return a.equals(b);
        } catch (IOException e) {
            return false;
        }
    }

    public static String hostHeader(InetAddress address, int port) {
        String literal = address.getHostAddress();
        if (literal.indexOf(':') >= 0) literal = "[" + literal + "]";
        return port == 80 ? literal : literal + ":" + port;
    }
}
