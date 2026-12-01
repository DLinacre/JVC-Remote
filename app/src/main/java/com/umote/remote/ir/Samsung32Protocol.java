package com.umote.remote.ir;

/**
 * Samsung 32-bit IR protocol, as used by the JVC LT-49HW97U (remote RM-C3311)
 * captured in Flipper-IRDB (TVs/JVC/JVC_LT-49HW97U.ir, protocol Samsung32,
 * address 0x0E).
 *
 *   carrier  : 38 kHz
 *   leader   : 4500 µs mark, 4500 µs space
 *   frame    : address byte, bitwise-NOT address byte, command byte,
 *              bitwise-NOT command byte — each LSB first
 *   bit cell : 560 µs mark, then 1680 µs space = logical 1,
 *              560 µs space = logical 0
 *   trailer  : one 560 µs mark
 *   repeat   : the original sends the frame twice separated by ~20 ms
 */
public final class Samsung32Protocol {

    public static final String NAME = "Samsung 32-bit";
    public static final int CARRIER = 38000;

    static final int HEADER_MARK = 4500;
    static final int HEADER_SPACE = 4500;
    static final int BIT_MARK = 560;
    static final int ONE_SPACE = 1680;
    static final int ZERO_SPACE = 560;
    static final int FRAME_GAP = 20500;

    private Samsung32Protocol() {}

    public static boolean isValidByte(int value) {
        return value >= 0 && value <= 255;
    }

    public static int[] encodeFrame(int address, int command) {
        if (!isValidByte(address) || !isValidByte(command)) {
            throw new IllegalArgumentException("address and command must be 0..255");
        }
        int[] payload = {address & 0xFF, (~address) & 0xFF, command & 0xFF, (~command) & 0xFF};
        int[] frame = new int[2 + 32 * 2 + 1];
        int i = 0;
        frame[i++] = HEADER_MARK;
        frame[i++] = HEADER_SPACE;
        for (int value : payload) {
            for (int bit = 0; bit < 8; bit++) {
                frame[i++] = BIT_MARK;
                frame[i++] = ((value >> bit) & 1) == 1 ? ONE_SPACE : ZERO_SPACE;
            }
        }
        frame[i] = BIT_MARK;
        return frame;
    }

    public static int[] encode(int address, int command) {
        int[] first = encodeFrame(address, command);
        int[] second = encodeFrame(address, command);
        int[] out = new int[first.length + 1 + second.length];
        System.arraycopy(first, 0, out, 0, first.length);
        out[first.length] = FRAME_GAP;
        System.arraycopy(second, 0, out, first.length + 1, second.length);
        return out;
    }
}
