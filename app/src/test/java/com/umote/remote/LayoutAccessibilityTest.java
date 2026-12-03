package com.umote.remote;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;

/**
 * Keeps two promises about the remote screen honest without a device or an emulator:
 *
 * <ol>
 *   <li>every control the thumb can hit is at least {@value #MIN_TOUCH_DP}dp in each fixed
 *       dimension (0dp means "measured by the layout weight", so it is not a fixed size);</li>
 *   <li>every control can be described to TalkBack, either by its own text or by a
 *       content description.</li>
 * </ol>
 *
 * This is a static check of the layout file, not a rendering test: it cannot tell you how a
 * button looks, only that nobody has quietly shrunk it again.
 */
public class LayoutAccessibilityTest {

    /** The floor this project enforces. Android recommends 48dp; the D-pad, volume, channel and OK exceed it. */
    private static final int MIN_TOUCH_DP = 44;

    private static final String ANDROID_NS = "http://schemas.android.com/apk/res/android";

    private static Document layout() throws Exception {
        File root = findRepositoryRoot();
        File layout = new File(root, "app/src/main/res/layout/activity_main.xml");
        assertTrue("activity_main.xml must exist", layout.isFile());
        DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
        factory.setNamespaceAware(true);
        DocumentBuilder builder = factory.newDocumentBuilder();
        return builder.parse(layout);
    }

    @Test
    public void everyControlIsAtLeastTheMinimumTouchSize() throws Exception {
        Document doc = layout();
        NodeList all = doc.getElementsByTagName("*");
        StringBuilder tooSmall = new StringBuilder();
        for (int i = 0; i < all.getLength(); i++) {
            Node node = all.item(i);
            if (!(node instanceof Element) || !isInteractive((Element) node)) {
                continue;
            }
            Element element = (Element) node;
            checkDimension(element, "layout_width", tooSmall);
            checkDimension(element, "layout_height", tooSmall);
        }
        assertEquals("controls below " + MIN_TOUCH_DP + "dp: " + tooSmall,
                0, tooSmall.length());
    }

    @Test
    public void everyControlCanBeDescribedToTalkBack() throws Exception {
        Document doc = layout();
        NodeList all = doc.getElementsByTagName("*");
        StringBuilder nameless = new StringBuilder();
        for (int i = 0; i < all.getLength(); i++) {
            Node node = all.item(i);
            if (!(node instanceof Element) || !isInteractive((Element) node)) {
                continue;
            }
            Element element = (Element) node;
            String text = androidAttribute(element, "text");
            String described = androidAttribute(element, "contentDescription");
            boolean hasText = text != null && !text.trim().isEmpty();
            boolean hasDescription = described != null && !described.trim().isEmpty();
            if (!hasText && !hasDescription) {
                nameless.append(id(element)).append(' ');
            }
        }
        assertEquals("controls with no text and no content description: " + nameless,
                0, nameless.length());
    }

    @Test
    public void theSupportLinkIsTheSameAddressInTheAppAndOnTheSite() throws Exception {
        File root = findRepositoryRoot();
        String activity = new String(Files.readAllBytes(
                new File(root, "app/src/main/java/com/umote/remote/MainActivity.java").toPath()),
                StandardCharsets.UTF_8);
        String site = new String(Files.readAllBytes(
                new File(root, "site/index.html").toPath()), StandardCharsets.UTF_8);
        String url = "https://www.paypal.me/dlinacre16";
        assertTrue("the app must define the support address", activity.contains(url));
        assertTrue("tapping support must go through the browser intent helper",
                activity.contains("openUrl(SUPPORT_URL)"));
        assertTrue("the site must link to the same support address", site.contains(url));
        assertFalse("no second, different PayPal address may creep into the site",
                site.contains("paypal.me/") && countOccurrences(site, "paypal.me/") !=
                        countOccurrences(site, "paypal.me/dlinacre16"));
    }

    private static int countOccurrences(String haystack, String needle) {
        int count = 0;
        int from = 0;
        while (true) {
            int at = haystack.indexOf(needle, from);
            if (at < 0) {
                return count;
            }
            count++;
            from = at + needle.length();
        }
    }

    private static boolean isInteractive(Element element) {
        if ("true".equalsIgnoreCase(androidAttribute(element, "clickable"))) {
            return true;
        }
        String tag = element.getTagName();
        return "Button".equals(tag) || "ImageButton".equals(tag);
    }

    private static void checkDimension(Element element, String attribute, StringBuilder tooSmall) {
        String value = androidAttribute(element, attribute);
        if (value == null || !value.endsWith("dp")) {
            return; // match_parent / wrap_content / 0dp-with-weight are not fixed sizes
        }
        int dp;
        try {
            dp = Integer.parseInt(value.substring(0, value.length() - 2));
        } catch (NumberFormatException e) {
            return;
        }
        if (dp > 0 && dp < MIN_TOUCH_DP) {
            tooSmall.append(id(element)).append('=').append(value).append(' ');
        }
    }

    private static String id(Element element) {
        String id = androidAttribute(element, "id");
        return id == null ? element.getTagName() : id.replace("@+id/", "");
    }

    private static String androidAttribute(Element element, String name) {
        if (!element.hasAttributeNS(ANDROID_NS, name)) {
            return null;
        }
        return element.getAttributeNS(ANDROID_NS, name);
    }

    private static File findRepositoryRoot() {
        File candidate = new File(".").getAbsoluteFile();
        for (int i = 0; i < 6 && candidate != null; i++) {
            if (new File(candidate, "app/src/main").isDirectory()) {
                return candidate;
            }
            candidate = candidate.getParentFile();
        }
        assertNotNull("run these tests from the repository (Gradle does)", candidate);
        return new File(".");
    }
}
