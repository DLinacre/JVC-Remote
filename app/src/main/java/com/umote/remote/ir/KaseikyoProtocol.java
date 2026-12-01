package com.umote.remote.ir;

/* Encoder ported from libwiiir source/ir_encode.c (Apache-2.0); see NOTICE. */
/**
 * Panasonic Kaseikyo 48-bit protocol.
 *
 * Flipper stores the 32-bit address as
 * {@code id << 24 | vendor << 8 | genre1 << 4 | genre2} and packs the command
 * into the remaining bits with a checksum byte. The bit layout below is ported
 * from libwiiir's Apache-2.0 encoder, which follows Flipper Zero.
 */
public final class KaseikyoProtocol {

    public static final String NAME = "Panasonic Kaseikyo";
    public static final int CARRIER = 38000;

    private KaseikyoProtocol() { }

    public static int[] encode(int address, int command) {
        if (command < 0 || command > 0xFFFF) {
            throw new IllegalArgumentException("Kaseikyo command must be 0..65535, got " + command);
        }
        int[] data = new int[6];
        data[0] = (address >>> 8) & 0xFF;
        data[1] = (address >>> 16) & 0xFF;
        int vendorParity = data[0] ^ data[1];
        data[2] = ((vendorParity & 0xF) ^ (vendorParity >>> 4))
                | (((address >>> 4) & 0xF) << 4);
        data[3] = (address & 0xF) | ((command & 0xF) << 4);
        data[4] = (((address >>> 24) & 3) << 6) | ((command >>> 4) & 0x3F);
        data[5] = data[2] ^ data[3] ^ data[4];

        long bits = 0L;
        for (int i = 5; i >= 0; i--) {
            bits = (bits << 8) | (data[i] & 0xFFL);
        }
        return PulseDistanceProtocol.encode(PulseDistanceProtocol.KASEIKYO, bits, 48);
    }
}
