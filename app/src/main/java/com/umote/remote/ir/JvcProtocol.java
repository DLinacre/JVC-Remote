package com.umote.remote.ir;

/**
 * JVC's documented 16-bit pulse-interval IR protocol.
 *
 * The first transmission word is [header, custom-code byte, data-code byte,
 * final mark]. The following word is [same 16 bits, final mark] without a
 * second header. The word-space is derived from the total number of one bits.
 *
 * Timing source: JVC RemoteCodes.pdf, "Physical Specification for JVC
 * Infrared Remote Control"; command values for custom code 0x03 are cross-
 * checked against the independent Flipper-IRDB JVC RMT-JR01 raw capture.
 *
 * This is protocol/data evidence, not proof that the Android app has controlled
 * a physical television. The TV must be tested by a person.
 */
public final class JvcProtocol {

    public static final String NAME = "JVC 16-bit";
    public static final int CARRIER = 37_900;
    public static final int CARRIER_TOLERANCE = 400;

    // JVC RemoteCodes.pdf nominal timing values (microseconds).
    static final int HEADER_MARK = 8_440;
    static final int HEADER_SPACE = 4_220;
    static final int BIT_MARK = 527;
    static final int ZERO_INTERVAL = 1_055;
    static final int ONE_INTERVAL = 2_110;
    static final int ZERO_SPACE = ZERO_INTERVAL - BIT_MARK;
    static final int ONE_SPACE = ONE_INTERVAL - BIT_MARK;
    static final int FINAL_MARK = 527;
    static final int WORD_CYCLE = 46_420;
    static final int GAP_BASE = 16_880 + 527;
    static final int INTERVAL_INCREMENT_PER_ONE = 1_055;
    static final int GAP_TOLERANCE = 2_000;
    static final int MARK_TOLERANCE = 60;
    static final int ZERO_INTERVAL_TOLERANCE = 60;
    static final int ONE_INTERVAL_TOLERANCE = 100;

    private static final int DATA_BITS = 16;

    private JvcProtocol() { }

    public static boolean isValidByte(int value) {
        return value >= 0 && value <= 0xff;
    }

    /**
     * Encodes a single JVC word, including the header. JVC wire order is
     * custom code first and data code second, each byte sent LSB-first.
     */
    public static int[] encodeFrame(int customCode, int dataCode) {
        validateBytes(customCode, dataCode);
        int[] frame = new int[2 + DATA_BITS * 2 + 1];
        int i = 0;
        frame[i++] = HEADER_MARK;
        frame[i++] = HEADER_SPACE;
        i = writeByte(frame, i, customCode);
        i = writeByte(frame, i, dataCode);
        frame[i] = FINAL_MARK;
        return frame;
    }

    /**
     * Encodes the documented two-word transmission. Only word one has a
     * header. The single inter-word space is computed using JVC's equation:
     * 46,420 - 16,880 - 527 - (number of one bits * 1,055).
     */
    public static int[] encode(int customCode, int dataCode) {
        validateBytes(customCode, dataCode);
        int firstOnes = Integer.bitCount(dataCode) + Integer.bitCount(customCode);
        int gap = wordGapForOneBits(firstOnes);
        int[] first = encodeFrame(customCode, dataCode);
        int[] second = encodeWordWithoutHeader(customCode, dataCode);
        int[] result = new int[first.length + 1 + second.length];
        System.arraycopy(first, 0, result, 0, first.length);
        result[first.length] = gap;
        System.arraycopy(second, 0, result, first.length + 1, second.length);
        String validation = validatePattern(result);
        if (validation != null) {
            throw new IllegalStateException("Generated invalid JVC pattern: " + validation);
        }
        return result;
    }

    /** JVC's published gap formula; argument counts ones in both bytes. */
    public static int wordGapForOneBits(int numberOfOneBits) {
        if (numberOfOneBits < 0 || numberOfOneBits > DATA_BITS) {
            throw new IllegalArgumentException("one-bit count must be 0..16");
        }
        return WORD_CYCLE - GAP_BASE - numberOfOneBits * INTERVAL_INCREMENT_PER_ONE;
    }

    /** Validates a generated JVC transmission against its word structure and published tolerances. */
    public static String validatePattern(int[] pattern) {
        if (pattern == null) return "JVC pattern is null";
        if (pattern.length != 69) return "JVC pattern must have 69 segments, got " + pattern.length;
        if (pattern[0] != HEADER_MARK || pattern[1] != HEADER_SPACE) {
            return "JVC header does not match the published nominal timings";
        }
        int firstOffset = 2;
        int gapIndex = 34;
        int secondOffset = 36;
        int oneCount = 0;
        for (int bit = 0; bit < DATA_BITS; bit++) {
            int firstMark = pattern[firstOffset + bit * 2];
            int firstSpace = pattern[firstOffset + bit * 2 + 1];
            int secondMark = pattern[secondOffset + bit * 2];
            int secondSpace = pattern[secondOffset + bit * 2 + 1];
            if (!within(firstMark, BIT_MARK, MARK_TOLERANCE)
                    || !within(secondMark, BIT_MARK, MARK_TOLERANCE)) {
                return "JVC bit mark outside ±60 µs at bit " + bit;
            }
            boolean firstOne = intervalIsOne(firstMark, firstSpace);
            boolean firstZero = intervalIsZero(firstMark, firstSpace);
            boolean secondOne = intervalIsOne(secondMark, secondSpace);
            boolean secondZero = intervalIsZero(secondMark, secondSpace);
            if ((!firstOne && !firstZero) || (!secondOne && !secondZero)) {
                return "JVC bit interval outside specification at bit " + bit;
            }
            if (firstOne != secondOne) return "JVC repeat word differs at bit " + bit;
            if (firstOne) oneCount++;
        }
        if (!within(pattern[34], FINAL_MARK, MARK_TOLERANCE)
                || !within(pattern[68], FINAL_MARK, MARK_TOLERANCE)) {
            return "JVC final mark outside ±60 µs";
        }
        int expectedGap = wordGapForOneBits(oneCount);
        if (!within(pattern[35], expectedGap, GAP_TOLERANCE)) {
            return "JVC word-space outside published ±2 ms tolerance";
        }
        // Also guard the 46.42 ms data-word cycle (+/- 2 ms).
        long bitCycle = 0;
        for (int bit = 0; bit < DATA_BITS; bit++) {
            bitCycle += pattern[firstOffset + bit * 2] + pattern[firstOffset + bit * 2 + 1];
        }
        long measuredWordCycle = bitCycle + pattern[34] + pattern[35];
        if (Math.abs(measuredWordCycle - WORD_CYCLE) > GAP_TOLERANCE) {
            return "JVC word cycle outside 46.42 ms ±2 ms";
        }
        return null;
    }

    private static int[] encodeWordWithoutHeader(int customCode, int dataCode) {
        int[] word = new int[DATA_BITS * 2 + 1];
        int i = writeByte(word, 0, customCode);
        i = writeByte(word, i, dataCode);
        word[i] = FINAL_MARK;
        return word;
    }

    private static int writeByte(int[] out, int index, int value) {
        for (int bit = 0; bit < 8; bit++) {
            out[index++] = BIT_MARK;
            out[index++] = ((value >>> bit) & 1) == 1 ? ONE_SPACE : ZERO_SPACE;
        }
        return index;
    }

    private static void validateBytes(int customCode, int dataCode) {
        if (!isValidByte(customCode) || !isValidByte(dataCode)) {
            throw new IllegalArgumentException("custom code and data code must be 0..255");
        }
    }

    private static boolean intervalIsZero(int mark, int space) {
        return within(mark + space, ZERO_INTERVAL, ZERO_INTERVAL_TOLERANCE);
    }

    private static boolean intervalIsOne(int mark, int space) {
        return within(mark + space, ONE_INTERVAL, ONE_INTERVAL_TOLERANCE);
    }

    private static boolean within(int actual, int nominal, int tolerance) {
        return Math.abs(actual - nominal) <= tolerance;
    }
}
