# Engineering report — JVC Remote

**Current release:** v1.5.0 (version code 6)
**Physical TV status:** no handset or television is attached to this development environment. No profile is marked physically confirmed; every compatibility statement in this repository is limited to capture, database and unit-test evidence.

---

## v1.5.0 — more JVC remotes, per-key custom codes, honest universal setup

### Scope

Expand the app from three selectable captures to five JVC remote maps, make the classic remote substantially more capable, and expose the extra functions without pretending that a database entry is a physical test.

### Changes

1. **Per-key custom/address bytes.** The raw RMT-JR01 capture proves that one JVC handset mixes `0x03` TV keys with `0x0F` media/PC keys; the separately sourced LIRC teletext/colour keys use `0x23`. `IrProfile` now stores per-action address overrides and provenance, and `IrProtocols.encode(profile, action)` uses them. Previously the media keys were omitted because they did not share the TV address.
2. **Classic remote expanded from 30 to 58 actions.** Added the captured media transport, media select, audio, PC, computer, music and dash keys, plus LIRC-sourced Subtitles/CC, Theatre Pro, Picture Mode, Colour System, Sound System, Main/SAP, 100+, Return+, AV Status, Antenna/Cable, Teletext and the four colour keys.
3. **Two new JVC code sets.** `jvc_16bit_0x0f_media` exposes the captured `0x0F` AV/media keys as its own selectable map. `jvc_16bit_0x43_tvvcr` adds a LIRC-derived TV/VCR transport and tuner map. Neither contains a Volume Up command; both are excluded from automatic search by construction rather than by convention.
4. **REMOTES picker.** Lists selectable maps with evidence, key count, number of custom codes and whether a safe Volume Up test exists. Captured maps are listed first. Selecting a map persists it and offers a Volume Up test when the map has one.
5. **MORE KEYS sheet.** Lists the selected profile's mapped actions that have no dedicated pad button, with the address, command and provenance for each. It deliberately uses the IR path, including when Wi-Fi is linked, because these are IR-profile functions.
6. **Diagnostics and About.** Diagnostics now reports the selected map, capture/sourced key counts, custom codes, search eligibility, mode and last Android result. About summarises the evidence policy in-app.
7. **Transmitter serialisation.** `IrTransmitter.send()` is synchronized and inserts a 45 ms inter-frame gap, so rapid volume steps cannot interleave or merge into a single emitter burst.
8. **Volume-step ordering fix.** Relative volume changes now run sequentially on one worker instead of enqueueing nested tasks, removing a reordering/flooding path.

### Evidence model

New status: **`SOURCED_IMPLEMENTED_TESTED`** — command values come from a named third-party remote database (LIRC), the map and encoder are unit-tested, but the code was not independently recaptured for this project and no TV has been tested.

Automatic search remains limited to **`CAPTURED_IMPLEMENTED_TESTED`** maps with an explicit `vol_up` test. Search never sends Power; the code checks `safeSearchAction == "vol_up"`.

### Regression coverage

The JVM suite now contains **84 tests**. New coverage includes:

- every captured RMT-JR01 action, including its `0x0F` media keys, compared to the bundled raw capture;
- per-action address dispatch (`0x03` TV, `0x0F` media, `0x23` colour);
- every LIRC-derived extra compared to a small derived fact table that records the source models;
- the `0x0F`-only and `0x43`-only maps proved to have no invented Volume Up/Mute and excluded from search;
- unmapped actions rejected rather than guessed;
- every mapped action having non-blank provenance and in-range bytes;
- every mapped action having a human label and every extra key being reachable through MORE KEYS;
- all profiles producing patterns that pass Android's strict validation.

Passing tests and capture provenance still do not establish physical TV compatibility. See [COMPATIBILITY.md](COMPATIBILITY.md) for the outstanding checklist.

### Sources added

LIRC remotes database, `probonopd/lirc-remotes` at commit `e4a7580`, `remotes/jvc/`: RM-C241, RM-C360, RM-C422, RM-C462, RM-C475W, RM-C530, RM-C670, RM-C860, RM-C1100, RM-C1251G, RM-C795, PQ21953F, PQ21953A. No LIRC configuration files are redistributed; the test resources contain only derived action/address/command facts with the models and commit recorded.

---

## v1.4.0 — critical IR repair (history)

**Release:** v1.4.0 (version code 5). The suite at that time contained 69 JUnit tests. Physical TV testing remained outstanding.

### Defects addressed

1. **JVC repeat framing was wrong.** Prior code emitted two complete header-led frames and a fixed 20,500 µs space. The corrected `JvcProtocol` follows JVC's published 16-bit word framing: first word has header, custom-code then data-code bytes and final mark; second word repeats those 16 bits without a header; gap depends on the one-bit count across both bytes.
2. **JVC command-map families were conflated.** Four JVC custom-code profiles had copied the `0x03` table. They were removed from the app database and automatic search because no independent safe-test map was established. `0x1C` is not assumed to mean Mute for `0x0F`.
3. **Pattern validation used the wrong length limit.** It enforces Android's strict `<2,000,000 µs` requirement and rejects malformed/non-positive patterns, without rewriting or clipping data.
4. **Carrier retuning was too permissive.** JVC output uses the documented 37.9 kHz nominal carrier and allows only a supported nearest carrier within JVC's ±400 Hz tolerance. Other protocols require exact reported support absent a documented tolerance.
5. **Evidence language overstated compatibility.** Profile labels, README, compatibility matrix, protocol note, engineering report, audit, and site now distinguish sourced remote captures, app/unit-test coverage, physical TV confirmation, and unsupported/unverified profiles. A capture is not presented as successful app-to-TV operation.

### Evidence and regression design at v1.4.0

- Official protocol reference: JVC [RemoteCodes.pdf](https://support.jvc.com/consumer/support/documents/RemoteCodes.pdf).
- Independent regression source: Flipper-IRDB [JVC RMT-JR01 raw capture](https://github.com/Lucaslhm/Flipper-IRDB/blob/main/TVs/JVC/JVC_RMT-JR01.ir), CC0. The captured Vol_up waveform has 38 kHz carrier, command/data byte `0x1E`, custom code `0x03`, and a 22,529 µs word space. The implemented formula yields 22,683 µs; the 154 µs difference falls within the published ±2 ms tolerance. The fixture is parsed independently of the encoder.
- Command maps for RMT-JR01, the captured JVC 4K RC5 remote, and the exact LT-49HW97U/RM-C3311 Samsung32 remote are each compared against separate bundled test fixtures. No command map is shared between JVC custom-code profiles.

### Retained functionality / offline behavior

IR remains the primary path and does not use Wi-Fi, account setup, IP configuration, or TV discovery. The existing Android TV Remote v2 and Vestel DIAL network paths remain available as separate optional control paths. No claim is made that network functionality was physically revalidated during the IR work.

### Physical acceptance still required

Use a POCO F7 with its actual Consumer IR hardware and JVC televisions from different model families. With Wi-Fi off, record handset/app/APK, exact TV model and region, original remote model, selected profile and supported carrier range. Test Power cautiously from a known state, then Volume Up/Down, Mute, Channel Up/Down, Source, navigation, OK, Back, Menu and number entry. Record Pass/Fail/Ambiguous per key. Only observed responses on a named TV can establish physical compatibility.
