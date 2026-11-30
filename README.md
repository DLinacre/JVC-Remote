# JVC Remote

Android remote with local infrared as the primary path and the existing Android TV Remote v2 and Vestel DIAL network paths retained as optional alternatives.

**Infrared requires a phone with an Android consumer IR transmitter.** When that hardware is available, IR works without Wi-Fi, a router, account, TV pairing, IP address, or TV network connection. A browser or phone without an IR transmitter cannot send IR.

## Download

- [Latest GitHub release and APK](https://github.com/DLinacre/JVC-Remote/releases/latest)
- [Raw APK fallback](https://raw.githubusercontent.com/DLinacre/JVC-Remote/main/apk/JVC-Remote.apk)
- [Source on GitHub](https://github.com/DLinacre/JVC-Remote)

Only install an APK whose version matches [`apk/version.json`](apk/version.json). The release APK must be attached to the release; the raw APK is a fallback, not evidence of TV compatibility.

## Compatibility — evidence, not a brand-wide promise

A captured remote signal, a passing unit test, and a television that has physically responded are three different claims. **No physical-TV test has been recorded for this release.** The profiles below identify exact capture families; they do not assert that every JVC television uses them.

| Profile | Evidence and scope | Physical TV result |
|---|---|---|
| `jvc_16bit_0x03` | JVC RMT-JR01 remote capture; all included action mappings are compared to that capture. JVC protocol timing follows the published JVC specification. | Not tested/confirmed |
| `jvc_rc5_4k` | Flipper-IRDB capture labeled “JVC 4K TV,” RC5 system `0x01`. It does not establish compatibility with all JVC 4K models. | Not tested/confirmed |
| `jvc_samsung32_49hw97u` | Captured RM-C3311 remote for the specific JVC LT-49HW97U (2016). | Not tested/confirmed |
| Other JVC custom-code families, including `0x0F` | No independent safe test-command map is included. Not in automatic search. | Unsupported/unverified |
| Phone without consumer IR hardware | Cannot use the IR path. | IR unavailable; optional network paths may still work |

The JVC command tables differ by custom-code family. For example, JVC's documentation assigns command `0x1C` a different meaning in the `0x0F` table than Mute in the captured `0x03` family. This app therefore does **not** clone the `0x03` map into other JVC families.

See [the compatibility matrix](docs/COMPATIBILITY.md) for evidence states and the required POCO F7/physical-TV checklist.

## First use: IR, with an observed Yes/No check

1. Launch the app. It checks Android's consumer-IR service, emitter, and supported carrier ranges. No Wi-Fi or TV discovery is attempted for IR.
2. When the profile has not been confirmed, the app sends one harmless **Volume Up** test from the best-supported captured profile and asks whether the TV's volume indicator changed.
3. Choose **Yes** only if you saw the TV respond. Only then is that profile saved. **No** opens a short search that sends Volume Up only across independently sourced profiles. It never sends Power during search.
4. A saved profile is retained for later launches. Unsupported buttons remain disabled; absent command codes are not guessed.

Infrared is one-way. Android can report that it transmitted a pattern, but cannot tell whether the TV understood it. The user must confirm visible behavior. A **Power** test can toggle the set, so keep power out of automatic discovery and test it manually only when the TV state is known.

## Included controls

The UI offers Power, volume, mute, channels, digits, source, navigation and other remote keys where the selected profile has an independently sourced mapping. For each profile, unmapped actions are disabled. The JVC RMT-JR01 capture has codes for its named signals; the RC5 and Samsung32 profiles expose only commands present in their respective captures. This does not establish that every TV implements the same UI functions.

## Optional network control

The existing Android TV Remote v2 (TLS pairing) and Vestel DIAL/Wi-Fi paths remain in the app. Those paths require their respective network connectivity and setup; **the IR path does not**. Using Wi-Fi is not required to configure or transmit IR.

## Build and tests

```bash
gradle :app:testDebugUnitTest
gradle :app:assembleDebug
```

CI runs the JVM regression suite before assembling the APK. Tests cover JVC 69-segment word framing, gap calculation and captured-signal regression; independent command-map fixtures; RC5 and Samsung32 encoders; pattern and carrier validation; database/search safety; and action dispatch. Unit tests and capture provenance do **not** count as physical TV compatibility testing.

## Source and evidence

- JVC, [Infrared Remote Control Code / Physical Specification](https://support.jvc.com/consumer/support/documents/RemoteCodes.pdf): 37.9 kHz ±0.4 kHz carrier; pulse/header timing and word-gap formula.
- Flipper-IRDB, CC0: [JVC RMT-JR01](https://github.com/Lucaslhm/Flipper-IRDB/blob/main/TVs/JVC/JVC_RMT-JR01.ir), [JVC 4K TV](https://github.com/Lucaslhm/Flipper-IRDB/blob/main/TVs/JVC/JVC_4KTV.ir), [JVC LT-49HW97U](https://github.com/Lucaslhm/Flipper-IRDB/blob/main/TVs/JVC/JVC_LT-49HW97U.ir). The first capture is also retained as a unit-test fixture for an independent Volume Up regression check.
- Android, [`ConsumerIrManager`](https://developer.android.com/reference/android/hardware/ConsumerIrManager): IR availability, carrier ranges and transmission limits.

## Physical test checklist (not yet completed)

Before claiming a profile works on a television, record the exact handset (including POCO F7 where available), TV model and region, original remote model, selected profile, app/APK version, carrier report, and observed result for each key. With Wi-Fi disabled, test Power carefully (only after confirming current TV state), Volume Up/Down, Mute, Channel Up/Down, Source, navigation, OK, Back, Menu and each number key. Repeat with JVC TVs from different model families. Report pass/fail/ambiguous per key; do not generalize one television's result to a family without evidence.
