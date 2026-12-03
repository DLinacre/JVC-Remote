# Changelog

Every version that was released, newest first, with version codes. Each entry says what
changed and why; nothing here is a compatibility claim. For the download itself see the
[releases page](https://github.com/DLinacre/u-mote/releases), and for checking one see
[docs/VERIFYING_RELEASES.md](docs/VERIFYING_RELEASES.md).

## 2.6.1 — version code 30

Closes the three gaps 2.6.0 named. Two of them turn out to have been wider than the release said.

### Fixed

- **The 44dp floor was not the whole story: the shared button styles still said 28–46dp.** The
  2.6.0 check read the layout's own attributes, so a button that took its size from
  `@style/RemoteButton`, `@style/ColourButton`, `@style/StatusPillButton` or
  `@style/SmallUtilButton` kept whatever the style declared — 28dp for a status pill, 38dp for a
  colour key, 40dp for a utility button. Every style now declares `minHeight`/`minWidth` 48dp, the
  layout agrees, and the gate resolves the style chain instead of trusting the attribute.
- **Every layout is covered, not just the remote screen.** `dialog_welcome.xml` is in the check now, and it
  immediately found four more controls below the floor: FIND TV (46dp), USE INFRARED (46dp), AUTO-FIND
  (42dp) and the manual IP entry (36dp). All four are 48dp. The SHOW SUPPORT strip, which is a clickable
  row rather than a button, also gained a 48dp `minHeight`, and CONNECT gained a 48dp `minWidth`.
- **48dp, not 44dp.** Android's recommendation is 48dp; 2.6.0 settled for 44 and said so. The floor
  is now the recommendation itself: no control is smaller than 48dp in a fixed dimension, and the
  D-pad (56dp), OK (68dp) and volume/channel keys (54dp) stay larger.

### Changed

- **Buttons grow instead of clipping.** A button's height is now `wrap_content` with a 48dp
  minimum, so a large system font makes the button taller rather than cutting the label off at a
  fixed height. The floor and the growth are both checked: a `wrap_content` control must declare a
  `minHeight` of at least 48dp, and every text size in every layout and style must be in `sp`, the
  unit that follows the user's font-size setting.
- **Auto-Find reports your phone's media volume when it moves.** The dialog cannot stop a handset
  applying its own volume step before the key reaches the app, so it no longer claims otherwise: it
  reads the media volume when the dialog opens, reads it again after each VOLUME UP press, and if it
  changed it says so — "moved from 5 to 6 … that is the handset's own volume step, not the sweep".
  It never changes the volume back: a user who turned the phone down meant it. It watches the media
  stream, so a phone that routes VOLUME UP somewhere else still cannot be seen; that limit is
  written in the README rather than glossed over.

### Added

- **Contrast is now measured, not asserted.** `ContrastTest` resolves the palette in `colors.xml`
  and the default `<solid>` fill of each button drawable, then applies WCAG's formula: eleven text
  pairs and six button-label pairs must reach the AA ratio of 4.5:1. The tightest pair in the app is
  the white POWER label on its red, at 4.59:1, and it now has its own test so a future theme change
  fails the build before it ships. What this measures is the declared colour, not a gradient, a
  pressed state, or what a screen does with it.
- The touch gate also covers `ImageButton` and any view marked `clickable="true"`, in every layout
  and through the whole style chain.

## 2.6.0 — version code 29

A quality release: nothing new to control, everything already there made easier to hit, easier to
back out of, and easier to trust. No claim in it depends on a device this project does not have.

### Changed

- **Every control on the remote screen is at least 44dp tall.** The tools button was 30×28dp, the
  MODE / TEST VOL + / FIND TV row was 32–38dp, the REMOTES / MORE KEYS / DEVICES dock was 34dp, and
  the colour and playback keys were 38–42dp. All of them are now 44dp in both fixed dimensions.
  Android's own recommendation is 48dp and the D-pad (56dp), OK (68dp) and volume/channel (54dp) keys
  already exceed it; 44dp is the floor this project enforces from here on rather than a claim that
  44dp is ideal. Nothing was made smaller, and `0dp` widths are still measured by the layout weight.
- **Back closes the TOOLS panel before it leaves the app.** The panel is drawn over the remote, so
  Back used to exit with it still open and the only way out was finding HIDE again. Both dispatch
  paths are wired: from Android 15 the system routes back through the predictive dispatcher, which
  never calls `onBackPressed`, so the app registers an `OnBackInvokedCallback` on API 33+ **and**
  keeps the legacy override for older releases. This build still carries no AndroidX.
- **A one-time "New in U-Mote" screen after an update.** It states what changed in the build you just
  installed, once per version code, and offers the same ♥ Support link as the header. A fresh install
  never sees it — the welcome wizard already explains the app — and it will not stack on top of the
  wizard if both are due.

### Added

- **CI now fails a build that shrinks a control or leaves one unlabelled.**
  `LayoutAccessibilityTest` parses `activity_main.xml` and asserts two things: every clickable view or
  button has a fixed dimension of at least 44dp, and every one of them has either its own text or a
  `contentDescription`. It also checks that the app and the website publish the same support address,
  so a typo in one cannot silently disagree with the other.
- What that gate does **not** do: it reads the layout file, not a rendered screen. It cannot see
  contrast, font scaling, TalkBack's actual output or how a button feels. Those remain unmeasured,
  and the README says so.

## 2.5.9 — version code 28

### Added

- **A SHOW SUPPORT strip under the header**, at the top of the remote screen. It is a plain
  link: tapping it opens [paypal.me/dlinacre16](https://www.paypal.me/dlinacre16) in whatever
  browser the phone has. Nothing in the app is gated behind it — every map, every WiFi
  controller, the updater and the diagnostics are free whether or not anyone taps it. There is
  no in-app payment, no account and no "premium" state; if no app on the phone can open an
  https link, the URL is shown in a toast instead of the tap doing nothing.
- **A support section on [u-mote.vercel.app](https://u-mote.vercel.app)** saying the same thing
  in the same words: free, no ads, no paid tier, tips welcome.

### Fixed

- **The Auto-Find tip over-claimed.** It said the handset volume "never changes while you scan".
  What the code actually does is consume the VOLUME UP key while the dialog is open
  (`OnKeyListener` returning `true`), which is why the key steps the sweep at all — but whether
  the phone applies its own volume step before that listener sees the key is device behaviour,
  and this project has not measured it on any handset. The tip, the code comment and the site
  now say exactly that: the intercept is real, the outcome is not guaranteed, and if the
  handset volume moves during a scan it is the phone's own step, not the sweep. Only Volume Up
  is transmitted to the TV, and VOLUME DOWN is deliberately left alone.

## 2.5.8 — version code 27

### Fixed

- **The header sat under the status bar and the bottom row under the navigation buttons**
  (reported with a screenshot from a 2.5.7 install on a Fire TV remote layout). From Android 15
  the system draws every app edge to edge when it targets SDK 35 or newer, and the legacy
  `windowOptOutEdgeToEdgeEnforcement` opt-out is ignored from API 36 — this app targets 37. The
  layout was written for a window that fitted the system bars, so the top brand bar
  (`U-MOTE v…`) was drawn beneath the clock and battery icons, and the last row
  (`SOURCE / 0 / LAST`) beneath the three navigation buttons.
  `MainActivity.applySystemBarInsets()` now pads the root scroll view by the system bar and
  display-cutout insets, so content starts below the status bar and ends above the navigation
  bar. Versions below API 35 are untouched: they still fit the window, and padding them would
  shift the same layout twice. If a device does fit the window, the insets arrive already
  consumed and the padding stays at zero, so the fix cannot double up.
- The root background is now the header gradient rather than a flat fill, so the strip revealed
  behind the status bar matches the top of the header instead of ending in a visible seam.

## 2.5.7 — version code 26

Four defects in the 2.5.6 updater, found by reading the failure paths rather than the happy one.

### Fixed

- **Cancelling a download left a stuck dialog.** The progress dialog is deliberately not
  cancelable, and only the success, integrity-failure and exception paths dismissed it — so
  pressing **Cancel** stopped the download and left a modal "Updating to U-Mote…" panel on
  screen until the app was killed. Both the cancel return and the cancel-during-failure path
  now dismiss it.
- **A download that stopped early could be installed.** `isValidApkFile` checks a ZIP magic
  number and a minimum size, and a truncated transfer still satisfies both. When the release
  published a digest the mismatch caught it, but a release without one (2.5.5 and earlier) went
  straight to the installer with a partial file. The transfer is now compared against
  `Content-Length` and a short read fails the download, so the partial file is deleted and the
  user is told, rather than installing whatever arrived.
- **A published-but-unreadable digest was treated as "no digest".** `UpdateIntegrity.verify`
  returned `NO_HASH` for any value that was not 64 hex characters, which meant a release that
  *did* publish something unreadable would install while the app said no digest existed. That is
  the one thing this feature is supposed to prevent. It is now a separate `BAD_DIGEST` outcome:
  the download is deleted, nothing installs, and the dialog says the published digest cannot be
  read and points at the release page. The update dialog warns before the download starts too.
- **`version.json` was read without a size limit.** The response is a few hundred bytes from a
  fixed GitHub URL, but `readAll` would have buffered any length into memory. Capped at 64 KiB.

### Also

- `IrAutoScan.steps()` cached on the catalogue *count* alone, so a same-sized replacement list
  would keep serving numbers that point at maps no longer loaded. The cache now also keys on the
  loaded universal list.
- `tools/stamp_apk_sha256.py` and `tools/verify_apk_signature.py` are documented as commands a
  person runs by hand; a missing or unreadable file printed a Python traceback. Both now print one
  line (`FAIL:` / `MISSING:`) and exit non-zero, and `--clear`/`--check` are mutually exclusive.

### Tests

- `UpdateIntegrityTest` asserts the malformed-digest outcome is `BAD_DIGEST`, that it never
  reaches `VERIFIED`, that `isUnusableDigest` distinguishes present-but-broken from absent, and
  that the message for it never claims the release published no digest.

## 2.5.6 — version code 25

### Added

- **Verified in-app updates (`UpdateIntegrity`, `UpdateChecker`, `InAppUpdater`).**
  - Every release now publishes the signed APK's SHA-256 as `apk_sha256` in
    `apk/version.json`. The updater hashes the download as it verifies it and
    installs only when the digest matches the published value; a mismatch or an
    unreadable file is deleted and the owner is shown what was expected and what
    arrived, with a button to the official release page. Nothing is installed.
  - A successful check reports "Update verified — SHA-256 matches the published
    build", and the update dialog states up front whether the release publishes a
    digest. Releases without one (older builds) still install and rely on
    Android's package signature check, which the app says plainly instead of
    implying a guarantee it cannot make.
  - `UpdateChecker.Info` carries the digest through to the downloader; the
    comparison logic is pure Java (`UpdateIntegrity`) with streaming hashing so a
    large APK never has to be held in memory.

### Changed

- **The published digest is generated from the exact signed APK.**
  `tools/stamp_apk_sha256.py` writes `apk_sha256` in `version.json` from the file
  CI just signed and verifies it again with `--check`; the unsigned hand-off path
  clears the field instead of leaving a digest that belongs to another file. The
  publish workflow refuses any release whose `apk_sha256` is missing or does not
  match the APK, so the APK, `apk/U-Mote.apk.sha256` and `version.json` can no
  longer disagree.

### Documentation

- `docs/VERIFYING_RELEASES.md` states what a digest check proves and what it does
  not: how to compare a download against `version.json`, how to check the signing
  certificate with `apksigner`, and the explicit caveat that a build from 2.5.5 or
  earlier has no digest check of its own. It is linked from the README download
  section and the site.
- `tools/audit_docs_fingerprint.py` runs in CI before the build: any document
  that names a signing certificate must name the enforced one, and the withdrawn
  `F3:70:0B:D8:…` value can never return. APK digests are not confused with
  certificates, so honest per-release digests stay allowed.
- The README was reorganised around the questions a reader actually arrives with — what it is,
  whether their phone can do it, how to install it, how to start — with the 2.0.0–2.3.0 history
  moved into a collapsed block instead of sitting between the download and the instructions.
- Every release page now carries the same footer: where that version sits, whether it publishes a
  digest, and what to check instead, plus a link to the full recipe. This file gained the missing
  entries for 2.3.5, 2.3.6, 2.4.0, 2.5.0, 2.5.1, 2.5.2 and 2.5.3, so no shipped version is
  undocumented here.
- README's download section carried a stale signing claim (the
  `F3:70:0B:D8:…` fingerprint never signed a shipped APK) and a stale APK digest
  from 2.2.1; both now point at the fingerprint CI enforces and at the digest the
  release itself publishes. Its test count said 150; the suite is 181.

### Tests

- `UpdateIntegrityTest` covers digest normalisation (case, colons, whitespace),
  malformed-digest rejection, streaming hashing of data larger than the buffer,
  and every verify result: match, mismatch, absent digest, malformed digest and
  missing file.
- `VersionMetadataTest.publishedApkDigestNeverDescribesADifferentFile` fails the
  build if `apk/version.json`'s digest does not describe the committed APK or
  disagrees with `apk/U-Mote.apk.sha256`.

## 2.5.5 — version code 24

### Added

- **IR Auto-Find — every IR map, numbered Volume Up sweep (`IrAutoScan` + `MainActivity`).**
  - New **AUTO-FIND BY VOLUME UP** flow, reachable from the setup wizard, the brand
    browser and each brand's model list. Point the phone at the TV and U-Mote sends
    one harmless Volume Up burst per numbered step, so the number on screen ("#64")
    is the map that made the volume move.
  - Three ways to drive it: an automatic sweep every 1.8 s, a single **SEND NEXT
    VOL +** step, or the phone's own **VOLUME UP** key — which is consumed by the
    dialog, so the handset volume never changes while scanning.
  - Steps are de-duplicated by the exact encoded Volume Up waveform: the catalogue
    reuses the same NEC / Samsung32 volume codes across dozens of models, so roughly a hundred numbered steps cover all 402 maps instead of four hundred wasted bursts.
  - Confirming a number shows every map that sends that identical code (brand,
    model, key count) so the owner picks their real TV, then saves that map and
    switches to IR mode. A **WAS IT ONE OF THESE?** row keeps the last three numbers
    one tap away, because a human reaction can lag a sweep step by one.
  - Only Volume Up is ever transmitted — never Power — and nothing is saved without
    an explicit confirmation. `IrBrowserFilter.brandOf()` now provides the brand
    extraction shared by the picker and the sweep.
- **Tests:** `IrAutoScanTest` proves steps are contiguous and 1-based, only Volume Up
  is encoded, no waveform repeats, every sendable Volume-Up map is reachable exactly
  once, curated JVC maps lead the sweep, and the numbered wording/chooser helpers are
  stable.

### Improved

- `MainActivity.brandOf()` now delegates to `IrBrowserFilter.brandOf()` so the brand
  browser and the auto-find sweep can never disagree about a map's brand.
- Sweeping pauses automatically when the app leaves the foreground or the dialog is
  dismissed, so no IR is emitted in the background.

## 2.5.4 — version code 23

### Fixed & Improved

- **Multi-TV Shared-House Discovery & Non-Blocking SSDP/mDNS Pipeline (`VestelClient`,
  `DiscoveryManager`, `RokuClient`).**
  - Decoupled SSDP UDP M-SEARCH packet reception from HTTP UPnP/DIAL XML probing
    using a parallel 8-thread probe pool so a slow router or printer never stalls
    the UDP receive buffer when multiple TVs reply on the same Wi-Fi.
  - Added a sequential `NsdManager.resolveService` queue with automatic retry on
    `FAILURE_ALREADY_ACTIVE` so concurrent mDNS advertisements (`_androidtvremote2._tcp.`,
    `_googlecast._tcp.`, `_airplay._tcp.`) in multi-TV households all resolve cleanly.
  - Prioritised `/proc/net/arp` neighbour IPs at the start of the `/24` subnet sweep
    and expanded verification for ports `8009`, `56789`–`56792`, `12345`, `6467`, and `1986`.
- **Full JVC TV Family Identification & Control (`VestelClient`, `FireTvClient`,
  `RokuClient`, `DiscoveryManager`, `MainActivity`).**
  - Detects and clearly labels all four JVC TV platforms: **JVC Fire TV Edition**
    (`LT-..CF..`, `AFTT`/`AFTJMST12`), **JVC Smart TV (SmartCenter)** (`LT-..C..`,
    Vestel `MB130`/`MB211`/`MB180`), **JVC Android TV / Google TV** (`LT-..CA..`,
    `LT-..VA..`), and **JVC Roku TV** (`LT-..CR..`, `RokuClient.vendorName`).
  - Added `DiscoveryManager.mergeDevice` so rich SSDP/DIAL brand and model metadata
    automatically upgrades generic port-scan entries on the same IP.
  - Added JVC/Vestel SmartCenter port `12345` (`/apps/SmartCenter`, `/apps/vr/remote`)
    and legacy TCP port `1986` support alongside ports `56789`–`56792`.
  - Preserved JVC friendly names in `FireTvClient` (`setNameHint`) and added guided
    JVC Fire TV Edition Developer Options instructions (`Settings → Device & Software → About`)
    plus a 1-tap Infrared fallback when ADB port `5555` is closed.
- **Multi-TV Room Identification & Cross-Listed JVC IR Maps (`MainActivity`, `IrBrowserFilter`).**
  - Added a **TEST VOL + (IDENTIFY)** button on each discovered TV card in **Find my TV**
    so users in a shared house can nudge Volume + on any candidate TV before connecting.
  - Cross-listed JVC/Vestel Freeview Play RC5 (`bush-bush-tv-dled32287hdcntdfvp-018`),
    JVC Fire TV Edition NECext (`toshiba-toshiba-firetv-v2-367`), and JVC UK LED NEC
    (`bush-bush-tv-vl32hdled-019`) directly under the **JVC** brand picker alongside the
    5 curated JVC maps.

## 2.5.3 — version code 22

### Fixed

- **Remote button and volume cross-talk.** Holdable-button click suppression is tracked per
  view and always released in a `finally`, so no button leaks suppression into another. The
  relative volume bar is hidden again in the standard layout, ignores scroll gestures, and
  aborts its own sequence on new input or the first failure. Selecting a recommended brand
  no longer silently fires a Volume Up transmission, and Fire TV Wi-Fi control no longer
  sends IR in parallel.
- **Setup wizard persistence.** `shouldSkipFirstRunSetup()` accepts the legacy flag, the 2.3.3
  flag, a saved Wi-Fi TV, a stored device or a valid IR profile; the welcome dialog is
  single-instance and only shown when nothing is configured.
- **Fire TV connection state.** The implicit `everConnected` flag is replaced by an explicit
  seven-state `NetworkController.ConnectionState` model, and ADB shell commands now wait for
  stream closure and verify an exit status before being considered successful — which is what
  stopped duplicate execution after a timeout.
- **Saved IR profiles.** `IrProfileMigration` carries an explicit retired-profile list so a
  custom or still-valid saved profile is never deleted.

## 2.5.2 — version code 21

### Fixed

- **The "which setup?" popup on a button press is gone.** Saved Wi-Fi TVs bind before the
  initial pairing/ADB prompt resolves, so pressing a button after approving on the TV sends
  that button instead of opening setup.
- **Instant post-approval Fire TV connection.** A pending pre-approval socket is woken and
  authenticated as soon as the TV's Allow dialog is accepted.
- **Version always visible.** The header shows `U-MOTE v<version>`.

## 2.5.1 — version code 20

### Fixed

- **Every Fire TV button.** `cmd input keyevent` exits `0` on Fire OS without injecting a key,
  which also defeated the `|| input keyevent` fallback; keys are now sent with `input keyevent`
  directly for D-pad, OK, Back, Home, Menu, volume, mute, media and digits.
- **Toshiba Fire TV stability.** Competing ADB pre-warm threads that made `adbd` reset the
  active socket are gone, the model string is read from the `A_CNXN` banner, and a sleeping TV
  reconnects on the next button press.
- **No duplicate `.64` entry.** Google Cast/Chromecast devices are filtered out of discovery
  and stale entries are pruned from saved TVs.

## 2.5.0 — version code 19

### Added

- **In-app updater with a private cache (`InAppUpdater`, `ApkFileProvider`).** Updates download
  into `getCacheDir()/updates/` with a progress bar, are installed in place through the system
  `PackageInstaller`, and leave no `U-Mote (1).apk` litter in Downloads; staged files are
  deleted on launch. A pre-2.3.6 install may still need one uninstall because of the older
  certificate.
- **Faster buttons.** Buttons fire on `ACTION_DOWN`, hybrid IR runs on its own worker thread
  alongside the key worker, encoded waveforms are cached, and the IR gap drops from 45 ms to
  22 ms.
- **One-tap discovery and one-tap brand setup.** The setup dialog scans as it opens and offers
  `Connect` / `Save all TVs`, and each brand page offers a `Use recommended <brand> remote` button.

## 2.4.0 — version code 18

### Added

- **Quick TV switcher.** With two or more saved TVs, pill buttons in the status card switch
  TV and its paired IR profile in one tap.
- **App launchers and media keys above the fold.** Netflix, YouTube, Stremio, SmartTube and the
  transport row sit directly under Back/Home/Menu/Exit, so everyday buttons need no scrolling.
- **Pre-warming with auto-heal.** Saved Fire TVs are pre-warmed at launch and on unlock, with
  1.2 s dead-socket detection.
- **Snappier hold-to-repeat.** 300 ms to start, 95 ms interval, cancelled immediately on release.

### Notes

- Signed with the permanent RSA-4096 release certificate, so it installs over 2.3.6+ in place.

## 2.3.6 — version code 17

### Added

- **A permanent release signing key.** RSA-4096 certificate
  `66:14:B9:FF:…:69:0A:94`, so every later version installs over the previous one without
  uninstalling or re-pairing. The build now fails if the signer ever changes
  (`tools/release_fingerprint.txt`).
- **~10 ms Fire TV key response.** A persistent interactive ADB shell, native `cmd input
  keyevent`, and a dedicated FIFO key worker replace the ~500 ms per-press round trip.
- **Simultaneous multi-TV pool.** Two TVs stay connected in memory, so switching is instant.
- **Stremio and SmartTube buttons** on the main remote view.

## 2.3.5 — version code 16

### Added

- **Stremio and SmartTube launch buttons** beside Netflix and YouTube, resolving every known
  package id (`com.stremio.one`, `com.stremio.tv`, `com.stremio`,
  `com.liskovsoft.smarttubetv*`, `org.smarttube.*`).
- **Fire TV Cube and Toshiba Fire TV volume.** Volume and mute invoke `input keyevent
  24/25/164` together with the media-session and stream-volume commands, plus hybrid IR+Wi-Fi
  volume when an IR profile is selected in AUTO mode.
- **Full `/24` sweep for Fire OS.** Every host on the subnet is probed on 5555 for ADB and
  8008/8009 for WhisperPlay/DIAL, including hosts that drop packets on closed ports, with a
  guided ADB setup dialog.

## 2.3.4 — version code 15

### Fixed & Improved

- **Wi-Fi Connection Mode & Button Availability Fix (`MainActivity`).**
  Fixed the bug where connecting to a Wi-Fi device (such as an Amazon Fire TV
  Cube over ADB or a Smart TV) left `KEY_MODE` stuck on `MODE_IR`, causing
  `refreshIrKeyAvailability()` to disable and grey out (`0.42f` alpha) every
  button on the remote when no IR profile or IR blaster was active. Connecting
  to any Wi-Fi TV now automatically activates `MODE_AUTO` and routes all remote
  keys and the volume slider over the active Wi-Fi connection.
- **Friendly Amazon Fire TV Model Names & Full Key Coverage (`FireTvClient`,
  `DiscoveryManager`, `ManufacturerSupport`).** Translates cryptic Amazon
  hardware model codes (such as `AFTGAZL` → `Amazon Fire TV Cube (3rd Gen)`,
  `AFTR` → `Amazon Fire TV Cube (2nd Gen)`, `AFTKRT` → `Amazon Fire TV Stick 4K Max`,
  etc.), adds `EXIT`, `EPG`, `HDMI`, `AUDIO`, `SLEEP`, and `NETFLIX` / `YOUTUBE`
  app launching on Fire OS, and automatically reconnects the ADB socket once if
  Fire OS drops an idle connection.
- **Parallel `/24` Local Subnet Sweep & Dynamic UPnP Discovery (`DiscoveryManager`,
  `VestelClient`, `LanHttp`, `SamsungTizenClient`).** Added a fast 48-thread
  unicast TCP `/24` subnet sweep across Samsung (`8001`, `8002`, `55000`),
  JVC/Vestel/Bush/Hitachi/Toshiba/Logik (`56791`, `56789`), Roku (`8060`),
  LG webOS (`3000`, `3001`), Android TV (`6466`), and Fire TV (`5555`) alongside
  expanded SSDP and dynamic UPnP description ports (`>= 1024`), plus Samsung
  Legacy TCP port `55000` support for 2010–2015 Samsung Smart TVs (`J/H/F/E/D/C`
  series), so upstairs and band-isolated TVs are reliably discovered.
- **Samsung `UE40J5` / J-Series & Featured Universal Brand Sorting
  (`IrBrowserFilter`, `MainActivity`).** Pinned `★ Samsung Universal & J-Series
  (UE40J5 / JU6 / All UE·UN·QN TVs)` and `★ Samsung BN59-01199F (UE40J5000 /
  J5100 / J5200 / J5500 / H / F Series)` at the very top of the Samsung brand
  picker, added a live search box inside every brand screen, and sorted full-keypad
  universal maps first across all 117 brands.

## 2.3.3 — version code 14

### Added & Improved

- **Guided Startup Setup Wizard (`dialog_welcome.xml`, `MainActivity`).**
  Automatically launches on startup whenever no TV is configured yet (and can
  be re-opened at any time by tapping the Hero Status Card, `IR SETUP`, or
  `DEVICES`). Live-checks your phone's IR blaster and Wi-Fi status, and walks
  you through:
  - **Option 1 — Wi-Fi Smart TV Discovery**: Live progress scanner across SSDP,
    mDNS, and the `/24` local subnet, plus a dedicated **Connect by IP Address**
    modal (`showManualIpDialog`) with pre-filled local subnet prefix and optional
    TV brand/protocol selector.
  - **Option 2 — Infrared (No Wi-Fi Needed)**: Includes 1-tap quick-pick brand
    chips (`Samsung`, `LG`, `Sony`, `JVC`, `Bush`, `Panasonic`, `Philips`,
    `Hisense`, `TCL`, `Toshiba`, `Hitachi`, `Sky`) that jump straight into that
    brand's remote maps and safe `VOLUME +` verification.
- **Full-Opacity Responsive Remote Keys & Ripple Drawables (`btn_*.xml`, `MainActivity`).**
  Keeps all remote buttons crisp at `100%` opacity before setup (opening the
  Guided Setup Wizard if tapped before a TV is configured), upgrades all button
  drawables to smooth `<ripple>` feedback with subtle borders, and styles all
  dialogs (`Find my TV`, `Choose your TV`, `My TVs & Remotes`, `More keys`) with
  the rounded dark `@drawable/bg_dialog_surface` frame.

## 2.3.2 — version code 13

### Fixed

- **Startup layout inflation crash (`themes.xml`, `activity_main.xml`).** Added
  explicit `android:layout_width` and `android:layout_height` to
  `StatusPillButton` and every view in `activity_main.xml` (fixing the
  `InflateException: You must supply a layout_width attribute` on launch) and
  added a unit test (`ManifestTest.everyLayoutViewHasRequiredWidthAndHeight`)
  that validates every view in every layout XML against `themes.xml`.
- **1:1 Screenshot Alignment (`activity_main.xml`, `ic_logo_remote.xml`,
  `btn_find_tv_hero.xml`, `MainActivity`).** Matched the top brand bar, hero
  status card (inline red `⏻  POWER` + dark-blue `FIND TV` row), circular D-pad,
  vertical `VOL` / `CH` rockers, `3×4` numpad, and `REMOTES · MORE KEYS · DEVICES`
  bottom dock directly to `docs/screenshots/remote.svg`, keeping secondary
  controls tucked inside the `⚙` drawer until opened.
- **Official Gradle 9.6.0 + Android SDK 37 release APK build (`build.yml`).**
  Built and signed `apk/U-Mote.apk` directly via the CI Gradle release pipeline.

## 2.3.1 — version code 12

### Fixed & Changed

- **Screenshot-faithful Remote & Dialog UI (`activity_main.xml`, `MainActivity`).**
  Redesigned the main remote screen and dialogs to match the published preview
  screenshots (`docs/screenshots/remote.svg`, `choose-tv.svg`, `find-tv.svg`,
  `ir-map.svg`): dark gradient header with `U-MOTE` logo badge and `IR ✓` +
  `READY` status pills, hero device status card with inline `POWER` and
  `FIND TV` buttons, circular two-ring D-pad (`bg_dpad_outer`, `bg_dpad_inner`)
  with a high-contrast white circular `OK` button (`btn_dpad_ok`), vertical
  capsule `VOL` and `CH` rockers (`bg_rocker_pill`) flanking the D-pad, a clean
  numpad card, a 4-item bottom dock (`REMOTES`, `FIND TV`, `TEST VOL+`,
  `MORE KEYS`), and a collapsible `TOOLS ▾` drawer for advanced IP/pairing/layout
  controls.
- **Infrared permission & carrier-frequency tolerance (`AndroidManifest.xml`,
  `IrTransmitter`).** Added `<uses-permission android:name="android.permission.TRANSMIT_IR" />`
  required by `ConsumerIrManager.transmit`, widened carrier frequency matching
  to ±4,000 Hz (`nearestSupported(carrierHz, 4_000)`) so 36 kHz RC5/RC6 and
  40 kHz Sony SIRC/Pioneer codes transmit on phones whose IR HAL reports only a
  38,000 Hz range, and added a 38,000 Hz fallback retry if `ConsumerIrManager`
  throws `IllegalArgumentException`.
- **Vestel / JVC / Toshiba / Hitachi / Bush / TiVo SmartCenter & VirtualRemote
  support (`VestelClient`, `LocalNetwork`, `MainActivity`).** Expanded port
  probing and `LocalNetwork` allowlist to cover ports `56789`, `56790`, `56791`,
  and `56792` (plus UPnP/DIAL description ports), added multi-target SSDP
  discovery and brand recognition (`vestel`, `jvc`, `toshiba`, `hitachi`,
  `bush`, `finlux`, `telefunken`, `medion`, `techwood`, `daewoo`, `regal`,
  `tivo`), added automatic fallback between `/apps/vr/remote` and
  `/apps/SmartCenter` with `application/x-www-form-urlencoded` and
  `text/plain; charset=ISO-8859-1` content-type fallback, and surfaced clear
  HTTP 403 guidance when *Settings → System / More → Virtual Remote* is disabled
  on the TV.
- **Roku ECP, Samsung Tizen & Android TV error diagnostics and pairing fallback
  (`RokuClient`, `AndroidTvClient`, `MainActivity`).** Added `lastError()` on
  `RokuClient` and `VestelClient` so button failures display the exact reason
  (such as Roku HTTP 403 when *Control by mobile apps* is not set to
  *Permissive*), added automatic WS port `8001` fallback when Samsung WSS port
  `8002` rejects the connection, and updated `AndroidTvClient` to automatically
  initiate TLS pairing on port `6467` when port `6466` reports an unpaired
  client certificate.

## 2.3.0 — version code 11

### Added

- **Samsung Tizen Smart TV network controller (`SamsungTizenClient`).** Queries
  `http://<ip>:8001/api/v2/` for model metadata and `wifiMac`, pairs over Secure
  WebSocket `wss://<ip>:8002/api/v2/channels/samsung.remote.control?name=<base64>&token=<token>`
  with TLS certificate pinning (`CertStore`) and Keystore-encrypted persistent
  token (`SecureTokenStore`), and sends `ms.remote.control` (`SendRemoteKey`
  plus Base64 `SendInputString`) and `ed.installedApp.launch`.
- **LG webOS Smart TV network controller (`LgWebOsClient`).** Connects via SSAP
  (`wss://<ip>:3001` with TLS certificate pinning or `ws://<ip>:3000` fallback),
  stores the Keystore-encrypted `client-key` after the on-screen `PROMPT`
  handshake, dispatches SSAP media/audio/launcher/IME requests, and opens the
  secondary `ssap://com.webos.service.networkinput/getPointerInputSocket`
  WebSocket for remote buttons (`type:button\nname:...\n\n`) and 2D touchpad
  cursor movement/clicking (`type:move`/`type:click`).
- **Sony BRAVIA IP Control network controller (`SonyBraviaClient`).** Implements
  Sony's official IP Control protocol: `POST /sony/ircc` with
  `SOAPACTION: "urn:schemas-sony-com:service:IRCC:1#X_SendIRCC"` for remote
  keys, plus `/sony/system` (`getSystemInformation`, `getRemoteControllerInfo`),
  `/sony/audio` (`setAudioVolume`, `setAudioMute`), and `/sony/appControl`
  (`setActiveApp`, `setTextForm`) authenticated with a Keystore-encrypted
  `X-Auth-PSK`.
- **Manufacturer support matrix (`ManufacturerSupport`) and shared capability
  descriptor (`NetworkController`).** Documents network vs IR support and model
  caveats for 15 major TV brands (`Samsung`, `LG`, `Sony`, `TCL`, `Hisense`,
  `Philips`, `Panasonic`, `Toshiba`, `Sharp`, `Vizio`, `JVC`, `Bush`, `Hitachi`,
  `Finlux`, `Sky`) and gates UI controls by real controller capabilities.
- **Remote layout modes (`RemoteLayoutMode`), macros (`MacroStore`), themes
  (`ThemeManager`), voice input (`VoiceInputHelper`), and IR browser filtering
  (`IrBrowserFilter`).** Adds Standard, Compact, Touchpad (enabled only when the
  active controller reports `supportsPointer=true`), Numpad, Keyboard, and Media
  layout modes; multi-step macros with step preview and disruptive-action
  confirmation; 4 WCAG-verified themes; Android speech recognition for voice
  commands or text entry; and IR browser search/protocol/control filtering plus
  long-press per-key waveform inspection.

### Security & Fixed

- **Keystore AES-256-GCM encryption for private keys and tokens (`KeyProtector`,
  `SecureTokenStore`).** Migrates legacy plaintext Android TV (`atv_client.key`)
  and Fire TV ADB (`adb_key.pk8`) private keys in-place to `atv_client.key.enc`
  and `adb_key.pk8.enc` after verifying the public/private keypair match, then
  zero-fills and deletes the plaintext files—preserving existing paired TVs.
- **Complete Android 17 (`targetSdk 37`) `ACCESS_LOCAL_NETWORK` enforcement.**
  `LocalNetwork.resolveLocal()` and `LocalNetwork.requirePermission()` gate all
  sockets, HTTP requests, WebSockets, ADB handshakes/commands, and Wake-on-LAN
  packets, blocking mid-session revoked permissions immediately while keeping
  infrared completely permission-free.
- **Honest text-entry validation (`TextInputValidator`).** Validates text per
  protocol before sending, clears the input field only after the controller
  confirms delivery, and disables the text bar on Vestel TVs that lack a network
  text API.
- **Secret-redacted diagnostics (`DiagnosticsBuilder`).** Redacts `X-Auth-PSK`,
  JSON `token`/`client-key`/`psk`, `?token=` parameters, and PEM private keys
  from diagnostic output.

### Tests

- 150 JVM tests across 14 test suites (`CertStoreMigrationTest`,
  `LocalNetworkPermissionTest`, `NetworkControllersTest`, `UxAndIrBrowserTest`,
  and existing IR/network/ADB/TLS suites).

## 2.2.1 — version code 10

### Security

- **Local HTTP is a validated allow-list.** `LanHttp` resolves the host once and
  accepts only private, link-local or loopback addresses. LAN hosts must use a
  known TV port; loopback is unrestricted for tests/simulators. The socket uses
  the validated address so DNS cannot change after the check. URLs with
  user-info or fragments are rejected. Redirects are returned to the caller but
  never followed, and only 2xx responses count as success.
- **Strict HTTP framing.** Response headers, `Content-Length`, chunk sizes, chunk
  terminators and read-until-close bodies are bounded; truncated bodies and
  malformed chunks throw instead of being treated as a short success.
- **DIAL/SSDP identity checks.** A Vestel `LOCATION` and `Application-URL` must
  be `http` and resolve back to the SSDP responder; Roku SSDP replies from
  non-local addresses are ignored.
- **Android TV pinning after pairing.** A pairing handshake keeps its certificate
  fingerprint in memory. `commitPendingPin` runs only after the TV accepts the
  pairing code. A pin can never be created or replaced by a normal connection;
  a mismatch requires Forget and a fresh pairing. The API port may only be
  pinned to the identity committed by pairing.
- **Validated manual addresses.** Manual connect and LINK TV accept only a bare
  private/link-local host; raw port probes validate the address first.

### Fixed

- Roku no longer reports `stop`, `source`/`hdmi`, `netflix`/`youtube` as
  keypresses, no longer maps `menu` to Info or `exit` to Back, and no longer
  exposes numeric keys ECP does not have. Volume keys appear only when the
  device reports itself as a TV. Netflix/YouTube launch only when `/query/apps`
  returns the channel, using its real id.
- Roku literal text is RFC 3986 path-encoded (space is `Lit_%20`) and limited to
  printable ASCII; unsupported characters fail instead of sending a guessed key.
- Vestel reports success only for 2xx responses and validates app names.

### Platform

- Android 17: compileSdk/targetSdk 37, AGP 9.5.2, Gradle 9.6.0, Java 21 in CI.
  `ACCESS_LOCAL_NETWORK` is declared and requested at use time. Every network
  entry point (discovery, manual connect, pairing, saved-device reconnect,
  Wake-on-LAN) checks the grant; a revoked grant blocks sends and prompts again.
  Infra-red control remains permission-free and minSdk stays 24 (Android 7.0).
- CI installs platform 37/build-tools 37.0.0, verifies the release certificate
  fingerprint, package, version and APK SHA-256 before publishing, and still
  refuses unsigned or debug-signed release uploads.

### Tests

- 128 JVM tests, adding local address/port policy, redirect/oversized/truncated/
  malformed-chunk handling, TLS pin lifecycle, Roku mapping/app parsing,
  manifest/permission lockstep and multi-TV library isolation.

## 2.2.0 — version code 9

### Added

- **Amazon Fire TV control over network ADB.** Fire OS does not implement
  Android TV Remote v2, so the previous Android TV path could never control a
  Fire TV Cube. U-Mote now performs the ADB CNXN/AUTH handshake on TCP 5555,
  stores an app-private RSA identity, sends `input keyevent` for the pad, media,
  volume, channel and number keys, and sends text with `input text`.
- **Fire TV discovery.** mDNS `_amzn-wplay._tcp` and DIAL descriptions that
  identify Amazon/Fire TV are listed as Fire TV, not as a Vestel TV. Before
  connecting, the result explains that ADB debugging must be enabled and that
  the TV will show an Allow prompt.
- **Explicit capability and limit copy.** Fire TV volume normally reaches the TV
  over CEC/IR when configured, but U-Mote cannot read the resulting volume.
  Power may sleep the Fire TV or do nothing. Neither state is invented.

### Changed

- **No implicit JVC default.** The app no longer preselects, promotes or falls
  back to a JVC remote. Before the owner chooses a TV the IR pad is disabled and
  says **Choose your TV**; `defaultProfile()` returns an empty no-selection
  profile rather than the classic JVC map.
- **Neutral brand browser.** The brand list is alphabetical with a search box.
  The old JVC-first ordering and the JVC-only "find by testing" code walk are
  removed. Every brand is presented on the same terms.
- **Test before saving.** Choosing a map shows its provenance without saving it.
  A map with Volume Up sends one test burst and is saved only after the owner
  confirms the TV responded; a map without Volume Up offers an explicit
  "save without testing" choice.
- **Vestel discovery is identified, not assumed.** A DIAL reply is returned only
  when the description identifies Vestel/JVC/Toshiba/Hitachi or the `:56791`
  service. Samsung, LG and other DIAL devices are not mislabelled as Vestel.
- **Version 2.2.0 (code 9).**

### Tests

- 102 JVM tests, now including ADB packet framing, Android adb_keys public-key
  layout, RSA token-signature structure, and an authenticated mock Fire TV
  shell round-trip.

## 2.1.0 — version code 8

### Added

- **First-run welcome screen**: FIND MY TV or USE INFRARED, with a plain-language
  explanation that compatible TVs can be discovered automatically and that no
  account, sign-in, API key or cloud service is involved. Phones without an IR
  emitter get an explicit "no infrared transmitter" path.
- **Roku support**: SSDP `roku:ecp` discovery, verified with
  `/query/device-info`, and key/text control through Roku's External Control
  Protocol on port 8060. App shortcuts and unsupported keys stay disabled
  instead of guessing channel IDs.
- **Saved device library**: TV name, room, connection kind, host and IR profile
  are stored per device in app-private storage. Add, rename, set room,
  reconnect and forget without a second TV overwriting the first.
- **Friendly discovery fallback**: "We couldn't find your TV." offers scan
  again, infrared, manual IP and troubleshooting.
- `tools/audit_universal_db.py`, an independent catalogue validator run by CI.
  The generator now records the upstream commit in every remote's provenance,
  supports `--verify-commit`, atomic writes and `--check` reproducibility.
- Local HTTP tests covering status/headers, chunked responses, POST bodies and
  scheme refusal.

### Security and platform

- **Removed the trust-all TLS manager.** Android TV server certificates are
  pinned by SHA-256 on first connection; a later mismatch fails closed and tells
  the user to forget and re-pair. Pairing deliberately replaces the pin.
- Platform cleartext HTTP is disabled with a network-security config. TV HTTP
  requests use `LanHttp`, a bounded local HTTP/1.1 client that does not follow
  redirects; no general cleartext stack remains.
- `allowBackup` is off so the paired-TV pin and device library are not copied
  into cloud backups.
- Android 17's `ACCESS_LOCAL_NETWORK` permission is declared and requested at
  use time on API 37+, while the current release keeps target API 34 and
  Android 7+ support.
- CI now runs Android lint with `abortOnError true`, runs the catalogue audit,
  builds a real release APK when signing secrets exist, verifies its signature,
  and refuses to publish a debug-signed APK.

### Changed

- Version 2.1.0 / code 8.
- JVC / Vestel discovery results and diagnostics describe the DIAL control path
  instead of only "Smart TV".
- Device names and control methods are shown in the discovery list.

### Unchanged safety rules

- Automatic IR search sends **Volume Up only** and never Power.
- Only curated JVC maps with a sourced Volume Up command are searchable;
  community maps are selectable but never auto-probed.
- Unmapped keys are disabled, not guessed.
- No physical TV verification is claimed.

## 2.0.0 — version code 7

### Added

- **Universal TV browser**: 397 Flipper-IRDB TV maps across 117 brands, grouped
  brand-first, with 10,865 mapped keys. Source pinned at IRDB commit
  `d126fb1b6f1e114c52b4a8c19839ea65e3a9c24d`.
- **All Flipper IR protocol families**: NEC, NECext, NEC42, NEC42ext,
  Samsung32, RC5, RC5X, RC6, SIRC, SIRC15, SIRC20, Kaseikyo, RCA, Pioneer and
  JVC, plus raw-timing passthrough.
- **Per-key protocol, address and carrier**, so 72 mixed-protocol source maps
  keep each key's real encoding.
- **Reference-waveform tests** derived from a direct port of libwiiir's
  Apache-2.0 encoder, plus a full-catalogue encode test over every key.
- `tools/build_universal_db.py`: reproducible Flipper `.ir` → brand-pack
  importer with protocol range validation and a printed skip count.
- Apache-2.0 and CC0 attribution in `NOTICE`, `THIRD_PARTY_NOTICES.md` and
  `licenses/Apache-2.0.txt`.

### Changed

- Product renamed **U-Mote**; application ID is now `com.umote.remote`
  (installs alongside `com.jvc.remote`).
- APK asset name (`apk/U-Mote.apk`), updater paths and release metadata use the
  new brand. The GitHub repository rename is pending; existing
  `DLinacre/u-mote` links remain valid until it is applied.
- Version 2.0.0 / code 7.
- REMOTES is a two-step brand → model browser. The five curated JVC maps appear
  under JVC with their original evidence labels.
- Netflix/YouTube now use an IR app key when the selected map has one, instead
  of always requiring Wi-Fi.
- About and diagnostics report universal-map and protocol counts.

### Unchanged safety rules

- Automatic search sends **Volume Up only** and never Power.
- Only independently captured JVC maps with a sourced Volume Up command are
  searchable; community maps are selectable but never auto-probed.
- Unmapped keys are disabled, not guessed.
- No physical TV verification is claimed.

## 1.5.0 — version code 6

### Added

- **Five selectable JVC remote maps** (was three):
  - `jvc_16bit_0x03` — classic JVC TV, 58 actions, captured RMT-JR01 TV/media keys plus named LIRC TV and teletext/colour extras.
  - `jvc_16bit_0x0f_media` — captured 0x0F AV/media code set.
  - `jvc_16bit_0x43_tvvcr` — LIRC-derived TV/VCR transport and tuner map.
  - `jvc_rc5_4k` — captured RC5 4K map.
  - `jvc_samsung32_49hw97u` — captured LT-49HW97U map.
- **REMOTES picker** with evidence, key count, custom-code count and Volume Up test availability.
- **MORE KEYS** sheet for mapped actions without a dedicated button, including address/command/provenance.
- **Per-key custom codes**, so the mixed-code RMT-JR01 media and teletext keys transmit with their captured address instead of the TV address.
- **About** screen with the in-app evidence summary and source links.
- Derived LIRC fact-table fixtures and new regression tests for multi-code addressing, source provenance and action labelling.

### Changed

- Classic remote expanded from 30 to 58 actions.
- Diagnostics reports selected map, capture/sourced key counts, custom codes, search eligibility and mode.
- Relative volume steps now run sequentially; IR frames are serialised with a 45 ms inter-frame gap.
- Version metadata and release notes updated to 1.5.0.
- Documentation rewritten around five maps and per-key provenance.

### Unchanged safety rules

- Automatic search sends **Volume Up only** and never Power.
- Only independently captured maps with a sourced Volume Up command are searchable.
- LIRC-sourced maps are selectable but never auto-probed.
- Unmapped keys are disabled, not guessed.
- No physical TV verification is claimed.

## 1.4.0 — version code 5

- Corrected JVC 16-bit framing: one header, headerless repeat word, calculated one-bit-dependent word gap.
- Removed JVC custom-code profiles that had copied the 0x03 command table.
- Enforced Android's strict under-two-second pattern limit.
- Restricted carrier retuning to JVC's published ±400 Hz tolerance.
- Rewrote compatibility language to separate captures, unit tests and physical verification.

## Earlier

- Infrared-first remote with optional Android TV Remote v2 and Vestel DIAL paths, discovery, Wake-on-LAN, update check and the original JVC profile database.
