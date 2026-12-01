package com.umote.remote.ir;

/**
 * Raw timing passthrough for Flipper-IRDB entries that have no parsed protocol.
 * Values are microseconds and must alternate mark/space starting with a mark.
 */
public final class RawProtocol {

    public static final String NAME = "Raw timing";
    public static final int DEFAULT_CARRIER = 38000;

    private RawProtocol() { }

    public static int[] encode(int[] timings) {
        if (timings == null || timings.length < 2) {
            throw new IllegalArgumentException("Raw pattern needs at least one mark and one space");
        }
        int[] out = new int[timings.length];
        int size = 0;
        boolean lastMark = false;
        for (int i = 0; i < timings.length; i++) {
            int value = timings[i];
            if (value <= 0) {
                throw new IllegalArgumentException("Raw segment " + i + " must be positive: " + value);
            }
            boolean mark = i % 2 == 0;
            if (size == 0) {
                if (!mark) continue;
                out[size++] = value;
            } else if (lastMark == mark) {
                out[size - 1] += value;
            } else {
                out[size++] = value;
            }
            lastMark = mark;
        }
        if (size < 2) {
            throw new IllegalArgumentException("Raw pattern has no complete mark/space pair");
        }
        int[] result = new int[size];
        System.arraycopy(out, 0, result, 0, size);
        String error = IrTransmitter.validatePattern(result);
        if (error != null) {
            throw new IllegalArgumentException("Invalid raw pattern: " + error);
        }
        return result;
    }
}
