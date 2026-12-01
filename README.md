# JVC Remote

An open Android remote built around **JVC**, with local infrared as the primary path and the existing Android TV Remote v2 and Vestel DIAL network paths retained as optional alternatives.

**Infrared requires a phone with an Android consumer IR transmitter.** When that hardware is available, IR works without Wi-Fi, a router, account, TV pairing, IP address, or TV network connection. A browser or phone without an IR transmitter cannot send IR.

## Download

- [Latest GitHub release and APK](https://github.com/DLinacre/JVC-Remote/releases/latest)
- [Raw APK fallback](https://raw.githubusercontent.com/DLinacre/JVC-Remote/main/apk/JVC-Remote.apk)
- [Source on GitHub](https://github.com/DLinacre/JVC-Remote)

Only install an APK whose version matches [`apk/version.json`](apk/version.json). The release APK must be attached to the release; the raw APK is a fallback, not evidence of TV compatibility.

## What is new in 1.5.0

- **Five selectable JVC remote maps**, up from three, including two additional, genuinely different JVC 16-bit code sets.
- **REMOTES picker**: choose the JVC handset/code set by model, with its evidence and key count shown before you commit.
- **MORE KEYS**: a profile-driven sheet for captured keys that have no dedicated button — inputs, picture modes, transport, audio, PC, music, teletext and more.
- **Per-key custom codes**: the raw RMT-JR01 capture proves one handset mixes custom code `0x03` for TV keys with `0x0F` for its media/PC keys; named LIRC remotes add teletext/colour keys on `0x23`. The app transmits each key with the custom code recorded for that key instead of one guessed family address.
- **Expanded classic remote**: 58 mapped actions, including the captured media transport and aspect key, plus LIRC-sourced picture, sound and teletext functions.
- **Safe test and search refinements**: Volume Up remains the only test command, Power is never used for discovery, and the transmitter serialises frames with a small inter-frame gap.

## Compatibility — evidence, not a brand-wide promise

A captured remote signal, a sourced database entry, a passing unit test, and a television that has physically responded are four different claims. **No physical-TV test has been recorded for this release.** The profiles below identify exact capture/database families; they do not assert that every JVC television uses them.

| Profile | Evidence and scope | Searchable | Physical TV |
|---|---|---|---|
| `jvc_16bit_0x03` — classic JVC TV | Raw RMT-JR01 capture: 32 `0x03` TV keys and 11 `0x0F` media/PC keys are compared to that capture. Additional TV functions, including teletext/colour keys on `0x23`, come from named LIRC JVC remotes (RM-C241/C360/C422/C462/C475W/C530/C670/C860/C1100/C1251G/C795) and are labelled per key. | Yes — Volume Up | Not tested/confirmed |
| `jvc_16bit_0x0f_media` — JVC AV/media | The same raw RMT-JR01 capture's `0x0F` code set: transport, media select, audio, PC, computer, music and dash. No volume key. | No | Not tested/confirmed |
| `jvc_16bit_0x43_tvvcr` — JVC TV/VCR combo | LIRC-derived `0x43` transport/tuner map (RM-C860, RM-C795, PQ21953F/A). Not recaptured for this project. No TV volume key. | No | Not tested/confirmed |
| `jvc_rc5_4k` — JVC 4K TV | Flipper-IRDB capture labelled “JVC 4K TV”, RC5 system `0x01`. It does not establish compatibility with all JVC 4K models. | Yes — Volume Up | Not tested/confirmed |
| `jvc_samsung32_49hw97u` — LT-49HW97U | Captured RM-C3311 remote for the specific JVC LT-49HW97U (2016). | Yes — Volume Up | Not tested/confirmed |
| Other JVC custom-code families | No independently sourced safe map is bundled. | No | Unsupported/unverified |
| Phone without consumer IR hardware | Cannot use the IR path. | — | IR unavailable; optional network paths may still work |

**Automatic setup/search is deliberately narrower than the profile list:** only the three independently captured maps that contain a sourced Volume Up command are searched. LIRC-derived maps are selectable but are never auto-probed.

The JVC command tables differ by custom-code family. For example, JVC's documentation assigns command `0x1C` a different meaning in the `0x0F` table than Mute in the captured `0x03` family. This app therefore does **not** clone the `0x03` map into other JVC families.

See [the compatibility matrix](docs/COMPATIBILITY.md), [the remote catalogue](docs/REMOTES.md), [protocol provenance](docs/IR_PROTOCOLS.md) and the [changelog](CHANGELOG.md).

## First use: IR, with an observed Yes/No check

1. Launch the app. It checks Android's consumer-IR service, emitter, and supported carrier ranges. No Wi-Fi or TV discovery is attempted for IR.
2. When the profile has not been confirmed, the app offers one harmless **Volume Up** test from the selected capture-backed profile and asks whether the TV's volume indicator changed.
3. Choose **Yes** only if you saw the TV respond. Only then is that profile saved. **No** opens a short search that sends Volume Up only across the three captured code sets. It never sends Power during search.
4. Tap **REMOTES** at any time to pick a different JVC code set, then **TEST VOL +** to check it. A saved profile is retained for later launches. Unsupported buttons remain disabled; absent command codes are not guessed.

Infrared is one-way. Android can report that it transmitted a pattern, but cannot tell whether the TV understood it. The user must confirm visible behavior. A **Power** test can toggle the set, so keep power out of automatic discovery and test it manually only when the TV state is known.

## Included controls

The main pad covers Power, volume, mute, channels, digits, source, navigation, media transport, colour keys and other common JVC keys where the selected profile has a sourced mapping. **MORE KEYS** exposes the rest of the profile — for the classic remote that includes HDMI/TV/Video inputs, aspect ratio, sleep, picture mode, colour system, sound system, theatre mode, main/SAP, 100+, return+, AV status, teletext, play, pause, media select, audio, PC, computer, music and dash.

For each profile, unmapped actions are disabled. The classic `0x03` profile's TV and media keys come from the raw RMT-JR01 capture; its extra TV functions are individually labelled with the LIRC remotes that supplied them. The RC5 and Samsung32 profiles expose only commands present in their respective captures. This does not establish that every TV implements the same UI functions.

## Optional network control

The existing Android TV Remote v2 (TLS pairing) and Vestel DIAL/Wi-Fi paths remain in the app. Those paths require their respective network connectivity and setup; **the IR path does not**. Using Wi-Fi is not required to configure or transmit IR.

## Build and tests

```bash
gradle :app:testDebugUnitTest
gradle :app:assembleDebug
```

CI runs the JVM regression suite before assembling the APK. The suite currently contains 84 JUnit tests covering JVC 69-segment word framing, gap calculation and captured-signal regression; multi-code per-key addressing; independent command maps and derived LIRC fact tables; RC5 and Samsung32 encoders; pattern and carrier validation; database/search safety; and action-label coverage. Unit tests, captures and database facts do **not** count as physical TV compatibility testing.

## Source and evidence

- JVC, [Infrared Remote Control Code / Physical Specification](https://support.jvc.com/consumer/support/documents/RemoteCodes.pdf): 37.9 kHz ±0.4 kHz carrier; pulse/header timing and word-gap formula.
- Flipper-IRDB, CC0: [JVC RMT-JR01](https://github.com/Lucaslhm/Flipper-IRDB/blob/main/TVs/JVC/JVC_RMT-JR01.ir), [JVC 4K TV](https://github.com/Lucaslhm/Flipper-IRDB/blob/main/TVs/JVC/JVC_4KTV.ir), [JVC LT-49HW97U](https://github.com/Lucaslhm/Flipper-IRDB/blob/main/TVs/JVC/JVC_LT-49HW97U.ir). The first capture is also retained as a unit-test fixture for an independent Volume Up regression check.
- LIRC remotes database, `probonopd/lirc-remotes` at commit `e4a7580`, [`remotes/jvc/`](https://github.com/probonopd/lirc-remotes/tree/master/remotes/jvc): named JVC television and TV/VCR remotes used only for the additional command facts listed in [REMOTES.md](docs/REMOTES.md). No LIRC configuration files are redistributed.
- Android, [`ConsumerIrManager`](https://developer.android.com/reference/android/hardware/ConsumerIrManager): IR availability, carrier ranges and transmission limits.

## Physical test checklist (not yet completed)

Before claiming a profile works on a television, record the exact handset (including POCO F7 where available), TV model and region, original remote model, selected profile, app/APK version, carrier report, and observed result for each key. With Wi-Fi disabled, test Power carefully (only after confirming current TV state), Volume Up/Down, Mute, Channel Up/Down, Source, navigation, OK, Back, Menu and each number key. Repeat with JVC TVs from different model families. Report pass/fail/ambiguous per key; do not generalize one television's result to a family without evidence.
