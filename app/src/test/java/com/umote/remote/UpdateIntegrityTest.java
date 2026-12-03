package com.umote.remote;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

/** Proves the sideload update digest check cannot be fooled by formatting or a bad file. */
public class UpdateIntegrityTest {

    private static final String ABC_SHA256 =
            "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad";

    @Test
    public void digestsAreNormalisedBeforeComparison() {
        assertEquals(ABC_SHA256, UpdateIntegrity.normalize(ABC_SHA256));
        assertEquals(ABC_SHA256, UpdateIntegrity.normalize(ABC_SHA256.toUpperCase()));
        assertEquals(ABC_SHA256, UpdateIntegrity.normalize("  " + ABC_SHA256 + "\n"));
        assertEquals("", UpdateIntegrity.normalize(null));
        assertEquals("", UpdateIntegrity.normalize("   "));
        assertEquals(ABC_SHA256,
                UpdateIntegrity.normalize("BA:78:16:BF:8F:01:CF:EA:41:41:40:DE:5D:AE:22:23:"
                        + "B0:03:61:A3:96:17:7A:9C:B4:10:FF:61:F2:00:15:AD"));
    }

    @Test
    public void onlyAWellFormedSha256CountsAsPublished() {
        assertTrue(UpdateIntegrity.looksLikeSha256(ABC_SHA256));
        assertTrue(UpdateIntegrity.looksLikeSha256("BA:78:16:BF:8F:01:CF:EA:41:41:40:DE:5D:AE:22:23:"
                + "B0:03:61:A3:96:17:7A:9C:B4:10:FF:61:F2:00:15:AD"));
        assertFalse(UpdateIntegrity.looksLikeSha256(""));
        assertFalse(UpdateIntegrity.looksLikeSha256(null));
        assertFalse("63 characters is not a SHA-256", UpdateIntegrity.looksLikeSha256(ABC_SHA256.substring(1)));
        assertFalse("non-hex characters are rejected",
                UpdateIntegrity.looksLikeSha256("z" + ABC_SHA256.substring(1)));
    }

    @Test
    public void filesAreHashedWithStreamingSha256() throws Exception {
        File file = File.createTempFile("umote-integrity", ".bin");
        try {
            try (FileOutputStream out = new FileOutputStream(file)) {
                out.write("abc".getBytes(StandardCharsets.UTF_8));
            }
            assertEquals(ABC_SHA256, UpdateIntegrity.sha256Hex(file));

            // Larger than the 32 KiB streaming buffer, so the loop is exercised.
            byte[] big = new byte[96 * 1024];
            for (int i = 0; i < big.length; i++) big[i] = (byte) i;
            Files.write(file.toPath(), big);
            assertEquals(sha256Of(big), UpdateIntegrity.sha256Hex(file));
        } finally {
            //noinspection ResultOfMethodCallIgnored
            file.delete();
        }
    }

    @Test
    public void verifyOnlyAcceptsThePublishedDigest() throws Exception {
        File file = File.createTempFile("umote-verify", ".apk");
        try {
            Files.write(file.toPath(), "payload".getBytes(StandardCharsets.UTF_8));
            String expected = sha256Of("payload".getBytes(StandardCharsets.UTF_8));

            assertEquals(UpdateIntegrity.Result.VERIFIED, UpdateIntegrity.verify(file, expected));
            assertEquals(UpdateIntegrity.Result.VERIFIED,
                    UpdateIntegrity.verify(file, expected.toUpperCase()));

            assertEquals("a different build must never install",
                    UpdateIntegrity.Result.MISMATCH, UpdateIntegrity.verify(file, ABC_SHA256));

            // Older releases published no digest; the signature check still applies.
            assertEquals(UpdateIntegrity.Result.NO_HASH, UpdateIntegrity.verify(file, ""));
            assertEquals(UpdateIntegrity.Result.NO_HASH, UpdateIntegrity.verify(file, null));
            // Present-but-unreadable is not the same as absent: the release meant to be
            // verifiable, so install nothing and say so rather than claim there was no digest.
            assertEquals("a malformed digest must never install",
                    UpdateIntegrity.Result.BAD_DIGEST, UpdateIntegrity.verify(file, "not-a-digest"));
            assertEquals(UpdateIntegrity.Result.BAD_DIGEST,
                    UpdateIntegrity.verify(file, ABC_SHA256.substring(1)));
            assertTrue(UpdateIntegrity.isUnusableDigest("not-a-digest"));
            assertTrue(UpdateIntegrity.isUnusableDigest(ABC_SHA256.substring(1)));
            assertFalse(UpdateIntegrity.isUnusableDigest(""));
            assertFalse(UpdateIntegrity.isUnusableDigest(null));
            assertFalse(UpdateIntegrity.isUnusableDigest(ABC_SHA256));

            File missing = new File(file.getParentFile(), "umote-does-not-exist.apk");
            //noinspection ResultOfMethodCallIgnored
            missing.delete();
            assertEquals(UpdateIntegrity.Result.UNREADABLE, UpdateIntegrity.verify(missing, expected));
            assertEquals("", UpdateIntegrity.actualDigestOrEmpty(missing));
        } finally {
            //noinspection ResultOfMethodCallIgnored
            file.delete();
        }
    }

    @Test
    public void messagesExplainExactlyWhatHappened() {
        String verified = UpdateIntegrity.describe(UpdateIntegrity.Result.VERIFIED, ABC_SHA256);
        assertTrue(verified.contains("matches the published SHA-256"));
        assertTrue(verified.contains("ba78\u2026"));

        String missing = UpdateIntegrity.describe(UpdateIntegrity.Result.NO_HASH, "");
        assertTrue(missing.contains("does not publish a SHA-256"));

        String mismatch = UpdateIntegrity.describe(UpdateIntegrity.Result.MISMATCH, ABC_SHA256);
        assertTrue(mismatch.contains("does not match"));
        assertTrue(mismatch.contains("deleted"));

        String unreadable = UpdateIntegrity.describe(UpdateIntegrity.Result.UNREADABLE, ABC_SHA256);
        assertTrue(unreadable.contains("could not be read"));

        String badDigest = UpdateIntegrity.describe(UpdateIntegrity.Result.BAD_DIGEST, "not-a-digest");
        assertTrue(badDigest.contains("cannot read"));
        assertTrue(badDigest.contains("nothing"));
        assertFalse("must not claim the release published no digest",
                badDigest.contains("does not publish"));

        assertEquals("ba78\u202615ad", UpdateIntegrity.shortDigest(ABC_SHA256));
        assertEquals("", UpdateIntegrity.shortDigest(null));
        assertEquals("abc", UpdateIntegrity.shortDigest("abc"));
    }

    private static String sha256Of(byte[] data) throws Exception {
        byte[] digest = java.security.MessageDigest.getInstance("SHA-256").digest(data);
        StringBuilder sb = new StringBuilder();
        for (byte b : digest) sb.append(String.format("%02x", b));
        return sb.toString();
    }
}
