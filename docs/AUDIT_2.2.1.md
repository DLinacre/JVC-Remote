# Security and correctness audit — 2.2.1

Scope: the local-network stack, Android TV trust lifecycle, Roku command
mapping, Android 17 permission handling and the release pipeline. No physical
television or Android 17 device was attached.

## Findings fixed

| # | Finding | Severity | Fix |
| --- | --- | --- | --- |
| 1 | `LanHttp` accepted any resolvable host/port, including public internet destinations supplied by a spoofed SSDP reply. | High | `LocalNetwork` resolves the host once, accepts only RFC 1918/link-local/loopback, and restricts LAN ports to known TV services. The validated `InetAddress` is used for the socket. |
| 2 | `LanHttp` treated any HTTP status as a result and did not explicitly reject redirects. | Medium | 3xx is returned as a non-success response and never followed; clients require 2xx. |
| 3 | Chunked parsing ignored invalid/oversized chunk sizes; a short body could be read as success. | Medium | Bounded chunk sizes, exact chunk reads, strict CRLF terminators/trailers, exact `Content-Length`, and bounded read-to-close. Errors throw. |
| 4 | Vestel `LOCATION` / `Application-URL` was not checked against the SSDP responder. | Medium | Scheme, host identity and local port are validated; external redirect targets are rejected. |
| 5 | Android TV pinned a certificate during the TLS handshake before pairing succeeded, and pairing silently replaced an existing pin. | High | `TlsPinPolicy` keeps the candidate in memory; `commitPendingPin` runs only after `secretAck`. Normal connections require a pin; mismatch requires an explicit Forget/re-pair. The API port may only be pinned to the pairing identity. |
| 6 | Roku invented `stop→Back`, `source/hdmi→InputHDMI1`, `netflix/youtube→Home`, `menu→Info`, `exit→Back`, `play_pause/pause→Play` and numeric keys. | Medium | Removed. Only documented ECP keys remain; volume/channel require a TV capability; app shortcuts use IDs from `/query/apps`. |
| 7 | Roku `sendLiteral` built `Lit_<raw char>` and hard-coded only space. | Low | RFC 3986 path encoding with a printable-ASCII limit; unsupported characters fail. |
| 8 | Android 17 `ACCESS_LOCAL_NETWORK` was declared but not enforced on all paths; target was 34. | High on Android 17 | target/compile 37; grant checked before discovery, manual connect, pairing, saved-device reconnect, Wake-on-LAN and WiFi sends. Revocation blocks sends and re-prompts. |
| 9 | Publish workflow did not verify the signing certificate fingerprint or the APK checksum. | High for supply chain | Workflow compares the normalized `apksigner` SHA-256 with the U-Mote Release fingerprint, checks package/version and `sha256sum -c`, and still refuses debug/unsigned APKs. |
| 10 | Manual host input reached raw socket probes without address validation. | Medium | Manual connect/LINK accept only a bare local host; probes re-check locality. |

## Tests added

- `LocalNetworkTest`: private/public/link-local/loopback/ULA/multicast and port policy.
- `LanHttpTest`: public address/port refusal, credential/fragment refusal, redirect
  non-following, oversized/truncated bodies, malformed and oversized chunks.
- `TlsPinPolicyTest`: unpaired, candidate, committed, changed, reset/re-pair and
  API-port identity cases.
- `RokuClientTest`: removed mappings, TV-only volume, app IDs, encoding.
- `DeviceStoreTest`: per-device isolation, separators, corrupt lines, deletion.
- `ManifestTest`: target 37 ↔ `ACCESS_LOCAL_NETWORK` lockstep and no global
  cleartext.
- Existing full-catalogue test still encodes all 397 maps / 10,865 keys.

Total: **128 JVM tests, 0 failures**.

## Residual risks and honest limits

- No physical Android TV, Roku, Fire TV or Vestel device was available. No
  compatibility claim is made beyond implemented, unit-tested protocol paths.
- Android TV pairing assumes the remote (6466) and pairing (6467) services
  present the same device certificate. If a model presents different
  certificates, the API connection fails closed and the user is told to
  Forget/re-pair; that case has not been tested on hardware.
- `android.util.Base64` and SharedPreferences paths still require Android; the
  pin decision table and device library are tested as pure logic, while TLS
  socket integration is covered only by code review.
- Android 17 permission grant/denial/revocation was not exercised on an API 37
  emulator or device; the manifest/target lockstep and code paths are tested.
- Samsung Tizen, LG webOS and Sony IRCC-IP are not implemented. Their SSDP/DIAL
  replies are not presented as supported devices.
- The four GitHub Actions signing secrets cannot be created with the available
  token (HTTP 403). CI therefore produces an unsigned release artifact; the
  owner signs with the original offline key. The publish job fails closed if the
  artifact is unsigned, debug-signed or has the wrong fingerprint.

## Device checklist still required

1. Android 17 phone: fresh install, deny `ACCESS_LOCAL_NETWORK`, confirm a clear
   message and working IR; grant it, confirm discovery and a send; revoke it in
   Settings while connected, confirm the next send is blocked and prompted.
2. Android TV: pair, confirm the pin is written only after the code is accepted;
   cancel a pairing and confirm no pin; reset the TV and confirm the mismatch is
   refused until Forget/re-pair.
3. Roku TV and Roku player: confirm volume availability differs; confirm Netflix
   only appears when installed; type spaces/punctuation.
4. Fire TV: enable ADB debugging, approve the prompt and exercise text input.
5. Vestel: discovery, key POST and app launch on a real set.
