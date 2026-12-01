package com.umote.remote.ir;

import org.junit.Test;

import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.*;

/**
 * Loads the packaged universal catalogue exactly as the app does and proves
 * every retained key can be encoded into a pattern Android will accept.
 *
 * This is software evidence only. It does not claim any television responded.
 */
public class UniversalIrDatabaseTest {

    private static List<IrProfile> loaded;

    private static List<IrProfile> database() throws Exception {
        if (loaded == null) {
            File asset = new File(findRepositoryRoot(), "app/src/main/assets/universal_ir.tsv");
            assertTrue("universal asset must exist at " + asset.getAbsolutePath(), asset.isFile());
            try (InputStream in = new FileInputStream(asset)) {
                IrCodeDatabase.loadUniversal(in);
            }
            loaded = IrCodeDatabase.universal();
        }
        return loaded;
    }

    @Test
    public void catalogueCoversEveryTvMapInThePinnedIrdbTree() throws Exception {
        List<IrProfile> profiles = database();
        assertEquals("one profile per TV .ir file", 397, profiles.size());
        assertEquals("loader must not silently drop source rows", 0,
                IrCodeDatabase.universalSkippedRows());
        int keys = 0;
        for (IrProfile profile : profiles) keys += profile.commands.size();
        assertTrue("expected the full TV corpus, got " + keys + " keys", keys >= 10_000);
        assertTrue("most maps should expose a power key", countWith(profiles, "power") >= 380);
    }

    @Test
    public void everyUniversalKeyEncodesToATransmittablePattern() throws Exception {
        for (IrProfile profile : database()) {
            for (String action : profile.commands.keySet()) {
                int[] pattern;
                try {
                    pattern = IrProtocols.encode(profile, action);
                } catch (RuntimeException e) {
                    fail(profile.id + ":" + action + " failed to encode: " + e);
                    return;
                }
                assertNotNull(pattern);
                assertTrue(profile.id + ":" + action + " has too few segments",
                        pattern.length >= 2);
                String problem = IrTransmitter.validatePattern(pattern);
                assertNull(profile.id + ":" + action + " is not transmittable: " + problem,
                        problem);
                long total = 0;
                for (int segment : pattern) total += segment;
                assertTrue(profile.id + ":" + action + " exceeds Android's 2 s limit",
                        total < 2_000_000L);
            }
        }
    }

    @Test
    public void mixedProtocolRemotesRetainTheirPerKeyProtocol() throws Exception {
        IrProfile mixed = null;
        for (IrProfile profile : database()) {
            if (profile.id.startsWith("lg-lg-mr21gc")) {
                mixed = profile;
                break;
            }
        }
        assertNotNull("LG MR21GC map should be present", mixed);
        assertTrue("this map mixes NEC and SIRC20", mixed.commandProtocols.size() > 0);
        int protocolCount = 1 + mixed.commandProtocols.size();
        assertTrue("expected at least two protocols, saw " + protocolCount, protocolCount >= 2);
        for (String action : mixed.commands.keySet()) {
            assertNotNull(mixed.protocolFor(action));
            assertNotNull(IrProtocols.protocolName(mixed, action));
        }
    }

    @Test
    public void rawEntriesReplayRecordedTimings() throws Exception {
        int rawKeys = 0;
        for (IrProfile profile : database()) {
            for (String action : profile.commands.keySet()) {
                if (profile.protocolFor(action) != IrProfile.Protocol.RAW) continue;
                rawKeys++;
                int[] timings = profile.timingsFor(action);
                assertNotNull("raw timings missing for " + profile.id + ":" + action, timings);
                assertArrayEquals("raw playback must not rewrite timings",
                        timings, IrProtocols.encode(profile, action));
                assertTrue(profile.carrierFor(action) >= 30_000);
            }
        }
        assertTrue("corpus should include raw-only keys", rawKeys > 500);
    }

    @Test
    public void everyKeyHasAVisibleLabel() throws Exception {
        for (IrProfile profile : database()) {
            for (String action : profile.commands.keySet()) {
                String label = profile.labelFor(action);
                assertNotNull(profile.id + ":" + action + " has no label", label);
                assertFalse(profile.id + ":" + action + " has a blank label",
                        label.trim().isEmpty());
            }
        }
    }

    @Test
    public void communityMapsAreSelectableButNeverAutoSearched() throws Exception {
        for (IrProfile profile : database()) {
            assertEquals(IrProfile.Status.SOURCED_IMPLEMENTED_TESTED, profile.status);
            assertTrue("community maps must be selectable", profile.status.selectable());
            assertFalse("no universal map may enter automatic search",
                    profile.isSafeSearchCandidate());
            assertNull(profile.safeSearchAction);
        }
    }

    @Test
    public void protocolCoverageMatchesTheFlipperCorpus() throws Exception {
        Map<IrProfile.Protocol, Integer> counts = new HashMap<>();
        for (IrProfile profile : database()) {
            for (String action : profile.commands.keySet()) {
                IrProfile.Protocol protocol = profile.protocolFor(action);
                Integer previous = counts.get(protocol);
                counts.put(protocol, previous == null ? 1 : previous + 1);
            }
        }
        assertTrue(counts.containsKey(IrProfile.Protocol.NEC));
        assertTrue(counts.containsKey(IrProfile.Protocol.NECEXT));
        assertTrue(counts.containsKey(IrProfile.Protocol.SAMSUNG32_FLIPPER));
        assertTrue(counts.containsKey(IrProfile.Protocol.RC5_FLIPPER));
        assertTrue(counts.containsKey(IrProfile.Protocol.SIRC));
        assertTrue(counts.containsKey(IrProfile.Protocol.KASEIKYO));
        assertTrue(counts.containsKey(IrProfile.Protocol.RC6));
        assertTrue(counts.containsKey(IrProfile.Protocol.RAW));
    }

    private static File findRepositoryRoot() {
        File dir = new File(System.getProperty("user.dir")).getAbsoluteFile();
        while (dir != null) {
            if (new File(dir, "settings.gradle").isFile()
                    && new File(dir, "apk/version.json").isFile()) {
                return dir;
            }
            dir = dir.getParentFile();
        }
        throw new AssertionError("Could not locate repository root from "
                + System.getProperty("user.dir"));
    }

    private static int countWith(List<IrProfile> profiles, String action) {
        int count = 0;
        for (IrProfile profile : profiles) {
            if (profile.supports(action)) count++;
        }
        return count;
    }
}
