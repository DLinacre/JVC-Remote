package com.umote.remote;

import com.umote.remote.ir.IrProfile;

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
            "netflix", "youtube", "stremio", "smarttube",
    };

    static boolean isAppShortcut(String action) {
        return "netflix".equals(action)
                || "youtube".equals(action)
                || "stremio".equals(action)
                || "smarttube".equals(action);
    }

    /**
     * Actions offered by the "More keys" sheet, in a deliberate grouping:
     * inputs and picture, transport, sound, then teletext and combo controls.
     */
    static final String[] MORE = {
            "hdmi", "tv", "video", "ant_cable", "av_status", "browser",
            "aspect", "sleep", "enter", "return_plus", "digit_100",
            "list", "fav", "apps", "qmenu",
            "play", "pause", "media", "eject", "freeze",
            "audio", "pc", "computer", "music", "dash",
            "theatre", "picture_mode", "picture", "colour_system", "sound_system",
            "sound", "main_sap", "help",
            "prime_video", "disney_plus", "hulu", "vudu",
            "teletext", "tv_vcr",
    };

    private static final Set<String> MAIN_SET =
            Collections.unmodifiableSet(new LinkedHashSet<>(Arrays.asList(MAIN)));

    private static final Set<String> HOLDABLE_SET =
            Collections.unmodifiableSet(new LinkedHashSet<>(Arrays.asList(
                    "vol_up", "vol_down", "ch_up", "ch_down",
                    "up", "down", "left", "right", "rewind", "fast_forward")));

    static boolean isMain(String action) {
        return MAIN_SET.contains(action);
    }

    static boolean isHoldable(String action) {
        return HOLDABLE_SET.contains(action);
    }

    static String label(String action) {
        return Keys.label(action);
    }

    /** Display label from the source map when it has one, else the app's canonical label. */
    static String label(IrProfile profile, String action) {
        String sourceLabel = profile.labelFor(action);
        if (sourceLabel != null && !sourceLabel.equals(action)) return sourceLabel;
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
        IrProfile.Protocol protocol = profile.protocolFor(action);
        int address = profile.addressFor(action);
        String bytes;
        switch (protocol) {
            case RC5:
            case RC5_FLIPPER:
            case RC5X_FLIPPER:
            case RC6:
                bytes = "sys 0x" + hex(address) + " · cmd 0x" + hex(command);
                break;
            case SAMSUNG32:
            case SAMSUNG32_FLIPPER:
                bytes = "addr 0x" + hex(address) + " · cmd 0x" + hex(command);
                break;
            case JVC_16BIT:
            case JVC_FLIPPER:
                bytes = "custom 0x" + hex(address) + " · code 0x" + hex(command);
                break;
            case RAW: {
                int[] timings = profile.timingsFor(action);
                bytes = "raw " + (timings == null ? 0 : timings.length) + " segments";
                break;
            }
            default:
                bytes = "addr 0x" + hex(address) + " · cmd 0x" + hex(command);
                break;
        }
        return bytes + " · " + profile.evidenceFor(action);
    }

    /** Full-width hex for 8-, 16- and 32-bit address/command fields. */
    static String hex(int value) {
        long unsigned = value & 0xFFFFFFFFL;
        String text = Long.toHexString(unsigned).toUpperCase(java.util.Locale.US);
        int width = text.length() <= 2 ? 2 : (text.length() <= 4 ? 4 : 8);
        while (text.length() < width) text = "0" + text;
        return text;
    }
}
