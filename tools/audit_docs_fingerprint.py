#!/usr/bin/env python3
"""Fail if any document states a signing fingerprint other than the real one.

The README once advertised `F3:70:0B:D8:...` — a value copied from an early
design note that never signed a shipped APK — across eleven releases. A document
that tells a reader to trust the wrong certificate is worse than one that says
nothing, so every certificate-shaped claim is checked against the canonical
fingerprint in `tools/release_fingerprint.txt` on every build.

An APK digest is a different thing and is allowed: it is tied to one file and
changes every release, so this check only judges 64-hex values that sit next to
the words certificate/fingerprint/signer. Anything reading as a certificate must
be the canonical one.

Run with no arguments; exits non-zero on drift.
"""

from __future__ import annotations

import re
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
FINGERPRINT_FILE = ROOT / "tools" / "release_fingerprint.txt"

DEFAULT_DOCS = [
    "README.md",
    "docs/RELEASE_SIGNING.md",
    "docs/VERIFYING_RELEASES.md",
    "site/index.html",
]

# Fingerprints this project must never publish again.
FORBIDDEN = {
    "F3700BD8BB0E0A9BEA5F2D4FDBD376124C1AA25388F3896735D53CFDEF620AB7",
}

CERT_WORDS = ("certificate", "fingerprint", "signer", "signing cert")
HEX64 = re.compile(r"\b[0-9A-Fa-f]{2}(?:[:-]?[0-9A-Fa-f]{2}){31}\b")
CONTEXT_LINES = 3


def canonical() -> str:
    text = FINGERPRINT_FILE.read_text()
    body = "".join(
        line.strip() for line in text.splitlines() if not line.lstrip().startswith("#")
    )
    return re.sub(r"[^0-9A-Fa-f]", "", body).upper()


def claims(path: Path) -> list[tuple[int, str]]:
    """(line number, normalised digest) for every certificate-shaped claim."""
    lines = path.read_text(encoding="utf-8").splitlines()
    found = []
    for index, line in enumerate(lines):
        for match in HEX64.finditer(line):
            digest = re.sub(r"[^0-9A-Fa-f]", "", match.group(0)).upper()
            window = " ".join(lines[max(0, index - CONTEXT_LINES):index + CONTEXT_LINES + 1])
            window = window.lower()
            if any(word in window for word in CERT_WORDS):
                found.append((index + 1, digest))
    return found


def main(argv: list[str]) -> int:
    expected = canonical()
    if len(expected) != 64:
        print(f"FAIL: tools/release_fingerprint.txt does not hold a SHA-256 ({len(expected)} chars)")
        return 1
    print(f"canonical fingerprint: {expected}")

    paths = [Path(a) for a in argv] or [ROOT / p for p in DEFAULT_DOCS]
    failures = 0
    for path in paths:
        if not path.is_file():
            print(f"FAIL: {path} is missing")
            failures += 1
            continue
        try:
            relative = path.resolve().relative_to(ROOT)
        except ValueError:
            relative = path
        found = claims(path)
        if not found:
            print(f"ok   {relative}: makes no certificate claim")
            continue
        for line_number, digest in found:
            if digest == expected:
                print(f"ok   {relative}:{line_number}: {digest[:8]}…")
            elif digest in FORBIDDEN:
                print(f"FAIL: {relative}:{line_number} still advertises the withdrawn fingerprint")
                failures += 1
            else:
                print(f"FAIL: {relative}:{line_number} states {digest}, expected {expected}")
                failures += 1

    if failures:
        print(f"\n{failures} documentation fingerprint problem(s)")
        return 1
    print("\nEvery documented certificate matches the enforced release fingerprint.")
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
