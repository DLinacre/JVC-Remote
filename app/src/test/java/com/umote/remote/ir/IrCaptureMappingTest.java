package com.umote.remote.ir;

import org.junit.Test;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

import static org.junit.Assert.*;

/**
 * Verifies every mapped action against the independently bundled Flipper-IRDB
 * captures, and verifies LIRC-derived extras against a small derived fact table.
 * No bundled LIRC configuration files are required.
 */
public class IrCaptureMappingTest {

    @Test
    public void classicProfileMatchesEveryRmtJr01CapturedSignal() throws Exception {
        IrProfile profile = IrCodeDatabase.byId("jvc_16bit_0x03");
        Map<String, CapturedSignal> capture = readSignals("JVC_RMT-JR01.ir", true);

        Map<String, String> names = new LinkedHashMap<>();
        names.put("power", "Power"); names.put("sleep", "Sleep");
        names.put("rewind", "Rewind"); names.put("fast_forward", "Fastforward");
        names.put("play", "Play"); names.put("stop", "Stop"); names.put("pause", "Pause");
        names.put("media", "Media"); names.put("source", "Input"); names.put("menu", "Menu");
        names.put("info", "Info"); names.put("up", "Up"); names.put("down", "Down");
        names.put("left", "Left"); names.put("right", "Right"); names.put("ok", "OK");
        names.put("aspect", "Wide"); names.put("audio", "Audio");
        names.put("back", "Return"); names.put("vol_up", "Vol_up"); names.put("vol_down", "Vol_dn");
        names.put("mute", "Mute"); names.put("ch_up", "Ch_next"); names.put("ch_down", "Ch_prev");
        names.put("dash", "_d_"); names.put("enter", "Enter"); names.put("hdmi", "HDMI");
        names.put("pc", "PC"); names.put("tv", "TV"); names.put("video", "Video");
        names.put("computer", "Computer"); names.put("music", "Music");
        for (int digit = 0; digit <= 9; digit++) names.put("num_" + digit, String.valueOf(digit));

        for (Map.Entry<String, String> entry : names.entrySet()) {
            CapturedSignal signal = capture.get(entry.getValue().toLowerCase(Locale.US));
            assertNotNull("Missing captured " + entry.getValue(), signal);
            assertEquals("captured address for " + entry.getKey(),
                    signal.address, profile.addressFor(entry.getKey()));
            assertEquals("captured command for " + entry.getKey(),
                    signal.command, profile.command(entry.getKey()).intValue());
            assertTrue("capture evidence for " + entry.getKey(),
                    profile.evidenceFor(entry.getKey()).startsWith("raw capture"));
        }

        // Exit is the captured Return signal; named LIRC remotes call the same code KEY_EXIT.
        CapturedSignal ret = capture.get("return");
        assertNotNull(ret);
        assertEquals(ret.command, profile.command("exit").intValue());
        assertEquals(ret.address, profile.addressFor("exit"));

        // The captured handset mixes custom codes; this must survive into the map.
        assertEquals(0x03, profile.addressFor("vol_up"));
        assertEquals(0x0F, profile.addressFor("play"));
        assertEquals(0x0F, profile.addressFor("pc"));
        assertEquals(0x03, profile.addressFor("power"));
    }

    @Test
    public void classicLircExtrasMatchDerivedFactTable() throws Exception {
        IrProfile profile = IrCodeDatabase.byId("jvc_16bit_0x03");
        Map<String, int[]> facts = readFacts("JVC_LIRC_0x03_facts.csv");
        assertEquals("all documented LIRC extras must be present", 15, facts.size());
        for (Map.Entry<String, int[]> fact : facts.entrySet()) {
            String action = fact.getKey();
            assertEquals("address for " + action, fact.getValue()[0], profile.addressFor(action));
            assertEquals("command for " + action, fact.getValue()[1],
                    profile.command(action).intValue());
            assertTrue("LIRC provenance for " + action,
                    profile.evidenceFor(action).startsWith("LIRC "));
        }
        // Colour and teletext keys are sourced on custom code 0x23, not 0x03.
        assertEquals(0x23, profile.addressFor("red"));
        assertEquals(0x23, profile.addressFor("teletext"));
        assertTrue(profile.evidenceFor("red").contains("RM-C1100"));
    }

    @Test
    public void rc5CommandsMatchJvc4kCapture() throws Exception {
        IrProfile profile = IrCodeDatabase.byId("jvc_rc5_4k");
        Map<String, CapturedSignal> capture = readSignals("JVC_4KTV.ir", false);
        Map<String, String> names = mapOf(
                "power", "Power", "mute", "Mute", "vol_up", "Vol_up", "vol_down", "Vol_dn",
                "ch_up", "Ch_next", "ch_down", "Ch_prev", "ok", "Ok", "up", "Up",
                "down", "Down", "left", "Left", "right", "Right", "menu", "Menu",
                "back", "Back", "home", "Home");
        assertEquals("map and capture command lists should agree",
                profile.commands.keySet(), names.keySet());
        for (Map.Entry<String, String> entry : names.entrySet()) {
            CapturedSignal signal = capture.get(entry.getValue().toLowerCase(Locale.US));
            assertNotNull("Missing captured " + entry.getValue(), signal);
            assertEquals("system for " + entry.getKey(), 0x01, profile.addressFor(entry.getKey()));
            assertEquals("command for " + entry.getKey(),
                    profile.command(entry.getKey()).intValue(), signal.command);
        }
    }

    @Test
    public void samsung32CommandsMatchModelSpecificCapture() throws Exception {
        IrProfile profile = IrCodeDatabase.byId("jvc_samsung32_49hw97u");
        Map<String, CapturedSignal> capture = readSignals("JVC_LT-49HW97U.ir", false);
        Map<String, String> names = mapOf(
                "power", "Power", "mute", "Mute", "menu", "Menu", "source", "Source",
                "ok", "Ok", "up", "Up", "down", "Down", "left", "Left", "right", "Right",
                "exit", "Exit", "back", "Back", "vol_up", "Vol_up", "vol_down", "Vol_dn",
                "ch_up", "Ch_next", "ch_down", "Ch_prev", "home", "Home", "browser", "Browser",
                "num_0", "0", "num_1", "1", "num_2", "2", "num_3", "3", "num_4", "4",
                "num_5", "5", "num_6", "6", "num_7", "7", "num_8", "8", "num_9", "9");
        assertEquals("map and capture command lists should agree",
                profile.commands.keySet(), names.keySet());
        assertEquals(0x0E, profile.address);
        for (Map.Entry<String, String> entry : names.entrySet()) {
            CapturedSignal signal = capture.get(entry.getValue().toLowerCase(Locale.US));
            assertNotNull("Missing captured " + entry.getValue(), signal);
            assertEquals(0x0E, signal.address);
            assertEquals("command for " + entry.getKey(),
                    profile.command(entry.getKey()).intValue(), signal.command);
        }
    }

    @Test
    public void capturedAuxProfileMatchesRmtJr01ZeroFKeys() throws Exception {
        IrProfile profile = IrCodeDatabase.byId("jvc_16bit_0x0f_media");
        Map<String, CapturedSignal> capture = readSignals("JVC_RMT-JR01.ir", true);
        Map<String, String> names = mapOf(
                "media", "Media", "rewind", "Rewind", "fast_forward", "Fastforward",
                "play", "Play", "stop", "Stop", "pause", "Pause", "audio", "Audio",
                "pc", "PC", "computer", "Computer", "music", "Music", "dash", "_d_");
        assertEquals(names.keySet(), profile.commands.keySet());
        for (Map.Entry<String, String> entry : names.entrySet()) {
            CapturedSignal signal = capture.get(entry.getValue().toLowerCase(Locale.US));
            assertNotNull(signal);
            assertEquals(0x0F, signal.address);
            assertEquals(signal.command, profile.command(entry.getKey()).intValue());
        }
    }

    @Test
    public void tvVcrProfileMatchesDerivedZero43FactTable() throws Exception {
        IrProfile profile = IrCodeDatabase.byId("jvc_16bit_0x43_tvvcr");
        Map<String, int[]> facts = readFacts("JVC_LIRC_0x43_facts.csv");
        assertEquals("map and sourced fact table should agree",
                facts.keySet(), profile.commands.keySet());
        for (Map.Entry<String, int[]> fact : facts.entrySet()) {
            String action = fact.getKey();
            assertEquals(fact.getValue()[0], profile.addressFor(action));
            assertEquals(fact.getValue()[1], profile.command(action).intValue());
            assertTrue(profile.evidenceFor(action).startsWith("LIRC "));
        }
        assertEquals(IrProfile.Status.SOURCED_IMPLEMENTED_TESTED, profile.status);
        assertFalse("a sourced transport map must not be auto-searched",
                profile.isSafeSearchCandidate());
    }

    @Test
    public void noFamilyCommandMapsAreCopiedBetweenProfiles() {
        IrProfile classic = IrCoreDatabaseAccess.classic();
        IrProfile aux = IrCodeDatabase.byId("jvc_16bit_0x0f_media");
        IrProfile combo = IrCodeDatabase.byId("jvc_16bit_0x43_tvvcr");

        assertNotNull(classic.command("mute"));
        assertNull("0x0F capture has no TV mute command", aux.command("mute"));
        assertNull("0x43 transport map has no TV mute command", combo.command("mute"));
        assertEquals(Integer.valueOf(0x1E), classic.command("vol_up"));
        assertNull(aux.command("vol_up"));
        assertNull(combo.command("vol_up"));

        assertEquals(Integer.valueOf(0x33), combo.command("num_0")); // VCR tuner digit, not TV 0x20
        assertNotEquals(classic.command("num_0"), combo.command("num_0"));
    }

    /** Small accessor so the test does not depend on database ordering. */
    private static final class IrCoreDatabaseAccess {
        static IrProfile classic() {
            return IrCodeDatabase.byId("jvc_16bit_0x03");
        }
    }

    private static final class CapturedSignal {
        String name;
        int address;
        int command;
    }

    private static Map<String, CapturedSignal> readSignals(String file, boolean rawJvc) throws Exception {
        InputStream stream = IrCaptureMappingTest.class.getResourceAsStream(file);
        assertNotNull("capture fixture missing: " + file, stream);
        Map<String, CapturedSignal> signals = new LinkedHashMap<>();
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(stream, StandardCharsets.UTF_8))) {
            CapturedSignal current = null;
            String line;
            while ((line = reader.readLine()) != null) {
                line = line.trim();
                if (line.startsWith("name:")) {
                    if (current != null) signals.put(current.name.toLowerCase(Locale.US), current);
                    current = new CapturedSignal();
                    current.name = line.substring("name:".length()).trim();
                } else if (current != null && line.startsWith("address:")) {
                    String[] bytes = line.substring("address:".length()).trim().split("\\s+");
                    current.address = Integer.parseInt(bytes[0], 16);
                } else if (current != null && line.startsWith("command:")) {
                    String[] bytes = line.substring("command:".length()).trim().split("\\s+");
                    current.command = Integer.parseInt(bytes[0], 16);
                } else if (current != null && rawJvc && line.startsWith("data:")) {
                    String[] durations = line.substring("data:".length()).trim().split("\\s+");
                    assertEquals("raw RMT-JR01 signals must preserve the original two-word capture",
                            69, durations.length);
                    int[] raw = new int[durations.length];
                    for (int i = 0; i < durations.length; i++) raw[i] = Integer.parseInt(durations[i]);
                    current.address = decodeByte(raw, 2);
                    current.command = decodeByte(raw, 18);
                }
            }
            if (current != null) signals.put(current.name.toLowerCase(Locale.US), current);
        }
        return signals;
    }

    private static int decodeByte(int[] raw, int offset) {
        int value = 0;
        for (int bit = 0; bit < 8; bit++) {
            if (raw[offset + bit * 2 + 1] > 1_000) value |= 1 << bit;
        }
        return value;
    }

    private static Map<String, int[]> readFacts(String file) throws Exception {
        InputStream stream = IrCaptureMappingTest.class.getResourceAsStream(file);
        assertNotNull("fact fixture missing: " + file, stream);
        Map<String, int[]> facts = new LinkedHashMap<>();
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(stream, StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) {
                line = line.trim();
                if (line.isEmpty() || line.startsWith("#") || line.startsWith("action,")) continue;
                String[] parts = line.split(",", 4);
                assertEquals("fact row needs action,address,command", 4, parts.length);
                facts.put(parts[0], new int[]{
                        Integer.parseInt(parts[1].trim(), 16),
                        Integer.parseInt(parts[2].trim(), 16)});
            }
        }
        return facts;
    }

    private static Map<String, String> mapOf(String... pairs) {
        Map<String, String> result = new LinkedHashMap<>();
        if (pairs.length % 2 != 0) throw new IllegalArgumentException("key/name pairs required");
        for (int i = 0; i < pairs.length; i += 2) result.put(pairs[i], pairs[i + 1]);
        return result;
    }
}
