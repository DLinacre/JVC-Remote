# U-Mote 2.2.0 — release report

Date: 2026-12-01. Branch: `arena/d912af86-jvc-remote`. Package: `com.umote.remote`.

## 1. Summary

U-Mote 2.2.0 fixes the two defects reported against 2.1.0:

1. **A Fire TV Cube did nothing.** Fire OS does not implement Android TV Remote
   v2, so the existing Android TV client could never control it. 2.2.0 adds a
   real Fire TV adapter that speaks the Fire TV's own network ADB protocol on
   TCP 5555 and sends Android key events.
2. **JVC dominated the UI.** The app preselected the classic JVC remote,
   promoted JVC to the top of the brand list, and fell back to a JVC-only code
   walk. In 2.2.0 there is no implicit JVC selection, no JVC-first ordering and
   no JVC-only setup sweep. Until the owner chooses a TV, the IR pad is
   disabled and says **Choose your TV**.

The 397-map / 117-brand / 10,865-key catalogue is unchanged and still audited
independently in CI.

## 2. Files changed

- `app/src/main/java/com/umote/remote/adb/AdbProtocol.java` — 24-byte
  little-endian ADB framing, magic/checksum validation, payload limit.
- `app/src/main/java/com/umote/remote/adb/AdbKey.java` — app-private RSA
  identity, Android `adb_keys` public-key layout, raw PKCS#1 v1.5/SHA-1 token
  signature.
- `app/src/main/java/com/umote/remote/adb/AdbConnection.java` — CNXN/AUTH
  handshake, first-use public-key approval, one-command-at-a-time shell streams,
  timeouts and socket cleanup.
- `app/src/main/java/com/umote/remote/FireTvClient.java` — action-to-keycode
  map, connect/disconnect, `input keyevent`, bounded `input text`, honest
  failure guidance.
- `app/src/main/java/com/umote/remote/DiscoveryManager.java` — second mDNS
  browse for `_amzn-wplay._tcp`; Fire TV kind and requirements in results.
- `app/src/main/java/com/umote/remote/VestelClient.java` — DIAL responses are
  identified before being labelled; Fire TV is not mislabelled as Vestel, and
  unknown DIAL devices are ignored.
- `app/src/main/java/com/umote/remote/MainActivity.java` — Fire TV routing,
  connection status and prompt guidance, searchable neutral brand browser,
  no-profile guards, test-before-save, relative volume nudge, Fire TV
  troubleshooting.
- `app/src/main/java/com/umote/remote/ir/IrCodeDatabase.java` — explicit empty
  no-selection profile; `defaultProfile()` no longer returns JVC.
- `app/src/main/java/com/umote/remote/ir/IrProfileMigration.java` — legacy index
  0 still migrates to the explicitly chosen JVC map, without making it default.
- `app/src/main/java/com/umote/remote/DeviceStore.java` — Fire TV label and
  neutral Vestel label.
- `app/src/test/java/com/umote/remote/adb/AdbProtocolTest.java` — new tests.
- `README.md`, `CHANGELOG.md`, `docs/COMPATIBILITY.md`, `docs/REMOTES.md`,
  `site/index.html`, `apk/version.json` — 2.2.0 support, requirements and
  limits.
- `app/build.gradle` — version 2.2.0, code 9.

## 3. Defects found and fixed

| Defect | Cause | Fix |
|---|---|---|
| Fire TV Cube accepted no commands | Fire OS was routed to Android TV Remote v2, which it does not implement | Fire TV kind, discovery and ADB adapter; 5555 probe for manual IP |
| Fire TV could be mislabelled as Vestel | Every DIAL response was treated as Vestel | DIAL descriptions are classified; unknown devices are dropped |
| JVC was the implicit remote | `defaultProfile()` returned `PROFILES.get(0)` (JVC) | Empty `none` profile; `isNoProfile()` guards |
| JVC was first in the picker | Explicit hoist of the JVC group | Alphabetical list with a brand search box |
| A JVC-only code walk was reachable from setup | `codeSearchOrder()` contained only curated JVC maps | Removed the JVC sweep from first-run and FIND REMOTE |
| A remote could be saved before confirmation | `chooseProfile()` saved immediately | Save only after a confirmed Volume Up test; explicit "save without testing" |
| Brand list was impractical at 117 entries | Plain list | Search field filters by brand name |
| Volume slider implied a known TV level | A remembered 0–100 value was shown | Relative nudge slider that snaps back; no volume state is invented |
| Fire TV requirements were hidden | Discovery rows showed only method | Tap shows control path, prerequisite and discovery evidence before Connect |
| Fire TV sockets could linger when switching TVs | No disconnect on host change | Explicit disconnect before connecting elsewhere |

## 4. Protocols

- **Fire TV:** ADB over TCP 5555 — `CNXN` (version `0x01000000`, max data
  4096), `AUTH` token/signature/public-key, `OPEN shell:<command>`, `OKAY`,
  `WRTE`, `CLSE`; RSA-2048 PKCS#1 v1.5 with SHA-1 DigestInfo; keycodes 3, 4, 19–26,
  82, 84–90, 126, 127, 164–167, 172, 175, 176, 178, 183–186, 229, digits 7–16.
- Unchanged: Roku ECP 8060, Vestel DIAL/`vr/remote`, Android TV Remote v2
  6466/6467 with pinned certificates, and all 15 IR encoders.

No new manufacturer support is claimed beyond Fire TV.

## 5. Verified catalogue counts

Independent `python3 tools/audit_universal_db.py`: **397 remotes, 117 brands,
10,865 keys, 11,262 records**; 72 mixed-protocol maps; carriers 38,000 Hz
(10,864 keys) and 36,700 Hz (1 key). This is unchanged from 2.1.0.

## 6. Tests and results

- Local ECJ compile of all main sources: clean.
- Local JVM suite: **102 pass, 0 fail**. New tests cover packet framing and
  magic rejection, oversized payload rejection, Android `adb_keys` layout,
  RSA token-signature structure, and an authenticated mock Fire TV
  `OPEN/WRTE/CLSE` shell round-trip.
- GitHub Actions runs `46676960793` (pre-rename canonical URL change) and the
  final rename build: **success** — catalogue audit, JVM tests, Android lint,
  debug and release assembly. The final run produced the unsigned release APK
  used for the shipped signature.

## 7. Skips and limits

- No physical Fire TV or television test was available in this environment. The
  adapter is protocol-tested and mock-server tested, not claimed as physically
  verified. The owner must confirm on their own Cube.
- Fire TV volume normally reaches the TV over CEC/IR when configured; U-Mote
  cannot read the resulting volume. Power may sleep the Fire TV or do nothing.
  Both are stated in the app and docs.
- Fire TV app deep links are not guessed; Netflix/YouTube shortcuts stay
  disabled on that path.
- Samsung Tizen, LG webOS, Sony IRCC-IP, Hisense VIDAA, Philips, Panasonic,
  Toshiba, TCL, Sharp, Hitachi and Vizio network adapters are still not
  implemented and are not listed as supported.
- The Vestel DIAL-redirect hardening remains reverted; it is not part of 2.2.0.
- The GitHub repository has been renamed from `DLinacre/JVC-Remote` to
  `DLinacre/u-mote`; old URLs redirect, and the app, updater, docs and release
  workflow now use the canonical name.

## 8. APK

- File: `apk/U-Mote.apk`
- Size: 3,661,818 bytes
- SHA-256: `db9be17902a2c254bf7a2946204e468e87233d83ff48cf6de5be2a975e0b78e3`
- Package: `com.umote.remote`, versionCode **9**, versionName **2.2.0**
- minSdk 24, targetSdk 34
- Signed v1+v2+v3; not debug-signed
- Certificate: `CN=U-Mote Release, O=U-Mote, OU=Android`
- Certificate SHA-256:
  `F3:70:0B:D8:BB:0E:0A:9B:EA:5F:2D:4F:DB:D3:76:12:4C:1A:A2:53:88:F3:89:67:35:D5:3C:FD:EF:62:0A:B7`
- `apk/U-Mote.apk.sha256` contains the checksum.

The APK is signed with the same release key as 2.1.0, so it updates in place.
It installs alongside the retired `com.jvc.remote` package.

## 9. Signing

CI compiled the release APK without the repository keystore secrets (the
available token cannot create secrets: 403). The CI-built unsigned release APK
was handed back through Git, signed with `signing/umote-release.p12` (alias
`umote`, PKCS#12), and the signed bytes were committed. The keystore and
passwords are not in Git.

## 10. Release URL

https://github.com/DLinacre/u-mote/releases/tag/v2.2.0

## 11. Commit

Release commit: the commit tagged `v2.2.0` on
`arena/d912af86-jvc-remote` (reported by `git rev-parse v2.2.0`).

## 12. What the owner should do for the Fire TV Cube

1. On the Cube: Settings → My Fire TV → About → tap the device name seven times.
2. Settings → My Fire TV → Developer Options → **ADB debugging** → On.
3. In U-Mote: FIND MY TV, choose the Fire TV result, read the requirement, then
   Connect. Approve **Always allow** on the TV when asked.
4. If the Cube is asleep it will not answer; wake it and scan again. If discovery
   still misses it, enter the Cube's IP address and Connect.

## 13. What the owner should do for the downstairs TV

- If it is an Android TV / Google TV, use **LINK TV** and the code shown on the
  TV.
- If it is a Roku TV, enable *Control by mobile apps*.
- If it is a Vestel-built set, enable the TV's mobile-app/remote-control setting.
- If it has no working network control, use a phone with an IR blaster, choose
  the TV's brand, and confirm the Volume Up test.

## 14. Definition of done

- [x] Reported Fire TV defect addressed with a real protocol implementation.
- [x] Reported JVC dominance removed from selection, ordering, fallback and copy.
- [x] No mock device or fake connection added.
- [x] Catalogue counts independently revalidated.
- [x] CI tests, lint and catalogue audit pass.
- [x] Release APK signed with the existing release key, checksum published.
- [x] Limitations disclosed rather than hidden.
- [ ] Physical Fire TV / TV verification — not available here.

## 15. Honest conclusion

2.2.0 is a material fix for the reported devices, but it is not a claim that
every Fire TV or television will work. The Fire TV path depends on ADB debugging
being enabled and approved; the IR path depends on the phone having a consumer
IR transmitter and the chosen map matching the TV. The TV remains the final
judge.
