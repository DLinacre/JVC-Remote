package com.umote.remote.ir;

import org.junit.Test;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.MessageDigest;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.Assert.*;

/** Guards the APK's build version and published sideload metadata from drifting apart. */
public class VersionMetadataTest {

    @Test
    public void versionJsonMatchesAndroidGradleVersionAndPointsToItsReleaseApk() throws Exception {
        File root = findRepositoryRoot();
        String gradle = new String(Files.readAllBytes(new File(root, "app/build.gradle").toPath()), StandardCharsets.UTF_8);
        String json = new String(Files.readAllBytes(new File(root, "apk/version.json").toPath()), StandardCharsets.UTF_8);
        int gradleCode = Integer.parseInt(capture(gradle, "versionCode\\s+(\\d+)"));
        String gradleName = capture(gradle, "versionName\\s+'([^']+)'");
        int jsonCode = Integer.parseInt(capture(json, "\"version_code\"\\s*:\\s*(\\d+)"));
        String jsonName = capture(json, "\"version_name\"\\s*:\\s*\"([^\"]+)\"");
        String download = capture(json, "\"download_url\"\\s*:\\s*\"([^\"]+)\"");
        assertEquals("version_code", gradleCode, jsonCode);
        assertEquals("version_name", gradleName, jsonName);
        assertEquals("download URL must resolve to the exact release tag and APK asset",
                "https://github.com/DLinacre/u-mote/releases/download/v" + gradleName + "/U-Mote.apk",
                download);
    }

    /**
     * The in-app updater refuses a download that does not match
     * {@code apk_sha256}, so the published digest must always describe the APK
     * the same metadata points at — or be absent while a build is still unsigned.
     */
    @Test
    public void publishedApkDigestNeverDescribesADifferentFile() throws Exception {
        File root = findRepositoryRoot();
        String json = new String(Files.readAllBytes(new File(root, "apk/version.json").toPath()),
                StandardCharsets.UTF_8);
        String digest = capture(json, "\"apk_sha256\"\\s*:\\s*\"([^\"]*)\"");
        File apk = new File(root, "apk/U-Mote.apk");
        File shaFile = new File(root, "apk/U-Mote.apk.sha256");

        if (digest.isEmpty()) {
            // Unsigned in-flight build: nothing is published, so nothing is claimed.
            return;
        }
        assertEquals("apk_sha256 must be a lower-case 64-character hex digest",
                64, digest.length());
        assertEquals("apk_sha256 must be lower-case hex", digest.toLowerCase(), digest);
        assertTrue("apk_sha256 must be hex", digest.matches("[0-9a-f]{64}"));

        if (apk.isFile()) {
            assertEquals("version.json must describe the committed APK",
                    digest, sha256(apk));
        }
        if (shaFile.isFile()) {
            String publishedSha = new String(Files.readAllBytes(shaFile.toPath()),
                    StandardCharsets.UTF_8).trim();
            assertEquals("apk/U-Mote.apk.sha256 must equal apk_sha256", digest, publishedSha);
        }
    }

    private static String sha256(File file) throws Exception {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        try (java.io.InputStream in = new java.io.FileInputStream(file)) {
            byte[] buffer = new byte[64 * 1024];
            int read;
            while ((read = in.read(buffer)) != -1) {
                digest.update(buffer, 0, read);
            }
        }
        StringBuilder sb = new StringBuilder();
        for (byte b : digest.digest()) {
            sb.append(String.format("%02x", b));
        }
        return sb.toString();
    }

    private static String capture(String input, String expression) {
        Matcher matcher = Pattern.compile(expression).matcher(input);
        assertTrue("Missing metadata pattern: " + expression, matcher.find());
        return matcher.group(1);
    }

    private static File findRepositoryRoot() {
        File dir = new File(System.getProperty("user.dir")).getAbsoluteFile();
        while (dir != null) {
            if (new File(dir, "settings.gradle").isFile() && new File(dir, "apk/version.json").isFile()) return dir;
            dir = dir.getParentFile();
        }
        throw new AssertionError("Could not locate repository root from " + System.getProperty("user.dir"));
    }
}
