# JVC Remote

An Android remote control for **JVC TVs**, built for phones. One app, both JVC TV families, over WiFi:

| Your TV | Protocol used | Setup |
| --- | --- | --- |
| JVC **Android TV / Google TV** (newer models) | Android TV Remote v2 (TLS, port 6466/6467) | Tap **LINK TV**, type the 6-digit code shown on the TV |
| JVC **Smart TV / Freeview Play** (Vestel-made, most UK/EU JVC sets) | HTTP DIAL keys (port 56791/56792) | Just tap **CONNECT** — that's it |
| Any JVC TV, with a phone that has an **IR blaster** | Classic JVC IR protocol (16-bit, device 0x03, 38 kHz) | No setup — IR works without WiFi |

The app auto-detects which family your TV belongs to by probing the well-known ports, shows discovered sets from SSDP/mDNS scans, remembers the last TV, can launch Netflix/YouTube, and can send a **Wake-on-LAN** magic packet (it learns the MAC automatically from the TV's certificate or SSDP response) to wake a sleeping TV.

## Features

- Power, Volume ±, Mute (plus a volume slider), Channel ± / Last channel
- D-pad with OK, Back, Home, Menu, Exit, Info, Source, EPG, Subtitles/Teletext
- Number pad 0–9, media keys (rewind / play-pause / stop / forward / record)
- Coloured buttons (red/green/yellow/blue)
- Netflix & YouTube app shortcuts, Search, Settings
- Text field that types onto the TV (Android TV models)
- Wake-on-LAN, automatic TV discovery (SSDP + mDNS), forget/re-pair
- IR fallback for phones with an infrared emitter (best effort)

## Install (sideload)

1. Download `JVC-Remote.apk` (see the latest GitHub Release, or the `JVC-Remote-apk` artifact from the *Build APK* workflow).
2. On your phone, enable *Install unknown apps* for your browser/files app.
3. Tap the APK and install. Open **JVC Remote**.

## Use

1. Make sure your phone and the TV are on the same WiFi and the TV is **powered on** (a TV in deep standby stops listening for network commands; Wake-on-LAN can wake it if enabled in the TV's network settings).
2. Tap **SCAN** and pick your TV (or type its IP from the TV's Network/About menu and tap **CONNECT**).
3. If it's an Android TV, the first connection asks you to link: tap **LINK TV**, and enter the 6-digit hexadecimal code the TV displays. After that, connecting is automatic.
4. Vestel-based sets: for the network remote to work, enable **Media Player / Virtual remote** in
   the TV settings (e.g. *Settings → Other settings → Media player* — wording varies by model year).

### Notes for Vestel-based JVC sets

- Network power-on works only from *light standby* (powering off via the network remote) or with Wake-on-LAN enabled. Powering off via the original IR remote can put the TV into deep sleep, where it ignores network commands.
- The TV and phone must be on the same subnet; client/AP isolation on some routers blocks this.

## Build

The APK is built with GitHub Actions (`.github/workflows/build.yml`):

```bash
gradle :app:assembleDebug
# APK at app/build/outputs/apk/debug/app-debug.apk
```

Requirements: JDK 17, Gradle 8.10.2, Android SDK (compileSdk 34). No AndroidX dependencies; the only library dependency is Bouncy Castle (used to generate the self-signed client certificate for the Android TV Remote v2 pairing handshake).

## How it works

- **Android TV models** — speaks the `atvremote` protocol: TLS with a self-signed RSA client certificate (generated once on first launch, stored in the app's private files). Pairing follows the polo protocol on port 6467; commands go over port 6466 as varint-framed protobuf `RemoteMessage`s. Reference: `androidtvremote2` (Apache-2.0).
- **Vestel sets** — POSTs `<?xml version="1.0"?><remote><key code="1016"/></remote>` to `http://<tv-ip>:56791/apps/vr/remote` (HTTP DIAL; discovered via SSDP `urn:dial-multiscreen-org:service:dial:1`). Key codes follow the documented Vestel DIAL set (1012 power, 1016/1017 volume, 1032/1033 channels, …).
- **IR** — classic JVC 16-bit frames (header 3300/1600, LSB-first device byte 0x03 + OBC, 38 kHz) via `ConsumerIrManager`, from LIRC/irdb entries for JVC TV remotes (e.g. RM-C360 pattern family). Carrier and bit timing match the reference dumps; some JVC-branded TVs made by other OEMs use different codes and simply won't respond — WiFi control is the recommended path.

## Repository layout

```
app/src/main/java/com/jvc/remote/
  MainActivity.java        UI + coordinator (discovery, connect, IR fallback)
  AndroidTvClient.java     Android TV Remote v2 (TLS 6466, pairing 6467)
  VestelClient.java        Vestel SmartCenter HTTP DIAL + SSDP discovery
  DiscoveryManager.java    mDNS (_androidtvremote2._tcp) + SSDP device scan
  Protobuf.java            tiny protobuf wire codec
  CertStore.java           self-signed RSA cert generation/storage (Bouncy Castle)
  Keys.java                action → code maps (Vestel DIAL, Android TV keycodes, JVC IR)
  IrBlaster.java           JVC 16-bit IR transmitter (ConsumerIrManager)
  WakeOnLan.java           magic packet
```

## Limitations / disclaimers

- Unofficial project; not affiliated with JVCKENWOOD or Vestel.
- IR codes cover the classic JVC protocol only (best effort).
- The volume slider moves the TV in steps of (up to) ±12 key presses per adjustment because the absolute volume is not reliably available across models.
- APK is debug-signed (sideloading only; not published to Google Play).
