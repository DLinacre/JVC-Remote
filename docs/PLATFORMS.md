# Platform Support — What This App Actually Does

Honest per-platform status. "Not tested on hardware" below means the code path
exists and compiles but has **not** been driven against a physical JVC TV by
this project. No platform is claimed to work until it is verified on real
hardware (see `docs/COMPATIBILITY.md`).

## 1. Infrared (offline, always available)

| Item | Status |
|---|---|
| Detection via `ConsumerIrManager` + `getCarrierFrequencies()` | Implemented; not run on a physical POCO F7 in this project |
| Protocols implemented | `jvc_16bit_0x03`, `jvc_rc5_4k`, `jvc_samsung32_49hw97u` (capture-derived, see `docs/IR_AUDIT.md`) |
| Guided code-set testing with user confirmation | Implemented (IR DIAGNOSTICS screen); never claims success from transmission alone |
| Works with no WiFi | Yes — IR needs no network |

Carrier ranges and timing are derived from rc-core `jvc.c` and Android's IR
API. The app fires codes and asks **you** to confirm the TV reacted.

## 2. Vestel SmartCenter (network) — JVC "Smart TV" sets running Vestel firmware

JVC-branded TVs sold in Europe commonly use Vestel firmware. The
community-documented local API is:

- SSDP discovery, search target `urn:dial-multiscreen-org:service:dial:1`
- DIAL app URL (returned by SSDP `LOCATION:`), e.g. `http://<ip>:<port>/apps/`
- Key events: `POST {appUrl}vr/remote` with
  `Content-Type: application/x-www-form-urlencoded` and body
  `<?xml version="1.0" ?><remote><key code="NNN"/></remote>`
- Ports probed, in order: **56791, 56792, 56789** — the port varies by
  firmware/model; this app probes all three and reports what answered.

**Critical variance warning:** Vestel models do **not** all share one endpoint,
port, or header behaviour. Some sets answer DIAL on 56789, some on 56791/56792;
key codes are community-documented and not verified per model by this project.
Consequences:

- This app does **not** assume every Vestel TV is identical.
- `56789` is probed in addition to the originally documented pair because
  field reports show Vestel firmware both older and newer than DIAL reference
  implementations on that port.
- Key codes were compiled from public community captures; they have not been
  verified against every JVC-branded Vestel model.
- Netflix/YouTube shortcuts use the DIAL launch contract
  (`POST {appUrl}{AppName}`), which is app-slot dependent.

**Status in this app: implemented, not verified on hardware.**
Connection shows the port that answered; if nothing answers we say so.

## 3. Android TV / Google TV (JVC "Smart TV" with Android TV firmware)

Implemented via **Android TV Remote Protocol v2**:

- Discovery: mDNS `_androidtvremote2._tcp` (plus SSDP/DIAL as fallback probe)
- TLS pairing (client certificate generated on-device), 6-digit pairing code
  entered on-screen → pairing secret issued by the TV
- After pairing: key events (D-pad, OK, back, home, media), volume, and text
  (`sendText`) via the remote channel.

**Status in this app: implemented, not verified on hardware.**
Pairing requires the TV to display a code; there is no way around this — it is
the protocol's security model.

## 4. Roku — JVC Roku TVs (North America)

Roku exposes the **External Control Protocol (ECP)**:

- Discovery: SSDP search to `239.255.255.250:1900` for `ST: roku:ecp`; the
  `LOCATION:` header points at `http://<ip>:8060/`
- API: HTTP on port **8060**
- Key events: `POST /keypress/<KEY>` (or `keydown`/`keyup`) with no body
- `GET /query/device-info` for model/vendor — useful to honestly identify the TV
- **Roku OS 14.1+**: "Control by mobile apps" (Settings → System → Advanced
  system settings) must be **Enabled** for keypress/volume control to be
  honoured; older OSes always allowed it
- `search` was sunset in OS 12.0; not used
- Roku's own docs state ECP may not be sent from third-party mobile apps
  under Streaming Store static analysis; sideloading (as this project
  distributes) is not covered by that clause but Roku could restrict it at
  any time

**Status in this app: NOT IMPLEMENTED.** Roku ECP is understood and documented
here, but no code ships for it yet, and nothing in the UI suggests otherwise.
Adding it requires a third network engine and on-hardware verification on a
JVC Roku TV before anyone should rely on it. If you own one, open an issue
with your model — it is the top candidate for the next release.

## 5. Other platforms (anything else JVC sells)

Some JVC commercial/hospitality displays and older smart sets expose
proprietary or no local control API at all. There is no public, verified local
protocol for these, so:

- **Not supported, not claimed.** The app will not show them as controllable.
- If the TV has an IR receiver, the IR engine works regardless.

## Summary matrix

| Platform | Transport | Code status | Hardware verified |
|---|---|---|---|
| IR (all JVC) | Infrared | Implemented | **No** (this project) |
| Vestel SmartCenter | HTTP/DIAL 56789/56791/56792 | Implemented (ports probed, not assumed) | **No** |
| Android TV / Google TV | TLS :6466/:5555 | Implemented | **No** |
| Roku (ECP :8060) | HTTP | **Not implemented** | **No** |
| Proprietary / unknown | — | Not supported | — |

"No" in the hardware column is the truth for this project. Anyone claiming
verified control of a specific JVC model should see a report in
`docs/COMPATIBILITY.md` identifying the reporter, the TV model, and the exact
test performed.
