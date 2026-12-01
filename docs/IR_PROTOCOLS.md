# IR protocol implementation and provenance

This document separates protocol data provenance, app implementation/tests, and physical-TV testing. The encoders and database are unit-tested; **no television has been physically confirmed working by this app**.

## Universal protocol set (Flipper-compatible)

The universal catalogue needs every protocol family that appears in
Flipper-IRDB. All fifteen are implemented in `com.umote.remote.ir`, plus raw
passthrough. Timing tables, bit layouts and frame construction are Java ports of
the Apache-2.0 [libwiiir](https://github.com/quatric/libwiiir) encoder, which
follows Flipper Zero's infrared application. See [`NOTICE`](../NOTICE).

| Flipper name | Java encoder | Carrier | Frame summary |
|---|---|---:|---|
| `NEC` | `NecProtocol.encode` | 38 kHz | 9000/4500 header, 560 µs mark; address, ~address, command, ~command; 110 ms period |
| `NECext` | `NecProtocol.encodeExtended` | 38 kHz | 16-bit address + 16-bit command |
| `NEC42` | `NecProtocol.encode42` | 38 kHz | 13-bit address + inverse + 8-bit command + inverse, 42 bits |
| `NEC42ext` | `NecProtocol.encode42Extended` | 38 kHz | 26-bit address + 16-bit command, 42 bits |
| `Samsung32` | `SamsungFlipperProtocol.encode` | 38 kHz | 4500/4500 header; address twice, command + inverse; 108 ms period |
| `RC5` | `Rc5FlipperProtocol.encode` | 36 kHz | 14 biphase bits, 889 µs half-bit, 27 ms trailer |
| `RC5X` | `Rc5FlipperProtocol.encodeX` | 36 kHz | 14 bits; field cleared, command low 6 bits |
| `RC6` | `Rc6Protocol.encode` | 36 kHz | 2666/889 leader, mode 0, toggle, 8-bit address, 8-bit command |
| `SIRC` | `SircProtocol.encode` | 40 kHz | 2400/600 header, 12 bits, 3 frames |
| `SIRC15` | `SircProtocol.encode15` | 40 kHz | 15 bits |
| `SIRC20` | `SircProtocol.encode20` | 40 kHz | 20 bits |
| `Kaseikyo` | `KaseikyoProtocol.encode` | 38 kHz | 48-bit Panasonic frame with checksum byte |
| `RCA` | `RcaProtocol.encode` | 38 kHz | 24 bits: 4-bit address + inverse, 8-bit command + inverse |
| `Pioneer` | `PioneerProtocol.encode` | 40 kHz | 32 bits: address + inverse + command + inverse, 2 frames |
| `JVC` | `JvcFlipperProtocol.encode` | 38 kHz | 16 bits: address then command, 60 ms period |
| `RAW` | `RawProtocol.encode` | recorded | validated mark/space pairs, replayed unchanged |

Frame construction follows libwiiir: pulse-distance frames send bits LSB-first,
end with a trailing mark, and are padded to the nominal period or by at least
the minimum gap; SIRC repeats three times; Pioneer repeats twice. The Android
pattern builder merges equal-polarity neighbours and drops a leading space so
the array starts with a mark.

**Test evidence:** `UniversalEncoderFixtureTest` compares all fifteen encoders
with waveforms produced by a direct port of libwiiir's reference algorithm.
`UniversalIrDatabaseTest` loads all 397 maps and encodes all 10,871 keys,
asserting that every pattern satisfies Android's rules and the two-second limit.
This is software evidence, not a hardware test.

## Curated JVC 16-bit framing

**Specification:** [JVC RemoteCodes.pdf](https://support.jvc.com/consumer/support/documents/RemoteCodes.pdf), “Physical Specification for JVC Infrared Remote Control.” The specified carrier is 37.9 kHz ±0.4 kHz. Header: 8.44 ms mark + 4.22 ms space. Pulse width: 527 µs ±60 µs. Zero interval: 1.055 ms ±60 µs. One interval: 2.110 ms ±100 µs. Word cycle: 46.42 ms ±2 ms. The source notes that the header is output when transmission starts and can be omitted on following words.

`JvcProtocol` emits exactly two 16-bit words:

1. Header; 8-bit custom code then 8-bit data code, each LSB-first; final 527 µs mark.
2. Same 16 data bits and final mark, **without a second header**.

The inter-word space is calculated, not hardcoded:

```text
46,420 - 16,880 - 527 - (numberOfOneBitsAcrossBothBytes * 1,055) µs
```

For custom code `0x03` and Volume Up data code `0x1E`, the two bytes contain six one-bits and the generated gap is 22,683 µs. The final Android pattern has 69 timing segments: 35 for the header word, one word-space, and 33 for the headerless repeated word.

**Independent fixture:** the unit tests bundle the original raw [Flipper-IRDB JVC RMT-JR01 capture](https://github.com/Lucaslhm/Flipper-IRDB/blob/main/TVs/JVC/JVC_RMT-JR01.ir) (CC0). Its `Vol_up` entry independently decodes as data code `0x1E`, custom code `0x03`; it records a 22,529 µs gap, which is within JVC's ±2 ms word-space tolerance around the calculated 22,683 µs. The captured carrier is 38 kHz, within JVC's stated range.

## One handset, several custom codes

The RMT-JR01 capture proves a handset with two custom codes; named LIRC remotes add a third. The app models each key individually rather than flattening them:

| Keys | Custom code |
|---|---|
| Power, Volume, Mute, Channel, digits, navigation, Menu, Source, Info, Sleep, Aspect, HDMI, TV, Video, OK, Return | `0x03` |
| Rewind, Fastforward, Play, Stop, Pause, Media, Audio, PC, Computer, Music, dash | `0x0F` |
| Teletext and colour keys from contributed JVC LIRC remotes | `0x23` |

`IrProfile` stores an `addressFor(action)` override per key. `IrProtocols.encode(profile, action)` uses it; the protocol-level `encode(profile, command)` helper uses the profile's default address. This prevents a media key from being sent with the TV's `0x03` custom code, and it is covered by tests that compare raw-capture actions to the capture and LIRC-derived actions to the derived fact table.

## Custom-code families are not interchangeable

JVC documents multiple custom/data-code tables. Do not carry the `0x03` OBC map into another family. In particular, the supplied JVC table example gives `0x1C` a Digital Channel meaning for custom code `0x0F`, while the RMT-JR01 `0x03` capture labels the same command byte Mute.

The bundled maps therefore are:

- **`0x03` classic TV** — raw capture plus per-key LIRC-sourced extras in the same family.
- **`0x0F` media/AV** — raw capture of that code set only. No volume key.
- **`0x43` TV/VCR transport** — LIRC-derived facts only. No volume key.
- **RC5** and **Samsung32** — separate protocols with their own captures.

No profile borrows another profile's command table.

## Classic 0x03 extras from LIRC

Additional television actions are derived from named LIRC remotes at commit `e4a7580`:

| Action | Code | Remotes |
|---|---|---|
| Subtitles / CC | `0x0E` | RM-C1251G, RM-C475W, RM-C670 |
| Theatre Pro | `0xD5` | RM-C1251G |
| Picture Mode | `0x79` | RM-C360, RM-C462, RM-C530 |
| Colour System | `0x92` | RM-C462, RM-C530, RM-C860 |
| Sound System | `0xB4` | RM-C360, RM-C462, RM-C530 |
| Main / SAP | `0x00` | RM-C422, RM-C860 |
| 100+ | `0x77` | RM-C1251G, RM-C241, RM-C422, RM-C475W, RM-C670 |
| Return+ | `0x05` | RM-C1251G, RM-C241, RM-C360, RM-C422, RM-C475W, RM-C670 |
| AV Status | `0x0D` | RM-C1251G, RM-C241, RM-C422, RM-C475W, RM-C670 |
| Antenna / Cable | `0x0B` | RM-C422 |
| Teletext | `0x13` (custom `0x23`) | RM-C1100, RM-C795, RM-C860 |
| Red / Green / Yellow / Blue | `0x3C`–`0x3F` (custom `0x23`) | RM-C1100, RM-C795 |

LIRC files store bytes MSB-first; the fact table in the test resources records the wire-order bytes actually passed to the JVC encoder. No LIRC configuration files are redistributed.

## Philips RC5 (`jvc_rc5_4k`)

Source: [Flipper-IRDB JVC_4KTV.ir](https://github.com/Lucaslhm/Flipper-IRDB/blob/main/TVs/JVC/JVC_4KTV.ir), CC0, parsed hardware capture. It identifies RC5 system `0x01` and the action command values. The implementation uses the 14-bit RC5 Manchester form, 36 kHz carrier and 889 µs half-bits. The captured Volume Up command is the only automatic-search action. The capture title does not prove support on all JVC 4K sets.

## Samsung32 (`jvc_samsung32_49hw97u`)

Source: [Flipper-IRDB JVC_LT-49HW97U.ir](https://github.com/Lucaslhm/Flipper-IRDB/blob/main/TVs/JVC/JVC_LT-49HW97U.ir), CC0, parsed capture of remote RM-C3311 for the named LT-49HW97U model. It specifies address `0x0E`; the captured action map is tested against the fixture. This evidence applies to that captured remote/model only.

## Transmission rules

`IrTransmitter` validates the Consumer IR contract before sending:

- the pattern must start with a mark and alternate mark/space;
- every duration must be positive;
- total duration must be strictly shorter than Android's two-second limit;
- the carrier must be inside a range the phone reports, or absent a report, be attempted as-is;
- JVC's documented ±400 Hz tolerance is the only automatic carrier retune; protocols without a documented tolerance require exact support.

Frames are serialised with a 45 ms inter-frame gap so rapid volume steps do not merge into one transmission. A successful `transmit()` only means Android accepted the pattern.

## Command/action availability

`IrCodeDatabase` stores a separate map per profile. Controls unsupported by that map remain absent and the UI disables them in IR mode; they are never filled from another family. MORE KEYS lists the supported actions that have no dedicated button. The tests compare every captured action and every LIRC fact to its source; the test also rejects an unmapped action rather than guessing one.

## Evidence terms

- **Captured:** original remote waveform or parsed protocol values appear in a sourced hardware capture.
- **Database-sourced:** command values come from a named third-party remote database with the specific models recorded.
- **Implemented + unit-tested:** this app emits the documented/captured command and regression tests pass.
- **Physically verified:** a named tester observed the exact model respond and records the handset, model/remote/profile/version, and per-action results. None are recorded yet.
- **Unsupported/unverified:** code evidence is absent or too weak for safe control; it is omitted from automatic search.

Neither a raw capture nor a passing test proves that a particular TV responds. Consumer IR is one-way, and Android cannot report whether the TV understood a transmitted command.
