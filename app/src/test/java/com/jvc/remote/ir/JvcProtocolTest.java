package com.jvc.remote.ir;

import org.junit.Test;

import static org.junit.Assert.*;

/**
 * Verifies the classic JVC 16-bit encoder against the timings captured from a
 * real RMT-JR01 remote (8500/4240 header, ~527 µs marks, 525/1591 µs spaces,
 * LSB-first bytes, frame repeated twice with ~20.5 ms gap).
 */
public class JvcProtocolTest {

    @Test
    public void encodeProducesDoubleFrame() {
        int[] pattern = JvcProtocol.encode(0x03, 0x17);
        // one frame = 2 header + 32 bits * 2 + 1 mark = 35; doubled + 1 gap = 71
        assertEquals(71, pattern.length);
        assertEquals(JvcProtocol.FRAME_GAP, pattern[35]);
    }

    @Test
    public void headerMatchesCapture() {
        int[] pattern = JvcProtocol.encode(0x03, 0x17);
        assertEquals(8500, pattern[0]);
        assertEquals(4240, pattern[1]);
    }

    @Test
    public void addressByteIsLsbFirst() {
        // 0x03 = 0b00000011 → logical 1, 1, 0, 0, 0, 0, 0, 0
        int[] frame = JvcProtocol.encodeFrame(0x03, 0x00);
        boolean[] expected = {true, true, false, false, false, false, false, false};
        for (int i = 0; i < 8; i++) {
            int mark = frame[2 + i * 2];
            int space = frame[2 + i * 2 + 1];
            assertEquals(527, mark);
            assertEquals(expected[i] ? 1591 : 525, space);
        }
    }

    @Test
    public void commandByteIsLsbFirst() {
        // 0x17 = 0b00010111 → LSB first: 1,1,1,0,1,0,0,0
        int[] frame = JvcProtocol.encodeFrame(0x00, 0x17);
        boolean[] expected = {true, true, true, false, true, false, false, false};
        int offset = 2 + 16; // after header + address byte
        for (int i = 0; i < 8; i++) {
            assertEquals(527, frame[offset + i * 2]);
            assertEquals(expected[i] ? 1591 : 525, frame[offset + i * 2 + 1]);
        }
    }

    @Test
    public void everyFrameEndsWithTrailingMark() {
        int[] frame = JvcProtocol.encodeFrame(0x03, 0x1E);
        assertEquals(527, frame[frame.length - 1]);
        int[] full = JvcProtocol.encode(0x03, 0x1E);
        assertEquals(527, full[full.length - 1]);
    }

    @Test
    public void patternStartsWithMarkAndEndsWithMark() {
        int[] full = JvcProtocol.encode(0x0F, 0x04);
        assertTrue(full[0] > 0 && full.length % 2 == 1);
        assertEquals(null, IrTransmitter.validatePattern(full));
    }

    @Test(expected = IllegalArgumentException.class)
    public void rejectsAddressOutOfRange() {
        JvcProtocol.encode(256, 0x17);
    }

    @Test(expected = IllegalArgumentException.class)
    public void rejectsNegativeCommand() {
        JvcProtocol.encode(0x03, -1);
    }

    @Test
    public void isDeterministic() {
        assertArrayEquals(JvcProtocol.encode(0x03, 0x1C), JvcProtocol.encode(0x03, 0x1C));
    }
}
