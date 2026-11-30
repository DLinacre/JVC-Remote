# IR audit & defect list (found during the v1.3.0 engineering pass)

Audit of the IR path shipped in v1.0.0–v1.2.0, written before the repair.
Evidence sources: raw hardware captures (Flipper-IRDB, CC0), JVC's published
remote-code documentation, Android's ConsumerIrManager contract. No irdb
runtime data is bundled (license — see docs/IR_PROTOCOLS.md).

## P0 — defects that made IR broken or unsafe

| # | Defect | Evidence | Fix |
|---|--------|----------|-----|
| P0-1 | IR frame timings were invented (`header 3300/1600`, bit mark `600`, zero `450`, one `1500`). No JVC remote sends anything like this — every command was effectively noise. | Flipper-IRDB `JVC_RMT-JR01.ir` raw capture: `8500/4240` header, `~527` µs marks, `525`/`1591` µs spaces | Encoders in `com.jvc.remote.ir` use the captured values |
| P0-2 | The IR wizard sent **POWER** during code search — standing a real risk of powering the TV off mid-search, and it auto-blasted on open with no consent. | v1.2.0 `MainActivity.blastWizardPower` | Wizard now sends **VOLUME + only**; first blast happens after the dialog is shown, and saving requires an explicit "TV responded" tap |
| P0-3 | "OK" was sent as OBC **5**, which the captured remote and JVC's code tables identify as RETURN, not ENTER. | Capture: `OK/ENTER = 0x0A`; `BACK/RETURN/EXIT = 0xE6` | `ok → 0x0A`; `back/exit → 0xE6` (both capture-backed) |
| P0-4 | Default mode was `AUTO`, contradicting the IR-first design; a first-time user with no WiFi was stranded. | v1.2.0 `currentMode()` defaulted to `"auto"` | Default mode is now `IR`; order is IR → WIFI → AUTO |
| P0-5 | Classic JVC frames were transmitted once; the real remote always sends the frame twice (double frame, ~20–25 ms gap). Single frames are unreliable on many JVC sets. | Repeated frame blocks in the raw capture | Encoders emit the frame twice by default; gap `20500` µs |

## P1 — honesty / trust defects

| # | Defect | Fix |
|---|--------|-----|
| P1-1 | Every built-in code family was presented as "known families seen in the field" with no source and no verification status. | Every profile in `IrCodeDatabase` carries `source` and `status`; only hardware-captured profiles are offered as direct picks |
| P1-2 | A successful send showed "sent ✓" with no caveat, implying the TV had accepted the command — Android cannot report receiver feedback. | Diagnostics screen states the limit explicitly; send messages never claim confirmation; unknown outcomes are labelled as such |
| P1-3 | Keys with no code (e.g. EPG, last-channel, Netflix) were still "sent" silently to nowhere, or produced a vague message. | On the IR path, keys with no mapping in the selected profile are **dimmed and disabled**; `unsupported` is reported explicitly |
| P1-4 | The claimed profile list implied coverage the app had never demonstrated; legacy "OK=5" was presented without evidence. | Profile DB rebuilt from captures: exactly the actions proven by each capture are mapped; the rest are absent |
| P1-5 | Documentation claimed the wizard "asks whether the TV reacted" — it did not prevent power-off blasts and never stated evidence levels. | Docs now state exactly what each profile is based on, and the search uses VOLUME + only |
| P1-6 | `ir_profile` was stored as an int index; future profile-list changes would silently remap keys or crash typed preference reads. | Stored as stable profile ids; legacy values migrate once on upgrade |

## P2 — robustness / UX defects

| # | Defect | Fix |
|---|--------|-----|
| P2-1 | Carrier frequency was never checked against the ranges Android reports; unsupported carriers were transmitted blindly. | `IrTransmitter` validates against `ConsumerIrManager.getCarrierFrequencies()`; nearest supported carrier within 2.5 kHz is substituted **and reported as such**; otherwise the send is refused with the supported ranges in the message |
| P2-2 | No pattern validation (ConsumerIrManager throws on malformed input, or worse, some OEMs mis-transmit). | `validatePattern()` enforces the documented contract (start with mark, positive durations, ≤1 s segments, ≤5 s total) |
| P2-3 | No way to see IR detection results (feature? emitter? ranges?). | New **DIAGNOSTICS** screen: live detection report, selected profile evidence/source, last result, test burst |
| P2-4 | No first-run guidance: a fresh install gave no indication IR existed on the phone. | First-run setup: detection report → one VOLUME + burst → explicit yes/no before saving; skippable; never auto-confirms |
| P2-5 | RC5 encoder wrote a 4th control bit ("field") into a 14-bit frame — an out-of-bounds array write that would crash RC5 transmission; RC5 frames were also even-length and rejected by the (over-strict) pattern check. | RC5 frame corrected to 14 bits (start, start, toggle, system, command); validator relaxed to the documented contract; both caught by CI unit tests |
| P2-6 | IR "test" concepts conflated: the wizard blasted power merely to *try* a code. | All test/search bursts use VOLUME + or MUTE — nothing that changes power state |

## P3 — process, licensing, documentation

| # | Item | Decision |
|---|------|----------|
| P3-1 | probonopd/irdb ("JVC" code CSVs) looked like a ready-made database. Its license requires a product-notification issue + in-app notice + ≤3 free copies on request, else revoked — unworkable for a public APK. | **Not bundled, not copied.** Flipper-IRDB (CC0) captures used instead; irdb used only as a private cross-check during development |
| P3-2 | No automated tests existed; protocol regressions could ship unnoticed. | 44 unit tests (encoders, validator, DB invariants) run in CI on every push; the APK step only runs if tests pass |
| P3-3 | `backup-pre-v1.3.0` tag pointed at the v1.0.0 base commit, not the pre-change tip. | Re-tagged at `d7b86eb` (v1.2.0) and force-pushed |
| P3-4 | README claimed "classic JVC IR protocol (16-bit, 38 kHz)" with no caveats; overstated capability. | README rewritten: 4-status table per profile, verification policy, explicit "not verified on hardware by this app" notices, version history |
| P3-5 | In-app detection used only `hasSystemFeature` + `hasIrEmitter()`; failure modes collapsed into a boolean. | Full capability report (feature / service / emitter / ranges / warnings) shown in diagnostics and first-run |
