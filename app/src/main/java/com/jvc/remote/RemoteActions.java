package com.jvc.remote;

import com.jvc.remote.ir.IrProfile;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Canonical action names shared by the on-screen pad, the extra-key list and
 * the IR database. Keeping them here means a key added to a profile cannot
 * silently appear as a raw snake_case token in the UI.
 */
final class RemoteActions {

    private RemoteActions() { }

    /** Actions bound to the main remote layout, in the same order as the button ids. */
    static final String[] MAIN = {
            "power", "source", "epg", "info", "subtitle",
            "vol_up", "vol_down", "mute",
            "ch_up", "ch_down", "last_channel",
            "up", "down", "left", "right", "ok",
            "back", "home", "menu", "exit",
            "num_0", "num_1", "num_2", "num_3", "num_4",
            "num_5", "num_6", "num_7", "num_8", "num_9",
            "search", "settings",
            "rewind", "play_pause", "stop", "fast_forward", "record",
            "red", "green", "yellow", "blue",
            "netflix", "youtube",
    };

    /**
     * Actions offered by the "More keys" sheet, in a deliberate grouping:
     * inputs and picture, transport, sound, then teletext and combo controls.
     */
    static final String[] MORE = {
            "hdmi", "tv", "video", "ant_cable", "av_status",
            "aspect", "sleep", "enter", "return_plus", "digit_100",
            "play", "pause", "media", "eject",
            "audio", "pc", "computer", "music", "dash",
            "theatre", "picture_mode", "colour_system", "sound_system", "main_sap",
            "teletext", "tv_vcr",
    };

    private static final Set<String> MAIN_SET =
            Collections.unmodifiableSet(new LinkedHashSet<>(Arrays.asList(MAIN)));

    static boolean isMain(String action) {
        return MAIN_SET.contains(action);
    }

    static String label(String action) {
        return Keys.label(action);
    }

    /** Supported profile actions that have no dedicated button on the main pad. */
    static List<String> moreKeysFor(IrProfile profile) {
        List<String> result = new ArrayList<>();
        Set<String> offered = new LinkedHashSet<>();
        for (String action : MORE) {
            if (profile.supports(action) && offered.add(action)) {
                result.add(action);
            }
        }
        // Future-proofing: include any newly mapped action rather than hiding it.
        for (String action : profile.commands.keySet()) {
            if (!isMain(action) && offered.add(action)) {
                result.add(action);
            }
        }
        return Collections.unmodifiableList(result);
    }

    /** Short technical line shown under an extra key, e.g. "0x0F / 0x8C · LIRC RM-C1251G". */
    static String detail(IrProfile profile, String action) {
        Integer command = profile.command(action);
        if (command == null) return "not mapped";
        int address = profile.addressFor(action);
        String bytes;
        switch (profile.protocol) {
            case RC5:
                bytes = "sys 0x" + hex2(address) + " · cmd 0x" + hex2(command);
                break;
            case SAMSUNG32:
                bytes = "addr 0x" + hex2(address) + " · cmd 0x" + hex2(command);
                break;
            case JVC_16BIT:
            default:
                bytes = "custom 0x" + hex2(address) + " · code 0x" + hex2(command);
                break;
        }
        return bytes + " · " + profile.evidenceFor(action);
    }

    private static String hex2(int value) {
        String hex = Integer.toHexString(value & 0xFF).toUpperCase(java.util.Locale.US);
        return hex.length() == 1 ? "0" + hex : hex;
    }
}
