package com.umote.remote.ir;

/* Encoder ported from libwiiir source/ir_encode.c (Apache-2.0); see NOTICE. */
/**
 * JVC 16-bit with Flipper Zero's timings, used by universal Flipper-IRDB maps.
 *
 * The curated JVC profiles keep their documented two-word {@link JvcProtocol}
 * waveform; this variant reproduces the single-frame noise-free waveform the
 * Flipper database was built from.
 */
public final class JvcFlipperProtocol {

    public static final String NAME = "JVC 16-bit (Flipper)";
    public static final int CARRIER = 38000;

    private JvcFlipperProtocol() { }

    public static int[] encode(int address, int command) {
        if (address < 0 || address > 0xFF || command < 0 || command > 0xFF) {
            throw new IllegalArgumentException("JVC address and command must be 0..255");
        }
        long bits = (address & 0xFFL) | ((command & 0xFFL) << 8);
        return PulseDistanceProtocol.encode(PulseDistanceProtocol.JVC, bits, 16);
    }
}
