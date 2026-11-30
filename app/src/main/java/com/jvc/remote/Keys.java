package com.jvc.remote;

/**
 * Canonical key action names and their per-protocol codes.
 *
 * Vestel ("SmartCenter") sets accept HTTP DIAL key codes (1012 = power etc).
 * Android TV / Google TV sets accept RemoteKeyCode enum values over Remote v2.
 * Classic JVC-branded TVs accept 16-bit JVC IR frames (device 0x03).
 */
final class Keys {

    private Keys() {}

    /** Human-readable labels for status messages. */
    static String label(String action) {
        switch (action) {
            case "power": return "Power";
            case "vol_up": return "Volume Up";
            case "vol_down": return "Volume Down";
            case "mute": return "Mute";
            case "ch_up": return "Channel Up";
            case "ch_down": return "Channel Down";
            case "last_channel": return "Last Channel";
            case "up": return "Up";
            case "down": return "Down";
            case "left": return "Left";
            case "right": return "Right";
            case "ok": return "OK";
            case "back": return "Back";
            case "home": return "Home";
            case "menu": return "Menu";
            case "exit": return "Exit";
            case "source": return "Source";
            case "info": return "Info";
            case "epg": return "EPG";
            case "settings": return "Settings";
            case "search": return "Search";
            case "subtitle": return "Subtitles";
            case "teletext": return "Teletext";
            case "play_pause": return "Play/Pause";
            case "play": return "Play";
            case "pause": return "Pause";
            case "stop": return "Stop";
            case "rewind": return "Rewind";
            case "fast_forward": return "Fast Forward";
            case "record": return "Record";
            case "red": return "Red";
            case "green": return "Green";
            case "yellow": return "Yellow";
            case "blue": return "Blue";
            case "netflix": return "Netflix";
            case "youtube": return "YouTube";
            default:
                if (action.startsWith("num_")) return "Number " + action.substring(4);
                return action;
        }
    }

    /** Vestel SmartCenter DIAL key codes, or null if not supported. */
    static Integer vestelCode(String action) {
        switch (action) {
            case "power": return 1012;
            case "mute": return 1013;
            case "vol_up": return 1016;
            case "vol_down": return 1017;
            case "up": return 1020;
            case "down": return 1019;
            case "left": return 1021;
            case "right": return 1022;
            case "ok": return 1053;
            case "back": return 1010;
            case "home": return 1046;
            case "menu": return 1048;
            case "qmenu": return 1043;
            case "exit": return 1037;
            case "source": return 1056;
            case "info": return 1018;
            case "epg": return 1047;
            case "subtitle": return 1031;
            case "teletext": return 1255;
            case "ch_up": return 1032;
            case "ch_down": return 1033;
            case "last_channel": return null;   // not mapped on Vestel DIAL
            case "play": return 1025;
            case "play_pause": return 1025;
            case "pause": return 1049;
            case "stop": return 1024;
            case "rewind": return 1027;
            case "fast_forward": return 1028;
            case "record": return 1051;
            case "red": return 1055;
            case "green": return 1054;
            case "yellow": return 1050;
            case "blue": return 1052;
            case "search": return null; // vestel has no search key
            case "settings": return 1048; // menu
            case "num_0": return 1000;
            case "num_1": return 1001;
            case "num_2": return 1002;
            case "num_3": return 1003;
            case "num_4": return 1004;
            case "num_5": return 1005;
            case "num_6": return 1006;
            case "num_7": return 1007;
            case "num_8": return 1008;
            case "num_9": return 1009;
            default: return null;
        }
    }

    /** Android TV Remote v2 RemoteKeyCode enum values, or null if not supported. */
    static Integer androidTvCode(String action) {
        switch (action) {
            case "power": return 26;            // KEYCODE_POWER
            case "vol_up": return 24;           // KEYCODE_VOLUME_UP
            case "vol_down": return 25;         // KEYCODE_VOLUME_DOWN
            case "mute": return 164;            // KEYCODE_VOLUME_MUTE
            case "up": return 19;               // KEYCODE_DPAD_UP
            case "down": return 20;             // KEYCODE_DPAD_DOWN
            case "left": return 21;             // KEYCODE_DPAD_LEFT
            case "right": return 22;            // KEYCODE_DPAD_RIGHT
            case "ok": return 23;               // KEYCODE_DPAD_CENTER
            case "back": return 4;              // KEYCODE_BACK
            case "home": return 3;              // KEYCODE_HOME
            case "menu": return 82;             // KEYCODE_MENU
            case "exit": return 111;            // KEYCODE_ESCAPE
            case "source": return 178;          // KEYCODE_TV_INPUT
            case "info": return 165;            // KEYCODE_INFO
            case "epg": return 172;             // KEYCODE_TV_GUIDE
            case "settings": return 176;        // KEYCODE_SETTINGS
            case "search": return 84;           // KEYCODE_SEARCH
            case "subtitle": return 175;        // KEYCODE_CAPTIONS
            case "teletext": return 233;        // KEYCODE_TV_TELETEXT
            case "ch_up": return 166;           // KEYCODE_CHANNEL_UP
            case "ch_down": return 167;         // KEYCODE_CHANNEL_DOWN
            case "last_channel": return 229;    // KEYCODE_LAST_CHANNEL
            case "play": return 126;            // KEYCODE_MEDIA_PLAY
            case "play_pause": return 85;       // KEYCODE_MEDIA_PLAY_PAUSE
            case "pause": return 127;           // KEYCODE_MEDIA_PAUSE
            case "stop": return 86;             // KEYCODE_MEDIA_STOP
            case "rewind": return 89;           // KEYCODE_MEDIA_REWIND
            case "fast_forward": return 90;     // KEYCODE_MEDIA_FAST_FORWARD
            case "record": return 130;          // KEYCODE_MEDIA_RECORD
            case "red": return 183;             // KEYCODE_PROG_RED
            case "green": return 184;           // KEYCODE_PROG_GREEN
            case "yellow": return 185;          // KEYCODE_PROG_YELLOW
            case "blue": return 186;            // KEYCODE_PROG_BLUE
            case "num_0": return 7;             // KEYCODE_0
            case "num_1": return 8;             // KEYCODE_1
            case "num_2": return 9;             // KEYCODE_2
            case "num_3": return 10;            // KEYCODE_3
            case "num_4": return 11;            // KEYCODE_4
            case "num_5": return 12;            // KEYCODE_5
            case "num_6": return 13;            // KEYCODE_6
            case "num_7": return 14;            // KEYCODE_7
            case "num_8": return 15;            // KEYCODE_8
            case "num_9": return 16;            // KEYCODE_9
            default: return null;
        }
    }

    /**
     * Classic JVC IR (16-bit, LSB first, 38 kHz). The device/custom-code byte
     * depends on the TV's code family — pass the user's selected profile
     * (see {@link IrProfiles}). Returns {@code {device, obc}} or null when
     * there is no known code for that key.
     */
    static int[] jvcIrCode(String action, int device) {
        switch (action) {
            case "power": return new int[]{device, 23};
            case "mute": return new int[]{device, 28};
            case "vol_up": return new int[]{device, 30};
            case "vol_down": return new int[]{device, 31};
            case "ch_up": return new int[]{device, 25};
            case "ch_down": return new int[]{device, 24};
            case "up": return new int[]{device, 124};
            case "down": return new int[]{device, 123};
            case "left": return new int[]{device, 91};
            case "right": return new int[]{device, 90};
            case "ok": return new int[]{device, 5};
            case "menu": return new int[]{device, 122};
            case "exit": return new int[]{device, 230};
            case "back": return new int[]{device, 230};
            case "source": return new int[]{device, 19};   // TV/VIDEO
            case "info": return new int[]{device, 4};      // DISPLAY
            case "last_channel": return null;
            case "num_0": return new int[]{device, 32};
            case "num_1": return new int[]{device, 33};
            case "num_2": return new int[]{device, 34};
            case "num_3": return new int[]{device, 35};
            case "num_4": return new int[]{device, 36};
            case "num_5": return new int[]{device, 37};
            case "num_6": return new int[]{device, 38};
            case "num_7": return new int[]{device, 39};
            case "num_8": return new int[]{device, 40};
            case "num_9": return new int[]{device, 41};
            default: return null;
        }
    }

    /** True when the action is an app launcher (vestel app name / atv app link). */
    static boolean isNetflix(String a) { return "netflix".equals(a); }
    static boolean isYouTube(String a) { return "youtube".equals(a); }
}
