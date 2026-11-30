package com.jvc.remote.ir;

import org.junit.Test;

import static org.junit.Assert.*;

/** Pattern validation rules for ConsumerIrManager. Never a hardware test — pure validation. */
public class IrTransmitterTest {

    @Test
    public void validPatternPasses() {
        assertNull(IrTransmitter.validatePattern(new int[]{8500, 4240, 527, 525, 527}));
    }

    @Test
    public void firstSegmentMustBeMarkedAsAnIrMark() {
        assertNotNull(IrTransmitter.validatePattern(new int[]{527, 525}, new boolean[]{false, true}));
    }

    @Test
    public void markAndSpacePhasesMustAlternate() {
        assertNotNull(IrTransmitter.validatePattern(new int[]{527, 525, 527}, new boolean[]{true, true, true}));
    }

    @Test
    public void phaseMetadataMustMatchPatternLength() {
        assertNotNull(IrTransmitter.validatePattern(new int[]{527, 525}, new boolean[]{true}));
    }

    @Test
    public void nullPatternRejected() {
        assertNotNull(IrTransmitter.validatePattern(null));
    }

    @Test
    public void singleSegmentPatternRejected() {
        assertNotNull(IrTransmitter.validatePattern(new int[]{527}));
    }

    @Test
    public void evenLengthPatternIsLegalWhenItStartsWithAMark() {
        // RC5 frames ending in a logical 1 finish with a space — the
        // documented contract only requires the pattern to start with a mark.
        assertNull(IrTransmitter.validatePattern(new int[]{889, 889, 889, 889}));
    }

    @Test
    public void zeroSegmentRejected() {
        assertNotNull(IrTransmitter.validatePattern(new int[]{527, 0, 527}));
    }

    @Test
    public void negativeSegmentRejected() {
        assertNotNull(IrTransmitter.validatePattern(new int[]{527, -525, 527}));
    }

    @Test
    public void singleLongSegmentIsAllowedWhenWholePatternIsUnderAndroidLimit() {
        assertNull(IrTransmitter.validatePattern(new int[]{527, 1_500_000}));
    }

    @Test
    public void exactlyTwoSecondsIsRejectedBecauseAndroidRequiresShorterThanTwoSeconds() {
        assertNotNull(IrTransmitter.validatePattern(new int[]{1_000_000, 1_000_000}));
    }

    @Test
    public void justUnderTwoSecondsIsAllowed() {
        assertNull(IrTransmitter.validatePattern(new int[]{1_000_000, 999_999}));
    }

    @Test
    public void absurdTotalRejected() {
        assertNotNull(IrTransmitter.validatePattern(new int[]{900_000, 900_000, 900_000}));
    }

    @Test
    public void emptyPatternRejected() {
        assertNotNull(IrTransmitter.validatePattern(new int[0]));
    }

    @Test
    public void allProfilesProduceTransmittablePatterns() {
        for (IrProfile profile : IrCodeDatabase.all()) {
            for (String action : profile.commands.keySet()) {
                int[] pattern = IrProtocols.encode(profile, profile.command(action));
                assertNull("pattern for " + profile.id + ":" + action + " must pass validation",
                        IrTransmitter.validatePattern(pattern));
            }
        }
    }
}
