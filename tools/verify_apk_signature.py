#!/usr/bin/env python3
"""Verify an APK's v2 signature identity without a JDK or Android SDK.

The release workflow proves signing with apksigner, but a signed APK can only be
trusted if its certificate is the documented U-Mote release key. This script
parses the APK Signing Block, pulls the signing certificate out of the v2 scheme
and prints its SHA-256 fingerprint, so `--expect` can fail a build whose APK was
signed with a different (or no) key.

Usage:
    python3 tools/verify_apk_signature.py apk/U-Mote.apk \
        --expect F3700BD8BB0E0A9BEA5F2D4FDBD376124C1AA25388F3896735D53CFDEF620AB7

Exit codes: 0 = signature present and matches (or no expectation given);
            1 = unsigned APK or fingerprint mismatch; 2 = malformed input.
"""

import argparse
import hashlib
import struct
import sys

EOCD_SIG = b"PK\x05\x06"
SIG_BLOCK_MAGIC = b"APK Sig Block 42"
V2_SCHEME_ID = 0x7109871A


def _u32(data, offset):
    return struct.unpack_from("<I", data, offset)[0], offset + 4


def _u64(data, offset):
    return struct.unpack_from("<Q", data, offset)[0], offset + 8


def _length_prefixed(data, offset):
    length, offset = _u32(data, offset)
    return data[offset:offset + length], offset + length


def find_eocd(data):
    search_from = max(0, len(data) - (0xFFFF + 22))
    index = data.rfind(EOCD_SIG, search_from)
    if index < 0:
        raise ValueError("EOCD record not found (not a zip/APK)")
    return index


def signing_block(data):
    eocd = find_eocd(data)
    # Central directory offset lives at EOCD + 16.
    cd_offset = struct.unpack_from("<I", data, eocd + 16)[0]
    if cd_offset < 32 or data[cd_offset - 16:cd_offset] != SIG_BLOCK_MAGIC:
        return None
    size_footer_pos = cd_offset - 24
    size_in_footer = struct.unpack_from("<Q", data, size_footer_pos)[0]
    block_start = cd_offset - 8 - size_in_footer
    if block_start < 0 or data[block_start:block_start + 8] != data[size_footer_pos:size_footer_pos + 8]:
        raise ValueError("APK Signing Block size fields disagree")
    return data[block_start + 8:size_footer_pos]


def scheme_value(block, scheme_id):
    offset = 0
    while offset < len(block):
        pair_len, offset = _u64(block, offset)
        if pair_len < 4 or offset + pair_len > len(block):
            raise ValueError("truncated APK Signing Block pair")
        sid, value_offset = _u32(block, offset)
        if sid == scheme_id:
            return block[value_offset:offset + pair_len]
        offset += pair_len
    return None


def signing_certificate(v2_value):
    signers, _ = _length_prefixed(v2_value, 0)          # sequence of signers
    signer, _ = _length_prefixed(signers, 0)            # first signer
    signed_data, _ = _length_prefixed(signer, 0)        # signed data
    _, offset = _length_prefixed(signed_data, 0)        # digests
    certificates, _ = _length_prefixed(signed_data, offset)
    cert, _ = _length_prefixed(certificates, 0)         # first certificate
    return cert


def main(argv=None):
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("apk")
    parser.add_argument("--expect", help="expected SHA-256 fingerprint (hex, colons optional)")
    args = parser.parse_args(argv)

    try:
        with open(args.apk, "rb") as handle:
            data = handle.read()
    except FileNotFoundError:
        print("MISSING: %s does not exist" % args.apk, file=sys.stderr)
        return 2
    except OSError as error:
        print("UNREADABLE: %s (%s)" % (args.apk, error), file=sys.stderr)
        return 2

    try:
        block = signing_block(data)
        if block is None:
            print("UNSIGNED: no APK Signing Block (v2/v3) present", file=sys.stderr)
            return 1
        v2 = scheme_value(block, V2_SCHEME_ID)
        if v2 is None:
            print("UNSIGNED: no v2 signature scheme present", file=sys.stderr)
            return 1
        der = signing_certificate(v2)
    except (ValueError, IndexError, struct.error) as error:
        print("MALFORMED: %s" % error, file=sys.stderr)
        return 2

    fingerprint = hashlib.sha256(der).hexdigest().upper()
    pretty = ":".join(fingerprint[i:i + 2] for i in range(0, len(fingerprint), 2))
    print("APK: %s" % args.apk)
    print("v2 signing certificate SHA-256: %s" % pretty)

    if not args.expect:
        return 0
    expected = args.expect.replace(":", "").replace(" ", "").upper()
    if fingerprint != expected:
        print("MISMATCH: expected %s" % expected, file=sys.stderr)
        return 1
    print("OK: matches the documented U-Mote release certificate")
    return 0


if __name__ == "__main__":
    sys.exit(main())
