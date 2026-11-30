package com.jvc.remote;

import android.content.Context;
import android.hardware.ConsumerIrManager;
import android.os.Build;

/**
 * IR blaster support using the classic JVC 16-bit protocol:
 * 38 kHz carrier, 3300µs/1600µs header, then 16 bits (address byte then
 * command byte, LSB first), each bit a 600µs mark followed by 1500µs (one)
 * or 450µs (zero) of space, ending with a 600µs mark.
 */
final class IrBlaster {

    private final ConsumerIrManager irManager;

    IrBlaster(Context context) {
        ConsumerIrManager cim = null;
        try {
            if (context.getPackageManager().hasSystemFeature("android.hardware.consumerir")) {
                cim = (ConsumerIrManager) context.getSystemService(Context.CONSUMER_IR_SERVICE);
            }
        } catch (Exception ignored) {
            // no IR hardware / service
        }
        irManager = cim;
    }

    boolean isAvailable() {
        if (irManager == null) {
            return false;
        }
        if (Build.VERSION.SDK_INT >= 21 && !irManager.hasIrEmitter()) {
            return false;
        }
        return true;
    }

    /** Send one 16-bit JVC frame. Returns false if IR is unavailable. */
    boolean send(int device, int obc) {
        if (!isAvailable()) {
            return false;
        }
        int[] pattern = buildPattern(device, obc);
        try {
            irManager.transmit(38000, pattern);
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    static int[] buildPattern(int device, int obc) {
        int[] out = new int[2 + 16 * 2 + 1];
        int i = 0;
        out[i++] = 3300; // header mark
        out[i++] = 1600; // header space
        i = writeByte(out, i, device);
        i = writeByte(out, i, obc);
        out[i] = 600;    // trailing mark
        return out;
    }

    private static int writeByte(int[] out, int i, int value) {
        for (int bit = 0; bit < 8; bit++) {
            out[i++] = 600;
            out[i++] = ((value >> bit) & 1) == 1 ? 1500 : 450;
        }
        return i;
    }
}
