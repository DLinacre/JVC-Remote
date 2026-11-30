package com.jvc.remote.ir;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Source-backed command maps. Profiles are independent captures: command
 * bytes from one custom-code/protocol family are never copied into another.
 * Automatic search requires an explicitly sourced, harmless Volume Up command.
 */
public final class IrCodeDatabase {

    private static final String SRC_JVC_03 =
            "Flipper-IRDB CC0 raw capture, JVC RMT-JR01: "
                    + "https://github.com/Lucaslhm/Flipper-IRDB/blob/main/TVs/JVC/JVC_RMT-JR01.ir "
                    + "| JVC RemoteCodes.pdf protocol specification: "
                    + "https://support.jvc.com/consumer/support/documents/RemoteCodes.pdf";
    private static final String SRC_RC5 =
            "Flipper-IRDB CC0 parsed capture, JVC 4K TV: "
                    + "https://github.com/Lucaslhm/Flipper-IRDB/blob/main/TVs/JVC/JVC_4KTV.ir "
                    + "| Philips RC5 protocol encoder implemented in this app";
    private static final String SRC_SAMSUNG =
            "Flipper-IRDB CC0 parsed capture, JVC LT-49HW97U / remote RM-C3311: "
                    + "https://github.com/Lucaslhm/Flipper-IRDB/blob/main/TVs/JVC/JVC_LT-49HW97U.ir "
                    + "| Samsung32 protocol encoder implemented in this app";

    private static final List<IrProfile> PROFILES;

    static {
        List<IrProfile> profiles = new ArrayList<>();

        // Every command here is present in the named RMT-JR01 hardware capture,
        // including Volume Up, which is the only automatic-search test action.
        Map<String, Integer> rmtJr01 = new LinkedHashMap<>();
        rmtJr01.put("power", 0x17);
        rmtJr01.put("sleep", 0x03);
        rmtJr01.put("info", 0x04);
        rmtJr01.put("ok", 0x0A);
        rmtJr01.put("source", 0x13);
        rmtJr01.put("hdmi", 0x15);
        rmtJr01.put("tv", 0x10);
        rmtJr01.put("video", 0x11);
        rmtJr01.put("vol_up", 0x1E);
        rmtJr01.put("vol_down", 0x1F);
        rmtJr01.put("mute", 0x1C);
        rmtJr01.put("ch_up", 0x19);
        rmtJr01.put("ch_down", 0x18);
        rmtJr01.put("num_0", 0x20);
        rmtJr01.put("num_1", 0x21);
        rmtJr01.put("num_2", 0x22);
        rmtJr01.put("num_3", 0x23);
        rmtJr01.put("num_4", 0x24);
        rmtJr01.put("num_5", 0x25);
        rmtJr01.put("num_6", 0x26);
        rmtJr01.put("num_7", 0x27);
        rmtJr01.put("num_8", 0x28);
        rmtJr01.put("num_9", 0x29);
        rmtJr01.put("menu", 0x7A);
        rmtJr01.put("right", 0x5A);
        rmtJr01.put("left", 0x5B);
        rmtJr01.put("down", 0x7B);
        rmtJr01.put("up", 0x7C);
        rmtJr01.put("back", 0xE6);
        rmtJr01.put("exit", 0xE6);
        profiles.add(new IrProfile(
                "jvc_16bit_0x03", "JVC RMT-JR01 · 16-bit custom code 0x03",
                IrProfile.Protocol.JVC_16BIT, JvcProtocol.CARRIER, 0x03,
                Collections.unmodifiableMap(rmtJr01),
                IrProfile.Status.CAPTURED_IMPLEMENTED_TESTED, SRC_JVC_03,
                "Original remote signals captured and command bytes decoded; protocol encoder/database unit-tested. "
                        + "No physical TV test has been recorded. Uncaptured actions are not mapped.",
                "vol_up"));

        profiles.add(new IrProfile(
                "jvc_rc5_4k", "JVC 4K TV · RC5 system 0x01",
                IrProfile.Protocol.RC5, Rc5Protocol.CARRIER, 0x01,
                Collections.unmodifiableMap(mapOf(
                        "power", 0x0C, "mute", 0x0D,
                        "vol_up", 0x10, "vol_down", 0x11,
                        "ch_up", 0x20, "ch_down", 0x21,
                        "up", 0x14, "down", 0x13, "left", 0x15, "right", 0x16,
                        "ok", 0x35, "menu", 0x30, "back", 0x0A, "home", 0x2E)),
                IrProfile.Status.CAPTURED_IMPLEMENTED_TESTED, SRC_RC5,
                "Every mapped action, including Volume Up, has a matching original-remote capture. "
                        + "No physical TV test has been recorded. No digits are present in this capture.",
                "vol_up"));

        profiles.add(new IrProfile(
                "jvc_samsung32_49hw97u", "JVC LT-49HW97U (2016) · Samsung32 address 0x0E",
                IrProfile.Protocol.SAMSUNG32, Samsung32Protocol.CARRIER, 0x0E,
                Collections.unmodifiableMap(mapOf(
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
                        "num_9", 0x09)),
                IrProfile.Status.CAPTURED_IMPLEMENTED_TESTED, SRC_SAMSUNG,
                "Model-specific remote RM-C3311 capture for LT-49HW97U. Protocol/map unit-tested; "
                        + "no physical TV test has been recorded.",
                "vol_up"));

        PROFILES = Collections.unmodifiableList(profiles);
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

    public static List<IrProfile> all() {
        return PROFILES;
    }

    /** Only profiles with a captured, non-destructive Volume Up test are searchable. */
    public static List<IrProfile> codeSearchOrder() {
        List<IrProfile> ordered = new ArrayList<>();
        for (IrProfile profile : PROFILES) {
            if (profile.isSafeSearchCandidate()) ordered.add(profile);
        }
        return Collections.unmodifiableList(ordered);
    }

    /** Direct picks have protocol captures and unit-tested mappings; no physical-test claim is implied. */
    public static List<IrProfile> directPickOrder() {
        List<IrProfile> ordered = new ArrayList<>();
        for (IrProfile profile : PROFILES) {
            if (profile.status == IrProfile.Status.CAPTURED_IMPLEMENTED_TESTED
                    || profile.status == IrProfile.Status.PHYSICALLY_VERIFIED) {
                ordered.add(profile);
            }
        }
        return Collections.unmodifiableList(ordered);
    }

    public static IrProfile byId(String id) {
        if (id != null) {
            for (IrProfile profile : PROFILES) {
                if (profile.id.equals(id)) return profile;
            }
        }
        return defaultProfile();
    }

    /** Best evidence among profiles currently available; not a universal JVC default. */
    public static IrProfile defaultProfile() {
        return PROFILES.get(0);
    }
}
