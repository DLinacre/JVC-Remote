package com.jvc.remote.ir;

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
    public void byIdFallsBackToDefaultForGarbage() {
        assertEquals(IrCodeDatabase.defaultProfile().id, IrCodeDatabase.byId(null).id);
        assertEquals(IrCodeDatabase.defaultProfile().id, IrCodeDatabase.byId("does-not-exist").id);
    }
}
