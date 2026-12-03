package com.umote.remote;

import com.umote.remote.ir.IrProfile;
import com.umote.remote.ir.IrProtocols;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Search, filter, mixed-protocol detection, and per-key waveform inspection
 * helpers for the 397-map / 117-brand / 10,865-key Universal IR browser.
 *
 * Safety & Evidence invariants:
 *  - Never modifies, invents, or relabels any IR profile or key code.
 *  - Never triggers automatic Power probing; safe search tests only use a
 *    profile's documented harmless {@code safeSearchAction} (such as {@code vol_up})
 *    when initiated by the user.
 *  - Never claims a profile is physically verified from an encoder test alone.
 */
public final class IrBrowserFilter {

    public enum ControlFilter {
        ALL("All Controls"),
        VOLUME("Volume + Mute"),
        NAVIGATION("D-Pad + OK"),
        NUMPAD("Digits 0–9"),
        MEDIA("Play / Pause / Transport"),
        POWER_SOURCE("Power + Source");

        public final String label;

        ControlFilter(String label) {
            this.label = label;
        }
    }

    public enum ProtocolFamilyFilter {
        ALL("All Protocols"),
        NEC("NEC / NECext / NEC42"),
        SAMSUNG("Samsung32"),
        SONY_SIRC("Sony SIRC (12/15/20)"),
        RC5_RC6("Philips RC5 / RC5X / RC6"),
        KASEIKYO("Panasonic / Kaseikyo"),
        JVC("JVC"),
        RCA_PIONEER("RCA / Pioneer"),
        RAW("Raw Captured Timings"),
        MIXED("Mixed-Protocol Maps Only");

        public final String label;

        ProtocolFamilyFilter(String label) {
            this.label = label;
        }
    }

    private IrBrowserFilter() { }

    /**
     * Brand a map belongs to: the Flipper-IRDB {@code TVs/<Brand>/} folder when
     * the source names one, otherwise the first word of the label.
     */
    public static String brandOf(IrProfile profile) {
        if (profile == null) return "";
        String source = profile.source == null ? "" : profile.source;
        int start = source.indexOf("TVs/");
        if (start >= 0) {
            int end = source.indexOf('/', start + 4);
            if (end > start + 4) {
                return source.substring(start + 4, end).replace('_', ' ')
                        .replaceAll("(?<=[a-z])(?=[A-Z])", " ");
            }
        }
        String label = profile.label == null ? "" : profile.label;
        int space = label.indexOf(' ');
        return space > 0 ? label.substring(0, space) : "Other";
    }

    public static List<IrProfile> filter(
            List<IrProfile> profiles,
            String searchQuery,
            ControlFilter controlFilter,
            ProtocolFamilyFilter protocolFilter) {
        if (profiles == null) return Collections.emptyList();
        String q = searchQuery == null ? "" : searchQuery.trim().toLowerCase(Locale.ROOT);
        ControlFilter cf = controlFilter == null ? ControlFilter.ALL : controlFilter;
        ProtocolFamilyFilter pf = protocolFilter == null ? ProtocolFamilyFilter.ALL : protocolFilter;

        List<IrProfile> out = new ArrayList<>();
        for (IrProfile p : profiles) {
            if (p == null) continue;
            if (!matchesQuery(p, q)) continue;
            if (!matchesControlFilter(p, cf)) continue;
            if (!matchesProtocolFilter(p, pf)) continue;
            out.add(p);
        }
        return out;
    }

    public static boolean matchesQuery(IrProfile profile, String queryLower) {
        if (queryLower == null || queryLower.isEmpty()) return true;
        String haystack = (
                (profile.label == null ? "" : profile.label) + " "
                + displayTitle(profile) + " "
                + seriesAliases(profile) + " "
                + (profile.id == null ? "" : profile.id) + " "
                + (profile.source == null ? "" : profile.source) + " "
                + (profile.notes == null ? "" : profile.notes) + " "
                + protocolSummaryBadge(profile)
        ).toLowerCase(Locale.ROOT);
        for (String token : queryLower.split("\\s+")) {
            if (!token.isEmpty() && !haystack.contains(token)) {
                return false;
            }
        }
        return true;
    }

    /**
     * Human-friendly display title in the brand picker so owners looking for TV
     * model numbers (e.g. Samsung UE40J5...) immediately spot the matching
     * universal/series remote map rather than only PCB part numbers (BN59/AA59).
     */
    public static String displayTitle(IrProfile p) {
        if (p == null || p.label == null) return "";
        String id = p.id == null ? "" : p.id;
        if ("samsung-samsung-ue48ju6490u-264".equals(id)) {
            return "\u2605 Samsung Universal & J-Series (UE40J5 / JU6 / All UE\u00B7UN\u00B7QN TVs)";
        }
        if ("samsung-samsung-tv-full-260".equals(id)) {
            return "\u2605 Samsung Smart TV — Full Universal Map (QLED / Crystal / Tizen)";
        }
        if ("samsung-samsung-bn59-01199f-243".equals(id)) {
            return "\u2605 Samsung BN59-01199F (UE40J5000 / J5100 / J5200 / J5500 / H / F Series)";
        }
        if ("samsung-samsung-aa59-00741a-229".equals(id)) {
            return "\u2605 Samsung AA59-00741A (Standard Samsung LED TV Remote)";
        }
        if ("samsung-samsung-214".equals(id)) {
            return "\u2605 Samsung Universal TV (Standard 0x07 Code Set)";
        }
        if ("jvc_16bit_0x03".equals(id)) {
            return "\u2605 " + p.label;
        }
        if ("jvc_rc5_4k".equals(id)) {
            return "\u2605 " + p.label + " (Smart TV / Freeview)";
        }
        if ("jvc_samsung32_49hw97u".equals(id)) {
            return "\u2605 " + p.label;
        }
        if ("bush-bush-tv-dled32287hdcntdfvp-018".equals(id)) {
            return "\u2605 UK Smart TV & Freeview Play (JVC / Bush / Vestel \u00B7 47 keys RC5)";
        }
        if ("toshiba-toshiba-firetv-v2-367".equals(id)) {
            return "\u2605 Fire TV Edition (JVC / Toshiba \u00B7 NECext 0x7D02)";
        }
        if ("bush-bush-tv-vl32hdled-019".equals(id)) {
            return "\u2605 UK LED TV (JVC / Bush / Vestel \u00B7 47 keys NEC 0x08)";
        }
        if (isRecommendedUniversal(p)) {
            return "\u2605 " + p.label;
        }
        return p.label;
    }

    /**
     * Searchable model/series aliases for common television families that share
     * an identical IR protocol and custom address (such as Samsung32 0x07).
     */
    public static String seriesAliases(IrProfile p) {
        if (p == null || p.id == null) return "";
        if (p.id.startsWith("samsung-")) {
            return "samsung ue40j5 ue40j5000 ue40j5100 ue40j5200 ue40j5500 ue40j5600 "
                    + "j5000 j5100 j5200 j5500 j-series ju6000 ju6400 ue32j ue40j ue43j ue48j ue50j ue55j "
                    + "h-series f-series k-series mu-series nu-series ru-series tu-series au-series "
                    + "bu-series cu-series du-series qled neo-qled crystal-uhd the-frame universal";
        }
        if (p.id.startsWith("jvc") || p.id.startsWith("vestel-") || p.id.startsWith("bush-")
                || p.id.startsWith("hitachi-") || p.id.startsWith("toshiba-")) {
            return "jvc vestel bush toshiba hitachi smart-tv fire-edition fire-tv firetv roku-tv freeview "
                    + "lt-32 lt-40 lt-43 lt-49 lt-50 lt-55 lt-65 lt-32cf lt-40cf lt-43cf lt-50cf lt-55cf lt-65cf "
                    + "lt-32ca lt-43ca lt-50ca lt-55ca rmt-jr01 rm-c";
        }
        return "";
    }

    public static boolean isFeaturedMap(IrProfile p) {
        if (p == null || p.id == null) return false;
        return "samsung-samsung-ue48ju6490u-264".equals(p.id)
                || "samsung-samsung-tv-full-260".equals(p.id)
                || "samsung-samsung-bn59-01199f-243".equals(p.id)
                || "samsung-samsung-aa59-00741a-229".equals(p.id)
                || "samsung-samsung-214".equals(p.id)
                || "jvc_16bit_0x03".equals(p.id)
                || "jvc_rc5_4k".equals(p.id)
                || "jvc_samsung32_49hw97u".equals(p.id)
                || "bush-bush-tv-dled32287hdcntdfvp-018".equals(p.id)
                || "toshiba-toshiba-firetv-v2-367".equals(p.id);
    }

    public static boolean isRecommendedUniversal(IrProfile p) {
        if (p == null) return false;
        if (isFeaturedMap(p)) return true;
        return p.commands.size() >= 25
                && p.supports("power")
                && p.supports("vol_up")
                && p.supports("vol_down")
                && p.supports("up")
                && p.supports("down")
                && p.supports("left")
                && p.supports("right")
                && p.supports("ok");
    }

    /**
     * Sorts a brand's IR maps so featured universal/series maps and complete
     * full-keypad remotes appear at the top of the list ahead of partial maps.
     */
    public static List<IrProfile> sortForBrand(List<IrProfile> profiles) {
        if (profiles == null) return Collections.emptyList();
        List<IrProfile> copy = new ArrayList<>(profiles);
        Collections.sort(copy, (a, b) -> {
            boolean fa = isFeaturedMap(a);
            boolean fb = isFeaturedMap(b);
            if (fa != fb) return fa ? -1 : 1;
            boolean ra = isRecommendedUniversal(a);
            boolean rb = isRecommendedUniversal(b);
            if (ra != rb) return ra ? -1 : 1;
            boolean va = a.supports("vol_up") && a.supports("power");
            boolean vb = b.supports("vol_up") && b.supports("power");
            if (va != vb) return va ? -1 : 1;
            int cmp = Integer.compare(b.commands.size(), a.commands.size());
            if (cmp != 0) return cmp;
            String la = a.label == null ? "" : a.label;
            String lb = b.label == null ? "" : b.label;
            return la.compareToIgnoreCase(lb);
        });
        return copy;
    }

    public static boolean matchesControlFilter(IrProfile p, ControlFilter filter) {
        if (filter == null || filter == ControlFilter.ALL) return true;
        switch (filter) {
            case VOLUME:
                return p.supports("vol_up") && p.supports("vol_down");
            case NAVIGATION:
                return p.supports("up") && p.supports("down")
                        && p.supports("left") && p.supports("right") && p.supports("ok");
            case NUMPAD:
                for (int d = 0; d <= 9; d++) {
                    if (!p.supports("num_" + d)) return false;
                }
                return true;
            case MEDIA:
                return (p.supports("play") || p.supports("play_pause"))
                        && (p.supports("stop") || p.supports("pause") || p.supports("fast_forward"));
            case POWER_SOURCE:
                return p.supports("power") && p.supports("source");
            default:
                return true;
        }
    }

    public static boolean matchesProtocolFilter(IrProfile p, ProtocolFamilyFilter filter) {
        if (filter == null || filter == ProtocolFamilyFilter.ALL) return true;
        if (filter == ProtocolFamilyFilter.MIXED) {
            return isMixedProtocol(p);
        }
        for (IrProfile.Protocol proto : distinctProtocols(p)) {
            if (belongsToFamily(proto, filter)) return true;
        }
        return false;
    }

    private static boolean belongsToFamily(IrProfile.Protocol proto, ProtocolFamilyFilter family) {
        if (proto == null) return false;
        switch (family) {
            case NEC:
                return proto == IrProfile.Protocol.NEC
                        || proto == IrProfile.Protocol.NECEXT
                        || proto == IrProfile.Protocol.NEC42
                        || proto == IrProfile.Protocol.NEC42EXT;
            case SAMSUNG:
                return proto == IrProfile.Protocol.SAMSUNG32
                        || proto == IrProfile.Protocol.SAMSUNG32_FLIPPER;
            case SONY_SIRC:
                return proto == IrProfile.Protocol.SIRC
                        || proto == IrProfile.Protocol.SIRC15
                        || proto == IrProfile.Protocol.SIRC20;
            case RC5_RC6:
                return proto == IrProfile.Protocol.RC5
                        || proto == IrProfile.Protocol.RC5_FLIPPER
                        || proto == IrProfile.Protocol.RC5X_FLIPPER
                        || proto == IrProfile.Protocol.RC6;
            case KASEIKYO:
                return proto == IrProfile.Protocol.KASEIKYO;
            case JVC:
                return proto == IrProfile.Protocol.JVC_16BIT
                        || proto == IrProfile.Protocol.JVC_FLIPPER;
            case RCA_PIONEER:
                return proto == IrProfile.Protocol.RCA
                        || proto == IrProfile.Protocol.PIONEER;
            case RAW:
                return proto == IrProfile.Protocol.RAW;
            default:
                return true;
        }
    }

    /** Returns every distinct IR protocol used across all mapped keys in the profile. */
    public static Set<IrProfile.Protocol> distinctProtocols(IrProfile profile) {
        Set<IrProfile.Protocol> set = new LinkedHashSet<>();
        if (profile == null) return set;
        if (profile.commands.isEmpty()) {
            set.add(profile.protocol);
            return set;
        }
        for (String action : profile.commands.keySet()) {
            set.add(profile.protocolFor(action));
        }
        return set;
    }

    /** True when a single remote map uses more than one IR protocol or more than one custom address. */
    public static boolean isMixedProtocol(IrProfile profile) {
        if (profile == null) return false;
        return distinctProtocols(profile).size() > 1 || profile.distinctAddressCount() > 1;
    }

    /** Concise badge summarizing the profile's protocol(s), address count, key count, and carrier. */
    public static String protocolSummaryBadge(IrProfile profile) {
        if (profile == null) return "";
        Set<IrProfile.Protocol> protos = distinctProtocols(profile);
        StringBuilder sb = new StringBuilder();
        int idx = 0;
        for (IrProfile.Protocol proto : protos) {
            if (idx++ > 0) sb.append(" + ");
            sb.append(proto.name());
        }
        if (profile.distinctAddressCount() > 1) {
            sb.append(" (").append(profile.distinctAddressCount()).append(" addrs)");
        } else if (profile.protocol != IrProfile.Protocol.RAW) {
            sb.append(" (0x").append(RemoteActions.hex(profile.address)).append(")");
        }
        sb.append(" · ").append(profile.carrier / 1000).append(" kHz");
        sb.append(" · ").append(profile.commands.size()).append(" keys");
        return sb.toString();
    }

    /**
     * Builds a detailed per-key inspection report including protocol, address,
     * command hex, carrier frequency, evidence provenance, and microsecond
     * mark/space waveform preview.
     */
    public static String inspectKeyWaveform(IrProfile profile, String action) {
        if (profile == null || action == null || !profile.supports(action)) {
            return "Key not mapped in this IR profile.";
        }
        IrProfile.Protocol proto = profile.protocolFor(action);
        int carrier = IrProtocols.carrierFor(profile, action);
        int address = profile.addressFor(action);
        Integer command = profile.command(action);
        String sourceLabel = profile.labelFor(action);
        String evidence = profile.evidenceFor(action);

        StringBuilder sb = new StringBuilder();
        sb.append("Action: ").append(Keys.label(action)).append(" (").append(action).append(")\n");
        if (sourceLabel != null && !sourceLabel.equals(action)) {
            sb.append("Source Button Name: ").append(sourceLabel).append("\n");
        }
        sb.append("Protocol: ").append(proto.name()).append("\n");
        sb.append("Carrier Frequency: ").append(carrier).append(" Hz (")
                .append(String.format(Locale.US, "%.1f", carrier / 1000.0)).append(" kHz)\n");
        if (proto != IrProfile.Protocol.RAW) {
            sb.append("Address / Custom Code: 0x").append(RemoteActions.hex(address)).append("\n");
            sb.append("Command / Function Code: 0x").append(RemoteActions.hex(command == null ? 0 : command)).append("\n");
        }
        sb.append("Evidence Status: ").append(profile.status.name())
                .append(" — ").append(evidence).append("\n");
        sb.append("Source Map: ").append(profile.source).append("\n");

        try {
            int[] pattern = IrProtocols.encode(profile, action);
            long totalUs = 0;
            for (int v : pattern) totalUs += Math.max(0, v);
            sb.append("Waveform Segments: ").append(pattern.length)
                    .append(" alternating mark/space intervals (")
                    .append(String.format(Locale.US, "%.2f ms total", totalUs / 1000.0))
                    .append(")\n");
            sb.append("Pulse Timings (µs): [");
            int previewCount = Math.min(pattern.length, 16);
            for (int i = 0; i < previewCount; i++) {
                if (i > 0) sb.append(", ");
                sb.append(pattern[i]);
            }
            if (pattern.length > previewCount) {
                sb.append(", … (+").append(pattern.length - previewCount).append(" more)");
            }
            sb.append("]");
        } catch (RuntimeException e) {
            sb.append("Waveform Error: ").append(e.getMessage());
        }
        return sb.toString();
    }
}
