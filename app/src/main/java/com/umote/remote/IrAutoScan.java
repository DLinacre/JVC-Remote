package com.umote.remote;

import com.umote.remote.ir.IrCodeDatabase;
import com.umote.remote.ir.IrProfile;
import com.umote.remote.ir.IrProtocols;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Numbered, user-confirmed Volume Up sweep across the whole IR catalogue.
 *
 * <p>Every step sends exactly one harmless Volume Up burst and shows its number,
 * so an owner can watch the TV and say "number 64 made the volume go up".
 * Nothing is inferred from a successful transmission: only the owner's
 * confirmation selects a remote.</p>
 *
 * <p>Maps whose Volume Up burst is byte-identical share one step. Dozens of
 * Flipper-IRDB models reuse the same NEC/Samsung32 volume code, so collapsing
 * duplicates keeps the sweep short (under a hundred steps instead of four
 * hundred) while still covering every map in the catalogue. When a step is
 * confirmed, the owner picks which of the sharing maps is their remote.</p>
 *
 * <p>Pure Java with no Android dependencies so the ordering, numbering and
 * coverage rules are unit tested on the JVM.</p>
 */
public final class IrAutoScan {

    /** The only action an auto-scan ever transmits. */
    public static final String TEST_ACTION = "vol_up";

    private static volatile List<Step> cachedSteps;
    private static volatile int cachedCatalogueSize = -1;
    private static volatile List<IrProfile> cachedUniversal;

    private IrAutoScan() { }

    /** One numbered attempt: a unique Volume Up burst plus every map that sends it. */
    public static final class Step {
        public final int number;
        public final IrProfile primary;
        public final List<IrProfile> maps;
        private final int[] pattern;
        private final int carrier;

        Step(int number, IrProfile primary, List<IrProfile> maps, int[] pattern, int carrier) {
            this.number = number;
            this.primary = primary;
            this.maps = Collections.unmodifiableList(maps);
            this.pattern = pattern;
            this.carrier = carrier;
        }

        /** The exact waveform this step transmits; used to prove steps never repeat. */
        public int[] waveform() {
            return pattern.clone();
        }

        public int carrierHz() {
            return carrier;
        }

        public int mapCount() {
            return maps.size();
        }

        /** True when several catalogue maps send this identical Volume Up code. */
        public boolean isSharedCode() {
            return maps.size() > 1;
        }

        /** The map the owner most likely wants, already ranked first. */
        public String title() {
            return primary.label;
        }

        /** "JVC · Bush · Toshiba" (at most four names, then "+N more"). */
        public String brands() {
            Set<String> seen = new LinkedHashSet<>();
            for (IrProfile p : maps) {
                String brand = IrBrowserFilter.brandOf(p);
                if (brand != null && !brand.isEmpty()) {
                    seen.add(brand);
                }
            }
            StringBuilder sb = new StringBuilder();
            int shown = 0;
            for (String brand : seen) {
                if (shown == 4) {
                    sb.append(" +").append(seen.size() - 4).append(" more");
                    break;
                }
                if (shown > 0) sb.append(" · ");
                sb.append(brand);
                shown++;
            }
            return sb.toString();
        }

        public String codeSummary() {
            return IrBrowserFilter.protocolSummaryBadge(primary);
        }

        /** Plain-English line telling the owner why several maps share one step. */
        public String mapsSummary() {
            if (!isSharedCode()) {
                return "Only this map uses this Volume Up code.";
            }
            return maps.size() + " maps share this exact Volume Up code: " + brands() + ".";
        }
    }

    /**
     * Ordered steps for the current catalogue. Recomputed when the universal
     * database finishes loading so a first-run scan is never stuck on the five
     * curated maps.
     */
    public static List<Step> steps() {
        // Keyed on the loaded universal list as well as the count: the database loads
        // asynchronously, and a same-sized replacement list would otherwise keep serving
        // numbers that point at maps no longer in the catalogue.
        final List<IrProfile> universalList = IrCodeDatabase.universal();
        final List<IrProfile> catalogue = IrCodeDatabase.available();
        final List<Step> cached = cachedSteps;
        if (cached != null && catalogue.size() == cachedCatalogueSize
                && universalList == cachedUniversal) {
            return cached;
        }
        final List<Step> steps = build(catalogue);
        cachedUniversal = universalList;
        cachedCatalogueSize = catalogue.size();
        cachedSteps = steps;
        return steps;
    }

    /** Builds the sweep from an explicit profile list (used by tests and by {@link #steps()}). */
    public static List<Step> build(List<IrProfile> catalogue) {
        List<IrProfile> candidates = new ArrayList<>();
        if (catalogue != null) {
            for (IrProfile p : catalogue) {
                if (p != null && p.supports(TEST_ACTION)) {
                    candidates.add(p);
                }
            }
        }
        Collections.sort(candidates, IrAutoScan::compareLikelihood);

        // Signature -> the groups that use it. A tiny bucket list keeps the match
        // exact even if two different waveforms ever hash the same.
        Map<String, List<Group>> buckets = new LinkedHashMap<>();
        List<Group> groups = new ArrayList<>();
        for (IrProfile p : candidates) {
            int carrier;
            int[] pattern;
            try {
                carrier = IrProtocols.carrierFor(p, TEST_ACTION);
                pattern = IrProtocols.encode(p, TEST_ACTION);
            } catch (RuntimeException e) {
                continue; // an unencodable map cannot be tested, so it is not numbered
            }
            String signature = carrier + ":" + pattern.length + ":" + Arrays.hashCode(pattern);
            List<Group> bucket = buckets.get(signature);
            if (bucket == null) {
                bucket = new ArrayList<>(1);
                buckets.put(signature, bucket);
            }
            Group match = null;
            for (Group g : bucket) {
                if (g.carrier == carrier && Arrays.equals(g.pattern, pattern)) {
                    match = g;
                    break;
                }
            }
            if (match == null) {
                match = new Group(p, carrier, pattern);
                bucket.add(match);
                groups.add(match);
            }
            match.maps.add(p);
        }

        List<Step> steps = new ArrayList<>(groups.size());
        int number = 1;
        for (Group g : groups) {
            steps.add(new Step(number++, g.primary, g.maps, g.pattern, g.carrier));
        }
        return Collections.unmodifiableList(steps);
    }

    private static final class Group {
        final IrProfile primary;
        final int carrier;
        final int[] pattern;
        final List<IrProfile> maps = new ArrayList<>();

        Group(IrProfile primary, int carrier, int[] pattern) {
            this.primary = primary;
            this.carrier = carrier;
            this.pattern = pattern;
        }
    }

    /**
     * Most-likely-first ordering: curated JVC maps, UK Vestel/Bush/Toshiba maps,
     * featured universals, complete full-keypad remotes, then everything else.
     * Deterministic so a number always means the same map during one sweep.
     */
    private static int compareLikelihood(IrProfile a, IrProfile b) {
        int ta = tier(a);
        int tb = tier(b);
        if (ta != tb) return Integer.compare(ta, tb);
        int cmp = Integer.compare(b.commands.size(), a.commands.size());
        if (cmp != 0) return cmp;
        String la = a.label == null ? "" : a.label;
        String lb = b.label == null ? "" : b.label;
        cmp = la.compareToIgnoreCase(lb);
        if (cmp != 0) return cmp;
        String ia = a.id == null ? "" : a.id;
        String ib = b.id == null ? "" : b.id;
        return ia.compareTo(ib);
    }

    private static int tier(IrProfile p) {
        String id = p.id == null ? "" : p.id;
        if (id.startsWith("jvc_")) return 0;
        if (id.startsWith("bush-") || id.startsWith("toshiba-")) return 1;
        if (IrBrowserFilter.isFeaturedMap(p)) return 2;
        if (IrBrowserFilter.isRecommendedUniversal(p)) return 3;
        if (p.supports("power")) return 4;
        return 5;
    }

    /** Every catalogue map that can be reached by a sweep, including unencodable ones. */
    public static int mapsSupportingVolumeUp() {
        int count = 0;
        for (IrProfile p : IrCodeDatabase.available()) {
            if (p != null && p.supports(TEST_ACTION)) count++;
        }
        return count;
    }

    public static String progressLabel(int sent, int total) {
        return "STEP " + Math.min(Math.max(sent, 0), total) + " OF " + total;
    }

    public static String stepHeadline(Step step, int total) {
        return step == null ? "READY" : "#" + step.number + " OF " + total;
    }

    public static String confirmLabel(int number) {
        return "VOLUME WENT UP — USE #" + number;
    }

    public static String triedLabel(Step step) {
        return "Sent #" + step.number + " · " + step.title();
    }

    /** "Which number made the volume go up?" chooser entries for the last few steps. */
    public static List<Step> recent(List<Step> steps, int lastSent, int count) {
        List<Step> out = new ArrayList<>();
        if (steps == null || steps.isEmpty() || count <= 0) return out;
        int top = Math.min(lastSent, steps.size());
        for (int n = top; n >= 1 && out.size() < count; n--) {
            out.add(steps.get(n - 1));
        }
        return out;
    }

    /** Short label for a numbered button, e.g. "#62 · Samsung TV". */
    public static String shortLabel(Step step) {
        String brand = IrBrowserFilter.brandOf(step.primary);
        if (brand == null || brand.isEmpty()) brand = step.primary.label;
        return "#" + step.number + " · " + trim(brand, 18);
    }

    private static String trim(String value, int max) {
        if (value == null) return "";
        if (value.length() <= max) return value;
        return value.substring(0, max - 1) + "…";
    }

    public static String summary(int steps, int maps) {
        return String.format(Locale.US,
                "%d numbered Volume Up steps cover %d IR maps", steps, maps);
    }
}
