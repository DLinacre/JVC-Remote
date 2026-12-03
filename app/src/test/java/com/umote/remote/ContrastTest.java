package com.umote.remote;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.BeforeClass;
import org.junit.Test;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

import java.io.File;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import javax.xml.parsers.DocumentBuilderFactory;

/**
 * Contrast is the one accessibility property that can be measured without a screen: WCAG's
 * formula takes two colours and returns a number. This test resolves the palette and the
 * button backgrounds from the resources and asserts the app's text pairs reach the AA ratio
 * of 4.5:1 for normal text.
 *
 * <p>What it measures is the declared colour of the shape behind the text — not a gradient,
 * not a pressed state, and not what a particular display does with it. The README says so.</p>
 */
public class ContrastTest {

    private static final String ANDROID_NS = "http://schemas.android.com/apk/res/android";
    private static final double AA_NORMAL_TEXT = 4.5;
    /** Android's minimum for large or bold display text; reported, not enforced, where it applies. */
    private static final double AA_LARGE_TEXT = 3.0;

    private static File root;
    private static final Map<String, String> colors = new HashMap<>();

    @BeforeClass
    public static void loadPalette() throws Exception {
        root = LayoutAccessibilityTest.findRepositoryRoot();
        Document doc = parse(new File(root, "app/src/main/res/values/colors.xml"));
        NodeList all = doc.getElementsByTagName("color");
        for (int i = 0; i < all.getLength(); i++) {
            Element color = (Element) all.item(i);
            colors.put(color.getAttribute("name"), color.getTextContent().trim());
        }
    }

    @Test
    public void everyTextPairOnAFlatBackgroundMeetsAa() throws Exception {
        List<String> failures = new ArrayList<>();
        check(failures, "@color/text_primary", "@color/bg", "primary text on the page");
        check(failures, "@color/text_primary", "@color/card", "primary text on a card");
        check(failures, "@color/text_primary", "@color/card_light", "primary text on a light card");
        check(failures, "@color/text_primary", "@color/button", "primary text on a button");
        check(failures, "@color/text_secondary", "@color/bg", "secondary text on the page");
        check(failures, "@color/text_secondary", "@color/card", "secondary text on a card");
        check(failures, "@color/text_secondary", "@color/button", "secondary text on a button");
        check(failures, "@color/accent", "@color/bg", "accent text on the page");
        check(failures, "@color/ok_green", "@color/bg", "success text on the page");
        check(failures, "@color/warn_red", "@color/bg", "warning text on the page");
        check(failures, "@color/gold", "@color/bg", "gold text on the page");
        assertEquals("text pairs below 4.5:1: " + failures, 0, failures.size());
    }

    @Test
    public void everyButtonLabelIsReadableOnItsOwnBackground() throws Exception {
        List<String> failures = new ArrayList<>();
        // The text colours are the ones the styles and the layout actually declare; the
        // backgrounds are the default (non-pressed) solid of the drawable each button uses.
        check(failures, "@color/text_primary", solid("btn_round"), "remote buttons");
        check(failures, "@color/text_primary", solid("btn_numpad_key"), "number keys");
        check(failures, "@color/text_secondary", solid("btn_input"), "small utility buttons");
        check(failures, "#79B8FF", solid("bg_pill_blue"), "status pill text");
        check(failures, "#10141B", solid("btn_dpad_ok"), "OK key label");
        check(failures, "#FFFFFF", solid("btn_power"), "POWER label");
        assertEquals("button labels below 4.5:1: " + failures, 0, failures.size());
    }

    @Test
    public void thePowerButtonKeepsAMarginOverTheLine() throws Exception {
        // White on the red is the tightest pair in the app. It passes now; if a future theme
        // darkens the text or lightens the red, this fails before it ships.
        double ratio = contrast("#FFFFFF", solid("btn_power"));
        assertTrue("POWER label contrast dropped below AA: " + format(ratio), ratio >= AA_NORMAL_TEXT);
        assertTrue("large-text ratio is always satisfied here", ratio >= AA_LARGE_TEXT);
    }

    private static void check(List<String> failures, String foreground, String background,
                              String description) throws Exception {
        double ratio = contrast(resolve(foreground), resolve(background));
        if (ratio < AA_NORMAL_TEXT) {
            failures.add(description + " = " + format(ratio));
        }
    }

    /** Reads the default solid colour out of a drawable: the last {@code <solid>} in the file. */
    private static String solid(String drawable) throws Exception {
        File file = new File(root, "app/src/main/res/drawable/" + drawable + ".xml");
        assertTrue("missing drawable " + drawable, file.isFile());
        Document doc = parse(file);
        NodeList solids = doc.getElementsByTagName("solid");
        assertTrue(drawable + " declares no solid colour", solids.getLength() > 0);
        String value = null;
        for (int i = 0; i < solids.getLength(); i++) {
            String candidate = ((Element) solids.item(i)).getAttributeNS(ANDROID_NS, "color");
            if (candidate != null && !candidate.isEmpty() && !"#00000000".equals(candidate)) {
                value = candidate;
            }
        }
        assertTrue(drawable + " has only transparent fills", value != null);
        return value;
    }

    private static String resolve(String value) {
        if (value == null) {
            return null;
        }
        if (value.startsWith("@color/")) {
            String name = value.substring("@color/".length());
            String resolved = colors.get(name);
            assertTrue("unknown colour " + name, resolved != null);
            return resolved;
        }
        return value;
    }

    static double contrast(String foreground, String background) {
        double light = luminance(foreground);
        double dark = luminance(background);
        double brighter = Math.max(light, dark);
        double darker = Math.min(light, dark);
        return (brighter + 0.05) / (darker + 0.05);
    }

    static double luminance(String hex) {
        int[] rgb = parseHex(hex);
        return 0.2126 * channel(rgb[0]) + 0.7152 * channel(rgb[1]) + 0.0722 * channel(rgb[2]);
    }

    private static double channel(int value) {
        double c = value / 255.0;
        return c <= 0.03928 ? c / 12.92 : Math.pow((c + 0.055) / 1.055, 2.4);
    }

    private static int[] parseHex(String hex) {
        String value = hex.trim();
        assertTrue("expected #RRGGBB but got " + hex, value.length() == 7 && value.charAt(0) == '#');
        return new int[]{
                Integer.parseInt(value.substring(1, 3), 16),
                Integer.parseInt(value.substring(3, 5), 16),
                Integer.parseInt(value.substring(5, 7), 16)
        };
    }

    private static String format(double ratio) {
        return String.format(Locale.UK, "%.2f:1", ratio);
    }

    private static Document parse(File file) throws Exception {
        DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
        factory.setNamespaceAware(true);
        return factory.newDocumentBuilder().parse(file);
    }
}
