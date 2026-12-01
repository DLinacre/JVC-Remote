package com.umote.remote.ir;

import org.junit.Test;

import static org.junit.Assert.*;

public class IrProfileMigrationTest {

    @Test
    public void legacyDefaultIndexMigratesToRetainedCaptureBackedProfile() {
        assertEquals("jvc_16bit_0x03", IrProfileMigration.fromLegacyIndex(0));
    }

    @Test
    public void legacyIndicesForClonedJvcFamiliesAreDiscarded() {
        for (int oldIndex = 1; oldIndex <= 4; oldIndex++) {
            assertNull("legacy index " + oldIndex + " must not revive an unsupported command map",
                    IrProfileMigration.fromLegacyIndex(oldIndex));
        }
    }

    @Test
    public void unknownAndRetiredPersistedIdsAreDiscarded() {
        assertNull(IrProfileMigration.retainKnownProfileId("jvc_16bit_0x0f"));
        assertNull(IrProfileMigration.retainKnownProfileId("unknown-profile"));
        assertNull(IrProfileMigration.retainKnownProfileId(null));
        assertNull(IrProfileMigration.retainKnownProfileId("  "));
    }

    @Test
    public void allRetainedProfileIdsSurviveMigration() {
        for (IrProfile profile : IrCodeDatabase.all()) {
            assertEquals(profile.id, IrProfileMigration.retainKnownProfileId(profile.id));
        }
    }
}
