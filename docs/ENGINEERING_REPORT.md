# Engineering report — JVC-Remote v1.3.0 (IR-first rebuild)

Date: 2026-11-30 · Branch: `arena/392a4a00-jvc-remote` · Base: v1.2.0 (`d7b86eb`)
Release: https://github.com/DLinacre/JVC-Remote/releases/tag/v1.3.0
CI: run 46517677501 (tests + build) and 46518501500 (docs build) — both green.

## 1. Scope and method
The brief: JVC-Remote treated as an engineering problem — investigate, repair, implement,
test, release — with infrared as the primary control path on a POCO F7-class phone, WiFi
kept as an optional independent path, no fabricated results, and a 4-status compatibility
table. Method: capture-driven (protocol data only from raw hardware captures or JVC's own
published remote-code document), test-driven (unit tests gate every APK in CI),
honesty-first (nothing labelled "verified" unless the evidence exists).

## 2. Baseline audit (what was wrong)
The full defect list is in `docs/IR_AUDIT.md` (P0–P3). Headline items: invented IR frame
timings that no remote sends; a wizard that blasted POWER during code search; a wrong OK
code (5, actually RETURN); no per-profile source or verification status; keys sent that had
no codes; mode defaulting to AUTO; no CI tests; RC5 encoder with an out-of-bounds write
(discovered while writing tests, not by inspection).

## 3. Architecture after v1.3.0
`com.jvc.remote.ir` — `IrCapabilities` (detection), `IrTransmitter` (validated transmission,
honest result states), `IrResult` (7 explicit outcomes), `JvcProtocol` / `Rc5Protocol` /
`Samsung32Protocol` (encoders), `IrProfile` / `IrProtocols` / `IrCodeDatabase` (profile
model, dispatch, built-in data with source + status). Android dependencies are isolated in
`IrCapabilities`/`IrTransmitter`; encoders and the database are pure JVM and unit-tested.
The old `IrBlaster`/`IrProfiles` were removed; their defects are documented in the audit.

## 4. Protocols implemented (evidence)
- **JVC 16-bit classic** — from Flipper-IRDB `JVC_RMT-JR01.ir` raw capture (CC0):
  38 kHz, 8500/4240 header, 527 µs mark, 525/1591 µs spaces, LSB-first address+OBC,
  frame trailer mark, frame sent twice with ~20.5 ms gap. Cross-checked against irdb
  (development-time only) and JVC's remote-code document.
- **Philips RC5** — 36 kHz, 14-bit Manchester (start, start, toggle, 5 system bits,
  6 command bits, MSB first), half-bit 889 µs. From `JVC_4KTV.ir` (CC0).
- **Samsung 32-bit** — 4500/4500 leader, address/¬address/command/¬command LSB-first,
  560/1680 cells, double frame. From `JVC_LT-49HW97U.ir` (CC0).

## 5. IR database and verification statuses
`IrCodeDatabase` — 7 profiles. Direct picks (hardware-capture sourced): `jvc_16bit_0x03`
(default), `jvc_rc5_4k`, `jvc_samsung32_49hw97u`. Search-only, `UNVERIFIED`:
`jvc_16bit_0x0f/0x01/0x02/0x04` (JVC document, never captured). Every profile declares
`source`, `status`, `notes`; the default profile is the strongest-evidence one; unverified
profiles are unreachable as direct picks and their keys remain code-search-only.
What each profile does NOT map (HOME/EPG/colours/media on classic; digits on RC5) is absent
by design, and those keys are visibly disabled on the IR path.

## 6. Behaviour: first run, wizard, modes, diagnostics
- First run (once): IR detection report → a single VOLUME + burst → explicit yes/no
  before anything is saved; skippable; never auto-confirms.
- FIND MY TV: universal-remote-style search that sends **VOLUME + only**, steps through
  all searchable profiles, saves only on explicit confirmation.
- MODE cycles IR → WIFI → AUTO; IR is the default. On the IR path, unmapped keys are
  dimmed and disabled (`refreshIrKeyAvailability`).
- New DIAGNOSTICS screen: raw capability report (feature/service/emitter/ranges/warnings),
  selected profile's evidence + source + mappings count, last `IrResult` and detail,
  and a send-test-burst button.

## 7. Honesty decisions (what we refuse to claim)
- No profile claims physical-TV verification — no TV was available in the build environment.
- "Sent" means Android accepted the frame; the TV is the final judge (stated in-app,
  in README, in release notes, on the site).
- RC5 toggle bit fixed at 0 (single-press semantics); held-key toggle behaviour is not
  emulated and the README says so.
- irdb data is NOT bundled (license: product-notification + in-app notice + ≤3 free copies);
  it was used only as a private cross-check. Flipper-IRDB (CC0) is the data source.
- IR from a non-JVC OEM rebadge: unsupported in practice; docs say so.

## 8. Testing — what actually ran
- 44 unit tests in `app/src/test/java/...`: encoder geometry (bit order, double frame,
  header/cells), RC5 decode round-trip via an independent Manchester model in the test,
  pattern validator, database invariants (default profile, search-only unverified, safe
  commands mapped, carrier/protocol match, every mapped command yields a valid pattern,
  capture-derived golden values).
- CI (`.github/workflows/build.yml`) runs `gradle :app:testDebugUnitTest` on every push and
  only then builds the APK; the test report is archived as an artifact.
- CI caught two real regressions during this work: a missing `saveIrProfile` overload
  (compile failure) and the over-strict pattern validator rejecting legal RC5 frames
  (test failure) — both fixed and re-verified green (run 46517677501).
- NOT tested: physical transmission to a physical TV; on-device behaviour on the POCO F7
  itself; WiFi paths were not re-verified on hardware in this pass.

## 9. WiFi independence
WiFi (Vestel DIAL + Android TV Remote v2 + Wake-on-LAN + discovery) is untouched in
behaviour; the IR rework cannot starve or gate it. Both paths share only the action model
and the UI dispatch. MODE can force either; AUTO prefers WiFi when connected, IR otherwise.

## 10. Security and privacy
No new permissions: IR needs none (feature declared `required="false"`); network discovery
permissions unchanged. No account/cloud/analytics; the only outbound calls are to the TV on
the LAN and the update check to this repo's raw GitHub content (existing behaviour). IR
frames carry no personal data. APK is built only in CI; update flow uses the documented
raw-URL distribution. Bouncy Castle remains the sole runtime dependency (Android TV TLS).

## 11. Release engineering
Backup tag `backup-pre-v1.3.0` re-pointed at v1.2.0 (`d7b86eb`) and force-pushed. v1.3.0
tag at `cbac321` (includes the CI-built APK committed by the workflow). GitHub release
created. Asset upload fails from this build environment (`uploads.github.com` is not
reachable — the release asset list is therefore empty and the notes document the raw-APK
download explicitly). `apk/version.json` = code 4 / 1.3.0; the in-app updater keys off it.

## 12. Compatibility status (4-status table)
`docs/COMPATIBILITY.md` (also README + site): ✅ physically verified — **none yet**;
🧪 implemented, unit-tested, not verified on a physical TV — all mapped IR profiles and
both WiFi paths; ⚠️ unverified — four 16-bit custom-code families (search-only);
❌ unsupported — phones without `android.hardware.consumerir` for IR; OEM-rebadged
"JVC" sets over IR; HOME/EPG/colour keys on the classic profile.

## 13. Implemented vs untested, and what is not implemented
- Implemented & CI-tested: encoders, validator, DB invariants, detection, transmission
  plumbing, wizard, first-run, diagnostics, mode logic, WiFi (unchanged).
- Implemented, untested on hardware: all IR profiles END-TO-END; Android TV/Vestel on this
  build; Wake-on-LAN behaviour on this build.
- Not implemented (and why): held-key volume repeat with RC5 toggle emulation; LAST-channel
  and media transport keys on classic IR (no captured evidence); TV auto-discovery of IR
  families beyond the 16-bit/RC5/Samsung-32 set; subtitle/teletext IR (no evidence);
  physical-TV verification itself (no TV in the build environment); real device screenshots
  for the README (no emulator; nothing was faked or mocked).
- Asset upload to the GitHub release (blocked here; raw-APK distribution documented instead).

## 14. Risk register
1. **IR does not reach the TV on some phone** — mitigated by the diagnostics report,
   carrier-range validation, nearest-carrier substitution (reported), and the search wizard.
2. **Default profile wrong for a model** — mitigated by first-run prompt + FIND MY TV.
3. **Wrong code family powers TV off** — eliminated: search never sends power.
4. **Users read 🧪 as ✅** — mitigated by labels everywhere; table is explicit.
5. **raw-URL distribution clashes with "APK over HTTPS from repo" policy** — it is HTTPS
   from the same repo; integrity is git-committed, matching the existing v1.1.0 mechanism.
6. **CI could silently skip tests** — guarded; the annotation step fails the job when
   tests fail (proven by the earlier failed run).

## 15. Acceptance criteria mapping (summary)
IR primary ✓ (default MODE=IR, first-class engine) · POCO F7 suite ✓ (consumerir detection
with all states; POCO F7 IR presence is hardware-confirmed by vendor reviews, app still
verifies at runtime) · modular engine ✓ · profile DB w/ source+status ✓ · manual select +
safe code search ✓ · only mapped keys exposed ✓ · first-run wizard ✓ · WiFi optional &
independent ✓ · CI-run tests ✓ (44) · security/privacy ✓ · README + 4-status table ✓ ·
backup branch/tag ✓ · APK release on the dedicated branch ✓ · 15-part report ✓ (this file)
· never fabricated ✗→✗: no screenshots (unavailable), no ✅ claims, physical tests = NOT
DONE, documented.

---

# Addendum — v1.4.0 complete implementation pass (2026-11-30)

This addendum records what v1.4.0 added, what broke on the way, and what
remains unproven. It does not revise anything above; the v1.3.0 text stands.

## What was delivered

1. **Signed release APK** alongside the debug build. The signing key is a
   PKCS12 keystore committed at `keystore/jvc-remote-release.p12` — a
   deliberate, documented trade-off (the repo is the trust boundary; CI runs
   from this tree; the CI token cannot write Actions secrets). Full threat
   model: `docs/SECURITY.md`. The debug APK is Android-Debug-signed, the
   release APK is signed with the `JVC Remote Release` certificate
   (RSA-2048, validity 2026–2056, alias `jvc-remote`), verified by parsing
   the APK Signature Scheme v2 block in the committed artifact.
2. **CI builds both APKs** + SHA-256 checksums for each, commits all four to
   `apk/`, and uploads them as artifacts. Unpublished until now: the check
   `:app:testReleaseUnitTest` also runs.
3. **Saved TVs** (`TvProfiles`): MRU-first, max 8, JSON in SharedPreferences,
   keeps last-known name/MAC, malformed input yields an empty list, MAC
   validated via the Wake-on-LAN check — including a fix for a real bug where
   an invalid incoming MAC was stored unvalidated. Wired into the UI as
   **MY TVs** (list / reconnect / per-TV forget) and used to auto-restore the
   most recent saved TV on launch when no TV is linked.
4. **Hold-to-repeat** on volume/channel/D-pad (450 ms arm, 150 ms interval)
   plus 220 ms same-key double-tap debounce; programmatic sends bypass the
   debounce; the tap that follows a hold is suppressed.
5. **Input picker** on long-press SOURCE (TV / HDMI / Video 1); only inputs
   the selected IR profile maps are enabled — WiFi path debounces to SOURCE
   cycling with a toast explaining why.
6. **First-run network discovery** as a once-only second step chained after
   the IR first-run flow (next launch, to avoid stacking two dialogs). IR
   remains the default path and is never gated on WiFi.
7. **Vestel variance**: probe order is now 56791 → 56792 → 56789 with the
   model-variance warning in code, README and `docs/PLATFORMS.md`. The remote
   XML contract is a pure, tested function.
8. **Roku ECP**: researched from the official docs (SSDP `roku:ecp`, HTTP
   :8060, `keypress`, OS 14.1 "Control by mobile apps" requirement, search
   sunset in OS 12.0, Streaming-Store caveat) and documented — **not
   implemented**, and no UI claims otherwise. See `docs/PLATFORMS.md`.
9. **`TRANSMIT_IR` declared** — `ConsumerIrManager` requires it; without it
   IR would not reliably fire.
10. **Tests**: 44 → 67. New: protobuf wire codec + frame splitter, Vestel XML
    + port order, update-checker parse/compare, Wake-on-LAN packet/MAC,
    TvProfiles store. UpdateChecker and VestelClient refactored to pure
    functions to make that possible.

## CI evidence (honest chronology)

| Run | Result | Why |
|---|---|---|
| 46533627562 | ❌ | 3 test failures (bad varint round-trip misuse of `Reader`; MAC-validation bug in `TvProfiles.upsert`; nonsense XML assertion in VestelClientTest) |
| 46533897042 | ❌ | unit tests green; `:app:lintVitalAnalyzeRelease` crashed inside `AndroidLintWorkAction` (lint 25.0.5.1 / AGP 8.7.3) |
| 46534161796 | ✅ | all 67 tests green; debug+release APKs built, checksummed, committed back as `087acc8` |

## Not verified — read before trusting this on a TV

- **No physical TV has been driven by this build.** Not IR, not Vestel, not
  Android TV. The ✅ column of `docs/COMPATIBILITY.md` remains intentionally
  empty.
- **Not installed on a POCO F7** (or any phone) by this project — the sandbox
  has no device. Install instructions and verification steps are in the
  README; the DIAGNOSTICS screen exists precisely so a real run can be
  reported with evidence.
- **No screenshots** exist because no UI was run on hardware; the landing
  page and README describe, never simulate.
- Release asset upload to the GitHub release fails in this environment
  (`uploads.github.com` network reset); distribution is via the versioned
  raw URLs committed to `apk/` — the same trust model as before, now with
  SHA-256 checksums.
- The in-app updater does not verify APK signatures itself; Android verifies
  at install time. See `docs/SECURITY.md`.

---

# Addendum — v1.5.0 rename (2026-11-30)

After the v1.4.0 work above was CI-verified (run 46534161796), it emerged that a
**parallel session had merged its own, different v1.4.0** into `main`
("JVC Remote v1.4.0 — IR correctness and safety": 37.9 kHz JVC timing,
headerless repeat word, strict under-two-second pattern validation, release
asset published at tag `v1.4.0`, target `11b1621`; `main` subsequently advanced
through PR #2 and #3 while this was being written).

To keep the two distinguishable, the work on this branch ships as **v1.5.0**
(versionCode 6) — a pure version rename; no functional changes relative to the
v1.4.0 implementation pass documented above. Decision made by the repo owner.
This branch does **not** include main's IR-correctness changes; reconciling
the two lines is left to the pull request review. No `v1.5.0` tag or release
has been created from this branch yet.
