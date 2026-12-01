# U-Mote 2.2.1 release report

**Status:** built, signed, verified, published. Tag `v2.2.1` points at merge
commit `8a4545a7e127527c9a22f6f253c58f79a460584c` on `main`.

## Identity

| Field | Value |
| --- | --- |
| Package | `com.umote.remote` |
| Version | `2.2.1` (versionCode `10`) |
| minSdk / targetSdk | 24 / 37 |
| Signer | `CN=U-Mote Release, O=U-Mote, OU=Android` |
| Certificate SHA-256 | `F3:70:0B:D8:BB:0E:0A:9B:EA:5F:2D:4F:DB:D3:76:12:4C:1A:A2:53:88:F3:89:67:35:D5:3C:FD:EF:62:0A:B7` |
| APK signature schemes | v1, v2, v3 |
| APK size | 3,666,544 bytes |
| APK SHA-256 | `b2f6f606f9f540bfead1954f57c9cb21a00c0fa93c4d0e13053f2531e55a4b5a` |

The signing identity is unchanged from 2.1.0 and 2.2.0, so an installed copy
updates in place. The key was not regenerated.

## What changed

2.2.1 closes the local-network and certificate-trust defects found in the 2.2.0
audit:

- `LanHttp` accepts only private, link-local or loopback destinations, only known
  TV ports on LAN addresses, connects to the validated IP, refuses user-info and
  fragments, does not follow redirects, and bounds headers, body length, chunk
  sizes, chunk terminators and read-to-close bodies.
- Vestel DIAL `LOCATION`/`Application-URL` and Roku SSDP replies are pinned to the
  responder's address.
- Android TV pairing keeps a candidate certificate in memory and commits the pin
  only after the TV accepts the code. Normal connections cannot create or replace
  a pin; changed certificates require Forget/re-pair.
- Roku no longer exposes invented stop/source/HDMI/menu/exit/numeric mappings.
  Volume is exposed only when the device identifies as a TV. App shortcuts use
  IDs from `/query/apps`; text uses RFC 3986 path encoding.
- Target/compileSdk 37 on AGP 9.5.2/Gradle 9.6.0, with `ACCESS_LOCAL_NETWORK`
  requested at use time on Android 17+ and IR remaining permission-free.

Samsung Tizen, LG webOS and Sony IRCC-IP are **not implemented** and are not
listed as supported.

## Validation

- JVM suite: **128 passed, 0 failed** (including all 397 maps / 10,865 keys,
  local-address policy, redirect/body framing, pin lifecycle, Roku, DeviceStore,
  manifest/permission lockstep and ADB).
- CI **Build APK** run `46681182564`: catalogue audit, unit tests, Android lint
  and unsigned release build all successful.
- Signed locally from that exact CI-built unsigned APK (`3,652,638` bytes) with
  `signing/umote-release.p12`.
- Pull request #5 merged; the follow-up apksigner-output fix in PR #6 was also
  green before merge. Publish workflow run `46684391436` verified the
  fingerprint, package, version and SHA-256 and uploaded all three assets.
- Verified package, versionCode, versionName, min/target SDK, certificate
  fingerprint and v1/v2/v3 signature presence with androguard.
- Unit tests and signature checks are not physical-TV verification; no physical
  TV test is claimed.

## Signing secret status

The four GitHub Actions secrets remain absent. `gh secret list`/`gh secret set`
return HTTP 403 for the automation token. Manual owner steps are in
`docs/RELEASE_SIGNING.md`. The release was signed by the owner identity held
outside Git, and the publish workflow still refuses unsigned or debug-signed APKs.
