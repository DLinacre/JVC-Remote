package com.jvc.remote.ir;

import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.*;

/**
 * RC5 encoder checks. RC5 = 14 bits: start 1, start 1, toggle 0,
 * 5 system bits then 6 command bits, all MSB first. Manchester:
 * logical 1 = mark,space ; logical 0 = space,mark ; half-bit 889 µs.
 */
public class Rc5ProtocolTest {

    private static boolean[] decodeBits(int[] pattern) {
        // reconstruct half-bit levels by expanding durations
        List<Integer> halves = new ArrayList<>();
        // RC5 always starts with a mark (start bit = 1 → mark,space). Track level by position.
        boolean level = true; // mark
        for (int duration : pattern) {
            int parts = duration / Rc5Protocol.HALF;
            for (int i = 0; i < parts; i++) {
                halves.add(level ? 1 : 0);
            }
            level = !level;
        }
        assertEquals(0, halves.size() % 2);
        boolean[] bits = new boolean[halves.size() / 2];
        for (int i = 0; i < bits.length; i++) {
            int first = halves.get(i * 2);
            int second = halves.get(i * 2 + 1);
            // 1 = mark,space ; 0 = space,mark
            bits[i] = (first == 1 && second == 0);
        }
        return bits;
    }

    @Test
    public void totalFrameDurationIs14Bits() {
        int[] pattern = Rc5Protocol.encode(0x01, 0x0C);
        long total = 0;
        for (int segment : pattern) {
            total += segment;
        }
        assertEquals(14L * 2 * Rc5Protocol.HALF, total);
    }

    @Test
    public void startsWithMarkEndsWithMark() {
        int[] pattern = Rc5Protocol.encode(0x01, 0x0C);
        assertNull(IrTransmitter.validatePattern(pattern));
    }

    @Test
    public void decodesBackToTheFrameBits() {
        int system = 0x01;
        int command = 0x0C; // power in the JVC 4K capture
        boolean[] bits = decodeBits(Rc5Protocol.encode(system, command));
        assertEquals(14, bits.length);
        assertTrue(bits[0]);  // start
        assertTrue(bits[1]);  // start
        assertFalse(bits[2]); // toggle fixed at 0
        for (int b = 0; b < 5; b++) {
            assertEquals(((system >> (4 - b)) & 1) == 1, bits[3 + b]);
        }
        for (int b = 0; b < 6; b++) {
            assertEquals(((command >> (5 - b)) & 1) == 1, bits[8 + b]);
        }
    }

    @Test
    public void rejectsOutOfRangeArguments() {
        try {
            Rc5Protocol.encode(32, 0x0C);
            fail("expected IllegalArgumentException");
        } catch (IllegalArgumentException expected) { }
        try {
            Rc5Protocol.encode(1, 64);
            fail("expected IllegalArgumentException");
        } catch (IllegalArgumentException expected) { }
    }
}
