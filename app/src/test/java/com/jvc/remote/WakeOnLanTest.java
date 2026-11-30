package com.jvc.remote;

import org.junit.Test;

import static org.junit.Assert.*;

public class WakeOnLanTest {

    @Test
    public void acceptsColonAndDashMacs() {
        assertTrue(WakeOnLan.isValidMac("AA:BB:CC:DD:EE:FF"));
        assertTrue(WakeOnLan.isValidMac("aa:bb:cc:dd:ee:ff"));
        assertTrue(WakeOnLan.isValidMac("AA-BB-CC-DD-EE-FF"));
    }

    @Test
    public void rejectsGarbage() {
        assertFalse(WakeOnLan.isValidMac(null));
        assertFalse(WakeOnLan.isValidMac(""));
        assertFalse(WakeOnLan.isValidMac("AA:BB:CC:DD:EE"));
        assertFalse(WakeOnLan.isValidMac("AA:BB:CC:DD:EE:FF:11"));
        assertFalse(WakeOnLan.isValidMac("GG:BB:CC:DD:EE:FF"));
        assertFalse(WakeOnLan.isValidMac("AABBCC"));
    }

    @Test
    public void magicPacketIsSixFFPlusMacSixteenTimes() {
        byte[] packet = WakeOnLan.magicPacket("01:23:45:67:89:AB");
        assertEquals(6 + 16 * 6, packet.length);
        for (int i = 0; i < 6; i++) {
            assertEquals((byte) 0xFF, packet[i]);
        }
        for (int rep = 0; rep < 16; rep++) {
            int off = 6 + rep * 6;
            assertEquals((byte) 0x01, packet[off]);
            assertEquals((byte) 0x23, packet[off + 1]);
            assertEquals((byte) 0x45, packet[off + 2]);
            assertEquals((byte) 0x67, packet[off + 3]);
            assertEquals((byte) 0x89, packet[off + 4]);
            assertEquals((byte) 0xAB, packet[off + 5]);
        }
    }
}
