package com.umote.remote.ir;

/* Encoder ported from libwiiir source/ir_encode.c (Apache-2.0); see NOTICE. */
/**
 * Philips RC5 / RC5X with Flipper Zero's biphase encoding and 27 ms trailer.
 *
 * Flipper's RC5 wire words are 14 biphase bits: start, field/start, toggle,
 * 5-bit system address, 6-bit command. RC5 uses bit 6 of the stored command as
 * the inverted field bit; RC5X always clears the field (Flipper stores RC5X
 * commands without bit 6). Logical ones start with a space, matching Flipper's
 * {@code manchester_start_from_space} encoder.
 */
public final class Rc5FlipperProtocol {

    public static final String NAME = "Philips RC5 (Flipper)";
    public static final int CARRIER = 36000;
    static final int HALF = 889;
    static final int TRAILING_SPACE = 27000;

    private Rc5FlipperProtocol() { }

    public static int[] encode(int system, int command) {
        return encode(system, command, false, false);
    }

    public static int[] encodeX(int system, int command) {
        return encode(system, command, false, true);
    }

    public static int[] encode(int system, int command, boolean toggle, boolean rc5x) {
        if (system < 0 || system > 0x1F) {
            throw new IllegalArgumentException("RC5 system must be 0..31, got " + system);
        }
        if (command < 0 || command > 0x7F) {
            throw new IllegalArgumentException("RC5 command must be 0..127, got " + command);
        }
        boolean field = !rc5x && (command & 0x40) == 0;
        long word = (1L << 13)
                | ((field ? 1L : 0L) << 12)
                | ((toggle ? 1L : 0L) << 11)
                | ((system & 0x1FL) << 6)
                | (command & 0x3FL);
        ManchesterBuilder out = new ManchesterBuilder();
        out.bits(word, 14, HALF, false);
        out.put(false, TRAILING_SPACE);
        return out.toArray();
    }
}
