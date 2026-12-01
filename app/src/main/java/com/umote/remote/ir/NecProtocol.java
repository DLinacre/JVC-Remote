package com.umote.remote.ir;

/* Encoder ported from libwiiir source/ir_encode.c (Apache-2.0); see NOTICE. */
/**
 * NEC-family encoders (NEC, NEC extended, NEC42, NEC42 extended).
 *
 * Layouts and timings match Flipper Zero's infrared app, so the address and
 * command values in Flipper-IRDB send the same waveform as the Flipper.
 */
public final class NecProtocol {

    public static final String NAME = "NEC";
    public static final int CARRIER = 38000;

    private NecProtocol() { }

    public static boolean isValidByte(int value) {
        return value >= 0 && value <= 255;
    }

    /** Classic NEC: address, ~address, command, ~command (32 bits). */
    public static int[] encode(int address, int command) {
        requireByte(address, "address");
        requireByte(command, "command");
        long bits = (address & 0xFFL)
                | ((~address & 0xFFL) << 8)
                | ((command & 0xFFL) << 16)
                | ((~command & 0xFFL) << 24);
        return PulseDistanceProtocol.encode(PulseDistanceProtocol.NEC, bits, 32);
    }

    /** NEC extended: 16-bit address followed by 16-bit command (32 bits). */
    public static int[] encodeExtended(int address, int command) {
        requireWord(address, "address");
        requireWord(command, "command");
        long bits = (address & 0xFFFFL) | ((command & 0xFFFFL) << 16);
        return PulseDistanceProtocol.encode(PulseDistanceProtocol.NEC, bits, 32);
    }

    /** NEC42: 13-bit address, its inverse, 8-bit command and its inverse. */
    public static int[] encode42(int address, int command) {
        if (address < 0 || address > 0x1FFF) {
            throw new IllegalArgumentException("NEC42 address must be 0..8191, got " + address);
        }
        requireByte(command, "command");
        long bits = (address & 0x1FFFL)
                | ((~address & 0x1FFFL) << 13)
                | ((command & 0xFFL) << 26)
                | ((~command & 0xFFL) << 34);
        return PulseDistanceProtocol.encode(PulseDistanceProtocol.NEC, bits, 42);
    }

    /** NEC42 extended: 26-bit address followed by a 16-bit command. */
    public static int[] encode42Extended(int address, int command) {
        if (address < 0 || address > 0x3FFFFFF) {
            throw new IllegalArgumentException("NEC42ext address must be 0..67108863, got " + address);
        }
        requireWord(command, "command");
        long bits = (address & 0x3FFFFFFL) | ((command & 0xFFFFL) << 26);
        return PulseDistanceProtocol.encode(PulseDistanceProtocol.NEC, bits, 42);
    }

    private static void requireByte(int value, String what) {
        if (!isValidByte(value)) {
            throw new IllegalArgumentException("NEC " + what + " must be 0..255, got " + value);
        }
    }

    private static void requireWord(int value, String what) {
        if (value < 0 || value > 0xFFFF) {
            throw new IllegalArgumentException("NEC " + what + " must be 0..65535, got " + value);
        }
    }
}
