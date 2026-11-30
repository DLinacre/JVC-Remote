package com.jvc.remote.ir;

import org.junit.Test;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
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
                "https://github.com/DLinacre/JVC-Remote/releases/download/v" + gradleName + "/JVC-Remote.apk",
                download);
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
