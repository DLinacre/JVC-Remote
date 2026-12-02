package com.umote.remote.ir;

import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Set;

/**
 * Safe migration from pre-1.3 integer profile preferences and explicitly
 * retired synthetic profile IDs.
 */
public final class IrProfileMigration {

    /**
     * Documented retired profile IDs from v1.3.0 that copied the 0x03 command
     * map onto unverified custom-code addresses. Only IDs in this table (or
     * blank / "none") are discarded when migrating a saved IR profile preference.
     */
    public static final Set<String> RETIRED_PROFILE_IDS = Collections.unmodifiableSet(
            new LinkedHashSet<>(Arrays.asList(
                    "jvc_16bit_0x0f",
                    "jvc_16bit_0x01",
                    "jvc_16bit_0x02",
                    "jvc_16bit_0x04"
            )));

    private IrProfileMigration() { }

    /**
     * Only legacy index 0 pointed at a retained command map. That map was JVC's
     * classic capture, so an owner who explicitly chose it keeps it; everybody
     * else starts with no remote selected.
     */
    public static String fromLegacyIndex(int legacyIndex) {
        return legacyIndex == 0 ? "jvc_16bit_0x03" : null;
    }

    /** True only when {@code profileId} is in the documented {@link #RETIRED_PROFILE_IDS} table. */
    public static boolean isRetiredProfileId(String profileId) {
        if (profileId == null) return false;
        return RETIRED_PROFILE_IDS.contains(profileId.trim());
    }

    /**
     * Migrates a saved IR profile ID from preferences without silently discarding
     * unrecognised or not-yet-loaded universal profile IDs. Only blank values,
     * {@link IrCodeDatabase#NO_PROFILE_ID}, and IDs in {@link #RETIRED_PROFILE_IDS}
     * are discarded.
     */
    public static String migrateSavedProfileId(String profileId) {
        if (profileId == null) return null;
        String trimmed = profileId.trim();
        if (trimmed.isEmpty() || IrCodeDatabase.NO_PROFILE_ID.equals(trimmed)) {
            return null;
        }
        if (RETIRED_PROFILE_IDS.contains(trimmed)) {
            return null;
        }
        return trimmed;
    }

    /** Returns an existing loaded profile ID; retired/unknown IDs return null. */
    public static String retainKnownProfileId(String profileId) {
        if (profileId == null || profileId.trim().isEmpty()) return null;
        String trimmed = profileId.trim();
        if (RETIRED_PROFILE_IDS.contains(trimmed)) return null;
        for (IrProfile profile : IrCodeDatabase.available()) {
            if (profile.id.equals(trimmed)) return profile.id;
        }
        return null;
    }
}
