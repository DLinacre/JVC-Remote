package com.umote.remote.ir;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Curated, source-backed infrared remote maps. JVC is one supported
 * manufacturer among many; nothing here is selected implicitly.
 *
 * Every profile is an independent remote/code set. Command bytes from one
 * custom-code family are never copied into another. The RMT-JR01 capture proves
 * that a single handset mixes codes: its TV keys use 0x03 and its media/PC keys
 * use 0x0F. Separately contributed LIRC remotes use 0x23 for teletext/colour.
 * Those keys therefore carry per-key address overrides, not a guessed family
 * address.
 *
 * Automatic code search is restricted to independently captured profiles with
 * an explicitly sourced, harmless Volume Up command. LIRC-derived profiles are
 * selectable but never auto-searched.
 */
public final class IrCodeDatabase {

    private static final String SRC_CAPTURE_003 =
            "Flipper-IRDB CC0 raw capture, JVC RMT-JR01: "
                    + "https://github.com/Lucaslhm/Flipper-IRDB/blob/main/TVs/JVC/JVC_RMT-JR01.ir "
                    + "| JVC RemoteCodes.pdf protocol specification: "
                    + "https://support.jvc.com/consumer/support/documents/RemoteCodes.pdf";
    private static final String SRC_LIRC_003 =
            "LIRC remotes database (probonopd/lirc-remotes @ e4a7580), remotes/jvc/: "
                    + "RM-C241, RM-C360, RM-C422, RM-C462, RM-C475W, RM-C530, RM-C670, RM-C860, "
                    + "RM-C1100, RM-C1251G, RM-C795 "
                    + "https://github.com/probonopd/lirc-remotes/tree/master/remotes/jvc";
    private static final String SRC_RC5 =
            "Flipper-IRDB CC0 parsed capture, JVC 4K TV: "
                    + "https://github.com/Lucaslhm/Flipper-IRDB/blob/main/TVs/JVC/JVC_4KTV.ir "
                    + "| Philips RC5 protocol encoder implemented in this app";
    private static final String SRC_SAMSUNG =
            "Flipper-IRDB CC0 parsed capture, JVC LT-49HW97U / remote RM-C3311: "
                    + "https://github.com/Lucaslhm/Flipper-IRDB/blob/main/TVs/JVC/JVC_LT-49HW97U.ir "
                    + "| Samsung32 protocol encoder implemented in this app";
    private static final String SRC_LIRC_043 =
            "LIRC remotes database (probonopd/lirc-remotes @ e4a7580), remotes/jvc/: "
                    + "RM-C860 (JVC TV & VCR), RM-C795, PQ21953F / PQ21953A (VCR HR-A637E/EH) "
                    + "https://github.com/probonopd/lirc-remotes/tree/master/remotes/jvc";

    public static final String NO_PROFILE_ID = "none";

    private static final List<IrProfile> PROFILES;
    private static volatile List<IrProfile> universal = Collections.emptyList();
    private static volatile int universalSkipped = 0;

    private static final IrProfile NO_PROFILE = new IrProfile(
            NO_PROFILE_ID,
            "Choose your TV",
            IrProfile.Protocol.NEC,
            38_000,
            0,
            Collections.<String, Integer>emptyMap(),
            null, null, null, null, null, null,
            IrProfile.Status.UNSUPPORTED,
            "No remote selected",
            "Pick the manufacturer and model of the TV this phone should control.",
            null);

    static {
        List<IrProfile> profiles = new ArrayList<>();
        profiles.add(classicTelevision());
        profiles.add(avAuxiliaryKeys());
        profiles.add(tvVcrCombo());
        profiles.add(jvc4kRc5());
        profiles.add(lt49hw97u());
        PROFILES = Collections.unmodifiableList(profiles);
    }

    // ---------------------------------------------------------------------
    // 1. Classic JVC 16-bit television remote (RMT-JR01 capture + LIRC family)
    // ---------------------------------------------------------------------

    private static IrProfile classicTelevision() {
        Commands set = new Commands(0x03);

        // Raw RMT-JR01 capture, custom code 0x03.
        set.capture("power", 0x17);
        set.capture("sleep", 0x03);
        set.capture("info", 0x04);
        set.capture("ok", 0x0A);
        set.capture("enter", 0x0A);
        set.capture("source", 0x13);
        set.capture("hdmi", 0x15);
        set.capture("tv", 0x10);
        set.capture("video", 0x11);
        set.capture("vol_up", 0x1E);
        set.capture("vol_down", 0x1F);
        set.capture("mute", 0x1C);
        set.capture("ch_up", 0x19);
        set.capture("ch_down", 0x18);
        for (int digit = 0; digit <= 9; digit++) {
            set.capture("num_" + digit, 0x20 + digit);
        }
        set.capture("menu", 0x7A);
        set.capture("right", 0x5A);
        set.capture("left", 0x5B);
        set.capture("down", 0x7B);
        set.capture("up", 0x7C);
        set.capture("back", 0xE6);
        // Same captured signal as Return; RM-C1251G/RM-C241 label this code KEY_EXIT.
        set.capture("exit", 0xE6);
        set.capture("aspect", 0x93);

        // Same raw capture, but these keys were transmitted with custom code 0x0F.
        set.captureAt(0x0F, "rewind", 0x8E);
        set.captureAt(0x0F, "fast_forward", 0x8F);
        set.captureAt(0x0F, "play", 0x8C);
        set.captureAt(0x0F, "stop", 0x8B);
        set.captureAt(0x0F, "pause", 0x8D);
        set.captureAt(0x0F, "media", 0x89);
        set.captureAt(0x0F, "audio", 0x2E);
        set.captureAt(0x0F, "pc", 0x30);
        set.captureAt(0x0F, "computer", 0x0E);
        set.captureAt(0x0F, "music", 0x9C);
        set.captureAt(0x0F, "dash", 0x6B);

        // Additional 0x03-family functions from independently contributed LIRC remotes.
        set.lirc("subtitle", 0x0E, "RM-C1251G, RM-C475W, RM-C670");
        set.lirc("theatre", 0xD5, "RM-C1251G");
        set.lirc("picture_mode", 0x79, "RM-C360, RM-C462, RM-C530");
        set.lirc("colour_system", 0x92, "RM-C462, RM-C530, RM-C860");
        set.lirc("sound_system", 0xB4, "RM-C360, RM-C462, RM-C530");
        set.lirc("main_sap", 0x00, "RM-C422, RM-C860");
        set.lirc("digit_100", 0x77, "RM-C1251G, RM-C241, RM-C422, RM-C475W, RM-C670");
        set.lirc("return_plus", 0x05, "RM-C1251G, RM-C241, RM-C360, RM-C422, RM-C475W, RM-C670");
        set.lirc("av_status", 0x0D, "RM-C1251G, RM-C241, RM-C422, RM-C475W, RM-C670");
        set.lirc("ant_cable", 0x0B, "RM-C422");

        // Teletext and colour keys use custom code 0x23 in the contributed LIRC JVC remotes.
        set.lircAt(0x23, "teletext", 0x13, "RM-C1100, RM-C795, RM-C860");
        set.lircAt(0x23, "red", 0x3C, "RM-C1100, RM-C795");
        set.lircAt(0x23, "green", 0x3D, "RM-C1100, RM-C795");
        set.lircAt(0x23, "yellow", 0x3E, "RM-C1100, RM-C795");
        set.lircAt(0x23, "blue", 0x3F, "RM-C1100, RM-C795");

        return set.build(
                "jvc_16bit_0x03",
                "JVC TV · classic 16-bit (RMT-JR01)",
                IrProfile.Protocol.JVC_16BIT,
                JvcProtocol.CARRIER,
                IrProfile.Status.CAPTURED_IMPLEMENTED_TESTED,
                SRC_CAPTURE_003 + " | " + SRC_LIRC_003,
                "TV keys are decoded from the raw RMT-JR01 capture (custom code 0x03); media/PC "
                        + "keys from the same capture (0x0F); teletext/colour keys are sourced from "
                        + "named LIRC JVC remotes (0x23). Each keeps its own address. Extra TV "
                        + "functions are labelled per key. No physical TV test has been recorded; "
                        + "unsupported actions are not mapped.",
                "vol_up");
    }

    // ---------------------------------------------------------------------
    // 2. Captured 0x0F auxiliary code set (media, PC, music, dash)
    // ---------------------------------------------------------------------

    private static IrProfile avAuxiliaryKeys() {
        Commands set = new Commands(0x0F);
        set.capture("media", 0x89);
        set.capture("rewind", 0x8E);
        set.capture("fast_forward", 0x8F);
        set.capture("play", 0x8C);
        set.capture("stop", 0x8B);
        set.capture("pause", 0x8D);
        set.capture("audio", 0x2E);
        set.capture("pc", 0x30);
        set.capture("computer", 0x0E);
        set.capture("music", 0x9C);
        set.capture("dash", 0x6B);

        return set.build(
                "jvc_16bit_0x0f_media",
                "JVC AV / media · 16-bit 0x0F",
                IrProfile.Protocol.JVC_16BIT,
                JvcProtocol.CARRIER,
                IrProfile.Status.CAPTURED_IMPLEMENTED_TESTED,
                SRC_CAPTURE_003,
                "Directly captured 0x0F code set from the RMT-JR01 remote: VCR transport, media "
                        + "select, audio, PC, computer, music and dash keys. It has no television "
                        + "volume or channel command, so it is not used by automatic search. No "
                        + "physical TV or VCR test has been recorded.",
                null);
    }

    // ---------------------------------------------------------------------
    // 3. JVC TV/VCR combo transport (LIRC-derived 0x43 family)
    // ---------------------------------------------------------------------

    private static IrProfile tvVcrCombo() {
        Commands set = new Commands(0x43);
        set.lirc("power", 0x0B, "RM-C860, RM-C795, PQ21953F");
        set.lirc("play", 0x0C, "RM-C860, RM-C795, PQ21953F");
        set.lirc("pause", 0x0D, "RM-C860, PQ21953F");
        set.lirc("stop", 0x03, "RM-C860, RM-C795, PQ21953F");
        set.lirc("rewind", 0x07, "RM-C860, RM-C795, PQ21953F");
        set.lirc("fast_forward", 0x06, "RM-C860, RM-C795, PQ21953F");
        set.lirc("record", 0x02, "RM-C860");
        set.lirc("eject", 0x04, "RM-C860");
        set.lirc("ch_up", 0x19, "RM-C860, PQ21953F");
        set.lirc("ch_down", 0x18, "RM-C860, PQ21953F");
        set.lirc("num_0", 0x33, "PQ21953F");
        for (int digit = 1; digit <= 9; digit++) {
            set.lirc("num_" + digit, 0x20 + digit, "PQ21953F");
        }
        set.lirc("ok", 0x3C, "PQ21953F");
        set.lirc("exit", 0x36, "PQ21953F");
        set.lirc("info", 0x38, "PQ21953F");
        set.lirc("tv_vcr", 0x13, "RM-C860, PQ21953F");

        return set.build(
                "jvc_16bit_0x43_tvvcr",
                "JVC TV/VCR combo · 16-bit 0x43",
                IrProfile.Protocol.JVC_16BIT,
                JvcProtocol.CARRIER,
                IrProfile.Status.SOURCED_IMPLEMENTED_TESTED,
                SRC_LIRC_043,
                "Transport, tuner and on-screen-display keys decoded from named LIRC JVC TV/VCR "
                        + "remotes. TV volume and TV power live in the separate 0x03 code set, so this "
                        + "map has no volume key and is never used by automatic search. These codes "
                        + "were not recaptured independently for this project and no physical VCR or "
                        + "TV test has been recorded.",
                null);
    }

    // ---------------------------------------------------------------------
    // 4. RC5-based JVC 4K TV capture
    // ---------------------------------------------------------------------

    private static IrProfile jvc4kRc5() {
        Map<String, Integer> commands = mapOf(
                "power", 0x0C, "mute", 0x0D,
                "vol_up", 0x10, "vol_down", 0x11,
                "ch_up", 0x20, "ch_down", 0x21,
                "up", 0x14, "down", 0x13, "left", 0x15, "right", 0x16,
                "ok", 0x35, "menu", 0x30, "back", 0x0A, "home", 0x2E);
        return new IrProfile(
                "jvc_rc5_4k", "JVC 4K TV · RC5 system 0x01",
                IrProfile.Protocol.RC5, Rc5Protocol.CARRIER, 0x01,
                commands, Collections.<String, Integer>emptyMap(),
                allEvidence(commands, "parsed capture"),
                IrProfile.Status.CAPTURED_IMPLEMENTED_TESTED, SRC_RC5,
                "Every mapped action, including Volume Up, has a matching original-remote capture. "
                        + "No physical TV test has been recorded. No digits are present in this capture.",
                "vol_up");
    }

    // ---------------------------------------------------------------------
    // 5. Model-specific Samsung32 capture
    // ---------------------------------------------------------------------

    private static IrProfile lt49hw97u() {
        Map<String, Integer> commands = mapOf(
                "power", 0x0C, "mute", 0x0D, "menu", 0x11,
                "source", 0x0F, "ok", 0x46,
                "up", 0x42, "down", 0x43, "left", 0x44, "right", 0x45,
                "exit", 0xB5, "back", 0xBB,
                "vol_up", 0x14, "vol_down", 0x15,
                "ch_up", 0x12, "ch_down", 0x13,
                "home", 0x78, "browser", 0x53,
                "num_0", 0x00, "num_1", 0x01, "num_2", 0x02,
                "num_3", 0x03, "num_4", 0x04, "num_5", 0x05,
                "num_6", 0x06, "num_7", 0x07, "num_8", 0x08,
                "num_9", 0x09);
        return new IrProfile(
                "jvc_samsung32_49hw97u", "JVC LT-49HW97U (2016) · Samsung32 address 0x0E",
                IrProfile.Protocol.SAMSUNG32, Samsung32Protocol.CARRIER, 0x0E,
                commands, Collections.<String, Integer>emptyMap(),
                allEvidence(commands, "parsed capture"),
                IrProfile.Status.CAPTURED_IMPLEMENTED_TESTED, SRC_SAMSUNG,
                "Model-specific remote RM-C3311 capture for LT-49HW97U. Protocol/map unit-tested; "
                        + "no physical TV test has been recorded.",
                "vol_up");
    }

    // ---------------------------------------------------------------------

    /** Small builder that keeps command, per-key address and provenance together. */
    private static final class Commands {
        private final int baseAddress;
        private final Map<String, Integer> commands = new LinkedHashMap<>();
        private final Map<String, Integer> addresses = new LinkedHashMap<>();
        private final Map<String, String> evidence = new LinkedHashMap<>();

        Commands(int baseAddress) {
            this.baseAddress = baseAddress;
        }

        void capture(String action, int command) {
            put(action, baseAddress, command, "raw capture");
        }

        void captureAt(int address, String action, int command) {
            put(action, address, command, "raw capture");
        }

        void lirc(String action, int command, String models) {
            put(action, baseAddress, command, "LIRC " + models);
        }

        void lircAt(int address, String action, int command, String models) {
            put(action, address, command, "LIRC " + models);
        }

        private void put(String action, int address, int command, String source) {
            if (action == null || action.isEmpty()) throw new IllegalArgumentException("action required");
            if (commands.containsKey(action)) {
                throw new IllegalArgumentException("duplicate action in profile: " + action);
            }
            if (!JvcProtocol.isValidByte(command)) {
                throw new IllegalArgumentException("command out of range for " + action);
            }
            commands.put(action, command);
            evidence.put(action, source);
            if (address != baseAddress) {
                addresses.put(action, address);
            }
        }

        IrProfile build(String id, String label, IrProfile.Protocol protocol, int carrier,
                        IrProfile.Status status, String source, String notes, String safeSearchAction) {
            return new IrProfile(id, label, protocol, carrier, baseAddress,
                    commands, addresses, evidence, status, source, notes, safeSearchAction);
        }
    }

    private static Map<String, String> allEvidence(Map<String, Integer> commands, String evidence) {
        Map<String, String> result = new LinkedHashMap<>();
        for (String action : commands.keySet()) {
            result.put(action, evidence);
        }
        return result;
    }

    private static Map<String, Integer> mapOf(Object... keyValues) {
        Map<String, Integer> map = new LinkedHashMap<>();
        if (keyValues.length % 2 != 0) throw new IllegalArgumentException("key/value pairs required");
        for (int i = 0; i < keyValues.length; i += 2) {
            map.put((String) keyValues[i], (Integer) keyValues[i + 1]);
        }
        return map;
    }

    private IrCodeDatabase() { }

    /** The five curated capture-backed maps; universal maps are kept separate. */
    public static List<IrProfile> all() {
        return PROFILES;
    }

    /** Universal Flipper-IRDB maps loaded from the packaged asset, in file order. */
    public static List<IrProfile> universal() {
        return universal;
    }

    public static int universalSkippedRows() {
        return universalSkipped;
    }

    /**
     * Loads the packaged universal database once. Returns the number of maps
     * now available. Safe to call repeatedly; later calls replace the list so
     * tests can load a different fixture.
     */
    public static synchronized int loadUniversal(InputStream input) throws IOException {
        UniversalIrDatabase.Loaded loaded = UniversalIrDatabase.load(input);
        universal = loaded.profiles;
        universalSkipped = loaded.skippedRows;
        return universal.size();
    }

    /** Curated maps plus every universal map; used by the remote browser. */
    public static List<IrProfile> available() {
        List<IrProfile> result = new ArrayList<>(PROFILES);
        result.addAll(universal);
        return Collections.unmodifiableList(result);
    }

    /** Only captured profiles with a documented, non-destructive Volume Up test are searchable. */
    public static List<IrProfile> codeSearchOrder() {
        List<IrProfile> ordered = new ArrayList<>();
        for (IrProfile profile : PROFILES) {
            if (profile.isSafeSearchCandidate()) ordered.add(profile);
        }
        return Collections.unmodifiableList(ordered);
    }

    /**
     * Direct picks have a sourced protocol/capture map and unit-tested mappings.
     * Captured profiles are listed first; no physical-test claim is implied.
     */
    public static List<IrProfile> directPickOrder() {
        List<IrProfile> ordered = new ArrayList<>();
        addByStatus(ordered, IrProfile.Status.PHYSICALLY_VERIFIED);
        addByStatus(ordered, IrProfile.Status.CAPTURED_IMPLEMENTED_TESTED);
        addByStatus(ordered, IrProfile.Status.SOURCED_IMPLEMENTED_TESTED);
        return Collections.unmodifiableList(ordered);
    }

    private static void addByStatus(List<IrProfile> target, IrProfile.Status status) {
        for (IrProfile profile : PROFILES) {
            if (profile.status == status) target.add(profile);
        }
    }

    public static IrProfile byId(String id) {
        if (id != null) {
            for (IrProfile profile : PROFILES) {
                if (profile.id.equals(id)) return profile;
            }
            for (IrProfile profile : universal) {
                if (profile.id.equals(id)) return profile;
            }
        }
        return defaultProfile();
    }

    /**
     * The state before the owner has chosen a remote. It deliberately maps no
     * keys, so the app cannot silently transmit another household's TV codes.
     * The first-run and picker flows replace it with an explicit selection.
     */
    public static IrProfile defaultProfile() {
        return NO_PROFILE;
    }

    public static boolean isNoProfile(IrProfile profile) {
        return profile == null || NO_PROFILE_ID.equals(profile.id);
    }
}
