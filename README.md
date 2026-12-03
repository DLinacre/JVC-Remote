<p align="center">
  <a href="https://u-mote.vercel.app">
    <img src="assets/brand/github-banner.png" alt="U-Mote — one remote for every TV. Universal IR, Android TV, Fire TV, Roku and Vestel." width="100%">
  </a>
</p>

<h1 align="center">U-Mote</h1>

<p align="center">
  <b>One remote. Every TV.</b><br>
  Universal infrared first, with optional local Wi-Fi control for Android TV / Google TV, Samsung Tizen, LG webOS, Sony BRAVIA, Amazon Fire TV, Roku and Vestel-built TVs.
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

U-Mote is an open Android universal TV remote. The universal catalogue is built from **every TV map in [Flipper-IRDB](https://github.com/Lucaslhm/Flipper-IRDB)** — 397 maps across 117 brands — plus five curated JVC maps that keep their capture-level evidence, so the app offers **402 selectable maps**. They are grouped by brand and searchable; no brand is preselected and JVC is one brand among many, not a default.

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

> **Status:** software-tested, **not physically verified on any television**. Every claim below
> says which of the two it is. See [Coverage and evidence](#coverage-and-evidence).

**Contents:** [Get it](#get-it) · [Quick start](#quick-start) · [What changed](#what-changed) ·
[Coverage and evidence](#coverage-and-evidence) · [Optional Wi-Fi control](#optional-wi-fi-control) ·
[Support](#support) · [Accessibility](#accessibility) · [Build and test](#build-and-test) · [Docs](#docs) ·
[Brand assets](#brand-assets)

## Get it

| | |
|---|---|
| Latest release | **[Download the APK](https://github.com/DLinacre/u-mote/releases/latest)** (v2.6.1, version code 30) |
| Website | **[u-mote.vercel.app](https://u-mote.vercel.app)** |
| Direct file | [`releases/latest/download/U-Mote.apk`](https://github.com/DLinacre/u-mote/releases/latest/download/U-Mote.apk) |
| Requires | Android 7.0+ (API 24). Infrared needs a phone with a real IR blaster. |

Open the APK on the phone → allow "install unknown apps" for your browser or file manager → install.

**Only install an APK whose version matches [`apk/version.json`](apk/version.json).** Every release publishes the APK's SHA-256 in that file (`apk_sha256`), and the in-app updater installs a download only when it matches. The APK, [`apk/U-Mote.apk.sha256`](apk/U-Mote.apk.sha256) and `version.json` are produced by the same signed build job, and the publish workflow refuses a release where they disagree.

**Signed, and checkable.** The release APK is release-signed (`CN=U-Mote Release`), certificate SHA-256
`66:14:B9:FF:E8:8F:D9:38:3E:D3:74:BB:BA:66:68:0D:AA:4D:95:6B:C7:59:35:44:2C:31:5C:60:92:69:0A:94`,
enforced by a CI gate on every build ([`tools/release_fingerprint.txt`](tools/release_fingerprint.txt)).
To check a download yourself — `sha256sum`, then `apksigner verify --print-certs` — follow
[**docs/VERIFYING_RELEASES.md**](docs/VERIFYING_RELEASES.md). That page also states plainly what a
passing check does *not* prove.

Application ID: `com.umote.remote` (new in 2.0.0, so it installs alongside the old `com.jvc.remote` app
rather than replacing it).

## Support

U-Mote is free: no ads, no paid tier, no account, nothing locked behind a payment. There is one
ask, and it sits in the app header — **♥ SHOW SUPPORT**. Tapping it opens
[**paypal.me/dlinacre16**](https://www.paypal.me/dlinacre16) in whatever browser the phone has.
The same invite is on [the website](https://u-mote.vercel.app#support).

What that button is, precisely:

| Question | Answer |
|---|---|
| Does it change the app? | No. It launches an `ACTION_VIEW` intent to an `https` address. There is no in-app purchase, no licence check and no "supported" flag stored anywhere. |
| Is anything gated behind it? | No. Every IR map, every WiFi controller, the updater and the diagnostics work identically whether or not it is ever tapped. |
| Does U-Mote see the payment? | No. The payment happens on PayPal's site in the browser. The app sends nothing, receives nothing, and stores nothing. |
| What if the phone cannot open links? | The URL is shown in a toast, so the tap still tells you where to go. |

## Accessibility

Three properties are checked on every build by tests that read the resources. One property each
of them cannot reach is stated plainly at the end.

**Touch size — 48dp, the platform recommendation.** Every clickable control, in every layout, is at
least 48dp in each fixed dimension, and that includes sizes that come from a shared style rather
than the layout: `RemoteButton`, `ColourButton`, `StatusPillButton`, `SmallUtilButton` and the rest
declared 28–46dp until 2.6.1. `wrap_content` controls must declare a `minHeight` of 48dp, `0dp`
widths are sized by the layout weight and are not fixed sizes, and the D-pad (56dp), OK (68dp) and
volume/channel keys (54dp) stay larger than the floor.

**Font scale.** Every text size in every layout and style is in `sp`, so it follows the system
font setting, and a button's height is `wrap_content` with a 48dp minimum — at a large font it
grows instead of cutting the label off.

**Contrast.** [`ContrastTest`](app/src/test/java/com/umote/remote/ContrastTest.java) resolves the
palette and each button drawable's default fill and applies WCAG's formula. Eleven text pairs and
six button-label pairs must reach 4.5:1. The tightest is the white POWER label on its red at
4.59:1, which has a test of its own.

**TalkBack.** Every clickable control has either its own text or a `contentDescription`.

**What none of this can see.** These tests read files: they cannot see how a theme looks on your
screen, what a display does to a colour, how TalkBack speaks a sentence in your language, or how a
button feels under a thumb. No rendered screen has been inspected, on this device or any other.

**Back always means back.** The TOOLS panel is drawn over the remote rather than being a separate
screen, so Back closes it first and only leaves the app once it is closed. Both dispatch paths are
wired — the Android 15+ predictive dispatcher and the legacy `onBackPressed` callback — because
apps targeting 35+ are no longer sent through the legacy one.

## Quick start

1. **Open U-Mote.** No account, no sign-in, no cloud. Choose **USE INFRARED**.
2. **Pick your brand**, then the model or remote whose name matches your handset. No brand is
   preselected; the list is alphabetical with a search box.
3. **Press TEST VOL +.** One harmless Volume Up burst. If the TV's volume bar moves, that map works
   for volume — that is the only thing it proves.
4. **Don't know the model?** Use **AUTO-FIND BY VOLUME UP**: it tries every map, numbered, e.g.
   "#64 made the volume increase". Confirm the number and U-Mote saves that map. It never sends
   Power, and it never saves a map you did not confirm. Your phone's VOLUME UP key can step the
   sweep too, because the scan dialog consumes that key — but some phones apply their own volume
   step first, so the handset volume may move while you scan. See the note under
   [Choosing a remote](#choosing-a-remote).
5. **Wi-Fi instead of IR?** The same screen offers Android TV / Google TV, Samsung Tizen, LG webOS,
   Sony BRAVIA, Fire TV, Roku and Vestel over your own network — optional, and IR keeps working
   without it. See [Optional Wi-Fi control](#optional-wi-fi-control).

Infrared is one-way: Android can report that a pattern was transmitted, but nothing can tell you
whether the TV understood it. That is why every test here is a Volume Up burst, and why those
buttons carry their own labels.

## Choosing a remote

1. Open **REMOTES**. Pick your brand, then the model or remote whose name matches your handset. The subtitle shows the map's evidence tier, key count, mixed-protocol status and whether it has a volume key.
2. Use **TEST VOL +** first. It sends only a harmless Volume Up burst so you can judge by the TV's volume bar.
3. Use **MORE KEYS** for source keys that have no dedicated button. Each entry shows its protocol and address/command, or its raw segment count.
4. No brand is preselected. Type in the search box to filter the 117 brands, or scroll the alphabetical list. After choosing a map, U-Mote offers a **VOLUME +** test before saving.
5. Don't know the model? **AUTO-FIND BY VOLUME UP** tries every map with one harmless Volume Up burst per numbered step and shows the number, e.g. "#64". When the TV's volume jumps, confirm that number and U-Mote saves the matching map. It only starts when you start it, it never sends Power, and it never saves a map you did not confirm.

   **About the VOLUME UP key.** While the scan dialog is open it consumes VOLUME UP
   (`OnKeyListener` returning `true`), which is why the rocker steps the sweep instead of the media
   volume. Whether a particular handset still applies its own volume step before the dialog sees the
   key is device behaviour this project has not measured — so since 2.6.1 the dialog **watches** it:
   it reads the media volume when it opens and again after every key press, and if it changed it
   says so on screen ("moved from 5 to 6 — that is the handset's own step, not the sweep"). It never
   changes the volume back. It watches the media stream only, so a phone that routes VOLUME UP to a
   different stream still cannot be seen. Only Volume Up is transmitted to the TV, and VOLUME DOWN is
   deliberately left alone, so it still changes the phone's volume as usual.
6. Unmapped keys are disabled. U-Mote never invents a code by copying another remote's table.

Infrared is one-way. Android can report that it transmitted a pattern, but cannot tell whether the TV understood it. A **Power** test can toggle the set, so keep power out of automatic discovery and test it manually only when the TV state is known.

## What changed

Latest first. The full history, with the reasoning and the caveats, is in [`CHANGELOG.md`](CHANGELOG.md)
and on each [release page](https://github.com/DLinacre/u-mote/releases).

### 2.6.1 — 48dp for real, contrast measured, and the volume observed (current, version code 30)

- **The 44dp floor was hiding smaller controls.** Shared styles still declared 28–46dp, and the
  2.6.0 gate only read the layout's own attributes. Every style is 48dp now, every layout is
  checked, and the gate follows the style chain — which immediately found four short controls in
  the welcome wizard (36–46dp) and the clickable SHOW SUPPORT row, now all 48dp.
- **Buttons grow with your font size** instead of clipping their label at a fixed height.
- **Auto-Find reports your phone's media volume** when it moves mid-scan, instead of claiming it
  cannot. It watches the media stream and never changes the volume back.
- **Contrast is measured by a test** — WCAG AA, eleven text pairs and six button labels — and the
  tightest pair, the POWER label at 4.59:1, has its own test.

### 2.6.0 — easier to hit, easier to back out of (version code 29)

- **Every control is at least 44dp tall**, including the tools button that used to be 30×28dp and
  the REMOTES / MORE KEYS / DEVICES dock that used to be 34dp. See [Accessibility](#accessibility).
- **Back closes the TOOLS panel** instead of leaving the app with it open.
- **A one-time "New in U-Mote" screen after an update** says what changed in the build you just
  installed, once per version code, with the ♥ Support link. A fresh install never sees it.
- **CI now refuses a build that shrinks a control below 44dp** or leaves a clickable view with no
  text and no `contentDescription`, and checks that the app and the website publish the same
  support address.

### 2.5.9 — support link, and an honest Auto-Find note (version code 28)

- **♥ SHOW SUPPORT sits under the header**, where the layout fix left room. It opens
  [paypal.me/dlinacre16](https://www.paypal.me/dlinacre16) in the phone's browser. Nothing is
  gated behind it and nothing is stored — see [Support](#support).
- **The website has the same ask**, in a section of its own, in the same words.
- **The Auto-Find tip no longer claims the handset volume can never move.** The dialog does
  consume VOLUME UP while it is open — that is why the rocker steps the sweep — but whether a
  phone applies its own volume step first is device behaviour this project has not measured, and
  the old wording said it never happened. The tip, the code comment and the site now say what the
  code does and what it cannot promise.

### 2.5.8 — layout fix for Android 15+ (version code 27)

- **Nothing sits under the system bars any more.** Android 15 draws every app edge to edge for
  SDK 35+ targets (and the opt-out is ignored from 16), so the header was under the status bar and
  the bottom row under the navigation buttons. The root view is now padded by the system bar and
  cutout insets; versions below Android 15, which still fit the window, are untouched.

### 2.5.7 — updater bug fixes (version code 26)

- **Cancel now cancels.** The download dialog is deliberately not cancelable, and nothing dismissed
  it on the cancel path, so pressing Cancel left a modal "Updating…" panel on screen for good.
- **A short download is no longer installable.** A truncated transfer still begins with the ZIP
  magic and passes the "is this an APK" check; the digest caught it when one was published, but a
  release without one went to the installer with a partial file. Transfers are now checked against
  `Content-Length`.
- **An unreadable published digest now stops the update** instead of being treated as "no digest".
  That case is the one the check exists to prevent, so it fails closed and says why.
- Also: `version.json` reads are capped, the auto-find step cache is keyed on the loaded catalogue
  rather than its count alone, and the two documented verification tools print one-line errors
  instead of Python tracebacks.

### 2.5.6 — verified updates (version code 25)

- **Updates you can verify.** Each release publishes its APK's SHA-256. The updater hashes the
  download and installs it only when it matches; anything else is deleted, with the published and
  received digests shown and a link to the release page. Older releases without a digest still
  install and say so rather than implying a guarantee that does not exist.
- **The digest comes from the signed file.** `tools/stamp_apk_sha256.py` stamps it from the APK CI
  just signed and re-checks it; the publish workflow refuses a release whose digest is missing or
  differs.
- **Docs.** [`docs/VERIFYING_RELEASES.md`](docs/VERIFYING_RELEASES.md) explains hand-checking; a CI
  gate now fails the build if any document names a signing certificate other than the real one.

### 2.5.5 — IR Auto-Find, numbered (version code 24)

- **Every IR map, numbered.** One harmless Volume Up burst per step across the whole catalogue;
  whatever number moves the volume is the map that works — e.g. "64 made the volume increase".
  Nothing is saved before you confirm, and Power is never sent.
- **Three ways to drive it:** auto-sweep (1.8 s per step), **SEND NEXT VOL +**, or your phone's own
  **VOLUME UP** key (the dialog consumes it, so the handset volume never changes). A **WAS IT ONE OF
  THESE?** row keeps the last three numbers one tap away.
- **Under a hundred steps, not four hundred:** maps that share an identical Volume Up waveform get
  one number, and confirming it lists every map that sends that code so you pick your real TV.

<details>
<summary><b>Earlier releases (2.0.0 – 2.3.0)</b></summary>

### What is new in 2.3.0

- **Genuine Samsung Tizen, LG webOS, and Sony BRAVIA local network controllers.**
  - **Samsung Tizen (2016+, `samsung`):** Queries `http://<ip>:8001/api/v2/` for model and `wifiMac`, pairs over Secure WebSocket `wss://<ip>:8002/api/v2/channels/samsung.remote.control?name=<base64>&token=<token>` with pinned TLS certificate and Keystore-encrypted persistent token, and dispatches `ms.remote.control` (`SendRemoteKey` + Base64 `SendInputString`) and `ed.installedApp.launch`.
  - **LG webOS (`lg`):** Connects via SSAP (`wss://<ip>:3001` with pinned TLS certificate or `ws://<ip>:3000` fallback), persists the Keystore-encrypted `client-key` after the `PROMPT` handshake, and opens the secondary pointer socket via `ssap://com.webos.service.networkinput/getPointerInputSocket` for both remote buttons (`type:button\nname:...\n\n`) and 2D touchpad cursor movement/clicking (`type:move`/`type:click`).
  - **Sony BRAVIA (`sony`):** Uses official Sony IP Control: `POST /sony/ircc` (`SOAPACTION: "urn:schemas-sony-com:service:IRCC:1#X_SendIRCC"`) for remote buttons, `/sony/system` (`getSystemInformation`, `getRemoteControllerInfo`), `/sony/audio` (`setAudioVolume`, `setAudioMute`), and `/sony/appControl` (`setActiveApp`, `setTextForm`) authenticated with a Keystore-encrypted `X-Auth-PSK`.
- **AndroidKeyStore AES-256-GCM encryption for all private keys and tokens (`KeyProtector`, `SecureTokenStore`).** Android TV's RSA key (`atv_client.key.enc`) and Fire TV's ADB RSA key (`adb_key.pk8.enc`) are migrated in-place from legacy plaintext keys (`atv_client.key`, `adb_key.pk8`) by verifying the public/private keypair match before atomically writing the `.enc` envelope and zero-filling/removing the plaintext key—preserving existing paired TVs.
- **Complete Android 17 (`targetSdk 37`) `ACCESS_LOCAL_NETWORK` enforcement.** Centralised `LocalNetwork.resolveLocal()` and `LocalNetwork.requirePermission()` gate every LAN socket, HTTP request, WebSocket, ADB connection, and Wake-on-LAN packet—including mid-session revocation—while infrared remains completely permission-free.
- **Honest text-entry validation (`TextInputValidator`).** Per-protocol character/length validation for Android TV, LG webOS, Samsung Tizen, Sony BRAVIA, Roku (printable ASCII ≤ 64 chars), Fire TV (printable ASCII without shell metacharacters), and Vestel (explicitly disabled). The text field is cleared only when the protocol frame is accepted.
- **Remote layout modes, macros, themes, voice input, and IR waveform inspector.** Switch between Standard, Compact, Touchpad (enabled only on controllers with real 2D pointer support such as LG webOS), Numpad, Keyboard, and Media layouts; run multi-step macros with step-by-step preview and disruptive-action confirmation; switch between 4 WCAG-verified themes (Obsidian Dark, OLED Pitch Black, Daylight Light, High Contrast); use Android speech recognition for voice commands or TV text entry; and filter the 397-map IR browser by brand, protocol, or control type with long-press waveform inspection.
- **Version 2.3.0 (code 11).** See [`docs/RELEASE_2.3.0_REPORT.md`](docs/RELEASE_2.3.0_REPORT.md) and [`docs/PHYSICAL_VALIDATION_PLAN.md`](docs/PHYSICAL_VALIDATION_PLAN.md).

### What is new in 2.2.1

- **Local network is a closed allow-list.** `LanHttp` now resolves every TV URL once, refuses any public/multicast address and any port a TV protocol does not use, connects to the validated address (not the hostname), refuses user-info/fragments, never follows a 3xx, and rejects malformed, truncated or oversized bodies and chunk framing. Vestel DIAL and Roku SSDP replies must point back at the responder; `Application-URL` is checked too.
- **Android TV pins only after pairing succeeds.** A pairing handshake keeps its candidate certificate in memory. The pin is committed only when the TV confirms the six-character code. A changed certificate fails closed with an explicit Forget/re-pair instruction; normal connections cannot create or replace a pin.
- **Roku keys are honest.** Fake `stop`, `source`/`hdmi`, `netflix`/`youtube`, `menu`/`exit` and numeric mappings are gone. Volume keys are offered only on Roku TVs, and Netflix/YouTube shortcuts launch only channel IDs that `/query/apps` actually reported. Literal text is path-encoded.
- **Android 17 (API 37).** The app compiles and targets API 37 on AGP 9.5.2/Gradle 9.6.0, declares `ACCESS_LOCAL_NETWORK`, and requests it at the point of use for discovery, manual connections, pairing, saved-device reconnect and Wake-on-LAN. A revoked grant blocks network actions and re-prompts; fused IR remains permission-free. Android 7.0 (API 24) is still supported.
- **Security tests and device-library tests.** The JVM suite now covers address/port policy, redirect and body-limit handling, pin lifecycle decisions, Roku mapping/app parsing, and multi-TV library isolation.
- **Version 2.2.1 (code 10).**

### What is new in 2.2.0

- **Amazon Fire TV control** — Fire OS does not speak Android TV Remote v2, so U-Mote now uses the Fire TV's own network ADB service (TCP 5555). Discovery uses mDNS `_amzn-wplay._tcp` and DIAL identification; the first connection shows the Fire TV's "Allow USB debugging?" dialog. The adapter performs the ADB CNXN/AUTH handshake, stores an RSA identity in app-private storage, and sends key events such as `input keyevent 3`. ADB debugging must be enabled first: Settings → My Fire TV → About → tap the device name seven times, then Settings → My Fire TV → Developer Options → **ADB debugging**.
- **No JVC default** — the app no longer preselects, promotes or falls back to a JVC remote. Until you choose a TV, the IR pad is disabled and says **Choose your TV**. The brand browser is alphabetical with a search box; no manufacturer is pinned to the top.
- **Honest Fire TV limits** — volume keys go through the Fire TV's own key events and normally reach the TV over CEC/IR when configured. U-Mote cannot read the resulting volume, and Power may sleep the Fire TV or do nothing depending on the TV. No state is invented.
- **Version 2.2.0 (code 9).**

### What was new in 2.1.0

- **A real first-run choice** — the app opens with **FIND MY TV** and **USE INFRARED**, explains that compatible TVs can be discovered automatically, and does not ask for an account, sign-in, API key or cloud service. Phones without an IR emitter get an explicit explanation and a Wi-Fi path instead of a dead end.
- **Roku control and discovery** — SSDP `roku:ecp` replies are verified against `/query/device-info` before a device is shown, then keys use Roku's External Control Protocol on port 8060. No channel IDs are guessed.
- **Saved multi-TV library** — name each TV, assign a room, remember its IR profile and reconnect without one device overwriting another (APK-private storage; no sync).
- **Android TV certificate pinning** — the previous trust-all TLS manager is gone. The certificate is pinned only after the TV confirms the pairing code; every later connection must match it, and a changed certificate fails closed with a Forget/re-pair instruction.
- **Locked-down network stack** — Android's platform cleartext HTTP is disabled by a network-security config. The only plaintext traffic is U-Mote's own bounded HTTP/1.1 socket client to the TV address the user selected.
- **Independent catalogue audit in CI** — `tools/audit_universal_db.py` re-reads every record and checks ids, key counts, protocol ranges, provenance, raw patterns and Android's 2-second limit.
- **Version 2.1.0 (code 8).**

### What was new in 2.0.0

- **Universal TV browser** — 397 Flipper-IRDB TV maps, 10,865 mapped keys and 117 brands, grouped brand-first. Samsung (57), LG (37), Sony (26), Panasonic (21), Philips (20), Hisense (14), Vizio (14), TCL (12), Toshiba (11) and Sharp (10) lead the catalogue.
- **All Flipper IR protocol families implemented and timing-tested** — NEC, NEC extended, NEC42, NEC42 extended, Samsung32, RC5, RC5X, RC6, SIRC, SIRC15, SIRC20, Kaseikyo, RCA, Pioneer and JVC, plus raw-timing passthrough.
- **Per-key protocol fidelity** — 72 source maps mix protocols (for example an LG remote using NEC and SIRC20); each key keeps its own protocol, address, command and carrier instead of being flattened to one guess.
- **New identity** — U-Mote, application ID `com.umote.remote`, version 2.0.0 (code 7).
- **Curated JVC maps retained** — the five 1.5.0 JVC profiles remain selectable under the JVC brand, with their capture/database evidence intact.
- **Licence compliance** — libwiiir's Apache-2.0 notice and the Flipper-IRDB CC0 provenance are recorded in [`NOTICE`](NOTICE) and [`THIRD_PARTY_NOTICES.md`](THIRD_PARTY_NOTICES.md).

</details>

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
| Automatic search | user-initiated only — numbered Volume Up sweep, never Power |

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

## Included controls

The main pad covers Power, volume, mute, channels, digits, source, navigation, OK, back, home, menu, exit, media transport, colour keys and app shortcuts where the selected map has them. **MORE KEYS** exposes everything else the map contains — inputs, aspect, sleep, picture/sound modes, teletext, tuner and transport extras. Universal maps routinely expose 20–35 keys; some expose more than 60.

## Optional Wi-Fi control

Wi-Fi control is optional and covers:

On Android 17+, the first local-network action asks for **Access local network devices** (Nearby devices group). The app checks the grant before discovery, connection, pairing, saved-device reconnect, every command/text/app-launch action, and Wake-on-LAN; denying or revoking it leaves infrared available.

| Family | Discovery / Probe | Control | What the user may need to enable |
|---|---|---|---|
| Android TV / Google TV | mDNS `_androidtvremote2._tcp` | Android TV Remote v2 over TLS on 6466, six-character pairing code, Keystore-encrypted client RSA key | Pair once with **LINK TV** |
| Samsung Tizen (2016+) | SSDP `RenderingControl`/`RemoteControlReceiver` + `:8001/api/v2/` | SmartView WSS on 8002 with pinned TLS cert and Keystore-encrypted token (`ms.remote.control`) | Approve the on-TV *Allow U-Mote* prompt on first connection |
| LG webOS | SSDP `webos-second-screen` + `:3001`/`:3000` | LG SSAP (`WSS :3001` / `WS :3000`) with Keystore-encrypted `client-key` + `getPointerInputSocket` for buttons and 2D touchpad | Enable *LG Connect Apps* and accept the on-TV pairing prompt |
| Sony BRAVIA | SSDP `ScalarWebAPI` + `/sony/system` | Sony IP Control: `POST /sony/ircc` SOAP (`X_SendIRCC`) + `/sony/*` JSON-RPC with Keystore-encrypted `X-Auth-PSK` | Enable *Home Network Setup → IP Control → Authentication: Normal and Pre-Shared Key* |
| Roku | SSDP `roku:ecp`, verified by `/query/device-info` | Roku ECP HTTP on 8060; app shortcuts only for channels returned by `/query/apps` | Settings → System → Advanced → Control by mobile apps |
| Amazon Fire TV | mDNS `_amzn-wplay._tcp` and DIAL identification | Fire TV network ADB on 5555 (`CNXN`/`AUTH` with Keystore-encrypted key, `input keyevent`) | Enable Developer Options (About → tap device name 7×), then **ADB debugging**; approve the on-TV prompt |
| Vestel-built Smart TV | SSDP DIAL description, identified as Vestel/JVC/Toshiba/Hitachi or `:56791`/`:56792` | DIAL launch plus `vr/remote` XML key endpoint | TV's mobile-app / remote-control setting |

Discovery only lists families with an implemented, tested control path; a UPnP reply alone is not presented as a supported TV. Manual IP entry remains available when multicast is blocked. **The IR path needs no network at all.**

Wi-Fi credentials are not used. Android TV pairing identities live in the app's private storage; the TV's certificate is pinned only after pairing succeeds and is never replaced by a normal connection. Fire TV uses an app-private RSA key for ADB authentication; the Fire TV shows an Allow dialog the first time. No other manufacturer is claimed without a real control implementation.

## Build and test

```bash
gradle :app:testDebugUnitTest
gradle :app:assembleDebug
```

CI validates the shipped catalogue, runs the JVM regression suite and runs Android lint before assembling the APK. The suite currently contains **181 JUnit tests**, including:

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

## Docs

| Document | What it answers |
|---|---|
| [`docs/VERIFYING_RELEASES.md`](docs/VERIFYING_RELEASES.md) | Is this APK the one the project published, and is it their signature? What a check does not prove. |
| [`docs/COMPATIBILITY.md`](docs/COMPATIBILITY.md) | Per-platform evidence: what is implemented, what is tested, what is unverified. |
| [`docs/REMOTES.md`](docs/REMOTES.md) | Where every IR map came from and what its evidence tier is. |
| [`docs/IR_PROTOCOLS.md`](docs/IR_PROTOCOLS.md) | Protocol families, timing, and their sources. |
| [`docs/PHYSICAL_VALIDATION_PLAN.md`](docs/PHYSICAL_VALIDATION_PLAN.md) | The ten-minute test that would upgrade any row to "confirmed". |
| [`docs/RELEASE_SIGNING.md`](docs/RELEASE_SIGNING.md) | Release key, its history, how releases are signed and backed up. |
| [`CHANGELOG.md`](CHANGELOG.md) | Every version, with the reasoning behind each change. |

## Source and evidence

- **Flipper-IRDB**, CC0-1.0: <https://github.com/Lucaslhm/Flipper-IRDB>. Universal catalogue source and the JVC capture fixtures.
- **libwiiir / libwiiuir**, Apache-2.0: <https://github.com/quatric/libwiiir>. Reference for protocol timing tables, bit layouts and frame construction. Ported to Java with attribution in [`NOTICE`](NOTICE).
- **JVC**, [Infrared Remote Control Code / Physical Specification](https://support.jvc.com/consumer/support/documents/RemoteCodes.pdf): 37.9 kHz ±0.4 kHz carrier, pulse/header timing and word-gap formula for the curated JVC encoders.
- **LIRC remotes database**, `probonopd/lirc-remotes` at commit `e4a7580`, [`remotes/jvc/`](https://github.com/probonopd/lirc-remotes/tree/master/remotes/jvc): named JVC television and TV/VCR remotes used only for additional command facts. No LIRC configuration files are redistributed.
- **Android**, [`ConsumerIrManager`](https://developer.android.com/reference/android/hardware/ConsumerIrManager): IR availability, carrier ranges and transmission limits.

## Physical test checklist (not yet completed)

Before claiming a map works on a television, record the exact handset, TV model and region, original remote model, selected map, app/APK version, carrier report, and observed result for each key. With Wi-Fi disabled, test Power carefully (only after confirming current TV state), Volume Up/Down, Mute, Channel Up/Down, Source, navigation, OK, Back, Menu and each number key. Repeat across brands and model families. Report pass/fail/ambiguous per key; app logs, passing unit tests and a database entry do not qualify as physical verification.
