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
        assertTrue("ConsumerIrManager.transmit requires TRANSMIT_IR in the manifest",
                manifest.contains("android.permission.TRANSMIT_IR"));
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

    @Test
    public void mainLayoutMatchesScreenshotDesignAndPreservesAllButtonIds() throws Exception {
        File root = findRepositoryRoot();
        String layout = read(new File(root, "app/src/main/res/layout/activity_main.xml"));
        assertTrue("must use circular D-pad outer ring", layout.contains("@drawable/bg_dpad_outer"));
        assertTrue("must use circular D-pad inner disc", layout.contains("@drawable/bg_dpad_inner"));
        assertTrue("must use vertical capsule rockers for VOL and CH", layout.contains("@drawable/bg_rocker_pill"));
        assertTrue("must use bottom dock bar", layout.contains("@drawable/bg_bottom_dock"));
        assertTrue("must include READY status pill", layout.contains("@+id/readyBadge"));

        String[] requiredIds = {
                "statusDot", "irChip", "readyBadge", "deviceLine1", "deviceLine2", "statusText",
                "btnPowerTop", "btnToggleTools", "btnToggleToolsPill", "panelConnectionTools",
                "inputIp", "btnConnect", "btnScan", "btnPair", "btnWol", "btnForget",
                "btnFindRemote", "btnMode", "btnCheckUpdates", "btnDiagnostics",
                "btnRemotes", "btnMoreKeys", "btnTestVolume", "btnAbout", "btnDevices",
                "btnLayoutMode", "btnMacros", "btnVoice", "btnTheme",
                "btnVolUp", "btnVolDown", "btnMute", "btnChUp", "btnChDown", "btnEpg",
                "btnUp", "btnDown", "btnLeft", "btnRight", "btnOk",
                "btnBack", "btnHome", "btnMenu", "btnExit",
                "numberPad",
                "btnNum0", "btnNum1", "btnNum2", "btnNum3", "btnNum4",
                "btnNum5", "btnNum6", "btnNum7", "btnNum8", "btnNum9",
                "btnSource", "btnLastCh", "btnInfo", "btnSubtitle", "btnSearch", "btnSettings",
                "btnRewind", "btnPlayPause", "btnStop", "btnFastForward", "btnRecord",
                "btnRed", "btnGreen", "btnYellow", "btnBlue",
                "btnNetflix", "btnYoutube", "seekVolume", "inputText", "btnSendText", "textInputHint"
        };
        for (String id : requiredIds) {
            assertTrue("activity_main.xml must declare @+id/" + id,
                    layout.contains("@+id/" + id));
        }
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
