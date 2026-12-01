package com.umote.remote;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

/**
 * Android 17's local-network permission is only valid for a build that targets
 * API 37. These checks keep the manifest and Gradle target from drifting apart.
 */
public class ManifestTest {

    @Test
    public void localNetworkPermissionMatchesTheTargetSdk() throws Exception {
        File root = findRepositoryRoot();
        String gradle = read(new File(root, "app/build.gradle"));
        String manifest = read(new File(root, "app/src/main/AndroidManifest.xml"));
        boolean targets37 = gradle.matches("(?s).*targetSdk\\s+37.*");
        boolean declares = manifest.contains(
                "android.permission.ACCESS_LOCAL_NETWORK");
        assertTrue("app must target Android 17", targets37);
        assertTrue("target 37 requires ACCESS_LOCAL_NETWORK in the manifest", declares);
        assertTrue(manifest.contains("android.permission.INTERNET"));
    }

    @Test
    public void cleartextHttpIsScopedToTheLocalNetworkConfig() throws Exception {
        File root = findRepositoryRoot();
        String manifest = read(new File(root, "app/src/main/AndroidManifest.xml"));
        assertTrue(manifest.contains("android:networkSecurityConfig="));
        assertFalse("never enable cleartext globally",
                manifest.contains("android:usesCleartextTraffic=\"true\""));
    }

    private static String read(File file) throws Exception {
        return new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8);
    }

    private static File findRepositoryRoot() {
        File dir = new File(System.getProperty("user.dir")).getAbsoluteFile();
        while (dir != null) {
            if (new File(dir, "settings.gradle").isFile()
                    && new File(dir, "apk/version.json").isFile()) {
                return dir;
            }
            dir = dir.getParentFile();
        }
        throw new AssertionError("Could not locate repository root");
    }
}
