package com.umote.remote;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/**
 * Maps spoken voice transcripts from Android's built-in speech recognizer to
 * either a canonical U-Mote remote action or literal text input.
 *
 * Privacy & Safety invariants:
 *  - Uses only Android's system {@code RecognizerIntent.ACTION_RECOGNIZE_SPEECH};
 *    no third-party voice SDK, cloud account, or paid API is used.
 *  - Voice recognition is invoked only when the user explicitly taps the Voice
 *    button; microphone permission is never requested at startup.
 *  - Disruptive commands such as {@code power} are never auto-triggered from
 *    ambiguous speech; an explicit spoken "power off tv" is flagged as
 *    disruptive so the caller can confirm with the user first.
 */
public final class VoiceInputHelper {

    public enum IntentKind {
        REMOTE_ACTION,
        TEXT_ENTRY,
        EMPTY
    }

    public static final class VoiceResolution {
        public final IntentKind kind;
        public final String actionOrText;
        public final boolean requiresConfirmation;

        public VoiceResolution(IntentKind kind, String actionOrText, boolean requiresConfirmation) {
            this.kind = kind;
            this.actionOrText = actionOrText;
            this.requiresConfirmation = requiresConfirmation;
        }
    }

    private static final Map<String, String> SPOKEN_COMMANDS;

    static {
        Map<String, String> m = new LinkedHashMap<>();
        m.put("volume up", "vol_up");
        m.put("louder", "vol_up");
        m.put("turn it up", "vol_up");
        m.put("volume down", "vol_down");
        m.put("quieter", "vol_down");
        m.put("turn it down", "vol_down");
        m.put("mute", "mute");
        m.put("unmute", "mute");
        m.put("channel up", "ch_up");
        m.put("next channel", "ch_up");
        m.put("channel down", "ch_down");
        m.put("previous channel", "ch_down");
        m.put("last channel", "last_channel");
        m.put("up", "up");
        m.put("down", "down");
        m.put("left", "left");
        m.put("right", "right");
        m.put("ok", "ok");
        m.put("select", "ok");
        m.put("enter", "ok");
        m.put("back", "back");
        m.put("go back", "back");
        m.put("home", "home");
        m.put("go home", "home");
        m.put("menu", "menu");
        m.put("settings", "settings");
        m.put("guide", "epg");
        m.put("tv guide", "epg");
        m.put("info", "info");
        m.put("exit", "exit");
        m.put("source", "source");
        m.put("input", "source");
        m.put("hdmi", "source");
        m.put("play", "play_pause");
        m.put("pause", "play_pause");
        m.put("play pause", "play_pause");
        m.put("stop", "stop");
        m.put("rewind", "rewind");
        m.put("fast forward", "fast_forward");
        m.put("subtitles", "subtitle");
        m.put("captions", "subtitle");
        m.put("closed captions", "subtitle");
        m.put("netflix", "netflix");
        m.put("open netflix", "netflix");
        m.put("launch netflix", "netflix");
        m.put("youtube", "youtube");
        m.put("open youtube", "youtube");
        m.put("launch youtube", "youtube");
        m.put("stremio", "stremio");
        m.put("open stremio", "stremio");
        m.put("launch stremio", "stremio");
        m.put("smarttube", "smarttube");
        m.put("smart tube", "smarttube");
        m.put("open smarttube", "smarttube");
        m.put("open smart tube", "smarttube");
        m.put("launch smarttube", "smarttube");
        m.put("launch smart tube", "smarttube");
        for (int d = 0; d <= 9; d++) {
            m.put("channel " + d, "num_" + d);
            m.put("number " + d, "num_" + d);
        }
        SPOKEN_COMMANDS = Collections.unmodifiableMap(m);
    }

    private VoiceInputHelper() { }

    public static VoiceResolution resolve(String rawTranscript) {
        if (rawTranscript == null) {
            return new VoiceResolution(IntentKind.EMPTY, "", false);
        }
        String trimmed = rawTranscript.trim();
        if (trimmed.isEmpty()) {
            return new VoiceResolution(IntentKind.EMPTY, "", false);
        }
        String norm = trimmed.toLowerCase(Locale.ROOT)
                .replaceAll("[^a-z0-9\\s]", " ")
                .replaceAll("\\s+", " ")
                .trim();

        if ("power".equals(norm) || "power off".equals(norm) || "turn off tv".equals(norm)) {
            return new VoiceResolution(IntentKind.REMOTE_ACTION, "power", true);
        }

        if (norm.startsWith("type ") && trimmed.length() > 5) {
            return new VoiceResolution(IntentKind.TEXT_ENTRY, trimmed.substring(5).trim(), false);
        }
        if (norm.startsWith("search for ") && trimmed.length() > 11) {
            return new VoiceResolution(IntentKind.TEXT_ENTRY, trimmed.substring(11).trim(), false);
        }

        String action = SPOKEN_COMMANDS.get(norm);
        if (action != null) {
            boolean confirm = "source".equals(action) || "exit".equals(action);
            return new VoiceResolution(IntentKind.REMOTE_ACTION, action, confirm);
        }

        return new VoiceResolution(IntentKind.TEXT_ENTRY, trimmed, false);
    }
}
