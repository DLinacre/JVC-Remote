# IR protocols implemented in v1.3.0

All profiles are implemented in `app/src/main/java/com/jvc/remote/ir/`.
Nothing here is invented: timings and code bytes come from hardware
captures (Flipper-IRDB, CC0) or JVC's published remote-code documentation.
No irdb runtime data is redistributed in this app.

## 1) JVC 16-bit classic (profile family `jvc_16bit_*`)

Measured from a raw capture of a real JVC RMT-JR01 remote
(Flipper-IRDB, `TVs/JVC/JVC_RMT-JR01.ir`, CC0):

| Element | Value |
|---|---|
| Carrier | 38 kHz (duty ≈ 1/3) |
| Header mark / space | 8500 / 4240 µs |
| Bit mark | 527 µs (all cells) |
| "0" space / "1" space | 525 µs / 1591 µs |
| Frame layout | address byte (custom code) then OBC — **LSB first** |
| Frame trailer | one 527 µs mark |
| Repeat | the original remote sends the frame twice, separated by a ~20.5 ms gap; the encoder does the same |

Custom code families from JVC's published remote-code document:
- `0x03` — main family. **Hardware-captured** (this capture). Default profile.
- `0x0F` — digital-era family. **Unverified** — present in JVC's document;
  OBC assumed identical to `0x03`; never captured; code-search only.
- `0x01`, `0x02`, `0x04` — legacy families. **Unverified** for the same reason.

Mapped commands for `0x03` (hex → decimal):

| Action | OBC | Action | OBC |
|---|---|---|---|
| Power | 0x17 (23) | Menu | 0x7A (122) |
| Sleep | 0x03 (3) | Cursor Right | 0x5A (90) |
| Display/Info | 0x04 (4) | Cursor Left | 0x5B (91) |
| OK/Enter | 0x0A (10) | Cursor Down | 0x7B (123) |
| TV/Video (Source) | 0x13 (19) | Cursor Up | 0x7C (124) |
| HDMI (Digital in) | 0x15 (21) | Back/Return/Exit | 0xE6 (230) |
| TV (Tuner) | 0x10 (16) | Volume Up | 0x1E (30) |
| Video1 | 0x11 (17) | Volume Down | 0x1F (31) |
| 0 … 9 | 0x20–0x29 (32–41) | Mute | 0x1C (28) |
| Ch Up | 0x19 (25) | Ch Down | 0x18 (24) |

Cross-check: irdb/probonopd CSVs list the same OBCs for device 0x03
(POWER 23, MUTE 28, VOL 30/31, CH 25/24, MENU 122, ENTER 10, …). Two
inconsistencies were found in the wild and resolved in favour of the
hardware capture: (a) some community tables list custom code `0x03` OK as
`5` — the capture and JVC's document both give `0x0A`; (b) at least one
community CSV swaps VOL+/VOL- — the capture is unambiguous (`30` = vol+).

Not mapped (no credible source): HOME, EPG, colour keys, media transport,
LAST-channel. These keys are visibly disabled on the IR path.

## 2) Philips RC5 (profile `jvc_rc5_4k`)

From `TVs/JVC/JVC_4KTV.ir` (CC0) — JVC 4K TV set, system `0x01`:

| Element | Value |
|---|---|
| Carrier | 36 kHz |
| Frame | 14 bits — start 1, start 1, toggle 0, then 5 system bits (MSB first), then 6 command bits (MSB first) |
| Encoding | Manchester — logical 1 = mark,space ; logical 0 = space,mark ; half-bit 889 µs |
| Toggle bit | Fixed at 0 (single-press semantics; held-key toggle behaviour is not emulated) |

Mapped commands (from the capture): Power `0x0C`, Mute `0x0D`, Vol+ `0x10`,
Vol− `0x11`, Ch+ `0x20`, Ch− `0x21`, Up `0x14`, Down `0x13`, Left `0x15`,
Right `0x16`, OK `0x35`, Menu `0x30`, Back `0x0A`, Home `0x2E`.
No digit keys are mapped (none exist in this capture).

## 3) Samsung 32-bit (profile `jvc_samsung32_49hw97u`)

From `TVs/JVC/JVC_LT-49HW97U.ir` (CC0) — JVC LT-49HW97U (UK, 2016), remote
RM-C3311, address `0x0E`:

| Element | Value |
|---|---|
| Carrier | 38 kHz |
| Leader | 4500 / 4500 µs |
| Frame | address, ¬address, command, ¬command — each LSB first |
| Bit cell | 560 µs mark; "1" = 1680 µs space; "0" = 560 µs space |
| Trailer | one 560 µs mark |
| Repeat | sent twice with a ~20.5 ms gap (as captured) |

Mapped: Power `0x0C`, Mute `0x0D`, Menu `0x11`, Source `0x0F`, OK `0x46`,
Up `0x42`, Down `0x43`, Left `0x44`, Right `0x45`, Exit `0xB5`, Back `0xBB`,
Vol+ `0x14`, Vol− `0x15`, Ch+ `0x12`, Ch− `0x13`, Home `0x78`,
Browser `0x53`, digits `0x00`–`0x09`.

## Verification status model

Every profile exposes one of:

- **VERIFIED_HARDWARE** — the protocol data comes from a raw capture of a
  real remote of that exact hardware (Flipper-IRDB). This attests to the
  *data*, not to this app's on-device behaviour on your particular phone.
- **OFFICIAL_DOC** — from JVC's published remote-code documentation.
- **COMMUNITY_VERIFIED** — independent community tables agree.
- **UNVERIFIED** — plausible family, never captured, offered only inside
  the code search. Never a direct pick. Never described as "confirmed".

None of the above means the app has talked to a physical TV — this build
has not been run against a physical television (no TV is available in the
build environment). What is certain is what Android reports (see
DIAGNOSTICS), and what the captures show.
