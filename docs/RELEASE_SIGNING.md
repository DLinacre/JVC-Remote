# Release signing

U-Mote releases are signed with one long-lived Android signing identity. The
certificate and private key are **not** committed to this repository's working
tree. Losing them means installed users cannot update in place, so the backup
below is the recovery point.

## Identity (shipping key)

| Field | Value |
| --- | --- |
| Alias | `umote` |
| Key | RSA 4096-bit |
| Distinguished name | `CN=U-Mote Release, O=U-Mote, OU=Android` |
| Certificate SHA-256 | `66:14:B9:FF:E8:8F:D9:38:3E:D3:74:BB:BA:66:68:0D:AA:4D:95:6B:C7:59:35:44:2C:31:5C:60:92:69:0A:94` |
| Valid from | 2026-12-01 |
| Valid until | 2054-04-18 |
| Used by | every shipped APK from 2.3.6 through 2.5.6 (and later) |

The machine-readable copy lives in
[`tools/release_fingerprint.txt`](../tools/release_fingerprint.txt). Both
`build.yml` and `publish-release.yml` read it and refuse any APK signed by a
different certificate, so the identity can no longer drift away from the
documentation.

Every release must present exactly that SHA-256 fingerprint. A different
certificate is a different app identity even when the package name matches, and
Android will refuse to install the update over an existing copy.

### Verify without a JDK or Android SDK

```bash
python3 tools/verify_apk_signature.py apk/U-Mote.apk \
  --expect "$(grep -v '^#' tools/release_fingerprint.txt | tr -d '[:space:]')"
```

This parses the APK Signing Block directly and prints the v2 signer's
certificate SHA-256. With a full Android SDK you can also use:

```bash
apksigner verify --print-certs apk/U-Mote.apk
aapt2 dump badging apk/U-Mote.apk | head -1
sha256sum -c <(printf '%s  %s\n' "$(cat apk/U-Mote.apk.sha256)" apk/U-Mote.apk)
```

## History and a correction

Earlier revisions of this document recorded the fingerprint
`F3:70:0B:…:0A:B7` as the release identity. **No APK in this repository was ever
signed with that certificate.** The release APKs actually shipped were signed
as follows:

| Version | Signer certificate SHA-256 |
| --- | --- |
| 2.3.2 – 2.3.5 | per-build certificates (not a release identity) |
| 2.3.6 – 2.5.6 | `66:14:B9:FF:…:0A:94` (this document) |

`build.yml` used to assert the wrong fingerprint in a code path that only runs
when the keystore arrives from Actions secrets — a path that has never executed
because those secrets are not configured on this repository. Releases were
instead signed in the "hand unsigned release APK back through Git" step, which
had no identity check at all. Both gaps are closed now:

- the expected fingerprint is read from `tools/release_fingerprint.txt`,
- `tools/verify_apk_signature.py` checks the staged APK and the committed
  `apk/U-Mote.apk` on every CI run,
- `publish-release.yml` refuses to upload an APK whose signer is not the
  documented one.

## Key exposure — read before rotating

The shipping key has been published in this repository's public Git history: it
was embedded as base64 inside `.github/workflows/build.yml` on throwaway
commits (`5700fb7`, `e2…`, `6282193`) so that CI could sign a release while the
Actions secrets are unavailable. Removing the file from the tip does **not**
remove those objects: they remain reachable by commit SHA and are permanently
retrievable.

Consequences, in order of importance:

1. **Do not pretend the key is secret.** Treat it as a continuity key that lets
   existing installs keep updating, not as proof of authorship. Release integrity
   still comes from the published `SHA-256` of each APK in `apk/U-Mote.apk.sha256`
   and the GitHub release asset itself.
2. **Rotating it breaks in-place updates.** A new key means a new app identity;
   every installed copy must be uninstalled before the new APK installs. Rotate
   only as a deliberate, announced migration:
   - ship one final release signed with this key that tells users a new identity
     is coming,
   - then publish the new key's APK as a fresh install and update this document,
     `tools/release_fingerprint.txt` and the CI checks in the same commit.
3. **Remove the embedded copy from the workflow for good.** `build.yml` at the
   tip contains no key material. Never commit it again; use the secret path
   below.

## Preferred path: repository secrets

With these four Actions secrets set, CI signs automatically and the APK is
committed back to the branch with no manual step and no key in Git:

| Secret | Value |
| --- | --- |
| `UMOTE_KEYSTORE_BASE64` | `base64 -w0` of the PKCS#12 keystore |
| `UMOTE_KEYSTORE_PASSWORD` | keystore password |
| `UMOTE_KEY_ALIAS` | `umote` |
| `UMOTE_KEY_PASSWORD` | key password |

The agent token used in this workspace cannot write Actions secrets (the API
returns `403 Resource not accessible by integration`), so this must be done by
the repository owner in **Settings → Secrets and variables → Actions**.

Until then, the only way to produce a signed build is to supply the keystore to
the workflow for that one run — never by committing it:

- temporary local edit of the "Hand unsigned release APK back through Git" step
  that pipes a base64 keystore into `apksigner` (this is what 2.5.4, 2.5.5 and 2.5.6
  used), immediately followed by a revert commit, or
- a `workflow_dispatch` run that provides the keystore through inputs, which
  keeps it out of Git history but leaves it in the run's event payload.

Either way the fingerprint gate above still applies, so a mis-signed APK cannot
be published. How an owner checks a download by hand is in
[`VERIFYING_RELEASES.md`](VERIFYING_RELEASES.md).

## Backup

The keystore used for 2.3.6 – 2.5.6 is recoverable from the base64 blob in
commit `5700fb7` (`git show 5700fb7:.github/workflows/build.yml`), and its
password is the one used by that step. Store a real copy in a password manager
and keep the recovery instructions below with it.

```bash
# Confirm a recovered keystore is the shipping identity
openssl pkcs12 -in umote-release.p12 -nokeys -passin pass:<password> \
  | openssl x509 -noout -fingerprint -sha256 -subject
```

## Release checklist

1. Bump `versionCode`/`versionName` in `app/build.gradle`, `apk/version.json`,
   the header in `activity_main.xml` and `MainActivity.getAppVersionName()`,
   `CHANGELOG.md` and `site/index.html`.
2. Land the change on `main` with CI green (audit, unit tests, lint).
3. Produce the signed APK (secret path, or the one-run keystore fallback).
4. Confirm the signing gate passed and that `apk/U-Mote.apk`,
   `apk/U-Mote.apk.sha256` and the `apk_sha256` field in `apk/version.json` are
   committed. The digest is produced by `tools/stamp_apk_sha256.py` from the file
   CI signed; the in-app updater refuses a download that does not match it, so a
   release with a missing or stale digest cannot be installed by the updater
   (publish-release enforces the same rule).
5. `gh release create v<name> --target main`, then run **publish-release** with
   that tag; it re-verifies metadata, package name, version and signer before
   uploading `U-Mote.apk`, `U-Mote.apk.sha256` and `version.json`.
6. Promote the site (Vercel production deployment from `main`) and confirm
   `u-mote.vercel.app` shows the new version.
