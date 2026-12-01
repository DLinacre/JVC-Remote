# U-Mote 2.3.0 (`versionCode 11`) — Release & Audit Report

## 1. Executive Summary

U-Mote 2.3.0 (`versionCode 11`, `targetSdk 37` / Android 17, `minSdk 24` / Android 7.0) completes the security hardening of the 2.2.1 codebase, adds genuine local-network controllers for **Samsung Tizen**, **LG webOS**, and **Sony BRAVIA**, delivers a capability-driven remote UX with 6 layout modes, macros, 4 WCAG-verified themes, Android speech recognition, and an enhanced 397-map infrared browser with per-key waveform inspection, and expands the automated JUnit test suite from 128 to **150 passing tests**.

All historical release and audit documents (`docs/RELEASE_2.2.1_REPORT.md` and `docs/AUDIT_2.2.1.md`) are preserved unmodified. Physical hardware validation status is recorded in [`docs/PHYSICAL_VALIDATION_PLAN.md`](PHYSICAL_VALIDATION_PLAN.md) and remains **`NOT RUN`** across all 8 device classes in this automated build environment.

---

## 2. Audit of U-Mote 2.2.1 & Defects Remediated in 2.3.0

| ID | 2.2.1 Defect Identified | Root Cause in 2.2.1 | 2.3.0 Fix & Verification |
|---|---|---|---|
| **SEC-01** | **Plaintext RSA private keys on disk** | `CertStore.java` wrote `atv_client.key` (`0600` raw PKCS#8) in `no_backup/` and `AdbKey.java` wrote `adb_key.pk8` in `files/adb/` without AndroidKeyStore wrapping. | Added `KeyProtector` (`AndroidKeyStore` non-exportable 256-bit AES-GCM master key `umote_master_key_v1`, `UMK1` envelope + purpose/id AAD + atomic temp-file rename + zero-fill wipe). `CertStore` (`atv_client.key.enc`) and `AdbKey` (`adb_key.pk8.enc`) verify the legacy public/private keypair match before migrating in-place and zero-wiping the plaintext file—preserving existing TV pairings. Verified in `CertStoreMigrationTest`. |
| **SEC-02** | **Incomplete `ACCESS_LOCAL_NETWORK` enforcement on mid-session revocation** | `MainActivity` checked `ACCESS_LOCAL_NETWORK` on initial UI buttons, but `LanHttp`, `AdbConnection`, `RokuClient`, `FireTvClient`, `VestelClient`, `DiscoveryManager`, and `WakeOnLan` did not enforce permission checks when already connected or when invoked directly. | Centralised `LocalNetwork.PermissionChecker`, `LocalNetwork.hasPermission()`, and `LocalNetwork.requirePermission()` (throwing `PermissionDeniedException`). `LocalNetwork.resolveLocal()` now enforces `requirePermission()` on every LAN host resolution, and `RokuClient`, `FireTvClient`, `VestelClient`, `SamsungTizenClient`, `LgWebOsClient`, `SonyBraviaClient`, `AdbConnection`, `DiscoveryManager`, and `WakeOnLan` all gate network operations while IR (`IrCodeDatabase`, `IrProtocols`) works with zero network permissions. Verified in `LocalNetworkPermissionTest`. |
| **UX-01** | **Optimistic text clearing & unvalidated text entry** | `MainActivity.btnSendText` unconditionally cleared `inputText` (`inputText.setText("")`) even when `VestelClient` was active (which has no text API), when Roku rejected non-ASCII characters, or when Fire TV ADB rejected shell metacharacters. | Added `TextInputValidator` with per-protocol character/length validation (`MAX_LEN_ROKU = 64` aligned with `RokuClient.literalKey`, printable ASCII without shell metacharacters for Fire TV, full UTF-8 for Android TV / LG / Samsung / Sony, and explicit disablement on Vestel). `MainActivity` now validates before dispatch, executes synchronously on a worker thread, and clears `inputText` **only** when the controller confirms delivery. Verified in `UxAndIrBrowserTest`. |
| **UX-02** | **Stale Roku UI buttons enabled when connected to Roku** | `RokuClient` dropped fake `stop`, `source`, and numeric keys in 2.2.1, but `MainActivity` only disabled `btnVolUp`/`btnVolDown`/`btnMute` on non-TV Roku players—leaving `Stop`, `Source`, and digits `0–9` visually enabled (`alpha = 1.0`). | Added `RokuClient.supportedKeyActions()` and `MainActivity.refreshControllerCapabilities()`, which queries the active controller's `supportedKeyActions()` and disables/dims (`alpha = 0.32f`, `enabled = false`) any unsupported button on the remote pad. Verified in `UxAndIrBrowserTest`. |
| **UX-03** | **Secret leakage risk in diagnostic reports** | Diagnostics lacked redaction for Pre-Shared Keys, WebSocket pairing tokens, and PEM blocks. | Added `DiagnosticsBuilder.redactSecrets(...)` and wired it into `MainActivity.showDiagnostics()`. Verified in `UxAndIrBrowserTest`. |

---

## 3. Broadened Manufacturer Support & Local Network Controllers

U-Mote 2.3.0 implements three new genuine local-network controllers (`SamsungTizenClient`, `LgWebOsClient`, `SonyBraviaClient`) built on `LanHttp`, `LanWebSocket` (RFC 6455 client with masked client frames, fragmentation/ping-pong handling, and `CertStore` TLS certificate pinning), `SecureTokenStore`, and `LocalNetwork`:

1. **Samsung Tizen (`SamsungTizenClient`)**
   - Queries `GET http://<ip>:8001/api/v2/` to read device metadata (`name`, `modelName`, `wifiMac`, `TokenAuthSupport`).
   - Connects over `wss://<ip>:8002/api/v2/channels/samsung.remote.control?name=<base64>&token=<token>` using `CertStore.createServerPinnedSslContext("samsung", ip, ...)` (pins the TV's TLS certificate on first approved `ms.channel.connect` handshake; `ws://<ip>:8001` is off by default and requires an explicit legacy toggle).
   - Persists the returned token in `SecureTokenStore` (`no_backup/tokens/samsung_<host>.enc`).
   - Sends `ms.remote.control` (`Click` with `KEY_*` codes, Base64 `SendInputString` text entry) and `ed.installedApp.launch`.
2. **LG webOS (`LgWebOsClient`)**
   - Connects over `wss://<ip>:3001` (pinned TLS via `CertStore`) with fallback to `ws://<ip>:3000`.
   - Performs the SSAP `register` handshake with full permission manifest (`CONTROL_INPUT_JOYSTICK`, `CONTROL_INPUT_MEDIA_PLAYBACK`, `CONTROL_AUDIO`, `CONTROL_POWER`, `LAUNCH`, `CONTROL_INPUT_TEXT`, `CONTROL_MOUSE_AND_KEYBOARD`), handles the on-TV `PROMPT` state, and persists the returned `client-key` in `SecureTokenStore`.
   - Requests `ssap://com.webos.service.networkinput/getPointerInputSocket` and opens the secondary pointer WebSocket to send both remote button frames (`type:button\nname:<NAME>\n\n`) and 2D touchpad cursor movement/click frames (`type:move\ndx:<dx>\ndy:<dy>\ndown:0\n\n`, `type:click\n\n`).
   - Dispatches SSAP JSON commands for audio (`volumeUp`, `volumeDown`, `setMute`), media (`play`, `pause`, `stop`, `rewind`, `fastForward`), channels (`channelUp`, `channelDown`), app launching (`ssap://system.launcher/launch`), and IME text entry (`ssap://com.webos.service.ime/insertText`).
3. **Sony BRAVIA (`SonyBraviaClient`)**
   - Queries `/sony/system` (`getSystemInformation`, `getRemoteControllerInfo`) to verify reachability, read model/MAC metadata, and cache any dynamic IRCC codes advertised by the TV.
   - Sends remote button presses via `POST /sony/ircc` with `Content-Type: text/xml; charset=UTF-8`, `SOAPACTION: "urn:schemas-sony-com:service:IRCC:1#X_SendIRCC"`, and `X-Auth-PSK: <psk>` (stored encrypted in `SecureTokenStore`).
   - Uses `/sony/audio` (`setAudioVolume`, `setAudioMute`), `/sony/system` (`setPowerStatus`), and `/sony/appControl` (`setActiveApp`, `setTextForm`) for direct control and UTF-8 text entry.

---

## 4. UX, Accessibility, Voice, Macros, and Universal IR Browser Enhancements

- **Layout Modes (`RemoteLayoutMode`):** Users can switch between `Standard`, `Compact`, `Touchpad`, `Numpad`, `Keyboard`, and `Media` layouts via the **LAYOUT** button. `Touchpad` mode is strictly gated by `RemoteLayoutMode.isModeAvailable(...)` and is only enabled when the active controller supports real 2D pointer input (`LgWebOsClient` with active pointer socket).
- **Macros (`MacroStore`) & Recent/Favourite Actions (`RecentActionsStore`):** Users can create, preview step-by-step, and execute multi-step action sequences with configurable per-step delays. Any macro containing disruptive actions (`power`, `source`, `hdmi1`–`hdmi4`, `av`, `component`) requires explicit user confirmation before execution.
- **Themes & Accessibility (`ThemeManager`):** Four themes (`Obsidian Dark`, `OLED Pitch Black`, `Daylight Light`, `High Contrast`) verified by `ThemeManager.contrastRatio(...)` to exceed WCAG AA (`>= 4.5:1`) contrast ratios, with `>= 48dp` minimum touch targets and `contentDescription` labels across interactive controls.
- **Voice Input (`VoiceInputHelper`):** Uses Android's built-in `RecognizerIntent.ACTION_RECOGNIZE_SPEECH` (no third-party cloud SDKs or audio recording permissions required) to map spoken commands (`"volume up"`, `"mute"`, `"channel 5"`, `"open youtube"`) to canonical remote actions or forward dictated text through the validated text-entry pipeline.
- **Universal IR Browser & Waveform Inspector (`IrBrowserFilter`):** Adds instant search, protocol filtering, and control-type filtering (`Volume`, `Power`, `Menu`, `Numbers`, `Media`, `Mixed-protocol`) across all 402 selectable profiles (397 Flipper-IRDB + 5 curated JVC), plus long-press waveform inspection (`describeKeyWaveform`) in **MORE KEYS**.

---

## 5. Automated Test Suite Summary

All **150 JUnit tests** across 14 test suites pass:
- `com.umote.remote.CertStoreMigrationTest` (5 tests) — Keystore `UMK1` encryption, AAD tamper rejection, `CertStore` and `AdbKey` legacy plaintext-to-`.enc` migration, interrupted migration recovery, and `SecureTokenStore` encryption.
- `com.umote.remote.LocalNetworkPermissionTest` (4 tests) — `ACCESS_LOCAL_NETWORK` denial and mid-session revocation across `LocalNetwork`, `RokuClient`, `VestelClient`, `SamsungTizenClient`, `LgWebOsClient`, `SonyBraviaClient`, `AdbConnection`, and `WakeOnLan`, plus permission-free IR verification.
- `com.umote.remote.NetworkControllersTest` (4 tests) — Local fake-server tests for Samsung Tizen (REST + WSS pairing token + `SendRemoteKey` + Base64 `SendInputString`), LG webOS (two-socket SSAP + pointer socket buttons and `move`/`click`), Sony BRAVIA (SOAP `X_SendIRCC` + `X-Auth-PSK` + JSON-RPC), and `ManufacturerSupport` matrix validation.
- `com.umote.remote.UxAndIrBrowserTest` (8 tests) — `TextInputValidator` per-protocol rules, `RokuClient.supportedKeyActions()`, `RemoteLayoutMode` touchpad gating, `MacroStore` persistence & disruptive-action detection, `ThemeManager` WCAG contrast verification, `VoiceInputHelper` command/text resolution, `IrBrowserFilter` search/protocol/control filtering & waveform inspection, and `DiagnosticsBuilder` secret redaction.
- Existing 10 suites (129 tests): `AdbProtocolTest`, `DeviceStoreTest`, `LanHttpTest`, `LocalNetworkPolicyTest`, `RokuClientTest`, `TlsPinPolicyTest`, `IrCodeDatabaseTest`, `IrProtocolsTest`, `IrTransmitterTest`, `UniversalEncoderFixtureTest`, and `VersionMetadataTest`.

---

## 6. Build, CI, and Release Signing Status

| Field | Value |
|---|---|
| Branch | `arena/eab8c81f-u-mote` |
| Package | `com.umote.remote` |
| Version | `2.3.0` (`versionCode 11`) |
| `minSdk` / `targetSdk` | `24` / `37` (Android 7.0 – Android 17) |
| CI Build APK Runs | `46701950398` (push) & `46702510124` (`handoff_unsigned=true`) — catalogue audit, 150 JUnit tests, Android lint (`lintDebug`), `assembleDebug`, and `assembleRelease` all **PASSED** |
| Staged Unsigned Release APK | `apk/U-Mote-release-unsigned.apk` (`3,712,126` bytes, SHA-256 `c1578d2b403f2c98e04977da634e22b55e9ffa9d8390d9bb30a39a1c4679b76b`), verified with `androguard` (`versionCode=11`, `versionName=2.3.0`, `minSdk=24`, `targetSdk=37`, `ACCESS_LOCAL_NETWORK` declared) |
| Release Signing Key Status | The 4 GitHub Actions signing secrets (`UMOTE_KEYSTORE_BASE64`, `UMOTE_KEYSTORE_PASSWORD`, `UMOTE_KEY_ALIAS`, `UMOTE_KEY_PASSWORD`) are not configured in repository secrets (`gh secret set` returns HTTP 403 for the automation token) and `signing/umote-release.p12` (`CN=U-Mote Release`, SHA-256 `F3:70:0B:D8:BB:0E:0A:9B:EA:5F:2D:4F:DB:D3:76:12:4C:1A:A2:53:88:F3:89:67:35:D5:3C:FD:EF:62:0A:B7`) is held offline by the repository owner outside Git and connected cloud drives. Per `docs/RELEASE_SIGNING.md`, the signing identity is never regenerated or replaced with an ad-hoc or debug key. |
| Physical TV Hardware Verification | **`NOT RUN`** across all 8 device classes (documented in `docs/PHYSICAL_VALIDATION_PLAN.md`). |

