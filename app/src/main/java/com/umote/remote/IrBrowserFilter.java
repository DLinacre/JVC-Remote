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
