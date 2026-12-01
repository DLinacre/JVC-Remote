# U-Mote 2.3.0 — Physical Device Validation Plan & Execution Record

U-Mote distinguishes strictly between:
1. **Automated unit & local protocol-harness verification** — executed in CI and local JUnit suites against deterministic RFC 6455 WebSocket, HTTP/1.1, SOAP, ADB, TLS pin, and IR waveform fixtures.
2. **Physical hardware verification** — executed on a real Android handset and a real television in the same room/LAN.

No physical television test may ever be marked `PASSED` from an encoder test or local loopback simulator alone. Where physical hardware is unavailable in the build environment, the physical status is recorded explicitly as **`NOT RUN`**.

---

## Summary Status Across the 8 Device Classes

| # | Device Class | Protocol / Hardware Path | Automated Test Suite Status | Physical Hardware Status |
|---|---|---|---|---|
| 1 | **Android Phone with IR Blaster** | `ConsumerIrManager` (15 protocol encoders + raw timings, 30–60 kHz) | **PASSED** (`IrProtocolsTest`, `IrTransmitterTest`, `UniversalEncoderFixtureTest`, `UxAndIrBrowserTest`) | **NOT RUN** (no physical IR handset attached to CI/build container) |
| 2 | **Android TV / Google TV** | Android TV Remote v2 (`TLS :6466` control, `TLS :6467` Polo pairing, `atv_client.key.enc`) | **PASSED** (`TlsPinPolicyTest`, `CertStoreMigrationTest`, `LocalNetworkPermissionTest`) | **NOT RUN** (no physical Android TV on container LAN) |
| 3 | **Roku / Roku TV** | Roku ECP (`HTTP :8060`, SSDP `roku:ecp`, `/query/device-info`, `/query/apps`, `/keypress/*`) | **PASSED** (`RokuClientTest`, `LanHttpTest`, `UxAndIrBrowserTest`) | **NOT RUN** (no physical Roku on container LAN) |
| 4 | **Vestel SmartCenter TV** | Vestel DIAL + VirtualRemote XML (`HTTP :56791/:56792`, `/apps/vr/remote`) | **PASSED** (`LanHttpTest`, `NetworkControllersTest`, `LocalNetworkPermissionTest`) | **NOT RUN** (no physical Vestel TV on container LAN) |
| 5 | **Amazon Fire TV** | Network ADB (`TCP :5555`, `CNXN`/`AUTH`, `adb_key.pk8.enc`, `input keyevent`/`input text`) | **PASSED** (`AdbProtocolTest`, `CertStoreMigrationTest`, `UxAndIrBrowserTest`) | **NOT RUN** (no physical Fire TV on container LAN) |
| 6 | **Samsung Tizen TV (2016+)** | SmartView REST (`HTTP :8001/api/v2/`) + Control WebSocket (`WSS :8002` pinned TLS + encrypted token) | **PASSED** (`NetworkControllersTest`, `CertStoreMigrationTest`, `LocalNetworkPermissionTest`) | **NOT RUN** (no physical Samsung Tizen TV on container LAN) |
| 7 | **LG webOS TV** | SSAP (`WSS :3001` pinned TLS / `WS :3000`, encrypted `client-key`) + Pointer Socket (`getPointerInputSocket`) | **PASSED** (`NetworkControllersTest`, `CertStoreMigrationTest`, `UxAndIrBrowserTest`) | **NOT RUN** (no physical LG webOS TV on container LAN) |
| 8 | **Sony BRAVIA TV** | Official IP Control (`POST /sony/ircc` SOAP `X_SendIRCC` + `/sony/*` JSON-RPC with encrypted `X-Auth-PSK`) | **PASSED** (`NetworkControllersTest`, `CertStoreMigrationTest`, `UxAndIrBrowserTest`) | **NOT RUN** (no physical Sony BRAVIA TV on container LAN) |

---

## Step-by-Step Physical Validation Procedures

### 1. Android Phone with Built-In IR Blaster
- **Prerequisites**: Android 7.0–17 handset with physical infrared emitter (`ConsumerIrManager.hasIrEmitter() == true`), target television in line-of-sight.
- **Steps**:
  1. Launch U-Mote with Wi-Fi disabled or `ACCESS_LOCAL_NETWORK` denied to verify IR independence.
  2. Verify top chip displays `IR ✓`.
  3. Tap **REMOTES**, filter by brand/control/protocol, select the target TV map, and tap **Send VOLUME + test** (never Power).
  4. Confirm whether the television's on-screen volume bar increments before tapping **Yes — save this remote**.
  5. Open **MORE KEYS**, long-press an extra key to inspect its protocol, address hex, command hex, carrier Hz, and pulse timings (µs), then tap to transmit.
- **Current Physical Result**: `NOT RUN`

### 2. Android TV / Google TV (`atv`)
- **Prerequisites**: Android TV / Google TV on the same LAN with Android TV Remote Service active on ports `6466`/`6467`.
- **Steps**:
  1. If upgrading from U-Mote 2.2.1, open **DIAGNOSTICS** and confirm `Keystore Key Protection: AndroidKeyStore AES-256-GCM active (no plaintext key on disk)` and verify existing paired TVs connect without re-pairing.
  2. For a new TV, tap **SCAN** or enter IP and tap **LINK TV → Android TV / Google TV (6-digit code)**.
  3. Enter the 6-hex-digit code displayed on the TV; verify TLS certificate pin is committed only after pairing succeeds.
  4. Test D-pad, Home, Back, Volume, Netflix/YouTube launch, and Keyboard text entry (`inputText` clears only when the TLS frame is flushed).
  5. Revoke `ACCESS_LOCAL_NETWORK` in Android Settings while the app is open and verify the very next button press or text send is blocked immediately.
- **Current Physical Result**: `NOT RUN`

### 3. Roku / Roku TV (`roku`)
- **Prerequisites**: Roku streaming player or Roku TV on the same LAN (`Settings → System → Advanced system settings → Control by mobile apps → Network access → Enabled`).
- **Steps**:
  1. Tap **SCAN** and select the discovered Roku (verified via `/query/device-info`).
  2. Verify unsupported keys (`Stop`, `Source`, digits `0–9`, and volume on non-TV Roku players) are dimmed and disabled (`enabled=false`).
  3. Test D-pad, Home, Back, Play/Pause, and Netflix/YouTube launch (using device-reported channel IDs from `/query/apps`).
  4. Test ASCII text entry in the Keyboard bar; verify entering a non-ASCII character (`é`) displays an explicit validation message and does **not** clear the text field.
- **Current Physical Result**: `NOT RUN`

### 4. Vestel SmartCenter TV (`vestel`)
- **Prerequisites**: Vestel-built Smart TV (JVC, Bush, Finlux, Hitachi, Toshiba, Telefunken, Techwood) on the same LAN with VirtualRemote enabled on port `56791` or `56792`.
- **Steps**:
  1. Tap **SCAN** or enter the TV's IP address and connect.
  2. Verify the Keyboard text bar is disabled (`Vestel SmartCenter TVs do not expose a network text-entry API`).
  3. Test D-pad, Volume, Channel, Digits `0–9`, Colour buttons (`Red`, `Green`, `Yellow`, `Blue`), and Media transport.
- **Current Physical Result**: `NOT RUN`

### 5. Amazon Fire TV (`firetv`)
- **Prerequisites**: Fire TV Stick / Fire TV Edition on the same LAN with `Settings → My Fire TV → Developer Options → ADB debugging` enabled.
- **Steps**:
  1. Connect to the Fire TV IP on port `5555`; on first connection, approve `"Always allow from this computer"` on the TV screen.
  2. Reconnect and verify no second prompt is shown and `adb_key.pk8.enc` is stored encrypted in `files/adb/`.
  3. Test D-pad, Home, Back, Menu, Play/Pause, and ASCII text entry.
  4. Enter shell metacharacters (`$(id)`) in `inputText` and verify `TextInputValidator` blocks the input before touching the ADB shell and preserves the text field for editing.
- **Current Physical Result**: `NOT RUN`

### 6. Samsung Tizen Smart TV (`samsung`, 2016+)
- **Prerequisites**: 2016 or newer Samsung Tizen TV on the same LAN (`Settings → General → External Device Manager → Device Connect Manager → Access Notification → First Time Only`).
- **Steps**:
  1. Tap **SCAN** or **LINK TV → Samsung Smart TV (Tizen on-screen prompt)**.
  2. Approve `"U-Mote"` on the Samsung TV screen when prompted; verify the returned token is persisted in `SecureTokenStore` and the TV's TLS certificate on port `8002` is pinned in `CertStore`.
  3. Reconnect and verify no second on-screen prompt appears.
  4. Test D-pad, Volume, Channel, Numbers, Media keys, Base64 UTF-8 text entry (`SendInputString`), and Wake-on-LAN (`wifiMac` from `/api/v2/`).
- **Current Physical Result**: `NOT RUN`

### 7. LG webOS Smart TV (`lg`)
- **Prerequisites**: LG webOS TV on the same LAN (`Settings → Network → LG Connect Apps` enabled).
- **Steps**:
  1. Tap **SCAN** or **LINK TV → LG webOS Smart TV (SSAP on-screen prompt)**.
  2. Accept the pairing prompt on the LG TV screen; verify the returned `client-key` is stored encrypted in `SecureTokenStore` and the TLS certificate on port `3001` is pinned.
  3. Tap **LAYOUT → Touchpad** and verify the 2D touchpad surface is available (because `getPointerInputSocket` is open), moves the on-screen webOS cursor smoothly on drag, and clicks on tap.
  4. Test D-pad, Volume (`ssap://audio/volumeUp`), Media transport, App launch (`ssap://system.launcher/launch`), and UTF-8 text input (`ssap://com.webos.service.ime/insertText`).
- **Current Physical Result**: `NOT RUN`

### 8. Sony BRAVIA TV (`sony`)
- **Prerequisites**: Sony BRAVIA TV on the same LAN (`Settings → Network → Home Network Setup → IP Control → Authentication: Normal and Pre-Shared Key`, `Simple IP Control: On`).
- **Steps**:
  1. Tap **LINK TV → Sony BRAVIA (Pre-Shared Key / PSK)** and enter the TV's Pre-Shared Key.
  2. Verify `getSystemInformation` and `getRemoteControllerInfo` succeed and the model name and MAC address are populated.
  3. Test D-pad, Volume, Channel, Numbers, and Media keys over `POST /sony/ircc` (`SOAPACTION: "urn:schemas-sony-com:service:IRCC:1#X_SendIRCC"`).
  4. Test `setTextForm` text entry and `setActiveApp` app launch over `/sony/appControl`.
  5. Open **DIAGNOSTICS** and verify the Pre-Shared Key is completely redacted (`[REDACTED]`) and never appears in the diagnostic report.
- **Current Physical Result**: `NOT RUN`

---

## Diagnostic Capture & Secret Redaction Rules

When recording a physical validation session:
1. Tap **DIAGNOSTICS** in U-Mote to view the hardware, IR profile, active network controller capabilities, Keystore encryption state, and `ACCESS_LOCAL_NETWORK` permission state.
2. All output generated by `showDiagnostics()` passes through `DiagnosticsBuilder.redactSecrets(...)`, which strips:
   - `X-Auth-PSK` header values
   - JSON `"token"`, `"client-key"`, `"psk"`, `"secret"`, and `"password"` fields
   - WebSocket `?token=` query parameters
   - Any PEM `-----BEGIN ... PRIVATE KEY-----` blocks
3. Record the exact TV brand, model number, firmware version, protocol path used, and which commands succeeded or failed on the physical television.
