package com.umote.remote.ir;

/* Encoder ported from libwiiir source/ir_encode.c (Apache-2.0); see NOTICE. */
/** Pioneer 32-bit protocol at 40 kHz (address, ~address, command, ~command). */
public final class PioneerProtocol {

    public static final String NAME = "Pioneer";
    public static final int CARRIER = 40000;

    private PioneerProtocol() { }

    public static int[] encode(int address, int command) {
        if (address < 0 || address > 0xFF || command < 0 || command > 0xFF) {
            throw new IllegalArgumentException("Pioneer address and command must be 0..255");
        }
        long bits = (address & 0xFFL)
                | ((~address & 0xFFL) << 8)
                | ((command & 0xFFL) << 16)
                | ((~command & 0xFFL) << 24);
        return PulseDistanceProtocol.encode(PulseDistanceProtocol.PIONEER, bits, 32);
    }
}
