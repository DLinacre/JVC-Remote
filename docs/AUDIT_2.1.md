# U-Mote 2.1 source audit

Date: 2026-12-01. Scope: the whole `arena/d912af86-jvc-remote` tree at the start
of the 2.1 work (34 Java files, resources, catalogue, tools, workflows, docs and
site). This is the internal defect list the fixes were driven from; every item is
either fixed here, explicitly deferred, or blocked outside the repository.

## Fixed

| # | Severity | Defect and evidence | Fix |
|---|---|---|---|
| 1 | Critical | `CertStore.createSslContext()` installed an `X509TrustManager` whose `checkServerTrusted` was empty, so any certificate was accepted for Android TV remote traffic. | Trust manager now pins the peer certificate's SHA-256 per host **and service port**, fails on mismatch, and allows the first pin only during an explicit pairing handshake. |
| 2 | High | Android TV remote connections could be made without a prior pairing; a first-use pin would still be trust-on-first-use. | Remote service rejects an unpinned TV with a LINK TV instruction; only the pairing port may establish a pin. |
| 3 | High | `android:usesCleartextTraffic="true"` allowed the platform HTTP stack to send plaintext anywhere; Vestel used `HttpURLConnection` for LAN HTTP. | Global cleartext disabled with `network_security_config.xml`; DIAL/Roku HTTP moved to `LanHttp`, a bounded socket client that refuses non-HTTP schemes, redirects and oversized bodies. |
| 4 | Medium | `android:allowBackup="true"` could copy device credentials/pins into cloud backup. | `allowBackup="false"`. |
| 5 | High | First screen was a technical dashboard with SCAN, LINK TV, WAKE-ON-LAN, diagnostics and update controls; no welcome choice. | First-run welcome with **FIND MY TV** / **USE INFRARED**, plain-language privacy statement, explicit no-IR path and an "explore on my own" escape. |
| 6 | High | Only Android TV mDNS and one Vestel DIAL SSDP probe existed; no Roku support. | Roku ECP client plus SSDP `roku:ecp` discovery verified through `/query/device-info`. Unsupported families are still not listed. |
| 7 | Medium | Empty discovery result was a dead-end "No TVs found" dialog. | "We couldn't find your TV." offers rescan, infrared, manual IP and troubleshooting. |
| 8 | Medium | One IP/name was persisted; a second TV overwrote the first. | `DeviceStore` keeps per-device UUID, name, room, host, kind and IR profile; add/rename/room/forget/reconnect UI. No cross-device update. |
| 9 | Medium | `DiscoveryManager` created an unnamed single-thread executor per call and never shut it down. | Bounded worker threads (`umote-discovery-*`) with joins; no per-call executor. |
| 10 | Medium | Catalogue remote records stored only a relative path; the commit was only in the file header. | Every record now carries `Flipper-IRDB CC0-1.0, <path> @ d126fb1b6f1e`. |
| 11 | Medium | Generator wrote directly to the output (a failure could truncate the asset), could not verify the upstream commit, and had no reproducibility check. | Atomic temp-file replace, `--verify-commit`, `--check`; the shipped file reproduces exactly from the pinned IRDB commit. |
| 12 | Medium | No independent validation of the catalogue; counts lived in prose. | `tools/audit_universal_db.py` re-reads every record (ids, declared counts, actions, protocol ranges, provenance, raw timing/carrier, 2 s limit). CI runs it. |
| 13 | Medium | `lint { abortOnError false }` suppressed lint failures; CI wrapped tests/builds in `continue-on-error`. | `abortOnError true`; CI runs lint, tests and the audit as ordinary failing steps with annotations. |
| 14 | High | Release workflow uploaded a **debug-signed** APK under a release name. | Release 2.1.0 is signed with a dedicated RSA-4096 key (v1/v2/v3, verified v2 digest and RSA signature), is not debuggable, and the workflow refuses any `CN=Android Debug` certificate. |
| 15 | Low | Utility buttons were 40 dp; symbol-only keys had no TalkBack description. | 48 dp utility targets; descriptions for power, volume, mute, D-pad, search, settings and media keys. |
| 16 | Low | App still said "Smart TV (DIAL)" without family/control detail. | Discovery rows and status lines name the family, control method, host and requirement. |

## Deferred with reasons

| Item | Why it is not claimed |
|---|---|
| Samsung Tizen, LG webOS, Sony IRCC-IP, Fire TV ADB adapters | A protocol implementation plus failure-path tests are required. Adding a discovery row without a controller would be a fake compatibility claim. Not done in 2.1. |
| Shared adapter interface across all brands | Only three controllers exist (Android TV, Roku, Vestel). Refactoring them behind an interface without adding a fourth would be cosmetic; deferred until the next adapter. |
| Remote UI modes (compact/touchpad/numpad/keyboard/media), favourites, recents, macros, themes, voice | Not implemented in 2.1; the full pad, MORE KEYS, number pad, text input and saved rooms remain. |
| Target API 37 / Android 17 | Current AGP 8.7.3 targets API 34. Raising it needs a newer toolchain and device tests. `ACCESS_LOCAL_NETWORK` is declared and requested at use time on API 37+, but this release does not claim Android 17 target behaviour. |
| Instrumentation tests | No emulator or physical device in the build environment. JVM tests (96) and CI lint are real; instrumentation is outstanding. |
| Physical TV verification | No tester or TV hardware is available. No map or adapter claims a real TV responded. |
| GitHub repository rename to `DLinacre/U-Mote` | `gh repo rename` and `PATCH /repos/...` return **403 Resource not accessible by integration**. The token lacks repository-admin permission. URLs remain `DLinacre/JVC-Remote`; the user must rename with an admin token. |
| CI signing secrets | `gh secret set` returns **403** for the same permission reason. A release-signed APK was produced manually from the CI-built unsigned release APK; the key is in the workspace `signing/` directory (Git-ignored) and must be added as four repository secrets to automate future signed builds. |

## Counts revalidated independently

`tools/audit_universal_db.py` at the shipped commit:

- remotes **397**, brands **117**, keys **10,865**, records **11,262**
- NEC 2,943 · NECext 2,105 · Samsung32 1,740 · RC5 997 · RAW 875 · SIRC 626 ·
  Kaseikyo 544 · RC6 385 · RCA 279 · SIRC15 246 · SIRC20 52 · RC5X 47 ·
  Pioneer 26
- raw carriers: 38,000 Hz × 874, 36,700 Hz × 1
- zero duplicate remote ids, zero orphan keys, zero duplicate actions inside a
  remote, zero declared-count mismatches
