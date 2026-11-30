# Compatibility and evidence

## Evidence categories

- **Captured:** an original remote's protocol/signal was captured on real hardware. This proves the capture's waveform, not that this app controls a TV.
- **Implemented + unit-tested:** this app encodes the sourced command and regression tests pass. This still does not prove a television received or understood it.
- **Physically verified:** a named tester observed the named television respond, with model, region, remote, handset, app version, profile, and per-key results recorded. **There are currently no entries in this category.**
- **Unsupported / unverified:** no independent command evidence is available, or required IR hardware is absent. Such commands/families are not offered as known-compatible.

IR is unidirectional. A successful Android `transmit()` call is not a receiver acknowledgement.

## Current supported evidence

| Profile / device | Exact evidence scope | State in this app | Physical TV record |
|---|---|---|---|
| `jvc_16bit_0x03` | Raw JVC RMT-JR01 remote capture; mapped signal names/codes are compared in tests to the capture. JVC frame timing is implemented from the JVC specification. | Captured; encoder, command map and safe search are unit-tested. Not a model-wide compatibility claim. | None |
| `jvc_rc5_4k` | Flipper-IRDB capture titled “JVC 4K TV”, RC5 system 1; only captured actions appear. | Captured; encoder, map and safe Volume Up search are unit-tested. “4K” capture label does not mean all JVC 4K sets. | None |
| `jvc_samsung32_49hw97u` | RM-C3311 remote capture for JVC LT-49HW97U (2016), Samsung32 address `0x0E`; only captured actions appear. | Captured; encoder, map and safe Volume Up search are unit-tested. | None |
| Other JVC 16-bit custom codes, including `0x0F`, `0x01`, `0x02`, `0x04` | No independently evidenced safe test mapping is bundled for these profiles. JVC's command tables vary by family. | Not included in profile database or automatic search. | Unsupported/unverified |
| Android device without consumer IR transmitter | Android exposes a transmitter only on devices with compatible hardware. | IR reports unavailable; no Wi-Fi fallback is presented as IR. | Not applicable |

The JVC `0x03` map is specific to the captured remote. It is **not** copied to other custom-code families. JVC's source document shows why: in its `0x0F` table `0x1C` is Digital Channel, while the independently captured `0x03` remote uses `0x1C` for Mute. No `0x0F` Volume Up code is established here, so that family is intentionally excluded from discovery.

## Automatic setup safety

- Setup and profile search use only an explicitly sourced **Volume Up** command.
- The search candidates are limited to the three capture-backed profiles above.
- Search never sends Power, Source, or any inferred command.
- A profile is saved only after the user explicitly confirms a visible TV response.
- An unsupported action is disabled. No button is populated by copying a different profile's table.

## Physical test checklist

Use a POCO F7 with its Consumer IR capability detected and physical JVC televisions from different model families. Record handset/OS/app APK versions, TV exact model/region, original remote model, selected profile and carrier range. With network connectivity off, explicitly test and record Power (with its starting state), Volume Up/Down, Mute, Channel Up/Down, Source, navigation, OK, Back, Menu and each number key. Repeat each relevant command enough to distinguish an intermittent transmission from a stable match. Record `Pass`, `Fail` or `Ambiguous` per key. The TV must visibly respond; app logs and passing unit tests do not qualify as physical verification.
