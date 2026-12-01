package com.umote.remote;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.net.InetAddress;

public class LocalNetworkTest {

    private static InetAddress ip(String value) throws Exception {
        return InetAddress.getByName(value);
    }

    @Test
    public void acceptsPrivateLinkLocalAndLoopbackAddressesOnly() throws Exception {
        assertTrue(LocalNetwork.isLocalAddress(ip("192.168.1.20")));
        assertTrue(LocalNetwork.isLocalAddress(ip("10.2.3.4")));
        assertTrue(LocalNetwork.isLocalAddress(ip("172.16.0.9")));
        assertTrue(LocalNetwork.isLocalAddress(ip("169.254.10.1")));
        assertTrue(LocalNetwork.isLocalAddress(ip("127.0.0.1")));
        assertTrue(LocalNetwork.isLocalAddress(ip("::1")));
        assertTrue(LocalNetwork.isLocalAddress(ip("fe80::1")));
        assertTrue(LocalNetwork.isLocalAddress(ip("fd00::1")));
    }

    @Test
    public void rejectsPublicMulticastAndUnspecifiedAddresses() throws Exception {
        assertFalse(LocalNetwork.isLocalAddress(ip("8.8.8.8")));
        assertFalse(LocalNetwork.isLocalAddress(ip("172.32.0.1")));
        assertFalse(LocalNetwork.isLocalAddress(ip("192.169.0.1")));
        assertFalse(LocalNetwork.isLocalAddress(ip("2001:4860:4860::8888")));
        assertFalse(LocalNetwork.isLocalAddress(ip("224.0.0.251")));
        assertFalse(LocalNetwork.isLocalAddress(ip("0.0.0.0")));
    }

    @Test
    public void portsAreLimitedToKnownTvServicesOnTheLan() throws Exception {
        InetAddress lan = ip("192.168.1.10");
        InetAddress loopback = ip("127.0.0.1");
        assertTrue(LocalNetwork.isAllowedPort(8060, lan));
        assertTrue(LocalNetwork.isAllowedPort(80, lan));
        assertTrue(LocalNetwork.isAllowedPort(56791, lan));
        assertFalse(LocalNetwork.isAllowedPort(4444, lan));
        assertFalse(LocalNetwork.isAllowedPort(0, lan));
        // Loopback is used by the test suite and desktop simulators.
        assertTrue(LocalNetwork.isAllowedPort(43210, loopback));
    }

    @Test
    public void resolverRejectsExternalHostsAndNormalisesLiterals() throws Exception {
        assertFalse(LocalNetwork.isLocalHost("8.8.8.8"));
        assertTrue(LocalNetwork.isLocalHost("127.0.0.1."));
        assertTrue(LocalNetwork.isLocalHost("[::1]"));
        assertTrue(LocalNetwork.sameHost("192.168.1.5", "192.168.1.5."));
        assertFalse(LocalNetwork.sameHost("192.168.1.5", "192.168.1.6"));
        assertTrue(LocalNetwork.hostHeader(ip("192.168.1.5"), 8060).endsWith(":8060"));
        assertTrue(LocalNetwork.hostHeader(ip("::1"), 80).startsWith("["));
    }
}
