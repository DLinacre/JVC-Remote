#!/usr/bin/env python3
"""Independently validate the shipped universal IR database.

This does not trust tools/build_universal_db.py: it re-reads the TSV, checks
record structure, protocol field ranges, key ownership and raw patterns, and
prints the counts used in the documentation. It exits non-zero on any defect,
so CI cannot ship a catalogue that only looks valid in a summary table.
"""

import argparse
import collections
import re
import sys

PROTOCOLS = {
    "NEC": (0xFF, 0xFF, 38000),
    "NECext": (0xFFFF, 0xFFFF, 38000),
    "NEC42": (0x1FFF, 0xFF, 38000),
    "NEC42ext": (0x3FFFFFF, 0xFFFF, 38000),
    "Samsung32": (0xFF, 0xFF, 38000),
    "RC5": (0x1F, 0x7F, 36000),
    "RC5X": (0x1F, 0x7F, 36000),
    "RC6": (0xFF, 0xFF, 36000),
    "SIRC": (0x1F, 0x7F, 40000),
    "SIRC15": (0xFF, 0x7F, 40000),
    "SIRC20": (0x1FFF, 0x7F, 40000),
    "Kaseikyo": (0xFFFFFFFF, 0xFFFF, 38000),
    "RCA": (0x0F, 0xFF, 38000),
    "Pioneer": (0xFF, 0xFF, 40000),
    "JVC": (0xFF, 0xFF, 38000),
}


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("tsv", nargs="?",
                    default="app/src/main/assets/universal_ir.tsv")
    args = ap.parse_args()

    errors = []
    remotes = {}
    key_counts = collections.Counter()
    actions = collections.defaultdict(set)
    protocols = collections.Counter()
    brands = set()
    raw_carriers = collections.Counter()
    lines = 0

    with open(args.tsv, encoding="utf-8", newline="") as handle:
        for lineno, line in enumerate(handle, 1):
            line = line.rstrip("\r\n")
            if not line or line.startswith("#"):
                continue
            lines += 1
            fields = line.split("\t")
            if fields[0] == "R":
                if len(fields) != 7:
                    errors.append("line %d: remote has %d fields" % (lineno, len(fields)))
                    continue
                _, rid, brand, model, label, source, count = fields
                if rid in remotes:
                    errors.append("line %d: duplicate remote id %s" % (lineno, rid))
                if not re.fullmatch(r"[a-z0-9-]+-\d{3}", rid):
                    errors.append("line %d: malformed remote id %s" % (lineno, rid))
                if (not source.startswith("Flipper-IRDB CC0-1.0, ")
                        or not source.endswith(".ir @ d126fb1b6f1e")):
                    errors.append("line %d: incomplete provenance in %r" % (lineno, source))
                if not count.isdigit():
                    errors.append("line %d: bad key count %r" % (lineno, count))
                remotes[rid] = (brand, model, int(count) if count.isdigit() else 0)
                brands.add(brand)
            elif fields[0] == "K":
                if len(fields) != 9:
                    errors.append("line %d: key has %d fields" % (lineno, len(fields)))
                    continue
                _, rid, action, label, protocol, address, command, frequency, raw = fields
                if rid not in remotes:
                    errors.append("line %d: key refers to unknown remote %s" % (lineno, rid))
                if not action:
                    errors.append("line %d: blank action in %s" % (lineno, rid))
                if action in actions[rid]:
                    errors.append("line %d: duplicate action %s in %s" % (lineno, action, rid))
                actions[rid].add(action)
                if not label.strip():
                    errors.append("line %d: blank label in %s" % (lineno, rid))
                protocols[protocol] += 1
                key_counts[rid] += 1
                if protocol == "RAW":
                    if address != "00000000" or command != "00000000":
                        errors.append("line %d: RAW key carries address/command" % lineno)
                    try:
                        carrier = int(frequency)
                    except ValueError:
                        errors.append("line %d: bad raw carrier %r" % (lineno, frequency))
                        carrier = 0
                    if carrier < 30000 or carrier > 60000:
                        # ConsumerIr carrier support beyond this is OEM-specific; the app
                        # shows an explicit unsupported-carrier error instead of guessing.
                        errors.append("line %d: raw carrier %d outside 30-60 kHz"
                                      % (lineno, carrier))
                    raw_carriers[carrier] += 1
                    try:
                        pattern = [int(x) for x in raw.split(",")]
                    except ValueError:
                        errors.append("line %d: raw pattern is not numeric" % lineno)
                        continue
                    if len(pattern) < 2 or pattern[0] <= 0:
                        errors.append("line %d: raw pattern too short" % lineno)
                    if any(value <= 0 for value in pattern):
                        errors.append("line %d: raw pattern has non-positive segment" % lineno)
                    if sum(pattern) >= 2_000_000:
                        errors.append("line %d: raw pattern exceeds Android 2 s limit" % lineno)
                else:
                    spec = PROTOCOLS.get(protocol)
                    if spec is None:
                        errors.append("line %d: unknown protocol %s" % (lineno, protocol))
                        continue
                    max_address, max_command, default_carrier = spec
                    for name, text, limit in (("address", address, max_address),
                                              ("command", command, max_command)):
                        try:
                            value = int(text, 16)
                        except ValueError:
                            errors.append("line %d: bad %s %r" % (lineno, name, text))
                            continue
                        if value < 0 or value > limit:
                            errors.append("line %d: %s %s outside %s (%s)"
                                          % (lineno, name, text, protocol, hex(limit)))
                    if frequency != "0":
                        errors.append("line %d: parsed key should carry no raw carrier" % lineno)
            else:
                errors.append("line %d: unknown record type %r" % (lineno, fields[0]))

    for rid, (brand, model, declared) in remotes.items():
        if key_counts[rid] != declared:
            errors.append("remote %s declares %d keys, has %d"
                          % (rid, declared, key_counts[rid]))
        if key_counts[rid] == 0:
            errors.append("remote %s has no keys" % rid)

    print("remotes=%d brands=%d keys=%d records=%d"
          % (len(remotes), len(brands), sum(key_counts.values()), lines))
    print("protocols:", dict(protocols.most_common()))
    print("raw carriers:", dict(raw_carriers.most_common()))
    if errors:
        for error in errors[:50]:
            print("ERROR:", error, file=sys.stderr)
        print("%d catalogue error(s)" % len(errors), file=sys.stderr)
        return 1
    print("catalogue OK")
    return 0


if __name__ == "__main__":
    sys.exit(main())
