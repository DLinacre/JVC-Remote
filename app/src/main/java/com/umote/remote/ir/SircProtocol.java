package com.umote.remote.ir;

/* Encoder ported from libwiiir source/ir_encode.c (Apache-2.0); see NOTICE. */
/** Sony SIRC (12, 15 and 20 bit), matching Flipper Zero's timing table. */
public final class SircProtocol {

    public static final String NAME = "Sony SIRC";
    public static final int CARRIER = 40000;

    private SircProtocol() { }

    public static int[] encode(int address, int command) {
        return encode(address, command, 12);
    }

    public static int[] encode15(int address, int command) {
        return encode(address, command, 15);
    }

    public static int[] encode20(int address, int command) {
        return encode(address, command, 20);
    }

    static int[] encode(int address, int command, int bits) {
        int maxAddress = bits == 12 ? 0x1F : (bits == 15 ? 0xFF : 0x1FFF);
        if (address < 0 || address > maxAddress) {
            throw new IllegalArgumentException("SIRC" + bits + " address must be 0.."
                    + maxAddress + ", got " + address);
        }
        if (command < 0 || command > 0x7F) {
            throw new IllegalArgumentException("SIRC command must be 0..127, got " + command);
        }
        long value = (command & 0x7FL) | ((address & (long) maxAddress) << 7);
        return PulseDistanceProtocol.encode(PulseDistanceProtocol.SIRC, value, bits);
    }
}
