# IR protocol implementation and provenance

This document separates protocol data provenance, app implementation/tests, and physical-TV testing. The encoders and database are unit-tested; **no physical JVC television has been confirmed working by this app**.

## JVC 16-bit (`jvc_16bit_0x03`)

**Specification:** [JVC RemoteCodes.pdf](https://support.jvc.com/consumer/support/documents/RemoteCodes.pdf), “Physical Specification for JVC Infrared Remote Control.” The specified carrier is 37.9 kHz ±0.4 kHz. Header: 8.44 ms mark + 4.22 ms space. Pulse width: 527 µs ±60 µs. Zero interval: 1.055 ms ±60 µs. One interval: 2.110 ms ±100 µs. Word cycle: 46.42 ms ±2 ms. The source notes that the header is output when transmission starts and can be omitted on following words.

`JvcProtocol` emits exactly two 16-bit words:

1. Header; 8-bit custom code then 8-bit data code, each LSB-first; final 527 µs mark.
2. Same 16 data bits and final mark, **without a second header**.

The inter-word space is calculated, not hardcoded:

```text
46,420 - 16,880 - 527 - (numberOfOneBitsAcrossBothBytes * 1,055) µs
```

For custom code `0x03` and Volume Up data code `0x1E`, the two bytes contain six one-bits and the generated gap is 22,683 µs. The final Android pattern has 69 timing segments: 35 for the header word, one word-space, and 33 for the headerless repeated word.

**Independent fixture:** the unit tests bundle the original raw [Flipper-IRDB JVC RMT-JR01 capture](https://github.com/Lucaslhm/Flipper-IRDB/blob/main/TVs/JVC/JVC_RMT-JR01.ir) (CC0). Its `Vol_up` entry independently decodes as data code `0x1E`, custom code `0x03`; it records a 22,529 µs gap, which is within JVC's ±2 ms word-space tolerance around the calculated 22,683 µs. The captured carrier is 38 kHz, within JVC's stated range. The fixture tests the actual capture, not a copy of the encoder output.

The RMT-JR01 action table in `IrCodeDatabase` is populated from named captures in that file, including Power, Volume ±, Mute, Channel ±, number keys, input, navigation, OK, Menu, Return, and the other named source actions. `IrCaptureMappingTest` decodes those captured raw signals and compares each mapped action. This is capture/mapping and software test evidence, not a broad model-family claim.

## Custom-code families are not interchangeable

JVC documents multiple custom/data-code tables. Do not carry the `0x03` OBC map into another family. In particular, the supplied JVC table example gives `0x1C` a Digital Channel meaning for custom code `0x0F`, while the RMT-JR01 `0x03` capture labels the same command byte Mute. This project does not contain a separately captured/sourced safe Volume Up code for `0x0F`, `0x01`, `0x02`, or `0x04`; those profiles have been removed from the database and search.

## Philips RC5 (`jvc_rc5_4k`)

Source: [Flipper-IRDB JVC_4KTV.ir](https://github.com/Lucaslhm/Flipper-IRDB/blob/main/TVs/JVC/JVC_4KTV.ir), CC0, parsed hardware capture. It identifies RC5 system `0x01` and the action command values. The implementation uses the 14-bit RC5 Manchester form, 36 kHz carrier and 889 µs half-bits. The captured Volume Up command is the only automatic-search action. The capture title does not prove support on all JVC 4K sets.

## Samsung32 (`jvc_samsung32_49hw97u`)

Source: [Flipper-IRDB JVC_LT-49HW97U.ir](https://github.com/Lucaslhm/Flipper-IRDB/blob/main/TVs/JVC/JVC_LT-49HW97U.ir), CC0, parsed capture of remote RM-C3311 for the named LT-49HW97U model. It specifies address `0x0E`; the captured action map is tested against the fixture. This evidence applies to that captured remote/model only; it does not extend to JVC televisions generally.

## Command/action availability

`IrCodeDatabase` stores a separate map per capture-backed profile. Controls unsupported by that capture remain absent and the UI disables them in IR mode. The tests compare every currently mapped action in all three profiles to the independently bundled source fixture. Network-control actions are separate and do not create inferred IR mappings.

## Evidence terms

- **Captured:** original remote waveform or parsed protocol values appear in a sourced hardware capture.
- **Implemented + unit-tested:** this app emits the documented/captured command and regression tests pass.
- **Physically verified:** a named tester observed the exact model respond and records the handset, model/remote/profile/version, and per-action results. None are recorded yet.
- **Unsupported/unverified:** code evidence is absent or too weak for safe control; it is omitted from automatic search.

Neither a raw capture nor a passing test proves that a particular TV responds. Consumer IR is one-way, and Android cannot report whether the TV understood a transmitted command.
