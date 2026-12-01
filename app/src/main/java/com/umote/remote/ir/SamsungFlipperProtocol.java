package com.umote.remote.ir;

/* Encoder ported from libwiiir source/ir_encode.c (Apache-2.0); see NOTICE. */
/**
 * Samsung 32-bit protocol with Flipper Zero's frame timing (one frame padded
 * to a 108 ms period). The app's JVC LT-49HW97U map keeps its captured
 * two-frame {@link Samsung32Protocol}; universal maps use this variant so the
 * waveform matches the Flipper-IRDB source.
 */
public final class SamsungFlipperProtocol {

    public static final String NAME = "Samsung 32-bit (Flipper)";
    public static final int CARRIER = 38000;

    private SamsungFlipperProtocol() { }

    public static int[] encode(int address, int command) {
        if (address < 0 || address > 0xFF || command < 0 || command > 0xFF) {
            throw new IllegalArgumentException("Samsung32 address and command must be 0..255");
        }
        long bits = (address & 0xFFL)
                | ((address & 0xFFL) << 8)
                | ((command & 0xFFL) << 16)
                | ((~command & 0xFFL) << 24);
        return PulseDistanceProtocol.encode(PulseDistanceProtocol.SAMSUNG, bits, 32);
    }
}
