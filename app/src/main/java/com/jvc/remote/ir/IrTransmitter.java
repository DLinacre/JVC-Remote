package com.jvc.remote.ir;

import android.content.Context;
import android.hardware.ConsumerIrManager;

/**
 * Validates and transmits IR patterns through Android's supported Consumer IR API.
 *
 * Carrier frequencies are checked against the ranges Android reports (when it
 * reports any); if the exact frequency is unsupported but one within 2500 Hz
 * is, the nearest is used and the substitution is reported honestly.
 */
public final class IrTransmitter {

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

    /** Convenience: build and send using a protocol encoder. Never throws. */
    public IrResult send(int carrierHz, int[] pattern) {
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
            Integer nearest = capabilities.nearestSupported(carrierHz);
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
            cim.transmit(target, pattern);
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

    private void setLast(IrResult result, String detail) {
        lastResult = result;
        lastDetail = detail;
        if (result == IrResult.OK) {
            lastSentAtMillis = System.currentTimeMillis();
        }
    }

    /**
     * Pattern rules for ConsumerIrManager. The documented contract only
     * requires the pattern to start with a mark and alternate mark/space
     * segments with positive microsecond durations — the pattern may end
     * with a space (RC5 frames ending in a logical 1 do). Every segment is
     * positive, no segment is absurdly long, and the total duration is
     * sanity-checked. Returns null when valid.
     */
    public static String validatePattern(int[] pattern) {
        if (pattern == null) {
            return "pattern is null";
        }
        if (pattern.length < 2) {
            return "pattern too short: " + pattern.length + " segment(s)";
        }
        // position 0 is a mark, and marks sit at even indices — guaranteed if we
        // built the pattern correctly; nothing else to check for parity.
        long total = 0L;
        for (int i = 0; i < pattern.length; i++) {
            int v = pattern[i];
            if (v <= 0) {
                return "segment " + i + " is not positive: " + v;
            }
            if (v > 1_000_000) {
                return "segment " + i + " is absurdly long: " + v + " µs";
            }
            total += v;
        }
        if (total > 5_000_000L) {
            return "pattern total length exceeds 5 s: " + total + " µs";
        }
        return null;
    }
}
