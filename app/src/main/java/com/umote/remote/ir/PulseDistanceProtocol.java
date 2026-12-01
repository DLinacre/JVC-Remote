package com.umote.remote.ir;

/* Encoder ported from libwiiir source/ir_encode.c (Apache-2.0); see NOTICE. */
/**
 * Pulse-distance / pulse-width family encoder shared by NEC, Samsung, SIRC,
 * Kaseikyo, RCA, Pioneer and Flipper-style JVC.
 *
 * Timings and frame construction follow Flipper Zero's infrared encoder (the
 * reference implementation used by Flipper-IRDB, ported here from libwiiir's
 * Apache-2.0 {@code ir_encode.c}). Bits are sent LSB-first. A frame ends with a
 * trailing mark and is then padded to its nominal period, or by at least the
 * minimum gap. Repeats append another complete frame.
 *
 * Android's ConsumerIrManager accepts a duration array whose first entry is a
 * mark; this builder merges equal-polarity neighbours and drops a leading
 * space so the emitted pattern satisfies that contract.
 */
final class PulseDistanceProtocol {

    static final class Timing {
        final int headerMark;
        final int headerSpace;
        final int oneMark;
        final int oneSpace;
        final int zeroMark;
        final int zeroSpace;
        final int stopMark;
        final int period;
        final int gap;
        final int repeats;

        Timing(int headerMark, int headerSpace, int oneMark, int oneSpace,
               int zeroMark, int zeroSpace, int stopMark, int period, int gap, int repeats) {
            this.headerMark = headerMark;
            this.headerSpace = headerSpace;
            this.oneMark = oneMark;
            this.oneSpace = oneSpace;
            this.zeroMark = zeroMark;
            this.zeroSpace = zeroSpace;
            this.stopMark = stopMark;
            this.period = period;
            this.gap = gap;
            this.repeats = repeats;
        }
    }

    // Flipper / libwiiir timing tables, in microseconds.
    static final Timing NEC = new Timing(9000, 4500, 560, 1690, 560, 560, 560, 110000, 4000, 1);
    static final Timing SAMSUNG = new Timing(4500, 4500, 550, 1650, 550, 550, 550, 108000, 4000, 1);
    static final Timing KASEIKYO = new Timing(3456, 1728, 432, 1296, 432, 432, 432, 130000, 4000, 1);
    static final Timing RCA = new Timing(4000, 4000, 500, 2000, 500, 1000, 500, 0, 8000, 1);
    static final Timing PIONEER = new Timing(8500, 4225, 500, 1500, 500, 500, 500, 0, 26000, 2);
    static final Timing SIRC = new Timing(2400, 600, 1200, 600, 600, 600, 0, 45000, 10000, 3);
    static final Timing JVC = new Timing(8400, 4200, 526, 1574, 526, 524, 526, 60000, 4000, 1);

    private PulseDistanceProtocol() { }

    static int[] encode(Timing timing, long bits, int bitCount) {
        if (bitCount < 1 || bitCount > 64) {
            throw new IllegalArgumentException("bit count must be 1..64, got " + bitCount);
        }
        Builder out = new Builder();
        for (int repeat = 0; repeat < timing.repeats; repeat++) {
            int start = out.size();
            out.put(true, timing.headerMark);
            out.put(false, timing.headerSpace);
            for (int bit = 0; bit < bitCount; bit++) {
                boolean one = ((bits >>> bit) & 1L) != 0L;
                out.put(true, one ? timing.oneMark : timing.zeroMark);
                out.put(false, one ? timing.oneSpace : timing.zeroSpace);
            }
            out.put(true, timing.stopMark);
            out.pad(start, timing.period, timing.gap);
        }
        return out.toArray();
    }

    private static final class Builder {
        private int[] values = new int[64];
        private int size = 0;

        int size() {
            return size;
        }

        void put(boolean mark, int micros) {
            if (micros <= 0) return;
            if (size == 0) {
                if (!mark) return; // Android patterns must start with a mark.
                append(micros);
                return;
            }
            boolean lastMark = size % 2 == 1;
            if (lastMark == mark) {
                values[size - 1] += micros;
            } else {
                append(micros);
            }
        }

        /** Pads the frame beginning at {@code start} to period, or by at least gap. */
        void pad(int start, int period, int gap) {
            int length = 0;
            for (int i = start; i < size; i++) length += values[i];
            int padding = period > length + gap ? period - length : gap;
            put(false, padding);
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
}
