#!/usr/bin/env python3
"""Record the signed APK's SHA-256 in apk/version.json.

The app refuses to install a download whose digest differs from the published
one, so the published digest has to be produced from the exact APK that is
committed and uploaded. CI calls this right after signing, before committing, so
`apk/U-Mote.apk`, `apk/U-Mote.apk.sha256` and `apk/version.json` can never
disagree.

Usage:
    python3 tools/stamp_apk_sha256.py apk/U-Mote.apk [--check]

`--check` verifies the current value instead of writing it, exiting non-zero on
a mismatch or a missing digest (the publish workflow uses that).
"""

import argparse
import hashlib
import json
import sys


def apk_sha256(path):
    digest = hashlib.sha256()
    with open(path, "rb") as handle:
        for chunk in iter(lambda: handle.read(1024 * 1024), b""):
            digest.update(chunk)
    return digest.hexdigest()


def main(argv=None):
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("apk", nargs="?", help="path to the signed APK")
    mode = parser.add_mutually_exclusive_group()
    mode.add_argument("--clear", action="store_true",
                      help="remove apk_sha256 (an unsigned APK is being committed)")
    mode.add_argument("--check", action="store_true",
                      help="verify apk/version.json instead of updating it")
    parser.add_argument("--version-json", default="apk/version.json")
    args = parser.parse_args(argv)

    try:
        with open(args.version_json, encoding="utf-8") as handle:
            metadata = json.load(handle)
    except FileNotFoundError:
        print("FAIL: %s does not exist" % args.version_json, file=sys.stderr)
        return 1
    except json.JSONDecodeError as error:
        print("FAIL: %s is not valid JSON (%s)" % (args.version_json, error), file=sys.stderr)
        return 1

    if args.clear:
        if metadata.get("apk_sha256"):
            metadata["apk_sha256"] = ""
            with open(args.version_json, "w", encoding="utf-8") as handle:
                json.dump(metadata, handle, indent=2, ensure_ascii=False)
                handle.write("\n")
            print("Cleared apk_sha256 in %s (unsigned APK committed)" % args.version_json)
        else:
            print("apk_sha256 already empty")
        return 0

    if not args.apk:
        parser.error("apk is required unless --clear is used")

    try:
        actual = apk_sha256(args.apk)
    except FileNotFoundError:
        print("FAIL: %s does not exist" % args.apk, file=sys.stderr)
        return 1
    except OSError as error:
        print("FAIL: cannot read %s (%s)" % (args.apk, error), file=sys.stderr)
        return 1

    published = (metadata.get("apk_sha256") or "").strip().lower()

    if args.check:
        if not published:
            print("FAIL: %s has no apk_sha256" % args.version_json, file=sys.stderr)
            return 1
        if published != actual:
            print("FAIL: apk_sha256 is %s but %s is %s" % (published, args.apk, actual),
                  file=sys.stderr)
            return 1
        print("OK: %s matches apk_sha256 %s" % (args.apk, actual))
        return 0

    metadata["apk_sha256"] = actual
    ordered = {}
    for key in ("version_code", "version_name", "download_url", "apk_url", "apk_sha256", "notes"):
        if key in metadata:
            ordered[key] = metadata[key]
    for key, value in metadata.items():
        ordered.setdefault(key, value)
    with open(args.version_json, "w", encoding="utf-8") as handle:
        json.dump(ordered, handle, indent=2, ensure_ascii=False)
        handle.write("\n")
    print("Stamped %s with apk_sha256 %s" % (args.version_json, actual))
    return 0


if __name__ == "__main__":
    sys.exit(main())
