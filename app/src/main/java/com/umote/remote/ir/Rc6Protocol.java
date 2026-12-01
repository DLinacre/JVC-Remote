package com.umote.remote.ir;

/* Encoder ported from libwiiir source/ir_encode.c (Apache-2.0); see NOTICE. */
/**
 * Philips RC6, matching Flipper Zero: 2666/889 µs leader, 4-bit mode 0,
 * double-length toggle, 8-bit address and 8-bit command, then a 27 ms space.
 */
public final class Rc6Protocol {

    public static final String NAME = "Philips RC6";
    public static final int CARRIER = 36000;
    static final int LEADER_MARK = 2666;
    static final int LEADER_SPACE = 889;
    static final int MODE_HALF = 444;
    static final int TOGGLE_HALF = 889;
    static final int TRAILING_SPACE = 27000;

    private Rc6Protocol() { }

    public static int[] encode(int address, int command) {
        return encode(address, command, false);
    }

    public static int[] encode(int address, int command, boolean toggle) {
        if (address < 0 || address > 0xFF || command < 0 || command > 0xFF) {
            throw new IllegalArgumentException("RC6 address and command must be 0..255");
        }
        ManchesterBuilder out = new ManchesterBuilder();
        out.put(true, LEADER_MARK);
        out.put(false, LEADER_SPACE);
        out.bits(0x8, 4, MODE_HALF, true);          // mode 0, MSB-first "1000"
        out.bits(toggle ? 1 : 0, 1, TOGGLE_HALF, true);
        out.bits(((long) address << 8) | command, 16, MODE_HALF, true);
        out.put(false, TRAILING_SPACE);
        return out.toArray();
    }
}
