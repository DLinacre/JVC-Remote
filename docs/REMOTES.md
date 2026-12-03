# Remote catalogue

`REMOTES` in U-Mote is a two-step browser: **brand → model/remote**. A check mark
shows the map in use; the subtitle shows its evidence tier, key count, whether
it mixes protocols, and whether it has a volume key.

**No map in this catalogue is physically verified on a television.** A capture
proves a waveform; a community entry proves a database record; a passing test
proves the encoder. None of them proves a TV responded.

## Universal catalogue — Flipper-IRDB

| | |
|---|---|
| Source | [`Lucaslhm/Flipper-IRDB`](https://github.com/Lucaslhm/Flipper-IRDB), `TVs/` |
| Commit | `d126fb1b6f1e114c52b4a8c19839ea65e3a9c24d` |
| Licence | CC0-1.0 |
| Maps | 397 |
| Brands | 117 |
| Keys | 10,865 |
| Evidence | database-sourced; every key re-encoded and tested; not physically tested for U-Mote |
| Automatic search | never |

Largest brand groups: Samsung 57, LG 37, Sony 26, Panasonic 21, Philips 20,
Hisense 14, Vizio 14, TCL 12, Toshiba 11, Sharp 10, RCA 8, Grundig 6, Hitachi 6,
Telefunken 6.

Key coverage across the corpus: Power 381 maps, Volume Up 365, Volume Down 359,
Mute 356, Up 315, Right 312, Left 311, Down 305, OK 217, Channel Up 302,
Channel Down 296, Source 260, Menu 215, Back 215, Exit 196, Info 181, Home 142,
Guide/EPG 128, Settings 114, Netflix 95.

Protocol split of the retained keys:

| Protocol | Keys | Notes |
|---|---:|---|
| NEC | 2,943 | 38 kHz, classic 8-bit address/command |
| NECext | 2,105 | 16-bit address and command |
| Samsung32 | 1,740 | Flipper frame timing |
| RC5 | 997 | 36 kHz biphase |
| Raw timing | 875 | recorded mark/space pairs, replayed unchanged |
| SIRC | 626 | Sony 12-bit |
| Kaseikyo | 544 | Panasonic 48-bit |
| RC6 | 385 | 36 kHz |
| RCA | 279 | 24-bit |
| SIRC15 | 246 | Sony 15-bit |
| SIRC20 | 52 | Sony 20-bit |
| RC5X | 47 | RC5 extended field |
| Pioneer | 26 | 40 kHz |

72 source maps mix protocols; U-Mote stores a protocol override per key. One
example is `LG_MR21GC_Magic_Remote.ir`, which contains both NEC and SIRC20
sections. Forcing such a map into a single protocol would silently mis-encode
some keys, so the loader does not.

### What “database-sourced” means here

- The source file's `parsed` protocol/address/command is kept; U-Mote's encoder
  produces the waveform.
- The source file's `raw` timings are validated, normalised (positive,
  alternating, starts on a mark) and replayed.
- Values that do not fit the protocol's field widths are skipped and counted,
  never truncated.
- The app stores the source path and cites Flipper-IRDB in the selected-remote
  and diagnostics screens.

## Curated JVC maps

These five maps keep their stronger evidence labels. They are grouped under the
JVC brand and are ordinary choices: JVC is not selected, promoted or tried
unless the owner picks it.

### 1. Classic JVC TV — `jvc_16bit_0x03`

- **Remote:** JVC RMT-JR01, plus additional TV functions from named LIRC JVC remotes.
- **Protocol:** JVC 16-bit, 37.9 kHz.
- **Custom codes:** `0x03` (base), `0x0F` (media/PC), `0x23` (teletext/colour).
- **Keys:** 58.
- **Volume Up test:** available.
- **Evidence:** raw Flipper-IRDB capture for 43 keys; LIRC-derived facts for 15 keys.

Raw-capture keys (custom `0x03`): Power, Sleep, Info, OK, Enter, Source, HDMI,
TV, Video, Volume ±, Mute, Channel ±, 0–9, Menu, Up/Down/Left/Right, Back (the
same captured code is labelled Exit by named LIRC remotes), Aspect.

Raw-capture keys (custom `0x0F`): Media, Rewind, Fast Forward, Play, Stop, Pause,
Audio, PC, Computer, Music, Dash.

LIRC-sourced extras (custom `0x03`): Subtitles/CC, Theatre Pro, Picture Mode,
Colour System, Sound System, Main/SAP, 100+, Return+, AV Status, Antenna/Cable.

LIRC-sourced extras (custom `0x23`): Teletext, Red, Green, Yellow, Blue.

### 2. JVC AV / media — `jvc_16bit_0x0f_media`

- **Protocol:** JVC 16-bit, 37.9 kHz, custom code `0x0F`.
- **Keys:** 11.
- **Volume Up test:** not available (no volume command).
- **Evidence:** raw RMT-JR01 capture.

Media, Rewind, Fast Forward, Play, Stop, Pause, Audio, PC, Computer, Music,
Dash. Useful when a TV/VCR responds to the `0x0F` aux set but its TV keys live
elsewhere. It is not a TV-volume remote and the app does not pretend otherwise.

### 3. JVC 4K TV — `jvc_rc5_4k`

- **Protocol:** Philips RC5, 36 kHz, system `0x01`.
- **Keys:** 14.
- **Volume Up test:** available.
- **Evidence:** Flipper-IRDB parsed capture titled “JVC 4K TV”.

Power, Mute, Volume ±, Channel ±, Up/Down/Left/Right, OK, Menu, Back, Home. No
digits are present in the capture, so none are offered.

### 4. JVC LT-49HW97U (2016) — `jvc_samsung32_49hw97u`

- **Protocol:** Samsung 32-bit, 38 kHz, address `0x0E`.
- **Keys:** 27.
- **Volume Up test:** available.
- **Evidence:** Flipper-IRDB capture of the model's RM-C3311 remote.

Power, Mute, Menu, Source, OK, navigation, Exit, Back, Volume ±, Channel ±,
Home, Browser and 0–9. The evidence is for this model/remote only.

### 5. JVC TV/VCR combo — `jvc_16bit_0x43_tvvcr`

- **Protocol:** JVC 16-bit, 37.9 kHz, custom code `0x43`.
- **Keys:** 24.
- **Volume Up test:** not available (no volume command).
- **Evidence:** LIRC remotes database at commit `e4a7580`, derived fact table
  only. Not recaptured for this project.

Power, Play, Pause, Stop, Rewind, Fast Forward, Record, Eject, Channel ±, 0–9,
OK, Exit, Info, TV/VCR. Source remotes: RM-C860 (JVC TV & VCR), RM-C795 and
PQ21953F/A (VCR HR-A637E/EH).

## Auto-Find: a numbered sweep the owner drives

U-Mote 2.2.0 removed the old silent JVC code walk. 2.5.5 brings back a sweep
that is explicit, numbered and owner-driven: **IR Auto-Find**.

- Nothing is transmitted until the owner opens Auto-Find and presses START,
  SEND NEXT, or the phone's VOLUME UP key. Every step is one harmless Volume Up
  burst; Power and Source are never sent, and the sweep stops when the app leaves
  the foreground.
- Each step is numbered (`#64`) and the number stays on screen, so the owner can
  say which one moved the volume. Steps are de-duplicated by the exact encoded
  Volume Up waveform, so fewer than a hundred numbers cover all 402 maps; confirming a number
  lists every map that sends that identical code (brand, model, key count).
- A remote is saved only after the owner confirms the number that worked. The
  sweep never saves a map on its own, and a transmitted burst is never treated as
  evidence that a TV understood it.
- Only maps that carry a sourced Volume Up command are numbered. Maps without it
  cannot be tested and are simply absent from the sweep.

See `IrAutoScan` and `IrAutoScanTest` for the ordering, de-duplication and
coverage rules.

## Regeneration and validation

`tools/build_universal_db.py` regenerates the catalogue from a checked-out
Flipper-IRDB tree. It validates address/command ranges per protocol, drops
duplicate key names within a remote, and prints totals and skip reasons. The JVM
suite then loads the packaged file and encodes every key; any pattern Android
would reject fails the build.
