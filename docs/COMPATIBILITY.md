# Compatibility and evidence

## Evidence categories

- **Captured:** an original remote's protocol/signal was captured on real hardware. This proves the capture's waveform, not that this app controls a TV.
- **Database-sourced:** a command is taken from a named third-party remote database. For U-Mote's universal catalogue this is Flipper-IRDB (CC0); for curated JVC extras it is named LIRC remotes. It is a source claim, not a capture made for this project.
- **Implemented + unit-tested:** this app encodes the sourced command and regression tests pass. This still does not prove a television received or understood it.
- **Physically verified:** a named tester observed the named television respond, with model, region, remote, handset, app version, profile, and per-key results recorded. **There are currently no entries in this category.**
- **Unsupported / unverified:** no independent command evidence is available, or required IR hardware is absent. Such commands/families are not offered as known-compatible.

IR is unidirectional. A successful Android `transmit()` call is not a receiver acknowledgement.

## Universal catalogue

| | |
|---|---|
| Source | Flipper-IRDB `TVs/`, CC0-1.0, commit `d126fb1b6f1e114c52b4a8c19839ea65e3a9c24d` |
| Scope | 397 remote maps, 117 brands, 10,865 keys |
| State | selectable; every key encoded and validated by the JVM suite |
| Physical TV record | none |
| Automatic search | never |

The universal maps are community-contributed. A model name in the picker means
“the source file is named this”, not “this app has confirmed your TV”. Some
brands have several remotes with overlapping names, and some files are generic
or hotel variants. Try the closest model, use **TEST VOL +**, and fall back to
another map if the TV does not respond.

Seventy-two maps mix protocols. Each key carries its own protocol, address,
command and carrier; the picker marks these maps “mixed protocols”. Raw-only
keys replay the recorded timings with their recorded carrier (38,000 Hz in the
corpus, with one 36,700 Hz file).

## Network control

Network control is separate from IR. A family is listed only when U-Mote has a
concrete discovery signal and a command path it can send; an SSDP/DIAL reply on
its own is not enough.

| Family | Discovery signal | Command path | Evidence state | Physical test |
|---|---|---|---|---|
| Android TV / Google TV | mDNS `_androidtvremote2._tcp` | Android TV Remote v2, TLS 6466/6467, six-digit pairing code | protocol implemented; pairing and TLS pinning code-reviewed; JVM tests cover pairing message fields | None recorded |
| Roku | SSDP `roku:ecp` reply, then `/query/device-info` with model name | Roku ECP HTTP 8060: `/keypress/{key}`, `/keypress/Lit_{char}` | ECP paths implemented and covered by local HTTP tests; real-device behaviour unverified | None recorded |
| Amazon Fire TV | mDNS `_amzn-wplay._tcp` or a DIAL description that identifies Amazon/Fire TV | Fire TV network ADB on TCP 5555: CNXN/AUTH RSA handshake, then `shell:input keyevent <n>` | protocol implemented with packet/framing, key-layout, signature and mock-server tests; real Fire TV unverified | None recorded |
| Vestel-built Smart TV | SSDP DIAL description identified as Vestel/JVC/Toshiba/Hitachi or the `:56791` service | DIAL launch plus `vr/remote` XML key POST | implemented from the Vestel SmartCenter protocol; unverified on every model | None recorded |
| Samsung Tizen | may answer SSDP/DIAL | no implemented controller | **not supported** | Not applicable |
| LG webOS | may answer SSDP/DIAL | no implemented controller | **not supported** | Not applicable |
| Sony BRAVIA IRCC-IP | may answer SSDP/DIAL | no implemented controller | **not supported** | Not applicable |
| Hisense, Philips, Panasonic, Toshiba, TCL, Sharp, Hitachi, Vizio and other brands | may answer SSDP/DIAL | no implemented controller | **not listed as supported** | Not applicable |

Requirements shown to the user: keep the phone and TV on the same normal Wi-Fi
network, accept Android TV's pairing code, enable Roku's *Control by mobile apps*,
enable the Vestel mobile-app setting, and on Fire TV enable **ADB debugging**
(Settings → My Fire TV → About → tap the device name seven times, then
Settings → My Fire TV → Developer Options → ADB debugging) and approve the
on-TV prompt. Discovery does not send Power, does not run destructive commands
and does not write to the TV.

Fire TV limits: `input keyevent` is executed by the Fire TV itself. Volume keys
normally reach the TV over CEC/IR when that is configured, but U-Mote cannot
read the resulting volume. Power may sleep the Fire TV or do nothing depending
on the TV. No volume or power state is invented.

Android TV certificate pinning happens **only after the TV confirms the
pairing code**. The pairing handshake's candidate fingerprint is held in memory;
if pairing fails or is cancelled it is discarded. A normal connection cannot
create or replace a pin, and a changed certificate fails closed until the user
forgets the TV and pairs again. The pin and device library are app-private and
excluded from backup.

On Android 17+ a build targeting API 37 needs `ACCESS_LOCAL_NETWORK` before it
can open sockets to LAN addresses. U-Mote requests it at the point of use and
checks it before discovery, connection, pairing, reconnect and Wake-on-LAN. If
the user denies or later revokes it, network control stops and IR remains
available. The permission is not requested on Android 16 or older.

## Curated JVC maps

| Profile | Exact evidence scope | State in this app | Physical TV |
|---|---|---|---|
| `jvc_16bit_0x03` — classic JVC TV | Raw [RMT-JR01 capture](https://github.com/Lucaslhm/Flipper-IRDB/blob/main/TVs/JVC/JVC_RMT-JR01.ir): 32 TV keys on `0x03` plus 11 media/PC keys on `0x0F`. Additional keys from named LIRC remotes (RM-C241/C360/C422/C462/C475W/C530/C670/C860/C1100/C1251G/C795); teletext/colour use `0x23`. | 58 actions; capture and derived facts unit-tested; Volume Up test available | None |
| `jvc_16bit_0x0f_media` | The same capture's `0x0F` set only. | 11 actions; no volume key | None |
| `jvc_16bit_0x43_tvvcr` | LIRC `0x43` facts from RM-C860, RM-C795, PQ21953F/A. | 24 actions; not recaptured; no volume key | None |
| `jvc_rc5_4k` | Flipper-IRDB “JVC 4K TV” RC5 capture, system `0x01`. | 14 actions; Volume Up test available; “4K” is the capture label, not a family-wide claim | None |
| `jvc_samsung32_49hw97u` | RM-C3311 capture for the LT-49HW97U (2016), Samsung32 address `0x0E`. | 27 actions; Volume Up test available | None |
| Other JVC custom-code families | No independently evidenced safe map is bundled. | Not offered as known-compatible | Unsupported/unverified |
| Android device without consumer IR | Android exposes a transmitter only on compatible hardware. | IR reports unavailable; Wi-Fi paths remain separate | Not applicable |

## Multi-code and multi-protocol fidelity

The classic JVC capture is one handset with three custom codes. U-Mote stores a
per-key address override and transmits each key with the code recorded for it.

The universal catalogue goes further: some Flipper files mix whole protocols.
U-Mote stores a per-key protocol override, so an NEC section and an SIRC20
section in the same file are both encoded correctly. This is covered by a test
that finds the LG MR21GC mixed map and checks its protocol count.

The JVC `0x03` map is **not** copied to other JVC custom-code families. JVC's
source document shows why: in its `0x0F` table `0x1C` is Digital Channel, while
the captured `0x03` remote uses `0x1C` for Mute.

## First-run and setup safety

- **No brand is preselected.** Before a choice, the IR pad is disabled and the
  app says **Choose your TV**. There is no JVC (or any other) implicit default.
- The brand browser is alphabetical and searchable; no brand is pinned first.
- Setup sends only an explicitly sourced **Volume Up** command, and only after
  the owner has chosen a map and tapped the test button.
- There is no automatic brand sweep. The old JVC-only code-walk is removed.
- A profile with Volume Up is saved only after the owner confirms the TV
  responded. A map without Volume Up offers an explicit "save without testing".
- Search/setup never sends Power, Source or an inferred command.
- Universal and LIRC-derived maps are selectable but never auto-probed.
- Unsupported actions are disabled; no button is populated by copying another
  profile's table.
- MORE KEYS is an explicit IR sheet and uses the IR path even when Wi-Fi is linked.

## Physical test checklist

Use a phone with a detected Consumer IR transmitter and televisions from several
brands and model families. Record handset/OS/app APK versions, TV exact
model/region, original remote model, selected map, protocol and carrier report.
With network connectivity off, test and record Power (with its starting state),
Volume Up/Down, Mute, Channel Up/Down, Source, navigation, OK, Back, Menu and
each number key. Repeat each command enough to distinguish an intermittent
transmission from a stable match. Record `Pass`, `Fail` or `Ambiguous` per key.
The TV must visibly respond; app logs and passing unit tests do not qualify as
physical verification.
