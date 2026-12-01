package com.umote.remote.ir;

/* Encoder ported from libwiiir source/ir_encode.c (Apache-2.0); see NOTICE. */
/** RCA 24-bit protocol (4-bit address, 8 command bits, both inverted). */
public final class RcaProtocol {

    public static final String NAME = "RCA";
    public static final int CARRIER = 38000;

    private RcaProtocol() { }

    public static int[] encode(int address, int command) {
        if (address < 0 || address > 0xF) {
            throw new IllegalArgumentException("RCA address must be 0..15, got " + address);
        }
        if (command < 0 || command > 0xFF) {
            throw new IllegalArgumentException("RCA command must be 0..255, got " + command);
        }
        long bits = (address & 0xFL)
                | ((command & 0xFFL) << 4)
                | ((~address & 0xFL) << 12)
                | ((~command & 0xFFL) << 16);
        return PulseDistanceProtocol.encode(PulseDistanceProtocol.RCA, bits, 24);
    }
}
