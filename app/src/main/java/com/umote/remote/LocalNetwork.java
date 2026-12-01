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
 * Address policy for every local-TV network path.
 *
 * A television URL must resolve only to a private, link-local or loopback
 * address, and must use a port that a supported TV service actually uses.
 * Hostnames are resolved once and the validated address is used for the socket,
 * so a DNS answer cannot change between the check and the connection.
 *
 * This is deliberately stricter than "it connected": a malicious SSDP/DIAL
 * reply must not be able to turn U-Mote into a public-internet HTTP client.
 */
final class LocalNetwork {

    /** Ports used by the TV protocols U-Mote implements. */
    static final Set<Integer> TV_PORTS;

    static {
        Set<Integer> ports = new HashSet<>();
        Collections.addAll(ports,
                80,                 // DIAL descriptions, Sony IRCC-IP, Samsung
                3000, 3001,         // LG webOS
                5555,               // Fire TV ADB
                6466, 6467,         // Android TV Remote v2
                8001, 8002,         // Samsung Tizen
                8008, 8009, 8080,   // DIAL / Cast descriptions
                8060,               // Roku ECP
                9080, 9197,         // DIAL variants
                56789, 56790,       // DIAL variants
                56791, 56792);      // Vestel SmartCenter
        TV_PORTS = Collections.unmodifiableSet(ports);
    }

    private LocalNetwork() { }

    static boolean isLocalAddress(InetAddress address) {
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
    static boolean isAllowedPort(int port, InetAddress address) {
        if (port < 1 || port > 65535) return false;
        return address.isLoopbackAddress() || TV_PORTS.contains(port);
    }

    /**
     * Resolve a host and require every answer to be local. Returns the address
     * that must be used for the socket, not the original hostname.
     */
    static InetAddress resolveLocal(String host) throws IOException {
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

    static boolean isLocalHost(String host) {
        try {
            resolveLocal(host);
            return true;
        } catch (IOException e) {
            return false;
        }
    }

    static String normaliseHost(String host) {
        String clean = host == null ? "" : host.trim().toLowerCase(Locale.US);
        if (clean.startsWith("[") && clean.endsWith("]")) {
            clean = clean.substring(1, clean.length() - 1);
        }
        while (clean.endsWith(".")) clean = clean.substring(0, clean.length() - 1);
        return clean;
    }

    /** Compare a URL's host to the SSDP/DIAL responder without DNS tricks. */
    static boolean sameHost(String urlHost, String responderHost) {
        String left = normaliseHost(urlHost);
        String right = normaliseHost(responderHost);
        if (left.isEmpty() || right.isEmpty()) return false;
        if (left.equals(right)) return true;
        try {
            InetAddress a = resolveLocal(left);
            InetAddress b = resolveLocal(right);
            return a.equals(b);
        } catch (IOException e) {
            return false;
        }
    }

    static String hostHeader(InetAddress address, int port) {
        String literal = address.getHostAddress();
        if (literal.indexOf(':') >= 0) literal = "[" + literal + "]";
        return port == 80 ? literal : literal + ":" + port;
    }
}
