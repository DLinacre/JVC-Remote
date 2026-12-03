package com.umote.remote;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.BeforeClass;
import org.junit.Test;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import javax.xml.parsers.DocumentBuilderFactory;

/**
 * Static accessibility gates for every layout in the app.
 *
 * <p>Three promises, all checked against the xml rather than a rendered screen:</p>
 * <ol>
 *   <li>a control is never smaller than {@value #MIN_TOUCH_DP}dp in a fixed dimension, and a
 *       control whose height is {@code wrap_content} declares a {@code minHeight} of at least
 *       that, so large system fonts make it taller instead of clipping the label;</li>
 *   <li>every control can be described to TalkBack — its own text or a content description;</li>
 *   <li>every text size is in {@code sp}, the unit that follows the user's font-size setting.</li>
 * </ol>
 *
 * <p>What this cannot see: contrast (that is {@link ContrastTest}), a rendered screen, TalkBack's
 * actual speech, or a thumb. Those remain unmeasured and the README says so.</p>
 */
public class LayoutAccessibilityTest {

    /** Android recommends 48dp; this project now meets it rather than approximating it. */
    static final int MIN_TOUCH_DP = 48;

    private static final String ANDROID_NS = "http://schemas.android.com/apk/res/android";

    private static File root;
    private static final Map<String, Map<String, String>> styles = new HashMap<>();
    private static final Map<String, String> styleParents = new HashMap<>();

    @BeforeClass
    public static void loadStyles() throws Exception {
        root = findRepositoryRoot();
        Document doc = parse(new File(root, "app/src/main/res/values/themes.xml"));
        NodeList styleNodes = doc.getElementsByTagName("style");
        for (int i = 0; i < styleNodes.getLength(); i++) {
            Element style = (Element) styleNodes.item(i);
            String name = style.getAttribute("name");
            Map<String, String> values = new HashMap<>();
            NodeList items = style.getElementsByTagName("item");
            for (int j = 0; j < items.getLength(); j++) {
                Element item = (Element) items.item(j);
                values.put(item.getAttribute("name"), item.getTextContent().trim());
            }
            styles.put(name, values);
            styleParents.put(name, style.getAttribute("parent"));
        }
    }

    @Test
    public void everyControlMeetsTheTouchAndFontScaleFloor() throws Exception {
        StringBuilder problems = new StringBuilder();
        for (File layout : layouts()) {
            Document doc = parse(layout);
            NodeList all = doc.getElementsByTagName("*");
            for (int i = 0; i < all.getLength(); i++) {
                if (!(all.item(i) instanceof Element)) {
                    continue;
                }
                Element element = (Element) all.item(i);
                if (!isInteractive(element)) {
                    continue;
                }
                checkSize(layout.getName(), element, "layout_height", "minHeight", problems);
                checkSize(layout.getName(), element, "layout_width", "minWidth", problems);
            }
        }
        assertEquals("controls below " + MIN_TOUCH_DP + "dp:\n" + problems, 0, problems.length());
    }

    @Test
    public void everyControlCanBeDescribedToTalkBack() throws Exception {
        StringBuilder problems = new StringBuilder();
        for (File layout : layouts()) {
            Document doc = parse(layout);
            NodeList all = doc.getElementsByTagName("*");
            for (int i = 0; i < all.getLength(); i++) {
                if (!(all.item(i) instanceof Element)) {
                    continue;
                }
                Element element = (Element) all.item(i);
                if (!isInteractive(element)) {
                    continue;
                }
                String text = android(element, "text");
                String described = android(element, "contentDescription");
                boolean named = (text != null && !text.trim().isEmpty())
                        || (described != null && !described.trim().isEmpty());
                if (!named) {
                    problems.append(layout.getName()).append(':').append(id(element)).append(' ');
                }
            }
        }
        assertEquals("controls with no text and no content description: " + problems,
                0, problems.length());
    }

    @Test
    public void everyTextSizeFollowsTheUsersFontScale() throws Exception {
        StringBuilder problems = new StringBuilder();
        for (File layout : layouts()) {
            Document doc = parse(layout);
            NodeList all = doc.getElementsByTagName("*");
            for (int i = 0; i < all.getLength(); i++) {
                Element element = (Element) all.item(i);
                String size = android(element, "textSize");
                if (size != null && !size.endsWith("sp")) {
                    problems.append(layout.getName()).append(':').append(id(element))
                            .append('=').append(size).append(' ');
                }
            }
        }
        for (Map.Entry<String, Map<String, String>> style : styles.entrySet()) {
            String size = style.getValue().get("android:textSize");
            if (size != null && !size.endsWith("sp")) {
                problems.append("style ").append(style.getKey()).append('=').append(size).append(' ');
            }
        }
        assertEquals("text sizes that do not scale with the system font setting: " + problems,
                0, problems.length());
    }

    private static void checkSize(String layoutName, Element element, String dimension,
                                  String minimum, StringBuilder problems) {
        String value = effective(element, dimension);
        String label = layoutName + ':' + id(element) + ' ' + dimension + '=' + value;
        if (value == null) {
            problems.append(label).append(" (no size declared) ");
            return;
        }
        if (value.endsWith("dp")) {
            int dp;
            try {
                dp = Integer.parseInt(value.substring(0, value.length() - 2));
            } catch (NumberFormatException e) {
                return;
            }
            // 0dp means "sized by the weight", match_parent means "sized by the parent";
            // neither is a fixed size this rule can judge.
            if (dp > 0 && dp < MIN_TOUCH_DP) {
                problems.append(label).append(' ');
            }
            return;
        }
        if ("wrap_content".equals(value)) {
            String declared = effective(element, minimum);
            if (declared == null) {
                problems.append(label).append(" (wrap_content without ").append(minimum)
                        .append(" >= ").append(MIN_TOUCH_DP).append("dp) ");
                return;
            }
            if (declared.endsWith("dp")) {
                int dp = Integer.parseInt(declared.substring(0, declared.length() - 2));
                if (dp < MIN_TOUCH_DP) {
                    problems.append(label).append(" (").append(minimum).append('=')
                            .append(declared).append(") ");
                }
            }
        }
    }

    /** Layout attribute first, then the style chain, exactly as the platform resolves them. */
    private static String effective(Element element, String name) {
        String direct = android(element, name);
        if (direct != null && !direct.isEmpty()) {
            return direct;
        }
        String style = element.getAttribute("style");
        if (style == null || style.isEmpty()) {
            return null;
        }
        String current = style.startsWith("@style/") ? style.substring("@style/".length()) : style;
        for (int guard = 0; guard < 12 && current != null; guard++) {
            Map<String, String> values = styles.get(current);
            if (values == null) {
                return null;
            }
            String value = values.get("android:" + name);
            if (value != null) {
                return value;
            }
            String parent = styleParents.get(current);
            current = parent == null || parent.isEmpty() || parent.startsWith("android:")
                    || parent.startsWith("@android:") ? null : parent;
        }
        return null;
    }

    private static boolean isInteractive(Element element) {
        if ("true".equalsIgnoreCase(android(element, "clickable"))) {
            return true;
        }
        String tag = element.getTagName();
        return "Button".equals(tag) || "ImageButton".equals(tag);
    }

    private static List<File> layouts() {
        File dir = new File(root, "app/src/main/res/layout");
        List<File> files = new ArrayList<>();
        File[] found = dir.listFiles();
        if (found != null) {
            for (File file : found) {
                if (file.getName().endsWith(".xml")) {
                    files.add(file);
                }
            }
        }
        assertFalse("no layouts found under " + dir, files.isEmpty());
        return files;
    }

    private static Document parse(File file) throws Exception {
        DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
        factory.setNamespaceAware(true);
        return factory.newDocumentBuilder().parse(file);
    }

    private static String id(Element element) {
        String id = android(element, "id");
        return id == null ? element.getTagName() : id.replace("@+id/", "");
    }

    private static String android(Element element, String name) {
        if (!element.hasAttributeNS(ANDROID_NS, name)) {
            return null;
        }
        return element.getAttributeNS(ANDROID_NS, name);
    }

    static File findRepositoryRoot() {
        File candidate = new File(".").getAbsoluteFile();
        for (int i = 0; i < 6 && candidate != null; i++) {
            if (new File(candidate, "app/src/main").isDirectory()) {
                return candidate;
            }
            candidate = candidate.getParentFile();
        }
        assertTrue("run these tests from the repository (Gradle does)", false);
        return new File(".");
    }

    @Test
    public void theSupportLinkIsTheSameAddressInTheAppAndOnTheSite() throws Exception {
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
                count(site, "paypal.me/") != count(site, "paypal.me/dlinacre16"));
    }

    private static int count(String haystack, String needle) {
        int hits = 0;
        int from = 0;
        while (true) {
            int at = haystack.indexOf(needle, from);
            if (at < 0) {
                return hits;
            }
            hits++;
            from = at + needle.length();
        }
    }
}
