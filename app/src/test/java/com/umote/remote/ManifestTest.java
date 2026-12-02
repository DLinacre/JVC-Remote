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
                "btnNetflix", "btnYoutube", "btnStremio", "btnSmartTube",
                "seekVolume", "inputText", "btnSendText", "textInputHint"
        };
        for (String id : requiredIds) {
            assertTrue("activity_main.xml must declare @+id/" + id,
                    layout.contains("@+id/" + id));
        }
    }

    @Test
    public void everyLayoutViewHasRequiredWidthAndHeight() throws Exception {
        File root = findRepositoryRoot();
        javax.xml.parsers.DocumentBuilder db =
                javax.xml.parsers.DocumentBuilderFactory.newInstance().newDocumentBuilder();
        org.w3c.dom.Document themesDoc = db.parse(new File(root, "app/src/main/res/values/themes.xml"));
        java.util.Map<String, String> styleParents = new java.util.HashMap<>();
        java.util.Map<String, java.util.Map<String, String>> styleProps = new java.util.HashMap<>();
        org.w3c.dom.NodeList styleNodes = themesDoc.getElementsByTagName("style");
        for (int i = 0; i < styleNodes.getLength(); i++) {
            org.w3c.dom.Element s = (org.w3c.dom.Element) styleNodes.item(i);
            String name = s.getAttribute("name");
            styleParents.put(name, s.getAttribute("parent"));
            java.util.Map<String, String> props = new java.util.HashMap<>();
            org.w3c.dom.NodeList items = s.getElementsByTagName("item");
            for (int j = 0; j < items.getLength(); j++) {
                org.w3c.dom.Element item = (org.w3c.dom.Element) items.item(j);
                props.put(item.getAttribute("name"), item.getTextContent().trim());
            }
            styleProps.put(name, props);
        }

        File[] layouts = new File(root, "app/src/main/res/layout").listFiles();
        assertTrue(layouts != null && layouts.length > 0);
        for (File layoutFile : layouts) {
            if (!layoutFile.getName().endsWith(".xml")) continue;
            org.w3c.dom.Document doc = db.parse(layoutFile);
            org.w3c.dom.NodeList all = doc.getElementsByTagName("*");
            for (int i = 0; i < all.getLength(); i++) {
                org.w3c.dom.Element el = (org.w3c.dom.Element) all.item(i);
                String tag = el.getTagName();
                if ("merge".equals(tag) || "requestFocus".equals(tag) || "include".equals(tag)) continue;
                String styleAttr = el.getAttribute("style");
                String styleName = styleAttr.startsWith("@style/") ? styleAttr.substring(7) : null;
                boolean hasW = !el.getAttribute("android:layout_width").isEmpty()
                        || hasStyleProperty(styleName, "android:layout_width", styleParents, styleProps);
                boolean hasH = !el.getAttribute("android:layout_height").isEmpty()
                        || hasStyleProperty(styleName, "android:layout_height", styleParents, styleProps);
                String id = el.getAttribute("android:id");
                assertTrue(layoutFile.getName() + " <" + tag + " id=" + id + "> missing layout_width", hasW);
                assertTrue(layoutFile.getName() + " <" + tag + " id=" + id + "> missing layout_height", hasH);
                if ("0dp".equals(el.getAttribute("android:layout_width"))) {
                    String wt = el.getAttribute("android:layout_weight");
                    String cwt = el.getAttribute("android:layout_columnWeight");
                    assertTrue(layoutFile.getName() + " <" + tag + " id=" + id + "> has 0dp width without weight",
                            (wt != null && !wt.isEmpty()) || (cwt != null && !cwt.isEmpty()));
                }
            }
        }
    }

    private static boolean hasStyleProperty(
            String styleName,
            String prop,
            java.util.Map<String, String> parents,
            java.util.Map<String, java.util.Map<String, String>> props) {
        java.util.Set<String> seen = new java.util.HashSet<>();
        String cur = styleName;
        while (cur != null && !cur.isEmpty() && seen.add(cur) && props.containsKey(cur)) {
            if (props.get(cur).containsKey(prop)) return true;
            cur = parents.get(cur);
        }
        return false;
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
