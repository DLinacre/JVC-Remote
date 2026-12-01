package com.umote.remote.ir;

import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;

import static org.junit.Assert.*;

/** Carrier support policy tested without a phone or IR hardware. */
public class IrCapabilitiesTest {

    @Test
    public void allowsJvcCarrierAdjustmentInsideOfficialFourHundredHzTolerance() {
        assertEquals(Integer.valueOf(38_000), IrCapabilities.nearestSupported(
                JvcProtocol.CARRIER, Collections.singletonList(new int[]{38_000, 38_000}),
                JvcProtocol.CARRIER_TOLERANCE));
        assertEquals(Integer.valueOf(37_500), IrCapabilities.nearestSupported(
                JvcProtocol.CARRIER, Collections.singletonList(new int[]{37_500, 37_500}),
                JvcProtocol.CARRIER_TOLERANCE));
    }

    @Test
    public void rejectsJvcCarrierOutsideOfficialTolerance() {
        assertNull(IrCapabilities.nearestSupported(37_900,
                Collections.singletonList(new int[]{38_301, 38_500}), 400));
        assertNull(IrCapabilities.nearestSupported(37_900,
                Collections.singletonList(new int[]{37_499, 37_499}), 400));
    }

    @Test
    public void protocolsWithoutPublishedToleranceRequireExactFrequency() {
        assertEquals(Integer.valueOf(36_000), IrCapabilities.nearestSupported(
                36_000, Collections.singletonList(new int[]{35_900, 36_000}), 0));
        assertNull(IrCapabilities.nearestSupported(
                36_000, Collections.singletonList(new int[]{35_500, 35_999}), 0));
    }

    @Test
    public void picksNearestSupportedRangeOnlyWithinRequestedTolerance() {
        assertEquals(Integer.valueOf(38_000), IrCapabilities.nearestSupported(37_900,
                Arrays.asList(new int[]{35_000, 36_000}, new int[]{38_000, 39_000}), 400));
        assertEquals(Integer.valueOf(38_000), IrCapabilities.nearestSupported(37_900,
                Collections.singletonList(new int[]{38_000, 39_000}), 400));
    }

    @Test
    public void absentRangeReportMeansTryRequestedFrequency() {
        assertEquals(Integer.valueOf(37_900), IrCapabilities.nearestSupported(37_900, null, 0));
        assertEquals(Integer.valueOf(37_900), IrCapabilities.nearestSupported(37_900,
                Collections.<int[]>emptyList(), 0));
    }

    @Test(expected = IllegalArgumentException.class)
    public void negativeCarrierToleranceRejected() {
        IrCapabilities.nearestSupported(37_900, Collections.<int[]>emptyList(), -1);
    }
}
