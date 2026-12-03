# Compatibility and evidence

## Evidence categories

- **Captured:** an original remote's protocol/signal was captured on real hardware. This proves the capture's waveform, not that this app controls a TV.
- **Database-sourced:** a command is taken from a named third-party remote database. For U-Mote's universal catalogue this is Flipper-IRDB (CC0); for curated JVC extras it is named LIRC remotes. It is a source claim, not a capture made for this project.
- **Implemented + unit-tested:** this app encodes the sourced command or implements the local-network protocol and regression/fake-server tests pass. This still does not prove a television received or understood it.
- **Physically verified:** a named tester observed the named television respond, with model, region, remote, handset, app version, profile, and per-key results recorded. **There are currently no entries in this category (`NOT RUN`).**
- **Unsupported / unverified:** no independent command evidence is available, or required IR hardware/local-network protocol is absent. Such commands/families are not offered as known-compatible.

IR is unidirectional. A successful Android `transmit()` call is not a receiver acknowledgement.

## Universal catalogue

| | |
|---|---|
| Source | Flipper-IRDB `TVs/`, CC0-1.0, commit `d126fb1b6f1e114c52b4a8c19839ea65e3a9c24d` |
| Scope | 397 remote maps, 117 brands, 10,865 keys (+ 5 curated JVC maps = 402 selectable profiles) |
| State | selectable; every key encoded and validated by the JVM suite |
| Physical TV record | none |
| Automatic search | never |

The universal maps are community-contributed. A model name in the picker means
“the source file is named this”, not “this app has confirmed your TV”. Some
brands have several remotes with overlapping names, and some files are generic
or hotel variants. Try the closest model, use **TEST VOL +**, and fall back to
another map if the TV does not respond.

Seventy-two maps mix protocols. Each key carries its own protocol, address,
command and carrier; the picker marks these maps “mixed protocols”. Raw-only
keys replay the recorded timings with their recorded carrier (38,000 Hz in the
corpus, with one 36,700 Hz file). In U-Mote 2.3.0, the remote browser adds
instant brand/model search, protocol filtering, control-type filtering, and
long-press waveform inspection (`protocol + address + command + carrier Hz + pulse count/duration`).

## Network control

Network control is separate from IR. A family is listed as a network controller
only when U-Mote has a concrete discovery/probe signal and an implemented,
unit-tested command path it can send; an SSDP/DIAL reply on its own is not enough.

| Family | Discovery / Probe signal | Command path | Evidence state | Physical test |
|---|---|---|---|---|
| Android TV / Google TV (`atv`) | mDNS `_androidtvremote2._tcp` | Android TV Remote v2, TLS 6466/6467, six-digit pairing code, Keystore-encrypted client RSA key (`atv_client.key.enc`) | protocol implemented; pairing, TLS pinning, and Keystore migration covered by JVM tests | None recorded (`NOT RUN`) |
| Roku (`roku`) | SSDP `roku:ecp` reply, then `/query/device-info` and `/query/apps` | Roku ECP HTTP 8060: `/keypress/{key}`, `/keypress/Lit_{char}`, `/launch/{appId}` | ECP paths, capability gating, and dynamic channel IDs covered by local HTTP tests | None recorded (`NOT RUN`) |
| Amazon Fire TV (`firetv`) | mDNS `_amzn-wplay._tcp` or DIAL description identifying Amazon/Fire TV | Fire TV network ADB on TCP 5555: CNXN/AUTH RSA handshake (`adb_key.pk8.enc`), `shell:input keyevent <n>`, validated `shell:input text '...'` | protocol implemented with packet/framing, key-layout, signature, Keystore migration, and mock-server tests | None recorded (`NOT RUN`) |
| Vestel-built Smart TV (`vestel`) | SSDP DIAL description identified as Vestel/JVC/Toshiba/Hitachi/Bush/Finlux or `:56791`/`:56792` | DIAL probe plus `/apps/vr/remote` XML `<key code="..."/>` POST | implemented from the Vestel SmartCenter protocol and covered by local HTTP tests | None recorded (`NOT RUN`) |
| Samsung Tizen (2016+, `samsung`) | SSDP `RenderingControl`/`RemoteControlReceiver` or `GET :8001/api/v2/` device metadata | SmartView WebSocket over `WSS :8002` (pinned TLS certificate + Keystore-encrypted token; `WS :8001` only via explicit legacy toggle): `ms.remote.control` (`SendRemoteKey`, Base64 `SendInputString`), `ed.installedApp.launch` | implemented and covered by local RFC 6455 WebSocket + REST fake-server tests | None recorded (`NOT RUN`) |
| LG webOS (`lg`) | SSDP `urn:lge-com:service:webos-second-screen:1` or WebSocket probe on `:3001`/`:3000` | LG SSAP over `WSS :3001` (pinned TLS certificate + Keystore-encrypted `client-key`; `WS :3000` fallback) + secondary `ssap://com.webos.service.networkinput/getPointerInputSocket` for buttons (`type:button\nname:...\n\n`) and 2D touchpad (`type:move`/`type:click`) | implemented and covered by local two-socket SSAP + pointer fake-server tests | None recorded (`NOT RUN`) |
| Sony BRAVIA (`sony`) | SSDP `urn:schemas-sony-com:service:ScalarWebAPI:1` or `POST /sony/system` (`getSystemInformation`) | Official Sony IP Control: `POST /sony/ircc` (`SOAPACTION: "urn:schemas-sony-com:service:IRCC:1#X_SendIRCC"`) + `/sony/system`, `/sony/audio`, `/sony/appControl` JSON-RPC with Keystore-encrypted `X-Auth-PSK` | implemented and covered by local SOAP + JSON-RPC fake-server tests | None recorded (`NOT RUN`) |

## Manufacturer Support Matrix (Network vs IR)

U-Mote 2.3.0 documents the exact network and IR support state for major TV manufacturers (`ManufacturerSupport.ALL`):

| Manufacturer | Network Protocol Path(s) | IR Database Support | Caveats & Limitations |
|---|---|---|---|
| **Samsung** | `samsung` — Tizen SmartView REST (`:8001`) + Secure WebSocket (`WSS :8002`) with on-screen pairing token | `Samsung32` + Flipper-IRDB Samsung maps | Network control requires 2016+ Tizen (`K` series or newer). 2014–2015 `H`/`J` encrypted custom socket and pre-2014 `:55000` legacy TCP are not supported over LAN (use IR). |
| **LG** | `lg` — webOS SSAP (`WSS :3001` / `WS :3000`) + `getPointerInputSocket` button & cursor socket | `NEC` / `SIRC` / mixed Flipper-IRDB LG maps | Network control supports LG webOS TVs with *LG Connect Apps* enabled. Pre-2014 NetCast (`:8080` UDAP XML) is not supported over LAN (use IR). |
| **Sony** | `sony` — Official IP Control (`POST /sony/ircc` SOAP + `/sony/*` JSON-RPC with `X-Auth-PSK`), or `atv` on Google TV models | `SIRC` / `SIRC15` / `SIRC20` Flipper-IRDB Sony maps | Requires *Network → Home Network Setup → IP Control → Authentication: Normal and Pre-Shared Key* on the BRAVIA TV. |
| **TCL** | `roku` (TCL Roku TV) or `atv` (TCL Android TV / Google TV) | Flipper-IRDB TCL maps | Proprietary TCL TVs running non-Android/non-Roku firmware have no LAN controller in U-Mote (use IR). |
| **Hisense** | `roku` (Hisense Roku TV) or `atv` (Hisense Android TV / Google TV) | Flipper-IRDB Hisense maps | Hisense VIDAA OS (`:36669` MQTT/TLS) is not implemented over LAN; VIDAA models are IR-only. |
| **Philips** | `atv` (Philips Android TV / Google TV) or `roku` (Philips Roku TV) | `RC5` / `RC6` Flipper-IRDB Philips maps | Philips Saphi / JointSpace (`:1925`/`:1926` Digest auth) is not implemented over LAN; non-Android/non-Roku Philips models use IR. |
| **Panasonic** | `atv` (Panasonic Android TV / Google TV) or `firetv` (2024+ Fire TV OS models) | `Kaseikyo` (`Panasonic`) Flipper-IRDB Panasonic maps | My Home Screen / Viera `:55000` UPnP SOAP (encrypted on 2018+ models) is not implemented over LAN; Viera models use IR. |
| **Toshiba** | `vestel` (European Vestel-built), `firetv` (Fire TV Edition), `atv`, or `roku` | `NEC` Flipper-IRDB Toshiba maps | Depends on regional OEM platform (Vestel in UK/EU, Fire TV / Google TV / Roku in NA/EU). |
| **Sharp** | `atv` (Sharp Android TV / Google TV), `roku` (Sharp Roku TV), or `vestel` (EU models) | `Sharp` / `Kaseikyo` Flipper-IRDB Sharp maps | Aquos IP Control (raw TCP `:10002`, disabled by default) is not implemented over LAN; standalone Aquos models use IR. |
| **Vizio** | **IR-only** (no LAN controller implemented) | `NEC` Flipper-IRDB Vizio maps | Vizio SmartCast (`:7345`/`:9000` HTTPS pairing) is not implemented in U-Mote; Vizio TVs are supported via IR blaster only. |
| **JVC** | `vestel` (UK/EU SmartCenter `:56791`/`:56792`), `roku` (JVC Roku TV), or `firetv` (JVC Fire TV) | 5 curated JVC profiles (`jvc_16bit_0x03`, etc.) + Flipper-IRDB JVC maps | Classic non-smart JVC TVs use the curated JVC 16-bit (`37.9 kHz`), RC5, or Samsung32 IR profiles. |
| **Bush** | `vestel` (Vestel SmartCenter `:56791`/`:56792`) or `firetv` | Flipper-IRDB Bush / Vestel maps | Older non-SmartCenter Bush TVs are IR-only. |
| **Hitachi** | `vestel` (UK/EU SmartCenter `:56791`/`:56792`), `atv`, or `roku` | `NEC` Flipper-IRDB Hitachi maps | Non-Vestel/non-Android/non-Roku Hitachi sets use IR. |
| **Finlux** | `vestel` (Vestel SmartCenter `:56791`/`:56792`) or `atv` | Flipper-IRDB Finlux / Vestel maps | Non-SmartCenter Finlux sets use IR. |
| **Sky / Sky Glass / Sky Stream** | **IR-only** (no LAN controller implemented) | `RC6` Flipper-IRDB Sky maps | Sky Glass / Sky Stream entertainment OS does not expose an open unauthenticated local remote API; IR maps apply to Sky set-top boxes/TVs with IR receivers. |

## Security, Key Protection, and Local Network Permission

- **Keystore-backed private key and token encryption:** Android TV's client RSA private key (`atv_client.key.enc`), Fire TV's ADB RSA private key (`adb_key.pk8.enc`), and all Samsung/LG/Sony pairing tokens and Pre-Shared Keys (`no_backup/tokens/*.enc`) are encrypted at rest with a non-exportable AES-256-GCM master key in the hardware-backed `AndroidKeyStore`. Legacy plaintext keys (`atv_client.key`, `adb_key.pk8`) from U-Mote ≤ 2.2.1 are migrated in-place by verifying the public/private keypair match before atomically writing the `.enc` file and zero-filling/deleting the plaintext file—preserving existing TV pairings without leaving plaintext private keys on disk.
- **Certificate pinning:** Android TV (`:6466`), Samsung Tizen (`:8002`), and LG webOS (`:3001`) pin the TV's TLS certificate SHA-256 fingerprint in `CertStore` after explicit pairing approval. A changed certificate on subsequent connections fails closed until the user forgets and re-pairs the TV.
- **Android 17 (`targetSdk 37`) `ACCESS_LOCAL_NETWORK` enforcement:** Every LAN operation—discovery, connection, pairing, command dispatch, text entry, app launch, and Wake-on-LAN—passes through `LocalNetwork.resolveLocal()` / `LocalNetwork.requirePermission()`. If the user revokes `ACCESS_LOCAL_NETWORK` while a TV is already connected, subsequent commands are blocked immediately. Infrared (`ConsumerIrManager`) never requires network permission.

## Curated JVC maps

| Profile | Exact evidence scope | State in this app | Physical TV |
|---|---|---|---|
| `jvc_16bit_0x03` — classic JVC TV | Raw [RMT-JR01 capture](https://github.com/Lucaslhm/Flipper-IRDB/blob/main/TVs/JVC/JVC_RMT-JR01.ir): 32 TV keys on `0x03` plus 11 media/PC keys on `0x0F`. Additional keys from named LIRC remotes (RM-C241/C360/C422/C462/C475W/C530/C670/C860/C1100/C1251G/C795); teletext/colour use `0x23`. | 58 actions; capture and derived facts unit-tested; Volume Up test available | None |
| `jvc_16bit_0x0f_media` | The same capture's `0x0F` set only. | 11 actions; no volume key | None |
| `jvc_16bit_0x43_tvvcr` | LIRC `0x43` facts from RM-C860, RM-C795, PQ21953F/A. | 24 actions; not recaptured; no volume key | None |
| `jvc_rc5_4k` | Flipper-IRDB “JVC 4K TV” RC5 capture, system `0x01`. | 14 actions; Volume Up test available; “4K” is the capture label, not a family-wide claim | None |
| `jvc_samsung32_49hw97u` | RM-C3311 capture for the LT-49HW97U (2016), Samsung32 address `0x0E`. | 27 actions; Volume Up test available | None |
| Other JVC custom-code families | No independently evidenced safe map is bundled. | Not offered as known-compatible | Unsupported/unverified |
| Android device without consumer IR | Android exposes a transmitter only on compatible hardware. | IR reports unavailable; Wi-Fi paths remain separate | Not applicable |

## First-run and setup safety

- **No brand is preselected.** Before a choice, the IR pad is disabled and the
  app says **Choose your TV**. There is no JVC (or any other) implicit default.
- The brand browser is alphabetical and searchable; no brand is pinned first.
- Setup sends only an explicitly sourced **Volume Up** command, and only after
  the owner has chosen a map and tapped the test button.
- There is no silent brand sweep. **IR Auto-Find** is a numbered, owner-started
  Volume Up sweep: one burst per step, a number on screen for each attempt, no
  Power, no background transmission, and a map is saved only after the owner
  confirms the number whose burst moved the TV's volume.
- A profile with Volume Up is saved only after the owner confirms the TV
  responded. A map without Volume Up offers an explicit "save without testing".
- Search/setup never sends Power, Source or an inferred command.
- Unsupported actions are disabled; no button is populated by copying another
  profile's table.
- MORE KEYS is an explicit IR sheet and uses the IR path even when Wi-Fi is linked.
