package com.jvc.remote.ir;

/**
 * Classic JVC 16-bit IR protocol ("RC_PROTO_JVC" family).
 *
 * Verified against a hardware-captured JVC remote dump
 * (Flipper-IRDB: TVs/JVC/JVC_RMT-JR01.ir, raw 38 kHz capture):
 *
 *   leader/header : 8500 µs mark, 4240 µs space
 *   bit cell      : 527 µs mark, then 1591 µs space = logical 1,
 *                   525 µs space = logical 0
 *   frame         : custom/address byte then command (OBC) byte, LSB first
 *   frame trailer : one 527 µs mark
 *   repeat        : the original remote sends the frame twice with a ~20.5 ms
 *                   gap, so this encoder does the same by default
 *   carrier       : 38 kHz
 *
 * Example (markers only; LSB first): power = 03 17 → header + bits of 0x03,
 * 0x17 + mark, gap, same again.
 */
public final class JvcProtocol {

    public static final String NAME = "JVC 16-bit";
    public static final int CARRIER = 38000;

    static final int HEADER_MARK = 8500;
    static final int HEADER_SPACE = 4240;
    static final int BIT_MARK = 527;
    static final int ONE_SPACE = 1591;
    static final int ZERO_SPACE = 525;
    static final int FRAME_GAP = 20500;
    static final int REPEATS = 2;

    private JvcProtocol() {}

    public static boolean isValidByte(int value) {
        return value >= 0 && value <= 255;
    }

    /** A single frame. Exposed for tests and for protocols that don't repeat. */
    public static int[] encodeFrame(int address, int obc) {
        if (!isValidByte(address) || !isValidByte(obc)) {
            throw new IllegalArgumentException("address and obc must be 0..255");
        }
        int[] frame = new int[2 + 16 * 2 + 1];
        int i = 0;
        frame[i++] = HEADER_MARK;
        frame[i++] = HEADER_SPACE;
        i = writeByte(frame, i, address);
        i = writeByte(frame, i, obc);
        frame[i] = BIT_MARK;
        return frame;
    }

    /** What the original remote does: the frame twice, separated by a gap. */
    public static int[] encode(int address, int obc) {
        int[] first = encodeFrame(address, obc);
        int[] second = encodeFrame(address, obc);
        int[] out = new int[first.length + 1 + second.length];
        System.arraycopy(first, 0, out, 0, first.length);
        out[first.length] = FRAME_GAP;
        System.arraycopy(second, 0, out, first.length + 1, second.length);
        return out;
    }

    private static int writeByte(int[] out, int i, int value) {
        for (int bit = 0; bit < 8; bit++) {
            out[i++] = BIT_MARK;
            out[i++] = ((value >> bit) & 1) == 1 ? ONE_SPACE : ZERO_SPACE;
        }
        return i;
    }
}
