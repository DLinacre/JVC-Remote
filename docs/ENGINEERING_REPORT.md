# Engineering report — JVC Remote critical IR repair

**Release:** v1.4.0 (version code 5)
**CI:** [run 46532184054](https://github.com/DLinacre/JVC-Remote/actions/runs/46532184054) succeeded on commit `eb3ef042eab86ddf339021806dc32caab5dacf7f`; unit-test and APK-build jobs passed. The suite contains 69 JUnit tests.
**APK:** CI-built `apk/JVC-Remote.apk` is checked in on the work branch; its checksum is available from the artifact currently checked out.
**Scope:** correct JVC 16-bit protocol, remove copied JVC command maps, harden Android IR validation/carrier matching, update compatibility claims, retain Android TV Remote v2 and Vestel DIAL.
**Physical TV status:** no handset or television was available in this development environment; no profile is marked physically confirmed.

## Defects addressed

1. **JVC repeat framing was wrong.** Prior code emitted two complete header-led frames and a fixed 20,500 µs space. The corrected `JvcProtocol` follows JVC's published 16-bit word framing: first word has header, custom-code then data-code bytes and final mark; second word repeats those 16 bits without a header; gap depends on the one-bit count across both bytes.
2. **JVC command-map families were conflated.** Four JVC custom-code profiles had copied the `0x03` table. They have been removed from the app database and automatic search because no independent safe-test map was established. `0x1C` is not assumed to mean Mute for `0x0F`.
3. **Pattern validation used the wrong length limit.** It now enforces Android's strict `<2,000,000 µs` requirement and rejects malformed/non-positive patterns, without rewriting or clipping data.
4. **Carrier retuning was too permissive.** JVC output uses the documented 37.9 kHz nominal carrier and allows only a supported nearest carrier within JVC's ±400 Hz tolerance. Other protocols require exact reported support absent a documented tolerance.
5. **Evidence language overstated compatibility.** Profile labels, README, compatibility matrix, protocol note, engineering report, audit, and site now distinguish sourced remote captures, app/unit-test coverage, physical TV confirmation, and unsupported/unverified profiles. A capture is not presented as successful app-to-TV operation.

## Evidence and regression design

- Official protocol reference: JVC [RemoteCodes.pdf](https://support.jvc.com/consumer/support/documents/RemoteCodes.pdf).
- Independent regression source: Flipper-IRDB [JVC RMT-JR01 raw capture](https://github.com/Lucaslhm/Flipper-IRDB/blob/main/TVs/JVC/JVC_RMT-JR01.ir), CC0. The captured Vol_up waveform has 38 kHz carrier, command/data byte `0x1E`, custom code `0x03`, and a 22,529 µs word space. The implemented formula yields 22,683 µs; the 154 µs difference falls within the published ±2 ms tolerance. The fixture is parsed independently of the encoder.
- Command maps for RMT-JR01, the captured JVC 4K RC5 remote, and the exact LT-49HW97U/RM-C3311 Samsung32 remote are each compared against separate bundled test fixtures. No command map is shared between JVC custom-code profiles.

## Scope and evidence categories

- **Captured:** an original remote/protocol signal exists in a cited Flipper-IRDB source.
- **Implemented + unit-tested:** code and mapping are covered by local regression tests. It does not imply a TV responded.
- **Physically verified:** exact TV model/region, remote model, handset, app version and observed per-key results are recorded. None currently exist.
- **Unsupported/unverified:** mapping/source evidence is missing or too weak; no automatic search candidate is created.

Only three independently captured profiles remain. Their names are restricted to the source evidence; “JVC 4K” capture does not mean every 4K model, and LT-49HW97U capture does not mean all Vestel/JVC televisions. Automatic profile search uses explicitly sourced Volume Up only and cannot send Power.

## Validation coverage

- JVC pattern shape: 69 timings; first header only; one calculated word-space; second word has no header; data first/custom second, LSB-first; command and address ones both count in the gap.
- JVC formula values, official timing/carrier tolerances, capture-derived command bytes and observed gap, repeat equality, and invalid frame/timing rejection.
- RC5 and Samsung32 encoders, all mapped actions against their source captures, profile-to-encoder dispatch, and disabled/unmapped action behavior.
- Android pattern validation for null, empty, short, non-positive, under-two-second, exactly-two-second, and over-limit waveforms; no silent timing normalization.
- Search candidate safety and unsupported profile removal; carrier range/tolerance handling.

The test count and APK build status are reported by CI and must be recorded after its latest run. A passing JVM suite or APK build is not physical-TV testing.

## Retained functionality / offline behavior

IR remains the primary path and does not use Wi-Fi, account setup, IP configuration, or TV discovery. The existing Android TV Remote v2 and Vestel DIAL network paths remain available as separate optional control paths. No claim is made that network functionality was physically revalidated during this IR repair.

## Physical acceptance still required

Use a POCO F7 with its actual Consumer IR hardware and JVC televisions from different model families. With Wi-Fi off, record handset/app/APK, exact TV model and region, original remote model, selected profile and supported carrier range. Test Power cautiously from a known state, then Volume Up/Down, Mute, Channel Up/Down, Source, navigation, OK, Back, Menu and number entry. Record Pass/Fail/Ambiguous per key. Only observed responses on a named TV can establish physical compatibility.
