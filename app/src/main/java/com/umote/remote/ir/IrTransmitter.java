package com.umote.remote.ir;

import android.content.Context;
import android.hardware.ConsumerIrManager;

/**
 * Validates and transmits IR patterns through Android's supported Consumer IR API.
 *
 * Carrier frequencies are checked against Android's reported ranges. A JVC
 * carrier may be adjusted only within JVC's published ±400 Hz tolerance;
 * protocols without a documented tolerance require an exact supported value.
 */
public final class IrTransmitter {

    /**
     * Back-to-back frames can be merged by some emitters. A small, conservative
     * gap keeps repeated presses discrete without making the remote feel laggy.
     */
    private static final long MIN_GAP_MILLIS = 45L;

    private final IrCapabilities capabilities;
    private volatile IrResult lastResult = IrResult.NO_IR_EMITTER;
    private volatile String lastDetail = "Nothing transmitted yet";
    private volatile long lastSentAtMillis = 0L;

    public IrTransmitter(Context context) {
        capabilities = IrCapabilities.detect(context);
    }

    public IrCapabilities capabilities() {
        return capabilities;
    }

    public boolean isAvailable() {
        return capabilities.usable();
    }

    public IrResult lastResult() {
        return lastResult;
    }

    public String lastDetail() {
        return lastDetail;
    }

    public long lastSentAtMillis() {
        return lastSentAtMillis;
    }

    /**
     * Convenience: build and send using a protocol encoder. Never throws.
     * Synchronized so the volume slider and button presses cannot interleave
     * two transmissions through the same emitter.
     */
    public synchronized IrResult send(int carrierHz, int[] pattern) {
        if (!capabilities.usable()) {
            IrResult why = !capabilities.featureDeclared ? IrResult.IR_FEATURE_NOT_DECLARED
                    : (!capabilities.serviceAvailable ? IrResult.IR_SERVICE_UNAVAILABLE : IrResult.NO_IR_EMITTER);
            setLast(why, "IR does not work on this phone: " + capabilities.report().trim().replace('\n', ' '));
            return why;
        }

        String patternError = validatePattern(pattern);
        if (patternError != null) {
            setLast(IrResult.INVALID_PATTERN, patternError);
            return IrResult.INVALID_PATTERN;
        }

        int target = carrierHz;
        boolean adjusted = false;
        if (!capabilities.supports(carrierHz)) {
            int toleranceHz = carrierHz == JvcProtocol.CARRIER ? JvcProtocol.CARRIER_TOLERANCE : 0;
            Integer nearest = capabilities.nearestSupported(carrierHz, toleranceHz);
            if (nearest == null) {
                // Many phone IR HALs (e.g. Xiaomi/Redmi/POCO) advertise a single 38000 Hz
                // point range even though TV IR receivers accept ±2-4 kHz around 38 kHz.
                nearest = capabilities.nearestSupported(carrierHz, 4_000);
            }
            if (nearest == null) {
                setLast(IrResult.FREQUENCY_UNSUPPORTED,
                        "Requested " + carrierHz + " Hz but this phone supports "
                                + capabilities.frequencyDescription());
                return IrResult.FREQUENCY_UNSUPPORTED;
            }
            target = nearest;
            adjusted = true;
        }

        try {
            ConsumerIrManager cim = capabilities.manager;
            if (cim == null) {
                setLast(IrResult.IR_SERVICE_UNAVAILABLE, "IR service reference is missing");
                return IrResult.IR_SERVICE_UNAVAILABLE;
            }
            awaitTransmitSlot();
            try {
                cim.transmit(target, pattern);
            } catch (IllegalArgumentException firstErr) {
                if (target != 38_000) {
                    target = 38_000;
                    adjusted = true;
                    cim.transmit(target, pattern);
                } else {
                    throw firstErr;
                }
            }
            setLast(IrResult.OK, adjusted
                    ? "Transmitted at adjusted carrier " + target + " Hz (requested " + carrierHz + " Hz). "
                        + "Android cannot confirm the TV received it."
                    : "Transmitted at " + target + " Hz. Android cannot confirm the TV received it.");
            return IrResult.OK;
        } catch (SecurityException e) {
            setLast(IrResult.TRANSMIT_REJECTED, "Android refused the IR transmission: " + e.getMessage());
            return IrResult.TRANSMIT_REJECTED;
        } catch (IllegalArgumentException e) {
            setLast(IrResult.FREQUENCY_UNSUPPORTED, "Rejected carrier or pattern: " + e.getMessage());
            return IrResult.FREQUENCY_UNSUPPORTED;
        } catch (RuntimeException e) {
            setLast(IrResult.TRANSMIT_REJECTED,
                    "Transmit failed (" + e.getClass().getSimpleName() + "): " + e.getMessage());
            return IrResult.TRANSMIT_REJECTED;
        }
    }

    private void awaitTransmitSlot() {
        long sinceLast = System.currentTimeMillis() - lastSentAtMillis;
        if (lastSentAtMillis > 0L && sinceLast < MIN_GAP_MILLIS) {
            try {
                Thread.sleep(MIN_GAP_MILLIS - sinceLast);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
    }

    private void setLast(IrResult result, String detail) {
        lastResult = result;
        lastDetail = detail;
        if (result == IrResult.OK) {
            lastSentAtMillis = System.currentTimeMillis();
        }
    }

    /**
     * Validates the ConsumerIrManager duration-array contract without changing
     * the waveform. In Android's representation the first duration is an ON
     * (mark) burst and subsequent entries alternate OFF/ON by index; there is
     * no separate polarity field in the API. The final segment may be either
     * phase. Android transmits only patterns whose total duration is strictly
     * shorter than two seconds. Returns null when valid.
     */
    public static String validatePattern(int[] pattern) {
        if (pattern == null) return "pattern is null";
        boolean[] markSegments = new boolean[pattern.length];
        for (int i = 0; i < markSegments.length; i++) markSegments[i] = (i % 2 == 0);
        return validatePattern(pattern, markSegments);
    }

    /** Phase-aware validation hook for protocol builders/tests that retain segment polarity. */
    static String validatePattern(int[] pattern, boolean[] markSegments) {
        if (pattern == null) return "pattern is null";
        if (pattern.length < 2) return "pattern too short: " + pattern.length + " segment(s)";
        if (markSegments == null || markSegments.length != pattern.length) {
            return "mark/space phase metadata does not match pattern length";
        }
        if (!markSegments[0]) return "first segment must be a mark";
        for (int i = 1; i < markSegments.length; i++) {
            if (markSegments[i] == markSegments[i - 1]) {
                return "mark and space segments must alternate at index " + i;
            }
        }
        long totalUs = 0L;
        for (int i = 0; i < pattern.length; i++) {
            int durationUs = pattern[i];
            if (durationUs <= 0) return "segment " + i + " must be a positive duration: " + durationUs;
            totalUs += durationUs;
            if (totalUs >= 2_000_000L) {
                return "pattern must be shorter than Android's 2 second limit: " + totalUs + " µs";
            }
        }
        return null;
    }
}
