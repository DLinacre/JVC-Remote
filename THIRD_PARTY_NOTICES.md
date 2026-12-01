# Third-party notices

U-Mote's own application source has no declared licence yet. The components
below keep their own terms.

## libwiiir / libwiiuir — Apache-2.0

The protocol encoders in `app/src/main/java/com/umote/remote/ir/` are Java ports
of the timing tables, bit layouts and frame construction in libwiiir's
`source/ir_encode.c`.

- Project: <https://github.com/quatric/libwiiir>
- Copyright 2026 quatric
- Based on WiiIR by Dakota Thorpe, used with permission. Copyright 2025–2026
  Dakota Thorpe.
- Licence: Apache License 2.0 — full text in
  [`licenses/Apache-2.0.txt`](licenses/Apache-2.0.txt).
- The upstream `NOTICE` is reproduced in [`NOTICE`](NOTICE).

No Flipper Zero firmware code is included. Bit layouts and timings follow
Flipper Zero's infrared application so that Flipper-IRDB values send the same
waveforms.

## Flipper-IRDB — CC0-1.0

`app/src/main/assets/universal_ir.tsv` is generated from the `TVs/` tree of
Flipper-IRDB at commit `d126fb1b6f1e114c52b4a8c19839ea65e3a9c24d`.

- Project: <https://github.com/Lucaslhm/Flipper-IRDB>
- Licence: CC0 1.0 Universal (public domain dedication).
- Each generated profile retains its source path and the protocol/address/
  command or raw timings from the source file.
- Regenerate with `python3 tools/build_universal_db.py --irdb <checkout>
  --out app/src/main/assets/universal_ir.tsv`.

## JVC protocol specification

JVC's published *Infrared Remote Control Code / Physical Specification*
(<https://support.jvc.com/consumer/support/documents/RemoteCodes.pdf>) is cited
for the curated 16-bit JVC encoders and timing tolerances. It is not
redistributed.

## LIRC remotes database

Named JVC LIRC remotes are cited as provenance for curated extra keys. No LIRC
configuration files are bundled or redistributed.
