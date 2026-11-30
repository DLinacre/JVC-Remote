package com.jvc.remote.ir;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Built-in IR code database for JVC televisions.
 *
 * HONESTY RULES (see README "Verification status"):
 *  - Every profile declares a {@link IrProfile.Status} and a source.
 *  - No profile claims on-device testing from within the app. The app has no
 *    way to ask a TV "did you receive that?" — the only confirmation is the
 *    user watching their own TV.
 *  - "Unverified" families are offered ONLY inside the code-search wizard,
 *    which sends volume/mute — never power — until the user confirms.
 *
 * Data provenance:
 *  - jvc_16bit_0x03: raw capture of a real JVC RMT-JR01 remote
 *    (Flipper-IRDB, CC0, TVs/JVC/JVC_RMT-JR01.ir): 38 kHz, 8500/4240 header,
 *    527 µs marks, 525/1591 µs spaces, 16-bit LSB-first, double frame, gap
 *    ~20.5 ms. Address byte 0x03. Cross-checked against JVC's published
 *    remote-code document.
 *  - jvc_rc5_4k: raw capture (Flipper-IRDB, CC0, TVs/JVC/JVC_4KTV.ir): RC5,
 *    system 1.
 *  - jvc_samsung32_49hw97u: raw capture (Flipper-IRDB, CC0,
 *    TVs/JVC/JVC_LT-49HW97U.ir): Samsung32, address 0x0E, remote RM-C3311.
 *  - jvc_16bit_0x0f / _0x01 / _0x02 / _0x04: same JVC 16-bit protocol with a
 *    different custom-code byte. Listed in JVC's published remote-code
 *    document, but NOT captured and NOT verified by this app. Code search
 *    only; the OBC (command) bytes are assumed identical to 0x03.
 */
public final class IrCodeDatabase {

    private static final String SRC_CAPTURE_JR01 =
            "Hardware capture (Flipper-IRDB, CC0) TVs/JVC/JVC_RMT-JR01.ir; JVC remote-code document (TM/AVC)";
    private static final String SRC_CAPTURE_4K =
            "Hardware capture (Flipper-IRDB, CC0) TVs/JVC/JVC_4KTV.ir; RC5 spec, Philips";
    private static final String SRC_CAPTURE_49HW97U =
            "Hardware capture (Flipper-IRDB, CC0) TVs/JVC/JVC_LT-49HW97U.ir; remote RM-C3311";
    private static final String SRC_DOC =
            "JVC remote-code document; OBC assumed identical to 0x03 family — NOT captured";

    private static final List<IrProfile> PROFILES = new ArrayList<>();

    static {
        Map<String, Integer> classic = new LinkedHashMap<>();
        classic.put("power", 0x17);      // 23 — POWER
        classic.put("sleep", 0x03);      // 3 — SLEEP
        classic.put("info", 0x04);       // 4 — DISPLAY/INFO
        classic.put("ok", 0x0A);         // 10 — ENTER
        classic.put("source", 0x13);     // 19 — TV/VIDEO
        classic.put("hdmi", 0x15);       // 21 — DIGITAL IN (HDMI)
        classic.put("tv", 0x10);         // 16 — TUNER (TV)
        classic.put("video", 0x11);      // 17 — VIDEO1
        classic.put("vol_up", 0x1E);     // 30
        classic.put("vol_down", 0x1F);   // 31
        classic.put("mute", 0x1C);       // 28
        classic.put("ch_up", 0x19);      // 25
        classic.put("ch_down", 0x18);    // 24
        classic.put("num_0", 0x20);      // 32
        classic.put("num_1", 0x21);      // 33
        classic.put("num_2", 0x22);      // 34
        classic.put("num_3", 0x23);      // 35
        classic.put("num_4", 0x24);      // 36
        classic.put("num_5", 0x25);      // 37
        classic.put("num_6", 0x26);      // 38
        classic.put("num_7", 0x27);      // 39
        classic.put("num_8", 0x28);      // 40
        classic.put("num_9", 0x29);      // 41
        classic.put("menu", 0x7A);       // 122
        classic.put("right", 0x5A);      // 90
        classic.put("left", 0x5B);       // 91
        classic.put("down", 0x7B);       // 123
        classic.put("up", 0x7C);         // 124
        classic.put("back", 0xE6);       // 230 — RETURN/EXIT
        classic.put("exit", 0xE6);       // 230

        PROFILES.add(new IrProfile(
                "jvc_16bit_0x03",
                "JVC TV · 16-bit code 3 (most JVC TVs)",
                IrProfile.Protocol.JVC_16BIT, JvcProtocol.CARRIER, 0x03,
                Collections.unmodifiableMap(classic),
                IrProfile.Status.VERIFIED_HARDWARE,
                SRC_CAPTURE_JR01,
                "Blanks: no HOME, EPG, colour or media transport keys — those do not exist on this remote. "
                        + "Hardware-captured timing; app-level behaviour depends on your phone's IR hardware."));

        PROFILES.add(new IrProfile(
                "jvc_rc5_4k",
                "JVC 4K TV · Philips RC5 (4K models)",
                IrProfile.Protocol.RC5, Rc5Protocol.CARRIER, 0x01,
                Collections.unmodifiableMap(mapOf(
                        "power", 0x0C, "mute", 0x0D,
                        "vol_up", 0x10, "vol_down", 0x11,
                        "ch_up", 0x20, "ch_down", 0x21,
                        "up", 0x14, "down", 0x13, "left", 0x15, "right", 0x16,
                        "ok", 0x35, "menu", 0x30, "back", 0x0A, "home", 0x2E)),
                IrProfile.Status.VERIFIED_HARDWARE,
                SRC_CAPTURE_4K,
                "RC5 has no number keys in this capture. 12 of 26 app actions are mapped."));

        PROFILES.add(new IrProfile(
                "jvc_samsung32_49hw97u",
                "JVC LT-49HW97U · Samsung 32-bit",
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
                IrProfile.Status.VERIFIED_HARDWARE,
                SRC_CAPTURE_49HW97U,
                "Specific model LT-49HW97U (UK 2016). Samsung protocol family, address 0x0E."));

        PROFILES.add(new IrProfile(
                "jvc_16bit_0x0f",
                "JVC TV · 16-bit code 15 (digital-era, unverified)",
                IrProfile.Protocol.JVC_16BIT, JvcProtocol.CARRIER, 0x0F,
                Collections.unmodifiableMap(new LinkedHashMap<>(classic)),
                IrProfile.Status.UNVERIFIED,
                SRC_DOC,
                "JVC's document lists custom code 15 for digital-era sets. OBCs assumed identical "
                        + "to code 3 — never captured. Code search only."));

        PROFILES.add(new IrProfile(
                "jvc_16bit_0x01",
                "JVC TV · 16-bit code 1 (legacy, unverified)",
                IrProfile.Protocol.JVC_16BIT, JvcProtocol.CARRIER, 0x01,
                Collections.unmodifiableMap(new LinkedHashMap<>(classic)),
                IrProfile.Status.UNVERIFIED,
                SRC_DOC,
                "Legacy custom code from JVC's document. Never captured — OBCs assumed identical. Code search only."));

        PROFILES.add(new IrProfile(
                "jvc_16bit_0x02",
                "JVC TV · 16-bit code 2 (legacy, unverified)",
                IrProfile.Protocol.JVC_16BIT, JvcProtocol.CARRIER, 0x02,
                Collections.unmodifiableMap(new LinkedHashMap<>(classic)),
                IrProfile.Status.UNVERIFIED,
                SRC_DOC,
                "Legacy custom code from JVC's document. Never captured — OBCs assumed identical. Code search only."));

        PROFILES.add(new IrProfile(
                "jvc_16bit_0x04",
                "JVC TV · 16-bit code 4 (legacy, unverified)",
                IrProfile.Protocol.JVC_16BIT, JvcProtocol.CARRIER, 0x04,
                Collections.unmodifiableMap(new LinkedHashMap<>(classic)),
                IrProfile.Status.UNVERIFIED,
                SRC_DOC,
                "Legacy custom code from JVC's document. Never captured — OBCs assumed identical. Code search only."));
    }

    private static Map<String, Integer> mapOf(Object... keyValues) {
        Map<String, Integer> map = new LinkedHashMap<>();
        for (int i = 0; i + 1 < keyValues.length; i += 2) {
            map.put((String) keyValues[i], (Integer) keyValues[i + 1]);
        }
        return map;
    }

    private IrCodeDatabase() {}

    /** All profiles in display order — hardware-captured first, then unverified. */
    public static List<IrProfile> all() {
        return Collections.unmodifiableList(PROFILES);
    }

    /** Profiles safe to send during code search (they exist and are mapped). */
    public static List<IrProfile> codeSearchOrder() {
        List<IrProfile> ordered = new ArrayList<>();
        for (IrProfile p : PROFILES) {
            if (p.supports("vol_up") && p.supports("mute")) {
                ordered.add(p);
            }
        }
        return ordered;
    }

    /** Profiles shown as direct picks — never the unverified ones. */
    public static List<IrProfile> directPickOrder() {
        List<IrProfile> ordered = new ArrayList<>();
        for (IrProfile p : PROFILES) {
            if (p.status != IrProfile.Status.UNVERIFIED) {
                ordered.add(p);
            }
        }
        return ordered;
    }

    public static IrProfile byId(String id) {
        if (id == null) {
            return PROFILES.get(0);
        }
        for (IrProfile p : PROFILES) {
            if (p.id.equals(id)) {
                return p;
            }
        }
        return PROFILES.get(0);
    }

    /** The default profile: the one with the strongest evidence. */
    public static IrProfile defaultProfile() {
        return PROFILES.get(0); // jvc_16bit_0x03, hardware-captured
    }
}
