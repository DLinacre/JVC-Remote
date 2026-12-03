# Verifying a U-Mote release

Two different questions hide behind "is this APK safe?":

1. **Is this the file the project published?** — answered by the SHA-256 in
   `version.json`, which the release workflow generates from the APK it signed.
2. **Is this the project's build, or something repackaged by someone else?** —
   answered by the signing certificate. Android refuses an update signed by a
   different key, so a repackaged copy cannot replace an installed U-Mote; it
   can only be installed as a fresh app, and then it is not signed by
   `com.umote.remote`'s release certificate.

Neither question is about whether IR codes work on your TV. That is a separate
claim, and it is not made anywhere — see
[`COMPATIBILITY.md`](COMPATIBILITY.md) and [`PHYSICAL_VALIDATION_PLAN.md`](PHYSICAL_VALIDATION_PLAN.md).

## What the app does for you (2.5.6 and later)

When the in-app updater downloads a release it hashes the bytes and compares
them with `apk_sha256` from the release's `version.json` before handing the file
to Android:

| Outcome | What happens |
| --- | --- |
| digest matches | "✓ Update verified — SHA-256 matches the published build", then install |
| digest differs, or the file cannot be read | the download is deleted, nothing is installed, and the dialog shows the published and received digests with a link to the release page |
| the release publishes no digest (older builds) | the app installs and says plainly that it is relying on Android's package-signature check |

The digest is not typed by a human. `tools/stamp_apk_sha256.py` writes it from
the exact APK the build signed, re-checks it, and `publish-release.yml` refuses
a release whose digest is missing or does not match the APK. So `U-Mote.apk`,
`U-Mote.apk.sha256` and `version.json` in a release cannot disagree with each
other without the publish failing.

**The first hop is the exception.** If you are on 2.5.5 or earlier, that version
has no digest check — it installs whatever it downloaded. Verify that one by
hand with the steps below if it matters to you.

## Verifying by hand

You need the APK, the release's `version.json`, and a terminal. `apksigner` is
part of the Android SDK build-tools; the digest check needs only `sha256sum`
(or `shasum -a 256` on macOS).

```bash
# 1. Download both files from the same release page
curl -LO https://github.com/DLinacre/u-mote/releases/latest/download/U-Mote.apk
curl -LO https://github.com/DLinacre/u-mote/releases/latest/download/version.json

# 2. Compare the two digests. They must be identical.
sha256sum U-Mote.apk
python3 -c 'import json;print(json.load(open("version.json"))["apk_sha256"])'

# 3. Check the signature belongs to the U-Mote release key
apksigner verify --print-certs U-Mote.apk
```

The certificate SHA-256 must be:

```
66:14:B9:FF:E8:8F:D9:38:3E:D3:74:BB:BA:66:68:0D:AA:4D:95:6B:C7:59:35:44:2C:31:5C:60:92:69:0A:94
```

Anything else is not this project's build, whatever the filename says. The same
fingerprint is enforced on every CI build
([`RELEASE_SIGNING.md`](RELEASE_SIGNING.md)) and stored in
[`tools/release_fingerprint.txt`](../tools/release_fingerprint.txt).

## Checking a repository checkout

If you have the repository rather than a download, the same two checks run
against the committed APK and metadata:

```bash
python3 tools/stamp_apk_sha256.py apk/U-Mote.apk --check
python3 tools/verify_apk_signature.py apk/U-Mote.apk \
  --expect "$(grep -v '^#' tools/release_fingerprint.txt | tr -d '[:space:]')"
```

Both are the commands `build.yml` and `publish-release.yml` run, so a mismatch
fails the build rather than reaching a release.

## What a passing check does not mean

- It does not mean the APK was built from the public commit — the build is
  produced by CI on GitHub's runners from that commit, and the digest is
  published alongside it, but this is not a reproducible-build claim. Two builds
  of the same source will not produce identical bytes.
- It does not mean the IR codes have been tested against a television. No
  physical-TV verification is recorded for U-Mote; see
  [`PHYSICAL_VALIDATION_PLAN.md`](PHYSICAL_VALIDATION_PLAN.md) for what would
  change that.
- It does not make an unsigned download safe. An APK with no digest check
  available and a signature Android rejects is still an APK you should not
  install.
