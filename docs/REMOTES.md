# JVC remote catalogue

`REMOTES` in the app lists every selectable map. Captured maps are listed first, then database-sourced maps. A check mark shows the map in use; the subtitle shows evidence, key count, how many custom codes it uses and whether the map has a safe Volume Up test.

**No map in this catalogue is physically verified on a television.** A capture proves a waveform; a sourced map proves a database entry; a passing test proves the encoder. None of them proves a TV responded.

## 1. Classic JVC TV — `jvc_16bit_0x03`

- **Remote:** JVC RMT-JR01, plus additional TV functions from named LIRC JVC remotes.
- **Protocol:** JVC 16-bit, 37.9 kHz.
- **Custom codes:** `0x03` (base), `0x0F` (media/PC), `0x23` (teletext/colour).
- **Keys:** 58.
- **Automatic search:** yes, Volume Up only.
- **Evidence:** raw Flipper-IRDB capture for 43 keys; LIRC-derived facts for 15 keys.

Raw-capture keys (custom `0x03`): Power, Sleep, Info, OK, Enter, Source, HDMI, TV, Video, Volume ±, Mute, Channel ±, 0–9, Menu, Up/Down/Left/Right, Back (the same captured code is labelled Exit by named LIRC remotes), Aspect.

Raw-capture keys (custom `0x0F`): Media, Rewind, Fast Forward, Play, Stop, Pause, Audio, PC, Computer, Music, Dash.

LIRC-sourced extras (custom `0x03`): Subtitles/CC, Theatre Pro, Picture Mode, Colour System, Sound System, Main/SAP, 100+, Return+, AV Status, Antenna/Cable.

LIRC-sourced extras (custom `0x23`): Teletext, Red, Green, Yellow, Blue.

## 2. JVC AV / media — `jvc_16bit_0x0f_media`

- **Protocol:** JVC 16-bit, 37.9 kHz, custom code `0x0F`.
- **Keys:** 11.
- **Automatic search:** no (no volume command).
- **Evidence:** raw RMT-JR01 capture.

Media, Rewind, Fast Forward, Play, Stop, Pause, Audio, PC, Computer, Music, Dash. This is useful when a TV/VCR responds to the `0x0F` aux code set but its TV keys live elsewhere. It is not a TV-volume remote and the app does not pretend otherwise.

## 3. JVC 4K TV — `jvc_rc5_4k`

- **Protocol:** Philips RC5, 36 kHz, system `0x01`.
- **Keys:** 14.
- **Automatic search:** yes, Volume Up only.
- **Evidence:** Flipper-IRDB parsed capture titled “JVC 4K TV”.

Power, Mute, Volume ±, Channel ±, Up/Down/Left/Right, OK, Menu, Back, Home. No digits are present in the capture, so none are offered.

## 4. JVC LT-49HW97U (2016) — `jvc_samsung32_49hw97u`

- **Protocol:** Samsung 32-bit, 38 kHz, address `0x0E`.
- **Keys:** 27.
- **Automatic search:** yes, Volume Up only.
- **Evidence:** Flipper-IRDB capture of the model's RM-C3311 remote.

Power, Mute, Menu, Source, OK, navigation, Exit, Back, Volume ±, Channel ±, Home, Browser and 0–9. The evidence is for this model/remote only.

## 5. JVC TV/VCR combo — `jvc_16bit_0x43_tvvcr`

- **Protocol:** JVC 16-bit, 37.9 kHz, custom code `0x43`.
- **Keys:** 24.
- **Automatic search:** no (no volume command).
- **Evidence:** LIRC remotes database at commit `e4a7580`, derived fact table only. Not recaptured for this project.

Power, Play, Pause, Stop, Rewind, Fast Forward, Record, Eject, Channel ±, 0–9, OK, Exit, Info, TV/VCR. The source remotes are RM-C860 (JVC TV & VCR), RM-C795 and PQ21953F/A (VCR HR-A637E/EH).

## Why automatic search is short

Search sends a harmless Volume Up burst and asks you to confirm the TV responded. It is limited to maps that are independently captured **and** contain a sourced Volume Up command. Adding LIRC-derived maps to that list would widen guesses, not evidence, so they stay manual.

The three searchable candidates use genuinely different code sets:

| Order | Profile | Test frame |
|---|---|---|
| 1 | Classic JVC `0x03` | JVC 16-bit custom `0x03`, data `0x1E` |
| 2 | JVC 4K RC5 | RC5 system `0x01`, command `0x10` |
| 3 | LT-49HW97U Samsung32 | Samsung32 address `0x0E`, command `0x14` |

Search never sends Power. A Power test can switch the TV off, so it is left to a deliberate press when the set's state is known.

## Adding a remote later

A new map is acceptable only when it has:

1. a named source (capture file or database entry) for every command;
2. the correct custom code for **each** key, including multi-code handsets;
3. an explicit safe test command if it is to join automatic search; and
4. a regression test comparing the map to that source.

Adding a command because another JVC remote uses it is not sufficient evidence for a different family.

## Attribution

- Flipper-IRDB captures are CC0: <https://github.com/Lucaslhm/Flipper-IRDB>
- LIRC remotes database: <https://github.com/probonopd/lirc-remotes>
- JVC protocol specification: <https://support.jvc.com/consumer/support/documents/RemoteCodes.pdf>

No LIRC configuration files are redistributed. The repository includes only small derived fact tables for regression tests, with the source commit and remote models recorded in the file header.
