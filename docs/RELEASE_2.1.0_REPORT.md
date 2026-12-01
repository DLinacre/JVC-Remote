# U-Mote 2.1.0 — delivery report

1. **Summary.** U-Mote 2.1.0 adds a real first-run choice, Roku ECP control and
   discovery, a private multi-TV library, certificate pinning for Android TV and
   a locked-down local HTTP path. Catalogue and protocol counts were revalidated
   independently. The APK is release-signed and published.

2. **Files changed.** `MainActivity`, `DiscoveryManager`, `CertStore`,
   `AndroidTvClient`, `VestelClient`; new `RokuClient`, `LanHttp`, `DeviceStore`;
   welcome layout/strings, manifest and network-security config; catalogue
   generator, new `tools/audit_universal_db.py`, lint/test annotation tools;
   `build.gradle`, both workflows; README, CHANGELOG, COMPATIBILITY,
   ENGINEERING_REPORT, AUDIT_2.1, site and release metadata.

3. **Defects found and fixed.** The full list is in
   [`AUDIT_2.1.md`](AUDIT_2.1.md). Highest severity: a trust-all TLS manager in
   `CertStore`, cleartext enabled globally, cloud backup enabled, and a
   debug-signed APK being published as a release. All four are fixed. The
   release workflow now refuses a debug certificate.

4. **Protocols.** Fifteen Flipper IR families (NEC, NECext, NEC42, NEC42ext,
   Samsung32, RC5, RC5X, RC6, SIRC, SIRC15, SIRC20, Kaseikyo, RCA, Pioneer, JVC)
   plus raw replay. Network: Android TV Remote v2 (TLS), Roku ECP, Vestel
   DIAL/`vr/remote`. No Samsung Tizen, LG webOS, Sony IRCC-IP or Fire TV adapter
   is claimed.

5. **Counts (independently audited).** 397 remotes, 117 brands, 10,865 keys,
   11,262 records. Protocol totals: NEC 2,943; NECext 2,105; Samsung32 1,740;
   RC5 997; RAW 875; SIRC 626; Kaseikyo 544; RC6 385; RCA 279; SIRC15 246;
   SIRC20 52; RC5X 47; Pioneer 26. Raw carriers 38,000 Hz × 874 and 36,700 Hz × 1.
   Duplicate ids 0, orphan keys 0, duplicate actions 0, declared-count mismatches 0.

6. **Tests and results.** `RESULT pass=96 fail=0` on the JVM suite, including all
   fifteen encoder fixtures, a full 10,865-key encode pass, raw replay, the new
   local HTTP cases and version lockstep. Android `lintDebug` passes with
   `abortOnError true`. CI run `46666515612` (Gradle 8.9 / Java 21) completed
   successfully; later runs repeat audit + tests + lint. No instrumentation test
   was possible: the build environment has no emulator or device.

7. **Skipped/deferred.** Samsung/LG/Sony/Fire TV adapters, unified adapter
   interface, remote UI modes/favourites/macros/themes/voice, API 37 target,
   instrumentation tests and physical-TV tests. Each reason is recorded in the
   audit document. Nothing deferred is presented as working.

8. **Build and APK.** `apk/U-Mote.apk`, 3,655,556 bytes, built from
   `74e0c31` app sources and signed after the CI-built unsigned release APK.
   SHA-256 `6cd1defb1df5d49bd32058632d96cba5ab6c530ead5b8be4889625f2798404a2`.

9. **Package and version.** `com.umote.remote`, version 2.1.0, versionCode 8,
   minSdk 24 (Android 7.0), targetSdk 34, compileSdk 34. It installs beside the
   old `com.jvc.remote` app.

10. **Signing.** Release-signed with an RSA-4096 key, certificate
    `CN=U-Mote Release, O=U-Mote, OU=Android`, SHA-256 fingerprint
    `F3:70:0B:D8:BB:0E:0A:9B:EA:5F:2D:4F:DB:D3:76:12:4C:1A:A2:53:88:F3:89:67:35:D5:3C:FD:EF:62:0A:B7`.
    APK Signature Scheme v1/v2/v3 present; the v2 content digest and RSA signature
    were verified independently, and `android:debuggable` is absent. The key is
    kept in the Git-ignored `signing/` workspace directory and must be backed up.
    CI secret creation is blocked (403), so automated future signing needs the
    four secrets listed there.

11. **Repository rename.** **Blocked.** `gh repo rename` and
    `PATCH /repos/DLinacre/JVC-Remote` return
    `403 Resource not accessible by integration`. Canonical URLs remain
    `https://github.com/DLinacre/JVC-Remote`; the user must rename with an
    admin-scoped token.

12. **Physical tests.** None. No television, IR phone or network TV was available.
    No map or adapter claims physical compatibility.

13. **Limitations.** IR needs a phone with a consumer IR transmitter. Roku models
    may require *Control by mobile apps*. Android TV must be paired after this
    update because the old build had no certificate pin. Discovery cannot cross
    guest/isolated networks; manual IP remains. Android 17 target behaviour is not
    claimed.

14. **Commit.** App source and signed APK are on
    `arena/d912af86-jvc-remote`; the release tag `v2.1.0` points at
    `fdc42a3` (the signed APK is unchanged from `c783ca3`).
    Final documentation commit follows.

15. **APK link.**
    <https://github.com/DLinacre/JVC-Remote/releases/download/v2.1.0/U-Mote.apk>
    · checksum
    <https://github.com/DLinacre/JVC-Remote/releases/download/v2.1.0/U-Mote.apk.sha256>
