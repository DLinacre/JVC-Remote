package com.umote.remote;

import java.util.Locale;

/**
 * Manages U-Mote's accessible visual themes and verifies WCAG 2.1 contrast
 * ratios between text and surface colours.
 */
public final class ThemeManager {

    public enum Theme {
        OBSIDIAN(
                "obsidian",
                "Obsidian Dark (Default)",
                0xFF0E1117,
                0xFF171C26,
                0xFFF0F4FA,
                0xFF9BA8BE,
                0xFF4DA3FF),
        HIGH_CONTRAST(
                "high_contrast",
                "High Contrast (WCAG AAA)",
                0xFF000000,
                0xFF121212,
                0xFFFFFFFF,
                0xFFE0E6ED,
                0xFFFFE066),
        SLATE_DAYLIGHT(
                "slate_daylight",
                "Slate Daylight (Light)",
                0xFFF4F6FA,
                0xFFFFFFFF,
                0xFF111827,
                0xFF374151,
                0xFF0052CC),
        MIDNIGHT_OLED(
                "midnight_oled",
                "Midnight OLED (True Black)",
                0xFF000000,
                0xFF0B0E14,
                0xFFE6EDF3,
                0xFF9EA7B3,
                0xFF58A6FF);

        public final String id;
        public final String label;
        public final int backgroundColor;
        public final int surfaceColor;
        public final int primaryTextColor;
        public final int secondaryTextColor;
        public final int accentColor;

        Theme(
                String id,
                String label,
                int backgroundColor,
                int surfaceColor,
                int primaryTextColor,
                int secondaryTextColor,
                int accentColor) {
            this.id = id;
            this.label = label;
            this.backgroundColor = backgroundColor;
            this.surfaceColor = surfaceColor;
            this.primaryTextColor = primaryTextColor;
            this.secondaryTextColor = secondaryTextColor;
            this.accentColor = accentColor;
        }

        public static Theme fromId(String id) {
            if (id != null) {
                String clean = id.trim().toLowerCase(Locale.ROOT);
                for (Theme t : values()) {
                    if (t.id.equals(clean)) return t;
                }
            }
            return OBSIDIAN;
        }
    }

    private ThemeManager() { }

    /** WCAG 2.1 relative luminance for an ARGB/RGB color (0.0 darkest to 1.0 brightest). */
    public static double relativeLuminance(int color) {
        double r = channelLuminance((color >> 16) & 0xff);
        double g = channelLuminance((color >> 8) & 0xff);
        double b = channelLuminance(color & 0xff);
        return 0.2126 * r + 0.7152 * g + 0.0722 * b;
    }

    private static double channelLuminance(int channel8) {
        double srgb = channel8 / 255.0;
        return srgb <= 0.03928 ? srgb / 12.92 : Math.pow((srgb + 0.055) / 1.055, 2.4);
    }

    /** WCAG 2.1 contrast ratio (1.0 to 21.0) between two colours. */
    public static double contrastRatio(int foreground, int background) {
        double l1 = relativeLuminance(foreground);
        double l2 = relativeLuminance(background);
        double lighter = Math.max(l1, l2);
        double darker = Math.min(l1, l2);
        return (lighter + 0.05) / (darker + 0.05);
    }
}
