package com.umote.remote;

import com.umote.remote.ir.IrCodeDatabase;
import com.umote.remote.ir.IrProfile;

import org.junit.Test;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.Assert.*;

/** Keeps the on-screen pad, extra-key sheet and IR database speaking one language. */
public class RemoteActionsTest {

    @Test
    public void everyMappedActionHasAHumanLabel() {
        for (IrProfile profile : IrCodeDatabase.all()) {
            for (String action : profile.commands.keySet()) {
                String label = RemoteActions.label(action);
                assertNotNull(label);
                assertFalse("blank label for " + action, label.trim().isEmpty());
                assertNotEquals("raw action token leaked into the UI: " + action, action, label);
            }
        }
    }

    @Test
    public void mainAndExtraKeyListsDoNotOverlapOrRepeat() {
        Set<String> seen = new HashSet<>();
        for (String action : RemoteActions.MAIN) {
            assertTrue("duplicate main action " + action, seen.add(action));
            assertNotEquals("main key has no label: " + action,
                    action, RemoteActions.label(action));
        }
        Set<String> more = new HashSet<>();
        for (String action : RemoteActions.MORE) {
            assertTrue("duplicate extra action " + action, more.add(action));
            assertFalse("extra key must not duplicate a main key: " + action,
                    RemoteActions.isMain(action));
            assertNotEquals("extra key has no label: " + action,
                    action, RemoteActions.label(action));
        }
    }

    @Test
    public void moreKeysOnlyOffersMappedNonPadActions() {
        for (IrProfile profile : IrCodeDatabase.all()) {
            List<String> extras = RemoteActions.moreKeysFor(profile);
            Set<String> unique = new HashSet<>();
            for (String action : extras) {
                assertTrue(profile.id + ":" + action + " must be mapped", profile.supports(action));
                assertFalse(profile.id + ":" + action + " must not be a pad key",
                        RemoteActions.isMain(action));
                assertTrue("duplicate extra key " + action, unique.add(action));
            }
        }
        IrProfile classic = IrCodeDatabase.byId("jvc_16bit_0x03");
        List<String> extras = RemoteActions.moreKeysFor(classic);
        assertTrue("classic remote should expose extra keys", extras.size() >= 20);
        assertTrue(extras.contains("play"));
        assertTrue(extras.contains("aspect"));
        assertTrue(extras.contains("teletext"));
        assertFalse(extras.contains("vol_up"));
        assertFalse(extras.contains("epg")); // not mapped for this profile
    }

    @Test
    public void extraKeyDetailNamesAddressCommandAndProvenance() {
        IrProfile classic = IrCodeDatabase.byId("jvc_16bit_0x03");
        String play = RemoteActions.detail(classic, "play");
        assertTrue(play.contains("custom 0x0F"));
        assertTrue(play.contains("code 0x8C"));
        assertTrue(play.contains("raw capture"));

        IrProfile rc5 = IrCodeDatabase.byId("jvc_rc5_4k");
        String power = RemoteActions.detail(rc5, "power");
        assertTrue(power.contains("sys 0x01"));
        assertTrue(power.contains("cmd 0x0C"));

        assertEquals("not mapped", RemoteActions.detail(classic, "epg"));
    }

    @Test
    public void holdableActionsAreValidMainPadKeys() {
        assertTrue(RemoteActions.isHoldable("vol_up"));
        assertTrue(RemoteActions.isHoldable("vol_down"));
        assertTrue(RemoteActions.isHoldable("ch_up"));
        assertTrue(RemoteActions.isHoldable("ch_down"));
        assertTrue(RemoteActions.isHoldable("up"));
        assertTrue(RemoteActions.isHoldable("rewind"));
        assertFalse(RemoteActions.isHoldable("power"));
        assertFalse(RemoteActions.isHoldable("ok"));
        assertFalse(RemoteActions.isHoldable(null));
        for (String action : RemoteActions.MAIN) {
            if (RemoteActions.isHoldable(action)) {
                assertTrue(RemoteActions.isMain(action));
            }
        }
    }
}
