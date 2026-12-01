#!/usr/bin/env python3
"""Print an Android lint report as a GitHub annotation (logs can be large)."""
import pathlib
import sys

report = pathlib.Path("app/build/reports/lint-results-debug.txt")
if not report.is_file():
    report = pathlib.Path("lint.log")
full_text = report.read_text(errors="replace") if report.is_file() else "No lint report found"
error_lines = [line for line in full_text.splitlines() if "Error:" in line or "errors," in line]
summary = ("\n".join(error_lines) + "\n\n" + full_text[-4000:]) if error_lines else full_text[-8000:]
encoded = summary.replace("%", "%25").replace("\r", "%0D").replace("\n", "%0A")
print(f"::error title=Android lint failed::{encoded}")
print(full_text, file=sys.stderr)
