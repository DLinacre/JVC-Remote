package com.umote.remote.ir;

import org.junit.Test;

import static org.junit.Assert.*;

/** Samsung 32-bit encoder checks (LT-49HW97U capture: 4500/4500, 560 µs marks, 1680/560 spaces). */
public class Samsung32ProtocolTest {

    @Test
    public void encodeProducesDoubleFrame() {
        int[] pattern = Samsung32Protocol.encode(0x0E, 0x0C);
        // frame = 2 header + 32 bits * 2 + 1 mark = 67; doubled + 1 gap = 135
        assertEquals(135, pattern.length);
        assertEquals(Samsung32Protocol.FRAME_GAP, pattern[67]);
    }

    @Test
    public void headerMatchesCapture() {
        int[] pattern = Samsung32Protocol.encode(0x0E, 0x0C);
        assertEquals(4500, pattern[0]);
        assertEquals(4500, pattern[1]);
    }

    @Test
    public void addressAndInversesAreLsbFirst() {
        int address = 0x0E;
        int command = 0x0C;
        int[] frame = Samsung32Protocol.encodeFrame(address, command);
        int[] expectedBytes = {address, (~address) & 0xFF, command, (~command) & 0xFF};
        for (int b = 0; b < 4; b++) {
            int value = expectedBytes[b];
            for (int bit = 0; bit < 8; bit++) {
                int idx = 2 + (b * 8 + bit) * 2;
                assertEquals(560, frame[idx]);
                assertEquals(((value >> bit) & 1) == 1 ? 1680 : 560, frame[idx + 1]);
            }
        }
    }

    @Test
    public void patternPassesValidator() {
        assertNull(IrTransmitter.validatePattern(Samsung32Protocol.encode(0x0E, 0x0C)));
    }

    @Test(expected = IllegalArgumentException.class)
    public void rejectsBadBytes() {
        Samsung32Protocol.encode(256, 0x0C);
    }
}
