#!/usr/bin/env python3
"""Print the tail of a log as a GitHub error annotation."""
import pathlib
import sys

path = pathlib.Path(sys.argv[1] if len(sys.argv) > 1 else "verify.log")
text = path.read_text(errors="replace")[-8000:] if path.is_file() else "No log found"
encoded = text.replace("%", "%25").replace("\r", "%0D").replace("\n", "%0A")
print(f"::error title=APK verification failed::{encoded}")
print(text, file=sys.stderr)
