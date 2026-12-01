package com.umote.remote.ir;

/* Encoder ported from libwiiir source/ir_encode.c (Apache-2.0); see NOTICE. */
/** Small biphase (Manchester) builder shared by the RC5 and RC6 encoders. */
final class ManchesterBuilder {

    private int[] values = new int[32];
    private int size = 0;

    void put(boolean mark, int micros) {
        if (micros <= 0) return;
        if (size == 0) {
            if (!mark) return; // a leading space cannot be represented by Android
            append(micros);
            return;
        }
        boolean lastMark = isMark(size - 1);
        if (lastMark == mark) {
            values[size - 1] += micros;
        } else {
            append(micros);
        }
    }

    static boolean isMark(int index) {
        return index % 2 == 0;
    }

    /** Encodes {@code len} bits MSB-first. RC5's one starts with a space; RC6's with a mark. */
    void bits(long value, int len, int halfMicros, boolean rc6) {
        for (int i = len - 1; i >= 0; i--) {
            boolean one = ((value >>> i) & 1L) != 0L;
            put(rc6 ? one : !one, halfMicros);
            put(rc6 ? !one : one, halfMicros);
        }
    }

    private void append(int micros) {
        if (size == values.length) {
            int[] grown = new int[values.length * 2];
            System.arraycopy(values, 0, grown, 0, size);
            values = grown;
        }
        values[size++] = micros;
    }

    int[] toArray() {
        int[] result = new int[size];
        System.arraycopy(values, 0, result, 0, size);
        return result;
    }
}
