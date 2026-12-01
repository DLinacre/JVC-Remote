# Release signing

U-Mote releases are signed with one long-lived Android signing identity. The
certificate and private key are **not** in Git. Losing them means installed
users cannot update in place, so the backup below is the recovery point.

## Identity

| Field | Value |
| --- | --- |
| Keystore | `signing/umote-release.p12` (PKCS#12, git-ignored) |
| Alias | `umote` |
| Key | RSA 4096-bit |
| Distinguished name | `CN=U-Mote Release, O=U-Mote, OU=Android` |
| Certificate SHA-256 | `F3:70:0B:D8:BB:0E:0A:9B:EA:5F:2D:4F:DB:D3:76:12:4C:1A:A2:53:88:F3:89:67:35:D5:3C:FD:EF:62:0A:B7` |
| First used | U-Mote 2.1.0 |
| Password | `signing/PASSWORD.txt` (git-ignored, mode 600) |

Every release must present exactly that SHA-256 fingerprint. A different
certificate is a different app identity even when the package name matches.

Verify the local key without exporting it:

```bash
openssl pkcs12 -in signing/umote-release.p12 -nokeys -passin "file:signing/PASSWORD.txt" \
  | openssl x509 -noout -fingerprint -sha256 -subject
```

Verify a built APK:

```bash
apksigner verify --print-certs apk/U-Mote.apk
aapt2 dump badging apk/U-Mote.apk | head -1
sha256sum -c <(printf '%s  %s\n' "$(cat apk/U-Mote.apk.sha256)" apk/U-Mote.apk)
```

## Backup

Created 2026-12-01:

```
signing/backups/U-Mote-release-signing-backup-2026-12-01.zip
SHA-256 ced432f1efc1a4f54fb2f812fc95a3bd4d0db20f1e74910a296fd38bc81445ad
```

It contains `umote-release.p12`, `umote-release.crt`, `PASSWORD.txt` and
`README.md`. It is mode 600 and git-ignored. Copy it to encrypted offline storage
that is not the development machine; a backup on the same disk is not a backup.

## GitHub Actions secrets

The release workflows read four repository secrets:

| Secret | Content |
| --- | --- |
| `UMOTE_KEYSTORE_BASE64` | `base64 -w0 signing/umote-release.p12` |
| `UMOTE_KEYSTORE_PASSWORD` | password from `signing/PASSWORD.txt` |
| `UMOTE_KEY_ALIAS` | `umote` |
| `UMOTE_KEY_PASSWORD` | same password (PKCS#12 uses one password here) |

As of 2026-12-01 these secrets are **absent** and the available GitHub token
returns HTTP 403 for `gh secret set` / `gh secret list`. They must be added by a
repository owner in the browser:

1. Open <https://github.com/DLinacre/u-mote/settings/secrets/actions>.
2. **New repository secret** for each name above.
3. For the keystore value, run `base64 -w0 signing/umote-release.p12` locally and
   paste the single-line output; never commit the file or paste it into an issue.
4. Re-run **Build APK**. A signed build logs `Built signed release APK`; without
   the secrets CI produces an unsigned release artifact only, and
   **Publish APK release asset** refuses to upload anything unsigned.

The signing key is never regenerated or replaced automatically. If the secrets
are missing, publishing fails closed rather than shipping a debug or ad-hoc key.

## Release checklist

1. Build from a clean checkout at the release commit.
2. Run the JVM tests, Android lint and `python3 tools/audit_universal_db.py`.
3. Sign with `signing/umote-release.p12` and the alias above.
4. Verify fingerprint, package `com.umote.remote`, `versionCode`/`versionName`,
   APK signature schemes and SHA-256.
5. Update `apk/U-Mote.apk`, `apk/U-Mote.apk.sha256` and `apk/version.json`.
6. Tag, publish, and confirm every asset downloads from the public release URL.
