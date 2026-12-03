package com.umote.remote;

import com.umote.remote.ir.IrCodeDatabase;
import com.umote.remote.ir.IrProfile;
import com.umote.remote.ir.IrProfileMigration;
import com.umote.remote.ir.IrProtocols;

import org.junit.BeforeClass;
import org.junit.Test;

import java.io.File;
import java.io.FileInputStream;
import java.util.Arrays;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class IrProfileMigrationTest {

    /**
     * Load the packaged catalogue explicitly so this class never depends on the
     * JVM-wide test order: with only the five curated maps loaded the volume-code
     * guard below would silently skip all 397 community maps.
     */
    @BeforeClass
    public static void loadUniversalCatalog() throws Exception {
        File asset = new File("app/src/main/assets/universal_ir.tsv");
        if (!asset.isFile()) {
            asset = new File("../app/src/main/assets/universal_ir.tsv");
        }
        if (asset.isFile()) {
            try (FileInputStream fis = new FileInputStream(asset)) {
                IrCodeDatabase.loadUniversal(fis);
            }
        }
    }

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
                if (volUpPattern != null && Arrays.equals(volUpPattern, pattern)) {
                    assertOnlySourcedDuplicate(profile, action, "vol_up");
                }
                if (volDownPattern != null && Arrays.equals(volDownPattern, pattern)) {
                    assertOnlySourcedDuplicate(profile, action, "vol_down");
                }
            }
        }
    }

    /**
     * Six community TV files store one command under two names (for example
     * Haier L42C1180 lists "Left" with the Volume Down code). Repeating that
     * waveform is the source's own data, never an invented mapping, so it is
     * allowed only when protocol, address, command and raw timings are identical.
     * Curated maps are authored in this repository and must never do it at all.
     */
    private static void assertOnlySourcedDuplicate(IrProfile profile, String action,
                                                   String volumeAction) {
        boolean curated = profile.status == IrProfile.Status.CAPTURED_IMPLEMENTED_TESTED
                || profile.status == IrProfile.Status.PHYSICALLY_VERIFIED;
        assertFalse("Curated map " + profile.id + " action " + action
                        + " must not transmit the " + volumeAction + " pattern",
                curated);
        assertEquals(profile.id + " action " + action + " must keep its own protocol",
                profile.protocolFor(volumeAction), profile.protocolFor(action));
        assertEquals(profile.id + " action " + action + " must keep its own address",
                profile.addressFor(volumeAction), profile.addressFor(action));
        assertEquals(profile.id + " action " + action + " must keep its own command",
                profile.command(volumeAction), profile.command(action));
        assertEquals(profile.id + " action " + action + " must keep its own timings",
                Arrays.toString(profile.timingsFor(volumeAction)),
                Arrays.toString(profile.timingsFor(action)));
    }
}
