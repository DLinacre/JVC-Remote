# Changelog

## 1.5.0 — version code 6

### Added

- **Five selectable JVC remote maps** (was three):
  - `jvc_16bit_0x03` — classic JVC TV, 58 actions, captured RMT-JR01 TV/media keys plus named LIRC TV and teletext/colour extras.
  - `jvc_16bit_0x0f_media` — captured 0x0F AV/media code set.
  - `jvc_16bit_0x43_tvvcr` — LIRC-derived TV/VCR transport and tuner map.
  - `jvc_rc5_4k` — captured RC5 4K map.
  - `jvc_samsung32_49hw97u` — captured LT-49HW97U map.
- **REMOTES picker** with evidence, key count, custom-code count and Volume Up test availability.
- **MORE KEYS** sheet for mapped actions without a dedicated button, including address/command/provenance.
- **Per-key custom codes**, so the mixed-code RMT-JR01 media and teletext keys transmit with their captured address instead of the TV address.
- **About** screen with the in-app evidence summary and source links.
- Derived LIRC fact-table fixtures and new regression tests for multi-code addressing, source provenance and action labelling.

### Changed

- Classic remote expanded from 30 to 58 actions.
- Diagnostics reports selected map, capture/sourced key counts, custom codes, search eligibility and mode.
- Relative volume steps now run sequentially; IR frames are serialised with a 45 ms inter-frame gap.
- Version metadata and release notes updated to 1.5.0.
- Documentation rewritten around five maps and per-key provenance.

### Unchanged safety rules

- Automatic search sends **Volume Up only** and never Power.
- Only independently captured maps with a sourced Volume Up command are searchable.
- LIRC-sourced maps are selectable but never auto-probed.
- Unmapped keys are disabled, not guessed.
- No physical TV verification is claimed.

## 1.4.0 — version code 5

- Corrected JVC 16-bit framing: one header, headerless repeat word, calculated one-bit-dependent word gap.
- Removed JVC custom-code profiles that had copied the 0x03 command table.
- Enforced Android's strict under-two-second pattern limit.
- Restricted carrier retuning to JVC's published ±400 Hz tolerance.
- Rewrote compatibility language to separate captures, unit tests and physical verification.

## Earlier

- Infrared-first remote with optional Android TV Remote v2 and Vestel DIAL paths, discovery, Wake-on-LAN, update check and the original JVC profile database.
