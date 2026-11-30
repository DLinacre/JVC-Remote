# Compatibility — 4-status table

Statuses: ✅ works (physically verified by a named tester) · 🧪 implemented
and unit-tested, not verified on a physical TV · ❌ unsupported · ⚠️
unverified family (code-search only).

| TV | WiFi path | IR path | Status |
|---|---|---|---|
| JVC Android TV / Google TV | Android TV Remote v2 (TLS pairing) | n/a unless IR phone | 🧪 Implemented, unit-tested; WiFi path in daily use by the author's devices; not re-verified on new hardware in this pass |
| JVC Smart TV / Freeview Play (Vestel-made, UK/EU) | HTTP DIAL keys | RC5 profile if the set answers it | 🧪 WiFi: implemented, not re-verified on new hardware in this pass · IR RC5: 🧪 data from a real capture; never tested on a real set by this app |
| JVC 4K TV (RC5 family) | n/a | `jvc_rc5_4k` profile | 🧪 Hardware-captured data, app-level behaviour untested |
| JVC LT-49HW97U (2016) | n/a | `jvc_samsung32_49hw97u` profile | 🧪 Hardware-captured data, app-level behaviour untested |
| JVC classic CRT/LED (16-bit, code 3) | n/a | `jvc_16bit_0x03` profile | 🧪 Hardware-captured data, app-level behaviour untested |
| JVC digital-era (16-bit, code 15) and legacy codes 1/2/4 | n/a | code search only | ⚠️ Unverified — present in JVC's document only; never captured |
| Any TV over IR on a phone without an IR blaster | — | impossible | ❌ Phones without Consumer IR (`android.hardware.consumerir`) cannot transmit |
| Non-JVC-branded "JVC" TVs (OEM rebadges, e.g. Vestel-derived sets) | Vestel DIAL path | may not answer JVC IR families | ❌ IR unsupported in practice; use WiFi |
| JVC Roku TVs (US) | Roku ECP (:8060) | IR may work | ❌ NOT implemented — see docs/PLATFORMS.md for the researched protocol and why nothing ships |

### What would turn 🧪 into ✅

A named tester with (a) a POCO F7 (or any phone whose
`android.hardware.consumerir` reports an emitter), (b) one of the listed
TVs, and (c) the DIAGNOSTICS screen open. The steps: FIND MY TV → save the
responding profile → exercise every mapped key → record results in the
issue tracker. Until that happens, no profile claims ✅.

### v1.4.0 note

Per-platform transport details, port variance (Vestel 56791/56792/56789),
Android TV Remote v2 pairing requirements, and the full Roku ECP research
(including why nothing Roku ships yet) are in [PLATFORMS.md](PLATFORMS.md).
The signed-release-key decision and the permission model are in
[SECURITY.md](SECURITY.md). Neither document upgrades any status above;
statuses change only with on-hardware evidence.
