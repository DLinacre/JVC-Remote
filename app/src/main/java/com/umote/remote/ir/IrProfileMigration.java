package com.umote.remote.ir;

/** Safe migration from pre-1.3 integer profile preferences and retired profile IDs. */
public final class IrProfileMigration {
    private IrProfileMigration() { }

    /**
     * Only legacy index 0 pointed at a retained command map. That map was JVC's
     * classic capture, so an owner who explicitly chose it keeps it; everybody
     * else starts with no remote selected.
     */
    public static String fromLegacyIndex(int legacyIndex) {
        return legacyIndex == 0 ? "jvc_16bit_0x03" : null;
    }

    /** Returns an existing profile ID; retired/unknown IDs are deliberately discarded. */
    public static String retainKnownProfileId(String profileId) {
        if (profileId == null || profileId.trim().isEmpty()) return null;
        for (IrProfile profile : IrCodeDatabase.available()) {
            if (profile.id.equals(profileId)) return profile.id;
        }
        return null;
    }
}
