package com.jvc.remote.ir;

import org.junit.Test;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

import static org.junit.Assert.*;

/** Verifies UI action maps against the independently bundled Flipper-IRDB captures. */
public class IrCaptureMappingTest {

    @Test
    public void jvcRmtJr01CommandsMatchCapturedRawSignals() throws Exception {
        IrProfile profile = IrCodeDatabase.byId("jvc_16bit_0x03");
        Map<String, CapturedSignal> capture = readSignals("JVC_RMT-JR01.ir", true);
        Map<String, String> signalNames = new LinkedHashMap<>();
        signalNames.put("power", "Power"); signalNames.put("sleep", "Sleep");
        signalNames.put("info", "Info"); signalNames.put("ok", "OK");
        signalNames.put("source", "Input"); signalNames.put("hdmi", "HDMI");
        signalNames.put("tv", "TV"); signalNames.put("video", "Video");
        signalNames.put("vol_up", "Vol_up"); signalNames.put("vol_down", "Vol_dn");
        signalNames.put("mute", "Mute"); signalNames.put("ch_up", "Ch_next");
        signalNames.put("ch_down", "Ch_prev"); signalNames.put("menu", "Menu");
        signalNames.put("right", "Right"); signalNames.put("left", "Left");
        signalNames.put("down", "Down"); signalNames.put("up", "Up");
        signalNames.put("back", "Return"); signalNames.put("exit", "Return");
        for (int digit = 0; digit <= 9; digit++) signalNames.put("num_" + digit, String.valueOf(digit));

        assertEquals("all actions in the 0x03 map must have independent capture evidence",
                profile.commands.size(), signalNames.size());
        assertCaptureMap(profile, capture, signalNames, 0x03);
        assertEquals(Integer.valueOf(0x1C), profile.command("mute"));
        assertEquals(Integer.valueOf(0x1E), profile.command("vol_up"));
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
        assertCaptureMap(profile, capture, names, 0x01);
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
        assertCaptureMap(profile, capture, names, 0x0E);
    }

    @Test
    public void unsupportedJvcCustomCodeProfilesAreNotInventedOrSearchable() {
        assertEquals("only independently mapped and sourced profiles remain", 3, IrCodeDatabase.all().size());
        for (IrProfile profile : IrCodeDatabase.all()) {
            assertFalse("no copied 0x0F/0x01/0x02/0x04 JVC map", profile.protocol == IrProfile.Protocol.JVC_16BIT
                    && profile.address != 0x03);
        }
        assertEquals(IrCodeDatabase.defaultProfile().id, IrCodeDatabase.byId("jvc_16bit_0x0f").id);
        assertEquals(Integer.valueOf(0x1C), IrCodeDatabase.defaultProfile().command("mute"));
    }

    @Test
    public void automaticSearchContainsOnlyExplicitSafeCapturedVolumeUpSignals() {
        assertEquals(3, IrCodeDatabase.codeSearchOrder().size());
        for (IrProfile profile : IrCodeDatabase.codeSearchOrder()) {
            assertTrue(profile.isSafeSearchCandidate());
            assertEquals("vol_up", profile.safeSearchAction);
            assertNotNull(profile.source);
            assertNotNull(profile.command(profile.safeSearchAction));
            assertNotEquals("power", profile.safeSearchAction);
        }
    }

    private static void assertCaptureMap(IrProfile profile, Map<String, CapturedSignal> capture,
                                         Map<String, String> actionNames, int expectedAddress) {
        assertEquals("map and capture command lists should agree", profile.commands.keySet(), actionNames.keySet());
        assertEquals(expectedAddress, profile.address);
        for (Map.Entry<String, String> entry : actionNames.entrySet()) {
            CapturedSignal signal = capture.get(entry.getValue().toLowerCase(Locale.US));
            assertNotNull("Missing captured " + entry.getValue(), signal);
            assertEquals("custom/system address for " + entry.getKey(), expectedAddress, signal.address);
            assertEquals("command for " + entry.getKey(), profile.command(entry.getKey()).intValue(), signal.command);
        }
        assertTrue("source attribution must link to Flipper-IRDB", profile.source.contains("Flipper-IRDB"));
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
                    assertEquals("raw RMT-JR01 signals must preserve the original two-word capture", 69, durations.length);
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

    private static Map<String, String> mapOf(String... pairs) {
        Map<String, String> result = new LinkedHashMap<>();
        if (pairs.length % 2 != 0) throw new IllegalArgumentException("key/name pairs required");
        for (int i = 0; i < pairs.length; i += 2) result.put(pairs[i], pairs[i + 1]);
        return result;
    }
}
