package com.umote.remote;

import java.util.ArrayList;
import java.util.List;

/**
 * Selectable remote control UI layout modes.
 *
 * Availability is gated by the active controller's {@link NetworkController.Capabilities}:
 *  - {@link #TOUCHPAD} is offered ONLY when {@code capabilities.pointerTouchpad}
 *    is true (LG webOS pointer socket).
 *  - {@link #KEYBOARD} is offered ONLY when {@code capabilities.textInput} is true.
 */
public enum RemoteLayoutMode {
    STANDARD("Standard", "Full remote layout with navigation, numbers, media and colour keys"),
    COMPACT("Compact", "Essential power, volume, channel and D-pad controls"),
    TOUCHPAD("Touchpad", "2D cursor touchpad and click (LG webOS pointer socket)"),
    NUMPAD("Numpad", "Channel digits 0–9, channel rocker and guide"),
    KEYBOARD("Keyboard", "Text entry bar with protocol validation and D-pad"),
    MEDIA("Media", "Playback transport, subtitles, audio track and volume");

    public final String title;
    public final String description;

    RemoteLayoutMode(String title, String description) {
        this.title = title;
        this.description = description;
    }

    /** Returns only the layout modes genuinely supported by the current controller/mode. */
    public static List<RemoteLayoutMode> availableModes(
            boolean useWifi, NetworkController.Capabilities capabilities) {
        List<RemoteLayoutMode> modes = new ArrayList<>();
        modes.add(STANDARD);
        modes.add(COMPACT);
        if (useWifi && capabilities != null && capabilities.pointerTouchpad) {
            modes.add(TOUCHPAD);
        }
        modes.add(NUMPAD);
        if (useWifi && capabilities != null && capabilities.textInput) {
            modes.add(KEYBOARD);
        }
        modes.add(MEDIA);
        return modes;
    }
}
