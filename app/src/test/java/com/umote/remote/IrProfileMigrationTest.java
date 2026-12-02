package com.umote.remote;

import com.umote.remote.ir.IrCodeDatabase;
import com.umote.remote.ir.IrProfile;
import com.umote.remote.ir.IrProfileMigration;
import com.umote.remote.ir.IrProtocols;

import org.junit.Test;

import java.util.Arrays;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class IrProfileMigrationTest {

    @Test
    public void onlyLegacyIndexZeroMigratesToVerifiedJvcCapture() {
        assertEquals("jvc_16bit_0x03", IrProfileMigration.fromLegacyIndex(0));
        assertNull(IrProfileMigration.fromLegacyIndex(1));
        assertNull(IrProfileMigration.fromLegacyIndex(2));
        assertNull(IrProfileMigration.fromLegacyIndex(3));
        assertNull(IrProfileMigration.fromLegacyIndex(-1));
    }

    @Test
    public void retiredProfilesAreRejectedWhileKnownProfilesRemainSelectable() {
        assertEquals("jvc_16bit_0x03",
                IrProfileMigration.retainKnownProfileId("jvc_16bit_0x03"));
        assertNull(IrProfileMigration.retainKnownProfileId("jvc_16bit_0x0f"));
        assertNull(IrProfileMigration.retainKnownProfileId("jvc_16bit_0x01"));
        assertNull(IrProfileMigration.retainKnownProfileId("jvc_16bit_0x02"));
        assertNull(IrProfileMigration.retainKnownProfileId("jvc_16bit_0x04"));
        assertNull(IrProfileMigration.retainKnownProfileId(""));
        assertNull(IrProfileMigration.retainKnownProfileId(null));
    }

    @Test
    public void migrateSavedProfileIdOnlyDiscardsExplicitlyRetiredOrBlankIds() {
        // Retired pre-1.4 synthetic JVC profiles are explicitly listed and discarded
        for (String retired : IrProfileMigration.RETIRED_PROFILE_IDS) {
            assertTrue(IrProfileMigration.isRetiredProfileId(retired));
            assertNull(IrProfileMigration.migrateSavedProfileId(retired));
        }
        assertNull(IrProfileMigration.migrateSavedProfileId(null));
        assertNull(IrProfileMigration.migrateSavedProfileId(""));
        assertNull(IrProfileMigration.migrateSavedProfileId("none"));

        // Valid built-in, universal, and custom/unrecognised profile IDs are preserved
        assertEquals("jvc_16bit_0x03",
                IrProfileMigration.migrateSavedProfileId("jvc_16bit_0x03"));
        assertEquals("Samsung_UE40J5",
                IrProfileMigration.migrateSavedProfileId("Samsung_UE40J5"));
        assertEquals("custom_user_saved_profile_id",
                IrProfileMigration.migrateSavedProfileId("custom_user_saved_profile_id"));
    }

    @Test
    public void irButtonsNeverTransmitVolumeCodeForNonVolumeActions() {
        for (IrProfile profile : IrCodeDatabase.available()) {
            int[] volUpPattern = profile.supports("vol_up")
                    ? IrProtocols.encode(profile, "vol_up") : null;
            int[] volDownPattern = profile.supports("vol_down")
                    ? IrProtocols.encode(profile, "vol_down") : null;
            for (String action : RemoteActions.MAIN) {
                if ("vol_up".equals(action) || "vol_down".equals(action)) {
                    continue;
                }
                if (!profile.supports(action)) {
                    continue;
                }
                int[] pattern = IrProtocols.encode(profile, action);
                assertNotNull(pattern);
                if (volUpPattern != null) {
                    assertFalse("Profile " + profile.id + " action " + action
                                    + " must not transmit vol_up pattern",
                            Arrays.equals(volUpPattern, pattern));
                }
                if (volDownPattern != null) {
                    assertFalse("Profile " + profile.id + " action " + action
                                    + " must not transmit vol_down pattern",
                            Arrays.equals(volDownPattern, pattern));
                }
            }
        }
    }
}
