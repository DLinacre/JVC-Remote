# Critical IR audit and corrections

**Audit status:** this document records the v1.4.0 critical repair and the v1.5.0 JVC additions. The v2.0.0 universal catalogue and encoder port are recorded in [ENGINEERING_REPORT.md](ENGINEERING_REPORT.md), [IR_PROTOCOLS.md](IR_PROTOCOLS.md) and [REMOTES.md](REMOTES.md). Physical TV testing remains outstanding; no real-TV result is claimed.

**v2.0.0 audit addition:** the universal catalogue is generated from a pinned
Flipper-IRDB commit, validates every protocol field, and every retained key is
encoded during tests. This widens *coverage*, not the evidence tier. Community
maps are selectable but excluded from automatic search, and no physical
verification is claimed for any brand.

## Critical defects corrected

### JVC 16-bit framing

The previous encoder produced two full header-led frames separated by a fixed 20,500 µs delay (71 timing segments). That is inconsistent with JVC's published word-unit specification and with the supplied Flipper-IRDB RMT-JR01 Volume Up capture.

`JvcProtocol` now uses the 37.9 kHz ±400 Hz published carrier, nominal 8,440/4,220 µs header, 527 µs marks, 1,055/2,110 µs bit intervals, calculated data-dependent inter-word space, a header on the first word only, and a headerless second word. The generated pattern is 69 segments. `0x03` + `0x1E` yields a 22,683 µs gap. The original captured Volume Up waveform independently records 22,529 µs, within the specification's ±2 ms tolerance; it is bundled as a test fixture and decoded in regression tests.

### Profile-map contamination

The old `0x0F`, `0x01`, `0x02`, and `0x04` JVC profiles reused the `0x03` command map. That was unsafe: JVC command tables vary by custom-code family. In the example in the task, `0x1C` is Mute for the captured `0x03` family but Digital Channel in the `0x0F` table. These unverified profiles and mappings have been removed; they cannot appear in automatic search or be selected as known profiles. Any future family needs an independently sourced command map and documented safe Volume Up test before it can be searched.

### Android transmission validation

`IrTransmitter.validatePattern()` rejects null/empty/one-segment patterns, non-positive durations, and any pattern whose total duration is **not strictly less than two seconds**, matching Android's `ConsumerIrManager` contract. It does not impose a five-second limit or silently clip/edit a signal. A duration array is interpreted using Android's mark-first, alternating mark/space representation. RC5 patterns may legally end with a space.

Carrier changes are conservative: only JVC's documented ±400 Hz tolerance can be used for a nearest supported frequency. Protocols without a declared adjustment tolerance require exact carrier support. No unsupported-carrier pattern is silently retuned.

## Tests added/updated

- JVC 69-segment geometry, headerless repeat, data-code/custom-code bit order, bit counts across both bytes, formula gap, published timing bounds, and negative timing cases.
- Independent JVC RMT-JR01 raw Vol_up capture: actual `0x1E` data/`0x03` custom code, 22,529 µs gap, repeat words, carrier and captured timing windows.
- Every mapped action in the three retained profiles compared to the separately bundled source captures (JVC raw, RC5 parsed, Samsung32 parsed).
- Unsupported JVC custom-code profiles absent from both direct selection and automatic search; search profiles have a source-backed, explicit `vol_up` test and never use Power.
- Android pattern validation below/at/above its two-second limit, malformed patterns, protocol output checks, and carrier range/tolerance tests.

## Known limits

- No handset/IR blaster or physical TV is attached in this workspace. Tests validate source, encoding and app logic only.
- Captures and database facts identify original remotes, not every television that might accept those codes. The five maps are not a universal JVC database.
- Android IR is one-way; successful transmission is not a TV acknowledgement.
- A POCO F7 and physically different JVC model families still require per-key on-device testing. See [`COMPATIBILITY.md`](COMPATIBILITY.md).
