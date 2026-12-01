package com.umote.remote.ir;

import android.content.Context;
import android.content.pm.PackageManager;
import android.hardware.ConsumerIrManager;
import android.os.Build;

import java.util.ArrayList;
import java.util.List;

/**
 * One-shot detection of what this phone can actually do with infrared.
 * Never throws; every failure is captured in the returned object.
 */
public final class IrCapabilities {

    public static final String FEATURE = PackageManager.FEATURE_CONSUMER_IR; // "android.hardware.consumerir"

    public final boolean featureDeclared;
    public final boolean serviceAvailable;
    public final boolean emitterPresent;
    /** Supported carrier ranges in Hz as reported by Android, e.g. [[36000, 38000]...]; empty if not reported. */
    public final List<int[]> frequencyRanges;
    public final String detectionError;

    final ConsumerIrManager manager; // null when unavailable; package-private on purpose

    private IrCapabilities(boolean featureDeclared, boolean serviceAvailable, boolean emitterPresent,
                           List<int[]> frequencyRanges, String detectionError, ConsumerIrManager manager) {
        this.featureDeclared = featureDeclared;
        this.serviceAvailable = serviceAvailable;
        this.emitterPresent = emitterPresent;
        this.frequencyRanges = frequencyRanges;
        this.detectionError = detectionError;
        this.manager = manager;
    }

    public static IrCapabilities detect(Context context) {
        boolean feature = false;
        String error = null;
        try {
            feature = context.getPackageManager().hasSystemFeature(FEATURE);
        } catch (RuntimeException e) {
            error = "PackageManager.hasSystemFeature failed: " + e.getMessage();
        }

        ConsumerIrManager cim = null;
        try {
            cim = (ConsumerIrManager) context.getSystemService(Context.CONSUMER_IR_SERVICE);
        } catch (RuntimeException e) {
            error = (error == null ? "" : error + "; ") + "CONSUMER_IR_SERVICE failed: " + e.getMessage();
        }
        boolean service = cim != null;

        boolean emitter = false;
        List<int[]> ranges = new ArrayList<>();
        if (service) {
            try {
                if (Build.VERSION.SDK_INT >= 21) {
                    emitter = cim.hasIrEmitter();
                } else {
                    emitter = true; // no way to ask before 21; try anyway
                }
            } catch (RuntimeException e) {
                error = (error == null ? "" : error + "; ") + "hasIrEmitter() failed: " + e.getMessage();
            }
            try {
                ConsumerIrManager.CarrierFrequencyRange[] cf = cim.getCarrierFrequencies();
                if (cf != null) {
                    for (ConsumerIrManager.CarrierFrequencyRange r : cf) {
                        ranges.add(new int[]{r.getMinFrequency(), r.getMaxFrequency()});
                    }
                }
            } catch (RuntimeException e) {
                error = (error == null ? "" : error + "; ") + "getCarrierFrequencies() failed: " + e.getMessage();
            }
        }

        return new IrCapabilities(feature, service, emitter, ranges, error, cim);
    }

    public boolean usable() {
        return serviceAvailable && emitterPresent;
    }

    /** True when {@code hz} is inside a reported supported range, or when no ranges were reported. */
    public boolean supports(int hz) {
        if (frequencyRanges.isEmpty()) {
            return true; // device doesn't report ranges — try and see
        }
        for (int[] range : frequencyRanges) {
            if (hz >= range[0] && hz <= range[1]) {
                return true;
            }
        }
        return false;
    }

    /** Closest supported frequency; without an explicit tolerance only exact support is accepted. */
    public Integer nearestSupported(int hz) {
        return nearestSupported(hz, 0);
    }

    /** Closest supported frequency within the caller's protocol-published tolerance, or null. */
    public Integer nearestSupported(int hz, int maxDeltaHz) {
        return nearestSupported(hz, frequencyRanges, maxDeltaHz);
    }

    /** Pure helper so carrier-range behavior can be unit-tested without Android hardware. */
    static Integer nearestSupported(int hz, List<int[]> ranges, int maxDeltaHz) {
        if (maxDeltaHz < 0) throw new IllegalArgumentException("maxDeltaHz must be non-negative");
        if (ranges == null || ranges.isEmpty()) return hz; // Android/OEM reported no ranges
        Integer best = null;
        int bestDistance = Integer.MAX_VALUE;
        for (int[] range : ranges) {
            if (range == null || range.length < 2 || range[0] > range[1]) continue;
            int clamped = Math.max(range[0], Math.min(hz, range[1]));
            int distance = Math.abs(clamped - hz);
            if (distance < bestDistance) {
                bestDistance = distance;
                best = clamped;
            }
        }
        return best != null && bestDistance <= maxDeltaHz ? best : null;
    }

    public String frequencyDescription() {
        if (frequencyRanges.isEmpty()) {
            return "not reported by the device";
        }
        StringBuilder sb = new StringBuilder();
        for (int[] range : frequencyRanges) {
            if (sb.length() > 0) {
                sb.append(", ");
            }
            sb.append(range[0]).append("–").append(range[1]).append(" Hz");
        }
        return sb.toString();
    }

    /** Human-readable diagnostics block. Never fabricates — reports exactly what was detected. */
    public String report() {
        StringBuilder sb = new StringBuilder();
        sb.append("Feature android.hardware.consumerir: ").append(featureDeclared ? "YES" : "NO").append('\n');
        sb.append("CONSUMER_IR_SERVICE obtained:     ").append(serviceAvailable ? "YES" : "NO").append('\n');
        sb.append("IR emitter present (hasIrEmitter): ").append(emitterPresent ? "YES" : "NO").append('\n');
        sb.append("Supported carrier ranges:         ").append(frequencyDescription()).append('\n');
        if (detectionError != null) {
            sb.append("Detection warnings:               ").append(detectionError).append('\n');
        }
        return sb.toString();
    }

    /** One-line status for the IR chip / status line. */
    public String shortStatus() {
        if (usable()) {
            return "IR ✓";
        }
        if (!featureDeclared) {
            return "NO IR";
        }
        if (!serviceAvailable) {
            return "IR ?";
        }
        return "NO IR";
    }
}
