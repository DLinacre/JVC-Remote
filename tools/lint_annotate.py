#!/usr/bin/env python3
"""Print an Android lint report as a GitHub annotation (logs can be large)."""
import pathlib
import sys

report = pathlib.Path("app/build/reports/lint-results-debug.txt")
if not report.is_file():
    report = pathlib.Path("lint.log")
text = report.read_text(errors="replace")[-8000:] if report.is_file() else "No lint report found"
encoded = text.replace("%", "%25").replace("\r", "%0D").replace("\n", "%0A")
print(f"::error title=Android lint failed::{encoded}")
print(text, file=sys.stderr)
