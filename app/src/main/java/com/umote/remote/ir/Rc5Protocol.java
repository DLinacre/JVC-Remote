package com.umote.remote.ir;

/**
 * Philips RC5 protocol, as captured from a JVC 4K TV remote
 * (Flipper-IRDB: TVs/JVC/JVC_4KTV.ir, protocol RC5, system 1).
 *
 *   carrier   : 36 kHz
 *   frame     : 14 bits — start 1, start 1, toggle 0,
 *               then 5 system bits (MSB first), then 6 command bits (MSB first)
 *   encoding  : Manchester — logical 1 = mark followed by space,
 *               logical 0 = space followed by mark, half-bit 889 µs
 *
 * The toggle bit is kept at 0 (first-press semantics). That is sufficient
 * for discrete remote keys; continuous volume keys toggle on real remotes,
 * which only affects behaviour of held buttons, not single presses.
 */
public final class Rc5Protocol {

    public static final String NAME = "Philips RC5";
    public static final int CARRIER = 36000;

    static final int HALF = 889;
    static final int BIT_COUNT = 14;

    private Rc5Protocol() {}

    public static boolean isValidSystem(int system) {
        return system >= 0 && system <= 31;
    }

    public static boolean isValidCommand(int command) {
        return command >= 0 && command <= 63;
    }

    public static int[] encode(int system, int command) {
        if (!isValidSystem(system)) {
            throw new IllegalArgumentException("RC5 system must be 0..31, got " + system);
        }
        if (!isValidCommand(command)) {
            throw new IllegalArgumentException("RC5 command must be 0..63, got " + command);
        }
        int[] bits = new int[BIT_COUNT];
        bits[0] = 1; // start
        bits[1] = 1; // start
        bits[2] = 0; // toggle (fixed)
        for (int b = 0; b < 5; b++) {
            bits[3 + b] = (system >> (4 - b)) & 1; // MSB first
        }
        for (int b = 0; b < 6; b++) {
            bits[8 + b] = (command >> (5 - b)) & 1; // MSB first
        }

        // Manchester: logical 1 → mark,space ; logical 0 → space,mark
        int[] halves = new int[BIT_COUNT * 2];
        for (int b = 0; b < BIT_COUNT; b++) {
            if (bits[b] == 1) {
                halves[b * 2] = 1;     // mark
                halves[b * 2 + 1] = 0; // space
            } else {
                halves[b * 2] = 0;     // space
                halves[b * 2 + 1] = 1; // mark
            }
        }

        // Merge adjacent halves of the same level (e.g. space+space = 1778 µs)
        int[] merged = new int[halves.length];
        int[] durations = new int[halves.length];
        int m = 0;
        int level = halves[0];
        int duration = HALF;
        for (int i = 1; i < halves.length; i++) {
            if (halves[i] == level) {
                duration += HALF;
            } else {
                merged[m] = level;
                durations[m] = duration;
                m++;
                level = halves[i];
                duration = HALF;
            }
        }
        merged[m] = level;
        durations[m] = duration;
        m++;

        int[] out = new int[m];
        for (int i = 0; i < m; i++) {
            out[i] = durations[i];
        }
        return out;
    }
}
