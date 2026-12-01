<p align="center">
  <a href="https://u-mote.vercel.app">
    <img src="assets/brand/github-banner.png" alt="U-Mote — one remote for every TV. Universal IR, Android TV, Fire TV, Roku and Vestel." width="100%">
  </a>
</p>

<h1 align="center">U-Mote</h1>

<p align="center">
  <b>One remote. Every TV.</b><br>
  Universal infrared first, with optional local Wi-Fi control for Android TV / Google TV, Amazon Fire TV, Roku and Vestel-built TVs.
</p>

<p align="center">
  <a href="https://u-mote.vercel.app"><img alt="Website: u-mote.vercel.app" src="https://img.shields.io/badge/WEBSITE-u--mote.vercel.app-2F81F7?style=for-the-badge&logo=vercel&logoColor=white"></a>
  <a href="https://github.com/DLinacre/u-mote/releases/latest"><img alt="Download the latest APK" src="https://img.shields.io/badge/DOWNLOAD-APK-35D07F?style=for-the-badge&logo=android&logoColor=white"></a>
  <a href="https://github.com/DLinacre/u-mote/releases/latest"><img alt="Latest release" src="https://img.shields.io/github/v/release/DLinacre/u-mote?style=for-the-badge&logo=github&label=RELEASE&color=2F81F7"></a>
  <a href="https://github.com/DLinacre/u-mote/actions/workflows/build.yml"><img alt="Build status" src="https://img.shields.io/github/actions/workflow/status/DLinacre/u-mote/build.yml?style=for-the-badge&label=BUILD"></a>
</p>

<p align="center">
  <img alt="Android 7.0+" src="https://img.shields.io/badge/ANDROID-7.0%2B-3DDC84?style=flat-square&logo=android&logoColor=white">
  <img alt="Targets API 37" src="https://img.shields.io/badge/TARGET-API%2037-2F81F7?style=flat-square">
  <img alt="397 infrared maps" src="https://img.shields.io/badge/IR%20MAPS-397-2F81F7?style=flat-square">
  <img alt="117 brands" src="https://img.shields.io/badge/BRANDS-117-2F81F7?style=flat-square">
  <img alt="10,865 keys" src="https://img.shields.io/badge/KEYS-10%2C865-2F81F7?style=flat-square">
  <img alt="No account or cloud" src="https://img.shields.io/badge/ACCOUNT-NONE-35D07F?style=flat-square">
</p>

**Website:** **[u-mote.vercel.app](https://u-mote.vercel.app)** · **Download:** **[latest release](https://github.com/DLinacre/u-mote/releases/latest)** · **Source:** **[GitHub](https://github.com/DLinacre/u-mote)**

U-Mote is an open Android universal TV remote. The universal catalogue is built from **every TV map in [Flipper-IRDB](https://github.com/Lucaslhm/Flipper-IRDB)** — 397 remote maps across 117 brands — grouped by brand and searchable in the app. Five curated JVC maps keep their original capture-level evidence; JVC is one brand among many, not a default.

**Infrared requires a phone with an Android consumer IR transmitter.** When that hardware is available, IR works without Wi-Fi, a router, account, TV pairing, IP address, or TV network connection. A phone without an IR transmitter cannot send IR.

## Screenshots

<p align="center">
  <a href="docs/screenshots/remote.png"><img src="docs/screenshots/remote.png" alt="U-Mote remote screen: connected Android TV, D-pad, volume, channel and number keys" width="23%"></a>
  &nbsp;
  <a href="docs/screenshots/choose-tv.png"><img src="docs/screenshots/choose-tv.png" alt="U-Mote brand browser: searchable, alphabetical, no brand preselected" width="23%"></a>
  &nbsp;
  <a href="docs/screenshots/find-tv.png"><img src="docs/screenshots/find-tv.png" alt="U-Mote discovery: Android TV, Roku, Fire TV and Vestel with their setup requirements" width="23%"></a>
  &nbsp;
  <a href="docs/screenshots/ir-map.png"><img src="docs/screenshots/ir-map.png" alt="U-Mote infrared map detail with a single Volume Up test and evidence labels" width="23%"></a>
</p>

<p align="center"><sub>UI previews of the shipped layouts. Device names are examples; no physical-TV result is shown or implied.</sub></p>

## Download

- [Latest GitHub release and APK](https://github.com/DLinacre/u-mote/releases/latest)
- [Raw APK fallback](https://github.com/DLinacre/u-mote/releases/latest/download/U-Mote.apk)
- [Source on GitHub](https://github.com/DLinacre/u-mote)

Only install an APK whose version matches [`apk/version.json`](apk/version.json). The 2.2.1 release APK is **release-signed** (not debug) with `CN=U-Mote Release`, certificate SHA-256 `F3:70:0B:D8:BB:0E:0A:9B:EA:5F:2D:4F:DB:D3:76:12:4C:1A:A2:53:88:F3:89:67:35:D5:3C:FD:EF:62:0A:B7`; APK SHA-256 `b2f6f606f9f540bfead1954f57c9cb21a00c0fa93c4d0e13053f2531e55a4b5a` (also in [`apk/U-Mote.apk.sha256`](apk/U-Mote.apk.sha256)), checked by the publish workflow. The raw APK is a fallback, not evidence of TV compatibility. CI signing needs the four repository secrets described in [`docs/RELEASE_SIGNING.md`](docs/RELEASE_SIGNING.md); the token available to this automation cannot create them (403), so the owner's key is applied to the CI-built unsigned release APK and the key is kept out of Git.

Application ID: `com.umote.remote` (new in 2.0.0; it installs alongside the old `com.jvc.remote` app rather than replacing it).

## What is new in 2.2.1

- **Local network is a closed allow-list.** `LanHttp` now resolves every TV URL once, refuses any public/multicast address and any port a TV protocol does not use, connects to the validated address (not the hostname), refuses user-info/fragments, never follows a 3xx, and rejects malformed, truncated or oversized bodies and chunk framing. Vestel DIAL and Roku SSDP replies must point back at the responder; `Application-URL` is checked too.
- **Android TV pins only after pairing succeeds.** A pairing handshake keeps its candidate certificate in memory. The pin is committed only when the TV confirms the six-character code. A changed certificate fails closed with an explicit Forget/re-pair instruction; normal connections cannot create or replace a pin.
- **Roku keys are honest.** Fake `stop`, `source`/`hdmi`, `netflix`/`youtube`, `menu`/`exit` and numeric mappings are gone. Volume keys are offered only on Roku TVs, and Netflix/YouTube shortcuts launch only channel IDs that `/query/apps` actually reported. Literal text is path-encoded.
- **Android 17 (API 37).** The app compiles and targets API 37 on AGP 9.5.2/Gradle 9.6.0, declares `ACCESS_LOCAL_NETWORK`, and requests it at the point of use for discovery, manual connections, pairing, saved-device reconnect and Wake-on-LAN. A revoked grant blocks network actions and re-prompts; fused IR remains permission-free. Android 7.0 (API 24) is still supported.
- **Security tests and device-library tests.** The JVM suite now covers address/port policy, redirect and body-limit handling, pin lifecycle decisions, Roku mapping/app parsing, and multi-TV library isolation.
- **Version 2.2.1 (code 10).**

## What is new in 2.2.0

- **Amazon Fire TV control** — Fire OS does not speak Android TV Remote v2, so U-Mote now uses the Fire TV's own network ADB service (TCP 5555). Discovery uses mDNS `_amzn-wplay._tcp` and DIAL identification; the first connection shows the Fire TV's "Allow USB debugging?" dialog. The adapter performs the ADB CNXN/AUTH handshake, stores an RSA identity in app-private storage, and sends key events such as `input keyevent 3`. ADB debugging must be enabled first: Settings → My Fire TV → About → tap the device name seven times, then Settings → My Fire TV → Developer Options → **ADB debugging**.
- **No JVC default** — the app no longer preselects, promotes or falls back to a JVC remote. Until you choose a TV, the IR pad is disabled and says **Choose your TV**. The brand browser is alphabetical with a search box; no manufacturer is pinned to the top.
- **Honest Fire TV limits** — volume keys go through the Fire TV's own key events and normally reach the TV over CEC/IR when configured. U-Mote cannot read the resulting volume, and Power may sleep the Fire TV or do nothing depending on the TV. No state is invented.
- **Version 2.2.0 (code 9).**

## What was new in 2.1.0

- **A real first-run choice** — the app opens with **FIND MY TV** and **USE INFRARED**, explains that compatible TVs can be discovered automatically, and does not ask for an account, sign-in, API key or cloud service. Phones without an IR emitter get an explicit explanation and a Wi-Fi path instead of a dead end.
- **Roku control and discovery** — SSDP `roku:ecp` replies are verified against `/query/device-info` before a device is shown, then keys use Roku's External Control Protocol on port 8060. No channel IDs are guessed.
- **Saved multi-TV library** — name each TV, assign a room, remember its IR profile and reconnect without one device overwriting another (APK-private storage; no sync).
- **Android TV certificate pinning** — the previous trust-all TLS manager is gone. The certificate is pinned only after the TV confirms the pairing code; every later connection must match it, and a changed certificate fails closed with a Forget/re-pair instruction.
- **Locked-down network stack** — Android's platform cleartext HTTP is disabled by a network-security config. The only plaintext traffic is U-Mote's own bounded HTTP/1.1 socket client to the TV address the user selected.
- **Independent catalogue audit in CI** — `tools/audit_universal_db.py` re-reads every record and checks ids, key counts, protocol ranges, provenance, raw patterns and Android's 2-second limit.
- **Version 2.1.0 (code 8).**

## What was new in 2.0.0

- **Universal TV browser** — 397 Flipper-IRDB TV maps, 10,865 mapped keys and 117 brands, grouped brand-first. Samsung (57), LG (37), Sony (26), Panasonic (21), Philips (20), Hisense (14), Vizio (14), TCL (12), Toshiba (11) and Sharp (10) lead the catalogue.
- **All Flipper IR protocol families implemented and timing-tested** — NEC, NEC extended, NEC42, NEC42 extended, Samsung32, RC5, RC5X, RC6, SIRC, SIRC15, SIRC20, Kaseikyo, RCA, Pioneer and JVC, plus raw-timing passthrough.
- **Per-key protocol fidelity** — 72 source maps mix protocols (for example an LG remote using NEC and SIRC20); each key keeps its own protocol, address, command and carrier instead of being flattened to one guess.
- **New identity** — U-Mote, application ID `com.umote.remote`, version 2.0.0 (code 7).
- **Curated JVC maps retained** — the five 1.5.0 JVC profiles remain selectable under the JVC brand, with their capture/database evidence intact.
- **Licence compliance** — libwiiir's Apache-2.0 notice and the Flipper-IRDB CC0 provenance are recorded in [`NOTICE`](NOTICE) and [`THIRD_PARTY_NOTICES.md`](THIRD_PARTY_NOTICES.md).

## Coverage and evidence

There are two different kinds of map in U-Mote, and the app never blurs them.

### Universal maps — Flipper-IRDB community data

| | |
|---|---|
| Source | [`Lucaslhm/Flipper-IRDB`](https://github.com/Lucaslhm/Flipper-IRDB), `TVs/` tree, commit `d126fb1b6f1e114c52b4a8c19839ea65e3a9c24d` |
| Licence | CC0-1.0 |
| Maps | 397 (one per source `.ir` file) |
| Keys | 10,865 |
| Brands | 117 |
| Protocols | 15 Flipper families + raw |
| Evidence tier | database-sourced, encoder unit-tested, **not physically tested for U-Mote** |
| Automatic search | never |

Every parsed key is re-encoded by this app's own encoder; raw-only keys replay the recorded timings. The loader rejects values that do not fit the protocol's field widths and reports the count instead of silently truncating. This is software evidence: it proves the app can produce the stored waveform, not that a particular television will respond.

### Curated JVC maps — capture-backed

These are normal selectable maps under the **JVC** brand. They are not the app's
default and are not presented as more likely than another brand.

| Profile | Scope | Volume Up test | Physical TV |
|---|---|---|---|
| `jvc_16bit_0x03` | Classic JVC TV from the raw RMT-JR01 capture, plus named LIRC extras; 58 actions | Yes | Not tested/confirmed |
| `jvc_16bit_0x0f_media` | The same capture's `0x0F` media/PC set; 11 actions | No | Not tested/confirmed |
| `jvc_16bit_0x43_tvvcr` | LIRC-derived `0x43` TV/VCR transport; 24 actions | No | Not tested/confirmed |
| `jvc_rc5_4k` | Flipper-IRDB “JVC 4K TV” RC5 capture; 14 actions | Yes | Not tested/confirmed |
| `jvc_samsung32_49hw97u` | RM-C3311 capture for the LT-49HW97U (2016); 27 actions | Yes | Not tested/confirmed |

**No physical-TV test has been recorded for this release.** A capture proves a waveform; a database entry proves a source; a passing unit test proves the encoder. None of them proves a TV understood a command. See [the compatibility matrix](docs/COMPATIBILITY.md), [the remote catalogue](docs/REMOTES.md), [protocol provenance](docs/IR_PROTOCOLS.md) and the [changelog](CHANGELOG.md).

## Choosing a remote

1. Open **REMOTES**. Pick your brand, then the model or remote whose name matches your handset. The subtitle shows the map's evidence tier, key count, mixed-protocol status and whether it has a volume key.
2. Use **TEST VOL +** first. It sends only a harmless Volume Up burst so you can judge by the TV's volume bar.
3. Use **MORE KEYS** for source keys that have no dedicated button. Each entry shows its protocol and address/command, or its raw segment count.
4. No brand is preselected. Type in the search box to filter the 117 brands, or scroll the alphabetical list. After choosing a map, U-Mote offers a **VOLUME +** test before saving. No automatic brand sweep exists, so no unwanted code set can be tried on your TV.
5. Unmapped keys are disabled. U-Mote never invents a code by copying another remote's table.

Infrared is one-way. Android can report that it transmitted a pattern, but cannot tell whether the TV understood it. A **Power** test can toggle the set, so keep power out of automatic discovery and test it manually only when the TV state is known.

## Included controls

The main pad covers Power, volume, mute, channels, digits, source, navigation, OK, back, home, menu, exit, media transport, colour keys and app shortcuts where the selected map has them. **MORE KEYS** exposes everything else the map contains — inputs, aspect, sleep, picture/sound modes, teletext, tuner and transport extras. Universal maps routinely expose 20–35 keys; some expose more than 60.

## Optional network control

Wi-Fi control is optional and covers:

On Android 17+, the first local-network action asks for **Access local network devices** (Nearby devices group). The app checks the grant before discovery, connection, pairing, saved-device reconnect and Wake-on-LAN; denying it leaves infrared available. Samsung Tizen, LG webOS and Sony IRCC-IP are **not implemented** in this release and are not offered as supported.

| Family | Discovery | Control | What the user may need to enable |
|---|---|---|---|
| Android TV / Google TV | mDNS `_androidtvremote2._tcp` | Android TV Remote v2 over TLS on 6466, six-character pairing code | Pair once with **LINK TV** |
| Roku | SSDP `roku:ecp`, verified by `/query/device-info` | Roku ECP HTTP on 8060; app shortcuts only for channels returned by `/query/apps` | Settings → System → Advanced → Control by mobile apps |
| Amazon Fire TV | mDNS `_amzn-wplay._tcp` and DIAL identification | Fire TV network ADB on 5555 (`CNXN`/`AUTH`, `input keyevent`) | Enable Developer Options (About → tap device name 7×), then **ADB debugging**; approve the on-TV prompt |
| Vestel-built Smart TV | SSDP DIAL description, identified as Vestel/JVC/Toshiba/Hitachi or the `:56791` service | DIAL launch plus `vr/remote` key endpoint | TV's mobile-app / remote-control setting |

Discovery only lists families with an implemented, tested control path; a UPnP reply alone is not presented as a supported TV. Manual IP entry remains available when multicast is blocked. **The IR path needs no network at all.**

Wi-Fi credentials are not used. Android TV pairing identities live in the app's private storage; the TV's certificate is pinned only after pairing succeeds and is never replaced by a normal connection. Fire TV uses an app-private RSA key for ADB authentication; the Fire TV shows an Allow dialog the first time. No other manufacturer is claimed without a real control implementation.

## Build and tests

```bash
gradle :app:testDebugUnitTest
gradle :app:assembleDebug
```

CI validates the shipped catalogue, runs the JVM regression suite and runs Android lint before assembling the APK. The suite currently contains **128 JUnit tests**, including:

- reference-waveform fixtures for all 15 protocol encoders, generated from a direct port of libwiiir's Apache-2.0 `ir_encode.c` (which follows Flipper Zero);
- a full-catalogue test that loads all 397 maps and encodes all 10,865 keys, rejecting any pattern Android would not transmit;
- JVC 69-segment word framing, gap calculation and captured-signal regression;
- per-key protocol/address/carrier handling, independent JVC command maps and derived LIRC fact tables;
- pattern/carrier validation, database/search safety and action-label coverage;
- local HTTP parsing (status, headers, chunked bodies, POST bodies, scheme refusal, public-address/port refusal, redirect refusal, truncated/oversized bodies and malformed chunks);
- local address policy, Android TV pin lifecycle, Roku mappings/app parsing and multi-TV library isolation;
- ADB packet framing, Android public-key layout, token signing, and an authenticated mock Fire TV shell round-trip;
- version lockstep with `apk/version.json`.

Unit tests, captures and database facts do **not** count as physical TV compatibility testing.

### Regenerating the universal catalogue

```bash
git clone https://github.com/Lucaslhm/Flipper-IRDB
git -C Flipper-IRDB checkout d126fb1b6f1e114c52b4a8c19839ea65e3a9c24d
python3 tools/build_universal_db.py \
  --irdb Flipper-IRDB \
  --out app/src/main/assets/universal_ir.tsv \
  --commit d126fb1b6f1e114c52b4a8c19839ea65e3a9c24d \
  --verify-commit
python3 tools/audit_universal_db.py
python3 tools/build_universal_db.py --irdb Flipper-IRDB \
  --out app/src/main/assets/universal_ir.tsv --check
```

The generator refuses a missing `TVs/` tree, verifies the upstream commit when asked, writes atomically, records the commit in the header **and in every remote's provenance field**, keeps one profile per source `.ir` file, maps common key names to canonical actions, and prints every skip reason and count. `--check` fails if the committed catalogue differs from a fresh build. Re-run the tests after regenerating.

## Brand assets

| Asset | File |
| --- | --- |
| Icon | [`assets/brand/u-mote-icon-1024.png`](assets/brand/u-mote-icon-1024.png), [`u-mote-icon-512.png`](assets/brand/u-mote-icon-512.png), [`u-mote-icon-192.png`](assets/brand/u-mote-icon-192.png), [`u-mote-mark.svg`](assets/brand/u-mote-mark.svg) |
| Logo | [`assets/brand/u-mote-logo.svg`](assets/brand/u-mote-logo.svg) · [`PNG`](assets/brand/u-mote-logo.png) |
| GitHub banner | [`assets/brand/github-banner.svg`](assets/brand/github-banner.svg) · [`PNG`](assets/brand/github-banner.png) |
| Social preview | [`assets/brand/github-social-preview.png`](assets/brand/github-social-preview.png) (1280×640) |

The GitHub repository social preview is uploaded in **Settings → General → Social preview**; GitHub has no API for that setting. Use `assets/brand/github-social-preview.png`.

## Source and evidence

- **Flipper-IRDB**, CC0-1.0: <https://github.com/Lucaslhm/Flipper-IRDB>. Universal catalogue source and the JVC capture fixtures.
- **libwiiir / libwiiuir**, Apache-2.0: <https://github.com/quatric/libwiiir>. Reference for protocol timing tables, bit layouts and frame construction. Ported to Java with attribution in [`NOTICE`](NOTICE).
- **JVC**, [Infrared Remote Control Code / Physical Specification](https://support.jvc.com/consumer/support/documents/RemoteCodes.pdf): 37.9 kHz ±0.4 kHz carrier, pulse/header timing and word-gap formula for the curated JVC encoders.
- **LIRC remotes database**, `probonopd/lirc-remotes` at commit `e4a7580`, [`remotes/jvc/`](https://github.com/probonopd/lirc-remotes/tree/master/remotes/jvc): named JVC television and TV/VCR remotes used only for additional command facts. No LIRC configuration files are redistributed.
- **Android**, [`ConsumerIrManager`](https://developer.android.com/reference/android/hardware/ConsumerIrManager): IR availability, carrier ranges and transmission limits.

## Physical test checklist (not yet completed)

Before claiming a map works on a television, record the exact handset, TV model and region, original remote model, selected map, app/APK version, carrier report, and observed result for each key. With Wi-Fi disabled, test Power carefully (only after confirming current TV state), Volume Up/Down, Mute, Channel Up/Down, Source, navigation, OK, Back, Menu and each number key. Repeat across brands and model families. Report pass/fail/ambiguous per key; app logs, passing unit tests and a database entry do not qualify as physical verification.
