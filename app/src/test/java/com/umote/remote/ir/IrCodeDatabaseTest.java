package com.umote.remote.ir;

import org.junit.Test;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.Assert.*;

/**
 * Database invariants. These protect the honesty rules baked into the app:
 *  - the default profile must be the hardware-captured classic family;
 *  - unverified profiles must never appear in the direct-pick list;
 *  - code search is restricted to profiles that can send the safe commands;
 *  - no profile maps consumer-facing actions to nonsense codes.
 */
public class IrCodeDatabaseTest {

    @Test
    public void defaultProfileIsCapturedAndImplementedButNotPhysicalTvVerified() {
        IrProfile def = IrCodeDatabase.defaultProfile();
        assertEquals("jvc_16bit_0x03", def.id);
        assertEquals(IrProfile.Status.CAPTURED_IMPLEMENTED_TESTED, def.status);
        assertEquals(IrProfile.Protocol.JVC_16BIT, def.protocol);
        assertEquals(0x03, def.address);
        assertEquals(37_900, def.carrier);
        assertTrue(def.status.label().contains("TV not physically verified"));
    }

    @Test
    public void noDirectPickProfileIsUnverified() {
        for (IrProfile p : IrCodeDatabase.directPickOrder()) {
            assertNotEquals(IrProfile.Status.UNVERIFIED, p.status);
        }
    }

    @Test
    public void codeSearchProfilesCanSendBothSafeCommands() {
        for (IrProfile p : IrCodeDatabase.codeSearchOrder()) {
            assertTrue(p.id + " must map vol_up", p.supports("vol_up"));
            assertTrue(p.id + " must map mute", p.supports("mute"));
        }
    }

    @Test
    public void classicCaptureValuesMatchRmtJr01() {
        IrProfile p = IrCodeDatabase.byId("jvc_16bit_0x03");
        assertEquals(Integer.valueOf(0x17), p.command("power"));  // 23
        assertEquals(Integer.valueOf(0x1E), p.command("vol_up")); // 30
        assertEquals(Integer.valueOf(0x1F), p.command("vol_down")); // 31
        assertEquals(Integer.valueOf(0x1C), p.command("mute"));   // 28
        assertEquals(Integer.valueOf(0x19), p.command("ch_up"));  // 25
        assertEquals(Integer.valueOf(0x18), p.command("ch_down")); // 24
        assertEquals(Integer.valueOf(0x0A), p.command("ok"));     // 10 (ENTER)
        assertEquals(Integer.valueOf(0x7A), p.command("menu"));   // 122
        assertEquals(Integer.valueOf(0xE6), p.command("back"));   // 230
        assertEquals(Integer.valueOf(0x20), p.command("num_0"));  // 32
        assertEquals(Integer.valueOf(0x29), p.command("num_9"));  // 41
    }

    @Test
    public void rc5CaptureValuesMatch4KTv() {
        IrProfile p = IrCodeDatabase.byId("jvc_rc5_4k");
        assertEquals(Integer.valueOf(0x0C), p.command("power"));
        assertEquals(Integer.valueOf(0x10), p.command("vol_up"));
        assertEquals(Integer.valueOf(0x11), p.command("vol_down"));
        assertEquals(Integer.valueOf(0x35), p.command("ok"));
        assertEquals(Integer.valueOf(0x2E), p.command("home"));
        assertEquals("RC5 catalogue count", 14, p.commands.size());
        assertFalse("RC5 profile must not invent digit keys", p.supports("num_1"));
    }

    @Test
    public void samsungCaptureValuesMatchLt49hw97u() {
        IrProfile p = IrCodeDatabase.byId("jvc_samsung32_49hw97u");
        assertEquals(Integer.valueOf(0x0E), Integer.valueOf(p.address));
        assertEquals(Integer.valueOf(0x0C), p.command("power"));
        assertEquals(Integer.valueOf(0x14), p.command("vol_up"));
        assertEquals(Integer.valueOf(0x15), p.command("vol_down"));
        assertEquals(Integer.valueOf(0x12), p.command("ch_up"));
        assertEquals(Integer.valueOf(0x13), p.command("ch_down"));
        assertEquals(Integer.valueOf(0x46), p.command("ok"));
        assertEquals(Integer.valueOf(0x78), p.command("home"));
        assertEquals(Integer.valueOf(0x00), p.command("num_0"));
        assertEquals(Integer.valueOf(0x09), p.command("num_9"));
        assertEquals("Samsung32 catalogue count", 27, p.commands.size());
    }

    @Test
    public void unverifiedProfilesAreMarkedAndExplained() {
        for (IrProfile p : IrCodeDatabase.all()) {
            if (p.status == IrProfile.Status.UNVERIFIED) {
                assertNotNull(p.source);
                assertNotNull(p.notes);
                assertTrue("unverified profile notes must say so", p.notes.toLowerCase().contains("unverified")
                        || p.notes.toLowerCase().contains("never captured"));
            }
        }
    }

    @Test
    public void everyProfileHasSourceAndStatus() {
        for (IrProfile p : IrCodeDatabase.all()) {
            assertNotNull("id", p.id);
            assertNotNull("source for " + p.id, p.source);
            assertNotNull("notes for " + p.id, p.notes);
            assertNotNull("status for " + p.id, p.status);
            assertFalse("commands map empty for " + p.id, p.commands.isEmpty());
        }
    }

    @Test
    public void profileIdsAreUnique() {
        Set<String> ids = new HashSet<>();
        for (IrProfile p : IrCodeDatabase.all()) {
            assertTrue("duplicate profile id " + p.id, ids.add(p.id));
        }
    }

    @Test
    public void noProfileMapsNetflixOrYoutube() {
        for (IrProfile p : IrCodeDatabase.all()) {
            assertFalse(p.supports("netflix"));
            assertFalse(p.supports("youtube"));
        }
    }

    @Test
    public void carrierMatchesProtocolSpec() {
        for (IrProfile p : IrCodeDatabase.all()) {
            switch (p.protocol) {
                case JVC_16BIT:
                    assertEquals(37_900, p.carrier);
                    assertEquals(400, JvcProtocol.CARRIER_TOLERANCE);
                    break;
                case SAMSUNG32:
                    assertEquals(38_000, p.carrier);
                    break;
                case RC5:
                    assertEquals(36000, p.carrier);
                    break;
                default:
                    throw new IllegalStateException("unknown protocol " + p.protocol);
            }
        }
    }


    @Test
    public void classicProfileKeepsCapturedMultiCodeAddresses() {
        IrProfile p = IrCodeDatabase.byId("jvc_16bit_0x03");
        assertEquals(0x03, p.address);
        assertEquals(0x03, p.addressFor("power"));
        assertEquals(0x03, p.addressFor("vol_up"));
        assertEquals("media keys were captured on custom code 0x0F",
                0x0F, p.addressFor("play"));
        assertEquals(0x0F, p.addressFor("pc"));
        assertEquals("colour/teletext keys use the sourced 0x23 code",
                0x23, p.addressFor("red"));
        assertEquals(0x23, p.addressFor("teletext"));
        assertEquals(3, p.distinctAddressCount());
        // Overrides exist only for keys that actually differ from the base address.
        assertEquals(16, p.commandAddresses.size());
        for (Integer address : p.commandAddresses.values()) {
            assertTrue(address == 0x0F || address == 0x23);
        }
    }

    @Test
    public void everyMappedActionHasProvenance() {
        for (IrProfile p : IrCodeDatabase.all()) {
            for (String action : p.commands.keySet()) {
                assertNotNull("evidence for " + p.id + ":" + action, p.evidenceFor(action));
                assertFalse("blank evidence for " + p.id + ":" + action,
                        p.evidenceFor(action).trim().isEmpty());
                assertTrue("address byte for " + p.id + ":" + action,
                        p.addressFor(action) >= 0 && p.addressFor(action) <= 0xFF);
                assertTrue("command byte for " + p.id + ":" + action,
                        p.command(action) >= 0 && p.command(action) <= 0xFF);
            }
        }
    }

    @Test
    public void capturedProfilesUseCaptureEvidence() {
        for (IrProfile p : IrCodeDatabase.all()) {
            if (p.status != IrProfile.Status.CAPTURED_IMPLEMENTED_TESTED) continue;
            boolean captureEvidence = false;
            for (String action : p.commands.keySet()) {
                String evidence = p.evidenceFor(action);
                if (evidence.startsWith("raw capture") || evidence.startsWith("parsed capture")) {
                    captureEvidence = true;
                }
            }
            assertTrue(p.id + " must contain raw-capture evidence", captureEvidence);
        }
    }

    @Test
    public void sourcedProfilesAreSelectableButNeverAutoSearched() {
        int sourced = 0;
        for (IrProfile p : IrCodeDatabase.all()) {
            if (p.status == IrProfile.Status.SOURCED_IMPLEMENTED_TESTED) {
                sourced++;
                assertTrue("sourced profiles must be directly selectable", p.status.selectable());
                assertFalse("sourced profiles are not auto-search candidates", p.isSafeSearchCandidate());
            }
        }
        assertEquals("the TV/VCR 0x43 map is the intentionally sourced profile", 1, sourced);
        assertEquals(3, IrCodeDatabase.codeSearchOrder().size());
        for (IrProfile p : IrCodeDatabase.codeSearchOrder()) {
            assertEquals(IrProfile.Status.CAPTURED_IMPLEMENTED_TESTED, p.status);
        }
    }

    @Test
    public void classicProfileExposesTheCapturedTransportAndTvExtras() {
        IrProfile p = IrCodeDatabase.byId("jvc_16bit_0x03");
        for (String action : new String[]{
                "power", "sleep", "info", "ok", "source", "hdmi", "tv", "video",
                "vol_up", "vol_down", "mute", "ch_up", "ch_down",
                "menu", "up", "down", "left", "right", "back", "exit", "aspect",
                "play", "pause", "stop", "rewind", "fast_forward", "media",
                "audio", "pc", "computer", "music", "dash",
                "subtitle", "theatre", "picture_mode", "colour_system", "sound_system",
                "main_sap", "digit_100", "return_plus", "av_status", "ant_cable",
                "teletext", "red", "green", "yellow", "blue"}) {
            assertTrue("classic profile should map " + action, p.supports(action));
        }
        assertEquals("the documented classic map currently exposes 58 actions",
                58, p.commands.size());
    }

    @Test
    public void auxiliaryAndComboProfilesDoNotPretendToBeTvVolumeRemotes() {
        for (String id : new String[]{"jvc_16bit_0x0f_media", "jvc_16bit_0x43_tvvcr"}) {
            IrProfile p = IrCodeDatabase.byId(id);
            assertNull(id + " must not invent Volume Up", p.command("vol_up"));
            assertNull(id + " must not invent Mute", p.command("mute"));
            assertFalse(id + " must not be auto-searched", p.isSafeSearchCandidate());
            int expected = "jvc_16bit_0x0f_media".equals(id) ? 11 : 24;
            assertEquals(id + " catalogue count", expected, p.commands.size());
        }
    }

    @Test
    public void directPicksListCapturedProfilesBeforeSourcedOnes() {
        List<IrProfile> picks = IrCodeDatabase.directPickOrder();
        assertEquals(5, picks.size());
        boolean seenSourced = false;
        for (IrProfile p : picks) {
            if (p.status == IrProfile.Status.SOURCED_IMPLEMENTED_TESTED) {
                seenSourced = true;
            } else if (p.status == IrProfile.Status.CAPTURED_IMPLEMENTED_TESTED) {
                assertFalse("captured profiles must come first", seenSourced);
            }
        }
        assertEquals("default remains the classic capture",
                "jvc_16bit_0x03", picks.get(0).id);
        String[] expectedOrder = {
                "jvc_16bit_0x03", "jvc_16bit_0x0f_media", "jvc_rc5_4k",
                "jvc_samsung32_49hw97u", "jvc_16bit_0x43_tvvcr"};
        for (int i = 0; i < expectedOrder.length; i++) {
            assertEquals("picker order", expectedOrder[i], picks.get(i).id);
        }
    }

    @Test
    public void byIdFallsBackToDefaultForGarbage() {
        assertEquals(IrCodeDatabase.defaultProfile().id, IrCodeDatabase.byId(null).id);
        assertEquals(IrCodeDatabase.defaultProfile().id, IrCodeDatabase.byId("does-not-exist").id);
    }
}
