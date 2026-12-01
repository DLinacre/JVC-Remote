# Compatibility and evidence

## Evidence categories

- **Captured:** an original remote's protocol/signal was captured on real hardware. This proves the capture's waveform, not that this app controls a TV.
- **Database-sourced:** a command is taken from a named third-party remote database (LIRC) with the specific remote model recorded. It is a source claim, not a capture made for this project.
- **Implemented + unit-tested:** this app encodes the sourced command and regression tests pass. This still does not prove a television received or understood it.
- **Physically verified:** a named tester observed the named television respond, with model, region, remote, handset, app version, profile, and per-key results recorded. **There are currently no entries in this category.**
- **Unsupported / unverified:** no independent command evidence is available, or required IR hardware is absent. Such commands/families are not offered as known-compatible.

IR is unidirectional. A successful Android `transmit()` call is not a receiver acknowledgement.

## Current supported evidence

| Profile / device | Exact evidence scope | State in this app | Physical TV record |
|---|---|---|---|
| `jvc_16bit_0x03` — classic JVC TV | Raw [JVC RMT-JR01 capture](https://github.com/Lucaslhm/Flipper-IRDB/blob/main/TVs/JVC/JVC_RMT-JR01.ir): 32 TV keys on custom code `0x03` plus 11 media/PC keys on `0x0F`. Additional TV keys are derived from named LIRC remotes: RM-C241, RM-C360, RM-C422, RM-C462, RM-C475W, RM-C530, RM-C670, RM-C860, RM-C1100, RM-C1251G, RM-C795. Teletext/colour keys use custom code `0x23` in those LIRC remotes. Each key carries its own address and provenance. | 58 mapped actions. Captured and LIRC-sourced keys are unit-tested against the capture and a derived fact table. Safe-search eligible. Not a model-wide compatibility claim. | None |
| `jvc_16bit_0x0f_media` — JVC AV/media | The same raw RMT-JR01 capture, restricted to its `0x0F` code set: media select, rewind, fast forward, play, stop, pause, audio, PC, computer, music, dash. | Captured; encoder and map unit-tested. No volume command, so not searchable. | None |
| `jvc_16bit_0x43_tvvcr` — JVC TV/VCR combo | LIRC `0x43` transport/tuner facts from RM-C860 (JVC TV & VCR), RM-C795 and PQ21953F/A (VCR HR-A637E/EH), commit `e4a7580`. | Sourced; map compared to a derived fact table. Not recaptured here. No volume command, so not searchable. | None |
| `jvc_rc5_4k` — JVC 4K TV | Flipper-IRDB capture titled “JVC 4K TV”, RC5 system `0x01`; only captured actions appear. | Captured; encoder, map and safe Volume Up search unit-tested. “4K” capture label does not mean all JVC 4K sets. | None |
| `jvc_samsung32_49hw97u` — LT-49HW97U | RM-C3311 remote capture for JVC LT-49HW97U (2016), Samsung32 address `0x0E`; only captured actions appear. | Captured; encoder, map and safe Volume Up search unit-tested. | None |
| Other JVC 16-bit custom codes, including `0x01`, `0x02`, `0x04` | No independently evidenced safe test mapping is bundled for these profiles. JVC's command tables vary by family. | Not included in the profile database or automatic search. | Unsupported/unverified |
| Android device without consumer IR transmitter | Android exposes a transmitter only on devices with compatible hardware. | IR reports unavailable; no Wi-Fi fallback is presented as IR. | Not applicable |

## Multi-code remotes are represented honestly

The RMT-JR01 capture is not one code family. Its `Vol_up`, `Power`, navigation and digits use custom code `0x03`; its `Rewind`, `Play`, `Pause`, `Stop`, `Fastforward`, `Media`, `Audio`, `PC`, `Computer`, `Music` and `_d_` signals use `0x0F`; and JVC teletext/colour keys in the LIRC remotes use `0x23`. The app stores a per-key address override and transmits each key with the code recorded for it. This is why the classic profile shows **3 custom codes** in the REMOTES picker and DIAGNOSTICS.

It also means the `0x0F`-only and `0x43`-only profiles must not borrow the `0x03` volume table. They do not: those profiles have no Volume Up command, are marked accordingly, and are excluded from automatic search.

The JVC `0x03` map is **not** copied to other custom-code families. JVC's source document shows why: in its `0x0F` table `0x1C` is Digital Channel, while the independently captured `0x03` remote uses `0x1C` for Mute. No `0x0F` Volume Up code is established here.

## Automatic setup safety

- Setup and profile search use only an explicitly sourced **Volume Up** command.
- The search candidates are limited to the three captured profiles that contain Volume Up: classic `0x03`, RC5 4K and Samsung32 LT-49HW97U.
- Search never sends Power, Source, or any inferred command. The code enforces `safeSearchAction == "vol_up"`.
- LIRC-sourced profiles are selectable from REMOTES but are never auto-probed.
- A profile is saved only after the user explicitly confirms a visible TV response.
- An unsupported action is disabled. No button is populated by copying a different profile's table.
- MORE KEYS is an explicit IR sheet; it uses the IR path even when Wi-Fi is linked, because those keys belong to the IR profile.

## Physical test checklist

Use a POCO F7 with its Consumer IR capability detected and physical JVC televisions from different model families. Record handset/OS/app APK versions, TV exact model/region, original remote model, selected profile and carrier range. With network connectivity off, explicitly test and record Power (with its starting state), Volume Up/Down, Mute, Channel Up/Down, Source, navigation, OK, Back, Menu and each number key. Repeat each relevant command enough to distinguish an intermittent transmission from a stable match. Record `Pass`, `Fail` or `Ambiguous` per key. The TV must visibly respond; app logs and passing unit tests do not qualify as physical verification.
