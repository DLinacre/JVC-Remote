package com.umote.remote;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Locale;

/**
 * Integrity check for a downloaded update.
 *
 * <p>The app is sideloaded, so the only thing standing between a user and a
 * swapped APK is HTTPS plus Android's package signature check. Both are good,
 * but neither confirms that the file is the build the publisher meant to ship.
 * Every release therefore publishes {@code apk_sha256} in {@code version.json},
 * and a download is installed only when its SHA-256 matches.</p>
 *
 * <p>Pure Java so the parsing and comparison rules are unit tested on the JVM;
 * no Android APIs are used here.</p>
 */
final class UpdateIntegrity {

    enum Result {
        /** The download matches the published digest. */
        VERIFIED,
        /** The release did not publish a digest (older releases); Android's signature check still applies. */
        NO_HASH,
        /**
         * The release published something in {@code apk_sha256} that is not a readable
         * SHA-256. That is not the same as publishing nothing: the release meant to be
         * verifiable and this build cannot verify it, so the honest outcome is to stop
         * and say so rather than install while claiming there was no digest.
         */
        BAD_DIGEST,
        /** The digest is published and the download does not match it. Never install. */
        MISMATCH,
        /** The file could not be read or hashed. Never install. */
        UNREADABLE
    }

    private UpdateIntegrity() { }

    /** Lower-cased hex with separators and whitespace removed; null becomes "". */
    static String normalize(String digest) {
        if (digest == null) return "";
        StringBuilder sb = new StringBuilder(digest.length());
        for (int i = 0; i < digest.length(); i++) {
            char c = digest.charAt(i);
            if (c == ':' || c == ' ' || c == '-' || c == '\t' || c == '\n' || c == '\r') continue;
            sb.append(c);
        }
        return sb.toString().trim().toLowerCase(Locale.ROOT);
    }

    /** True for a well-formed SHA-256 digest (64 hex characters). */
    static boolean looksLikeSha256(String digest) {
        String hex = normalize(digest);
        if (hex.length() != 64) return false;
        for (int i = 0; i < hex.length(); i++) {
            char c = hex.charAt(i);
            boolean hexDigit = (c >= '0' && c <= '9') || (c >= 'a' && c <= 'f');
            if (!hexDigit) return false;
        }
        return true;
    }

    /** Streaming SHA-256 of a file, lower-case hex. */
    static String sha256Hex(File file) throws IOException {
        if (file == null || !file.isFile()) {
            throw new IOException("file is missing");
        }
        MessageDigest digest;
        try {
            digest = MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException e) {
            throw new IOException("SHA-256 is unavailable on this device", e);
        }
        try (InputStream in = new FileInputStream(file)) {
            byte[] buffer = new byte[32 * 1024];
            int read;
            while ((read = in.read(buffer)) != -1) {
                digest.update(buffer, 0, read);
            }
        }
        byte[] bytes = digest.digest();
        StringBuilder sb = new StringBuilder(bytes.length * 2);
        for (byte b : bytes) {
            sb.append(Character.forDigit((b >> 4) & 0xF, 16));
            sb.append(Character.forDigit(b & 0xF, 16));
        }
        return sb.toString();
    }

    /**
     * Compares a downloaded file with the digest published in {@code version.json}.
     *
     * <p>An absent digest is {@link Result#NO_HASH} so an older release without one
     * can still update on Android's signature check alone. A digest that is present
     * but unreadable is {@link Result#BAD_DIGEST}: the release intended to be
     * verifiable, so installing anyway would be worse than refusing.</p>
     */
    static Result verify(File file, String expectedDigest) {
        String expected = normalize(expectedDigest);
        if (expected.isEmpty()) return Result.NO_HASH;
        if (!looksLikeSha256(expected)) return Result.BAD_DIGEST;
        String actual;
        try {
            actual = sha256Hex(file);
        } catch (IOException | RuntimeException e) {
            return Result.UNREADABLE;
        }
        return expected.equals(actual) ? Result.VERIFIED : Result.MISMATCH;
    }

    /** Digest of a downloaded file, or "" when it cannot be read. */
    static String actualDigestOrEmpty(File file) {
        try {
            return sha256Hex(file);
        } catch (IOException | RuntimeException e) {
            return "";
        }
    }

    /** True when the release published a digest this build cannot read. */
    static boolean isUnusableDigest(String digest) {
        String hex = normalize(digest);
        return !hex.isEmpty() && !looksLikeSha256(hex);
    }

    /** "8b57…4b92" for display; never returns null. */
    static String shortDigest(String digest) {
        String hex = normalize(digest);
        if (hex.length() < 16) return hex;
        return hex.substring(0, 4) + "\u2026" + hex.substring(hex.length() - 4);
    }

    static String describe(Result result, String expectedDigest) {
        switch (result) {
            case VERIFIED:
                return "Download matches the published SHA-256 (" + shortDigest(expectedDigest) + ").";
            case NO_HASH:
                return "This release does not publish a SHA-256; Android's package signature check still applies.";
            case BAD_DIGEST:
                return "This release publishes a SHA-256 that this build cannot read ("
                        + shortDigest(expectedDigest) + "), so the download was deleted and nothing"
                        + " was installed.";
            case MISMATCH:
                return "Download does not match the published SHA-256 (" + shortDigest(expectedDigest)
                        + "). It was deleted and nothing was installed.";
            default:
                return "The downloaded file could not be read, so it was deleted and nothing was installed.";
        }
    }
}
