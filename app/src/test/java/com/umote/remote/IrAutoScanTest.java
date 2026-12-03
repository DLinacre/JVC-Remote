package com.umote.remote;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import com.umote.remote.ir.IrCodeDatabase;
import com.umote.remote.ir.IrProfile;
import com.umote.remote.ir.IrProtocols;
import com.umote.remote.ir.UniversalIrDatabase;

import org.junit.BeforeClass;
import org.junit.Test;

import java.io.File;
import java.io.FileInputStream;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Proves the numbered Volume Up auto-find sweep is honest: every step sends only
 * Volume Up, numbers are contiguous and stable, no waveform is repeated, every
 * sendable catalogue map is reachable, and the common UK maps come first.
 */
public class IrAutoScanTest {

    @BeforeClass
    public static void loadUniversalCatalog() throws Exception {
        File asset = new File("app/src/main/assets/" + UniversalIrDatabase.ASSET);
        if (!asset.isFile()) {
            asset = new File("../app/src/main/assets/" + UniversalIrDatabase.ASSET);
        }
        if (asset.isFile()) {
            try (FileInputStream fis = new FileInputStream(asset)) {
                IrCodeDatabase.loadUniversal(fis);
            }
        }
    }

    @Test
    public void everyStepIsNumberedContiguousAndSendsOnlyVolumeUp() {
        List<IrAutoScan.Step> steps = IrAutoScan.steps();
        assertTrue("the sweep must cover the catalogue, got " + steps.size(), steps.size() >= 50);
        assertTrue("identical Volume Up bursts must share a step",
                steps.size() <= IrCodeDatabase.available().size());

        for (int i = 0; i < steps.size(); i++) {
            IrAutoScan.Step step = steps.get(i);
            assertEquals("numbers are 1-based and contiguous", i + 1, step.number);
            assertTrue(step.primary.supports(IrAutoScan.TEST_ACTION));
            assertFalse(step.maps.isEmpty());
            assertSame("the best-ranked map leads the step", step.primary, step.maps.get(0));
            assertEquals(IrProtocols.carrierFor(step.primary, IrAutoScan.TEST_ACTION),
                    step.carrierHz());
            assertArrayEquals(IrProtocols.encode(step.primary, IrAutoScan.TEST_ACTION),
                    step.waveform());
            for (IrProfile map : step.maps) {
                assertTrue(map.id + " must carry a Volume Up code",
                        map.supports(IrAutoScan.TEST_ACTION));
                assertArrayEquals("step #" + step.number + " must never repeat a waveform",
                        step.waveform(), IrProtocols.encode(map, IrAutoScan.TEST_ACTION));
            }
        }
    }

    @Test
    public void everySendableVolumeMapIsReachableExactlyOnce() {
        Set<String> sendable = new HashSet<>();
        for (IrProfile p : IrCodeDatabase.available()) {
            if (!p.supports(IrAutoScan.TEST_ACTION)) continue;
            try {
                IrProtocols.encode(p, IrAutoScan.TEST_ACTION);
            } catch (RuntimeException e) {
                continue; // cannot be transmitted, so it is never numbered
            }
            sendable.add(p.id);
        }

        Set<String> covered = new HashSet<>();
        for (IrAutoScan.Step step : IrAutoScan.steps()) {
            for (IrProfile map : step.maps) {
                assertTrue("map " + map.id + " must be numbered exactly once", covered.add(map.id));
            }
        }
        assertEquals("every sendable map must be reachable from the sweep", sendable, covered);
        assertTrue("the sweep must not invent maps",
                IrAutoScan.mapsSupportingVolumeUp() >= covered.size());
        assertTrue("the sweep must actually collapse duplicate codes",
                IrAutoScan.steps().size() < covered.size());
    }

    @Test
    public void commonUkMapsLeadTheSweepSoMostTvsAreFoundInTheFirstFewSteps() {
        List<IrAutoScan.Step> steps = IrAutoScan.steps();
        assertTrue("curated JVC maps are tried first",
                steps.get(0).primary.id.startsWith("jvc_"));

        Set<String> firstTen = new HashSet<>();
        for (int i = 0; i < Math.min(10, steps.size()); i++) {
            for (IrProfile p : steps.get(i).maps) {
                firstTen.add(p.id);
            }
        }
        assertTrue("JVC RMT-JR01 capture must be in the first ten steps",
                firstTen.contains("jvc_16bit_0x03"));
        assertTrue("JVC UK RC5 map must be in the first ten steps",
                firstTen.contains("jvc_rc5_4k"));
        assertTrue("JVC Samsung32 map must be in the first ten steps",
                firstTen.contains("jvc_samsung32_49hw97u"));
    }

    @Test
    public void duplicatedVolumeCodesCollapseIntoOneNumberedStep() {
        IrAutoScan.Step shared = null;
        for (IrAutoScan.Step step : IrAutoScan.steps()) {
            if (step.isSharedCode() && step.mapCount() >= 20) {
                shared = step;
                break;
            }
        }
        assertNotNull("the catalogue reuses Volume Up codes, so steps must collapse", shared);
        assertTrue(shared.mapsSummary().contains("share this exact Volume Up code"));
        assertFalse("a shared step still names real brands", shared.brands().isEmpty());
        assertFalse(shared.codeSummary().isEmpty());
        assertTrue("a shared step names every map that sends the same code",
                shared.mapCount() >= 20);
    }

    @Test
    public void numberedWordingRecentChooserAndCachingAreStable() {
        List<IrAutoScan.Step> steps = IrAutoScan.steps();
        assertSame("the sweep is cached for the loaded catalogue", steps, IrAutoScan.steps());

        assertEquals("STEP 0 OF " + steps.size(), IrAutoScan.progressLabel(0, steps.size()));
        assertEquals("STEP 5 OF " + steps.size(), IrAutoScan.progressLabel(5, steps.size()));
        assertEquals("out-of-range counts clamp to the sweep",
                "STEP " + steps.size() + " OF " + steps.size(),
                IrAutoScan.progressLabel(steps.size() + 9, steps.size()));

        assertEquals("#5 OF " + steps.size(),
                IrAutoScan.stepHeadline(steps.get(4), steps.size()));
        assertEquals("VOLUME WENT UP \u2014 USE #64", IrAutoScan.confirmLabel(64));
        assertEquals("Sent #2 \u00B7 " + steps.get(1).title(), IrAutoScan.triedLabel(steps.get(1)));
        assertTrue(IrAutoScan.shortLabel(steps.get(0)).startsWith("#1 \u00B7 "));

        List<IrAutoScan.Step> recent = IrAutoScan.recent(steps, 5, 3);
        assertEquals(3, recent.size());
        assertEquals(5, recent.get(0).number);
        assertEquals(3, recent.get(2).number);
        assertEquals("the chooser never invents a step below #1",
                1, IrAutoScan.recent(steps, 1, 3).size());
        assertTrue(IrAutoScan.recent(steps, 0, 3).isEmpty());
        assertTrue(IrAutoScan.recent(null, 5, 3).isEmpty());

        assertTrue(IrAutoScan.summary(steps.size(), IrAutoScan.mapsSupportingVolumeUp())
                .contains("numbered Volume Up steps"));
    }

    @Test
    public void brandExtractionWorksForCuratedAndCommunityMaps() {
        assertEquals("JVC", IrBrowserFilter.brandOf(IrCodeDatabase.byId("jvc_16bit_0x03")));
        assertEquals("JVC", IrBrowserFilter.brandOf(IrCodeDatabase.byId("jvc_rc5_4k")));
        IrProfile awa = IrCodeDatabase.byId("awa-awa-msdv3268o5d0-000");
        assertNotNull("the universal catalogue must be loaded for this test", awa);
        assertEquals("AWA", IrBrowserFilter.brandOf(awa));
        String jvcBrand = IrBrowserFilter.brandOf(IrCodeDatabase.byId("toshiba-toshiba-firetv-v2-367"));
        assertEquals("Toshiba", jvcBrand);
    }
}
