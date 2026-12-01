# JVC Remote

An Android remote for **JVC TVs**. Infrared is the primary control path — it works
with the TV on or off, needs no WiFi and no internet, and is what the app does
first on launch. WiFi control is a second, fully independent path you can use
instead or at the same time.

**Downloads (v1.5.0):**
[Release APK — signed, recommended](https://raw.githubusercontent.com/DLinacre/JVC-Remote/arena/392a4a00-jvc-remote/apk/JVC-Remote-release.apk) ·
[Debug APK](https://raw.githubusercontent.com/DLinacre/JVC-Remote/arena/392a4a00-jvc-remote/apk/JVC-Remote.apk) ·
[SHA-256 checksums](https://github.com/DLinacre/JVC-Remote/tree/arena/392a4a00-jvc-remote/apk) ·
[Latest release](https://github.com/DLinacre/JVC-Remote/releases/latest) ·
[Live site](https://jvc-remote.vercel.app) ·
[Source](https://github.com/DLinacre/JVC-Remote)

> **Version note** — this branch ships **v1.5.0**. A different v1.4.0 was
> merged to `main` in parallel ("IR correctness and safety", tag `v1.4.0`);
> v1.5.0 keeps the two builds distinguishable. This line adds signed-release
> publishing, saved TVs, hold-to-repeat and the platform docs on top of the
> v1.3.0 IR engine; it does **not** include main's IR-correctness changes
> (see the pull request). **Upgrading from v1.3.0?** Android update-trust is
> keyed on the signing certificate — a release-signed APK cannot install over
> a debug-signed v1.3.0. **Uninstall v1.3.0 first.** If the release APK fails
> with "app not installed", the old copy is the reason.

## Which path works for you?

| Your TV | Control path | Status |
| --- | --- | --- |
| JVC Android TV / Google TV | WiFi — Android TV Remote v2 (TLS; link once with the 6-digit code) | 🧪 implemented, unit-tested |
| JVC Smart TV / Freeview Play (Vestel-made, most UK/EU JVC sets) | WiFi — HTTP DIAL (tap SCAN then CONNECT) | 🧪 implemented, unit-tested |
| JVC classic TV (any era with IR input) on a phone with an IR blaster | IR — `jvc_16bit_0x03` profile (default) | 🧪 protocol data hardware-captured; app behaviour unverified on a physical TV |
| JVC 4K TV (RC5 family) on a phone with an IR blaster | IR — `jvc_rc5_4k` profile | 🧪 protocol data hardware-captured; app behaviour unverified |
| JVC LT-49HW97U (2016) | IR — `jvc_samsung32_49hw97u` profile | 🧪 protocol data hardware-captured; app behaviour unverified |
| JVC digital-era / legacy 16-bit codes (15, 1, 2, 4) | IR — code search only | ⚠️ unverified family; never a direct pick |
| Phone without an IR blaster | WiFi only | IR transmission impossible (hardware limit) |
| JVC Roku TVs (US) | — | ❌ ECP researched & documented, **not implemented** (see docs/PLATFORMS.md) |
| Non-JVC-branded JVC TVs (OEM rebadges) | WiFi above | ❌ IR: JVC IR families do not apply |

**4-status legend** — ✅ physically verified on a real TV by a named tester ·
🧪 implemented and unit-tested in CI, not verified on a physical TV ·
⚠️ unverified family (code-search only, never presented as working) ·
❌ unsupported. See [docs/COMPATIBILITY.md](docs/COMPATIBILITY.md) for the full
table and how to promote a profile to ✅.

No ✅ entries yet — this build has not been run against a physical television.
If you own one of these sets and a phone with an IR blaster, testing takes ten
minutes and the DIAGNOSTICS screen tells you exactly what the phone detected.

## Features

- **IR-first design** — works with no WiFi, no router, no internet. The TV
  doesn't even need to be on the network.
- **DIAGNOSTICS screen** — shows exactly what your phone detected: IR feature
  declared, `CONSUMER_IR_SERVICE` state, `hasIrEmitter()`, the carrier
  frequency ranges Android reports, the selected profile's evidence and
  source, the last result Android reported, and a test-burst button.
- **First-run setup** — on first launch the app detects IR, offers a single
  VOLUME + test burst, and saves nothing until you explicitly say the TV
  responded. Skippable; never auto-confirms.
- **FIND MY TV code search** — for unknown models. Sends **VOLUME + only**
  (never power, never source) until you tap "TV responded". Unverified
  families are only reachable here.
- Power, Volume ±, Mute (+ slider), Channel ±, D-pad, OK, Back, Home, Menu,
  Exit, Info, Source, EPG, Subtitles, number pad, media keys, colour keys
  (IR shows only the keys the selected profile actually maps — the rest are
  dimmed and visibly disabled).
- Netflix & YouTube shortcuts, text-to-TV (Android TV), Wake-on-LAN, SSDP
  and mDNS discovery, forget/re-pair, automatic update check.
- **IR and WiFi are fully independent** — WiFi health never affects IR, and
  IR never needs WiFi. Use either, or both.
- **MODE button** — cycles IR → WIFI → AUTO. IR is the default on first launch.
- **Saved TVs** — every TV you link is remembered (name, host, kind, last
  seen; max 8, most-recent-first). Tap **MY TVs** to reconnect in one tap;
  forget them individually.
- **Hold-to-repeat** — volume, channel and D-pad keys repeat while held
  (450 ms arm delay, then every 150 ms); accidental double-taps on the same
  key within 220 ms are debounced.
- **Input picker** — long-press **SOURCE** to pick TV / HDMI / Video 1
  directly (only the inputs your IR profile actually maps are enabled).
- **First-run network scan** — after the IR first-run flow, the next launch
  checks your WiFi for TVs once and offers to link them. Never blocks IR use.
- **67 unit tests** run in CI before every build.

## Install (sideload)

1. Download `JVC-Remote-release.apk` (signed) or `JVC-Remote.apk` (debug)
   from the [latest release](https://github.com/DLinacre/JVC-Remote/releases/latest),
   the [live site](https://jvc-remote.vercel.app), or the raw APK links above.
   Verify with the `.sha256` checksum beside the APK in `apk/`
   (`sha256sum -c JVC-Remote-release.apk.sha256`).
2. Enable *Install unknown apps* for your browser/files app.
3. Install and open **JVC Remote**. From the next launch the app checks for
   updates itself (via `apk/version.json`) and offers new builds — no Play
   Store needed.

## IR setup (the default path)

1. Open the app. If your phone has an IR blaster, the main screen shows `IR ✓`.
2. On first launch you're offered a single **VOLUME +** test burst to the
   default profile (`jvc_16bit_0x03`). Watch the TV's volume bar.
   - **Yes** → the profile is saved. Done — everything else uses it.
   - **No** → the code search walks every known family, VOLUME + each, and
     saves only when you confirm. It never sends power.
3. Not sure which model you have? **FIND MY TV (IR SETUP)** does the same
   search at any time.
4. Something odd? Tap **DIAGNOSTICS**. It shows the raw detection report
   (feature/service/emitter/ranges), your profile's evidence and source, and
   what Android last said. If VOLUME + does nothing, either the profile is
   wrong (run the search) or your phone's IR hardware isn't usable by Android
   (the diagnostics report will say so).

Honest limits you should know up front:

- Android gives no feedback about whether the TV received anything. A "sent"
  result means Android accepted the frame — nothing more. The TV is the final
  judge.
- Unverified IR families are marked ⚠️ and only appear inside the code
  search, and no profile is described as "confirmed" anywhere in the app.
- Keys with no code for your profile are **disabled**, not faked.

## WiFi setup (independent path)

1. Phone and TV on the same WiFi; TV powered on (a TV in deep standby stops
   listening; enable Wake-on-LAN in the TV's network settings to wake it).
2. Tap **SCAN** and pick your TV, or type its IP (TV → Settings → Network)
   and tap **CONNECT**.
3. Android TV models: first connection asks you to link — **LINK TV**, enter
   the 6-digit code shown on the TV. Vestel/Freeview Play models: enable
   *Media player / network remote* in the TV settings.
4. Vestel sets: network power works only from light standby; deep sleep
   ignores network commands. Same subnet required; client isolation on some
   routers blocks this.

## Build & test

```bash
gradle :app:testDebugUnitTest :app:testReleaseUnitTest   # 67 unit tests
gradle :app:assembleDebug :app:assembleRelease           # APKs at app/build/outputs/apk/…
```

CI (`.github/workflows/build.yml`) runs the unit tests on every push and only
then builds **both** the debug and the signed release APK, computes SHA-256
checksums for both, commits them to `apk/`, and uploads them as build
artifacts. Tests cover: protocol encoders (JVC 16-bit timing/LSB-order/
double-frame, RC5 Manchester + bit layout, Samsung32 leader/inversion pairs),
the pattern validator (documented ConsumerIrManager contract), the IR database
invariants, the Vestel remote-XML contract and probed port order, the update
metadata parser and comparison, the Wake-on-LAN packet/MAC validation, the
Android TV protobuf wire codec and frame splitter, and the saved-TV profile
store (upsert/cap/remove/malformed-input handling).

Requirements: JDK 17, Gradle 8.10.2, Android SDK (compileSdk 34, minSdk 24).
No AndroidX. Dependency licences: Bouncy Castle (Apache-2.0-ish, Android
permission), JUnit (EPL-1.0, test-only), org.json (JSON licence, test-only). No IR code data is copied from irdb
(see docs/IR_PROTOCOLS.md); captures are Flipper-IRDB (CC0).

## Repository layout

```
app/src/main/java/com/jvc/remote/
  MainActivity.java        UI + coordinator (IR-first dispatch, wizard, diagnostics)
  AndroidTvClient.java     Android TV Remote v2 (TLS 6466, pairing 6467)
  VestelClient.java        Vestel SmartCenter HTTP DIAL + SSDP discovery
  DiscoveryManager.java    mDNS (_androidtvremote2._tcp) + SSDP scan
  Protobuf.java            tiny protobuf wire codec
  CertStore.java           self-signed RSA cert (Bouncy Castle)
  Keys.java                action → WiFi keycode maps (Vestel, Android TV)
  WakeOnLan.java           magic packets (auto-learned MAC)
  UpdateChecker.java       on-launch check of apk/version.json
  TvProfiles.java          saved-TVs store (MRU-first, max 8, JSON in prefs)
  ir/                      IR engine (v1.3.0) — no Android dependencies outside IrTransmitter/IrCapabilities
    IrCapabilities.java    consumerir detection (feature/service/emitter/ranges)
    IrTransmitter.java     carrier + pattern validation, honest results
    IrResult.java          OK / IR_FEATURE_NOT_DECLARED / IR_SERVICE_UNAVAILABLE / NO_IR_EMITTER /
                           FREQUENCY_UNSUPPORTED / INVALID_PATTERN / TRANSMIT_REJECTED
    JvcProtocol.java       JVC 16-bit classic encoder (captured timings)
    Rc5Protocol.java       Philips RC5 encoder
    Samsung32Protocol.java Samsung 32-bit encoder
    IrProfile.java         profile model (protocol, address, map, status, source)
    IrProtocols.java       dispatcher
    IrCodeDatabase.java    built-in profiles with sources + verification status
keystore/                  release signing key — committed deliberately, see docs/SECURITY.md
docs/                      IR audit, protocol specs, compatibility table, engineering report,
                           SECURITY.md (signing-key trade-off, permissions),
                           PLATFORMS.md (per-platform status incl. Roku ECP research)
app/src/test/java/...      unit tests (run in CI)
```

## Privacy & permissions

Permissions: `TRANSMIT_IR`, `INTERNET`, `ACCESS_NETWORK_STATE`,
`ACCESS_WIFI_STATE`, `CHANGE_WIFI_MULTICAST_STATE` (for discovery) — nothing
else. The consumer-IR `uses-feature` is `required="false"` so phones without a
blaster can still install. See [docs/SECURITY.md](docs/SECURITY.md) for the
release-signing trade-off and the full threat model. No account, no cloud, no analytics, no tracking. The
only network calls are: TV on your LAN (WiFi path), the update check to this
repo's raw GitHub content, and opening the release page if you tap Update.

## Version history

- **v1.5.0** — Renamed from the branch's v1.4.0 implementation pass to avoid colliding with the parallel v1.4.0 merged to `main` ("IR correctness and safety"). No functional changes relative to that work. The implementation pass added: signed **release** APK published
  with SHA-256 checksums alongside the debug build; saved-TVs store with
  one-tap reconnect (MY TVs); hold-to-repeat on volume/channel/D-pad with
  double-tap debounce; long-press SOURCE input picker (only mapped inputs
  enabled); first-run network discovery as a second, once-only step; Vestel
  probe order widened to 56791/56792/56789 with model-variance docs; Roku ECP
  researched and documented (honestly **not implemented**); `TRANSMIT_IR`
  permission actually declared (IR would not fire without it); Android TV
  protobuf codec + Wake-on-LAN + update-checker now unit-tested (67 tests);
  docs/SECURITY.md + docs/PLATFORMS.md added.
- **v1.4.0** — see above (superseded by the v1.5.0 rename on this branch).
- **v1.3.0** — IR control rebuilt: hardware-captured JVC 16-bit / RC5 /
  Samsung-32 encoders; IR is the default mode; first-run IR setup with
  explicit confirmation; DIAGNOSTICS screen; FIND MY TV search can no longer
  power the TV off (VOLUME + only); unverified profiles marked and search-only;
  keys with no code are disabled instead of faked; 44 CI-run unit tests;
  `backup-pre-v1.3.0` tag added; fixed IR OK code (was 5, now 0x0A) and the
  inverted/fictional frame timings; legacy profile preference migrates safely.
- **v1.2.0** — IR detection chip on launch; MODE button (AUTO/IR/WIFI).
- **v1.1.0** — Self-update from GitHub raw; IR mode with no dependency on WiFi.
- **v1.0.0** — Initial release (WiFi: Android TV Remote v2 + Vestel DIAL).

## Verification policy

Every claim in this README and in the app is labelled. "Implemented and
unit-tested" (🧪) means exactly that — the CI run is linked from each
release. "Hardware-captured" means the protocol data comes from a raw capture
of a real JVC remote (Flipper-IRDB, CC0), not that this app has driven a real
TV. Nothing in this repository claims a physical-TV verification that did not
happen. See [docs/COMPATIBILITY.md](docs/COMPATIBILITY.md).

## Licence

App code: see repository licence. IR capture data: CC0 (Flipper-IRDB). JVC
remote-code document values are cited as facts. No irdb database files are
redistributed.
