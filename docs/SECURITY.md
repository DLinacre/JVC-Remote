# Security Notes

## Release keystore is committed to this repository

**What:** `keystore/jvc-remote-release.p12` — the PKCS12 keystore used to sign the
release APK, along with its password and key alias, which are also visible in
`app/build.gradle`.

**Why (deliberate trade-off):** This project is built exclusively by GitHub
Actions (the author does not build APKs locally), and the repository's trust
boundary is the commit history itself: anyone who can push to this branch can
already change any source file the release build compiles. At the time of
writing, the CI token available to the workflow cannot write repository Actions
secrets (`gh secret set` returns HTTP 403, "Resource not accessible by
integration"), so there is no way to keep the key out of the tree and still
have CI produce a signed release APK.

**Consequences you must understand:**

- Anyone with a clone of this repository can build a release APK signed with
  the same key, and Android would treat it as an update to an installed
  JVC-Remote signed with this key.
- The correct long-term fix is to move the keystore to a CI secret
  (`KEYSTORE_BASE64`, `KEYSTORE_PASSWORD`, `KEY_ALIAS`) and remove
  `keystore/jvc-remote-release.p12` from the tree. That requires a token with
  `actions` secrets write scope. The Gradle config is already structured so
  the signing block can switch to environment variables without other changes.
- If you install this app from a modified fork, Android will refuse to update
  your existing install because the signature differs — that is the intended
  protection.

**What the key is NOT used for:** nothing else. No other credential in this
repository grants access to any service.

## Update checker

`UpdateChecker` fetches `apk/version.json` over HTTPS from the raw GitHub URL
of this repository and offers an in-app update if it is newer. It does not
verify the downloaded APK's signature. The download URL is therefore pinned in
the file it reads, and the file is in the same repository the APK itself is
built from — substitute via a compromised branch and you already control the
build. Do not point `version.json` at a third-party host.

## Network behaviour

- The app talks to the TV **on your LAN only** (Android TV Remote v2 on
  5555/6466, Vestel DIAL on 56789/56791/56792, SSDP/mDNS discovery, optional
  Wake-on-LAN broadcast). No telemetry, no accounts, no cloud endpoints.
- The IR blaster requires no permissions beyond the system `TRANSMIT_IR`.
- No data leaves the local network. The update check is the only outbound
  internet request, and it carries no identifiers.

## Permissions

| Permission | Why |
|---|---|
| `INTERNET` | LAN TV control + the optional update check. |
| `ACCESS_WIFI_STATE`, `ACCESS_NETWORK_STATE`, `CHANGE_WIFI_MULTICAST_STATE` | Discovery (SSDP/mDNS) and link state. |
| `TRANSMIT_IR` | Normal permission (no runtime prompt); required by `ConsumerIrManager` to fire the IR blaster. |
| `INTERNET` is also required by the framework for multicast/UDP sockets even on the LAN. |

The manifest does **not** declare `WAKE_LOCK`, location, storage, camera or
microphone, and none are needed. `usesCleartextTraffic="true"` is set because
Vestel TVs on the LAN speak plain HTTP DIAL (ports 56789/56791/56792); it is
not used for any internet endpoint — the update check is HTTPS-only.
