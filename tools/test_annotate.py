#!/usr/bin/env python3
"""Print failed JUnit XML cases as GitHub annotations."""
import glob
import pathlib
import xml.etree.ElementTree as ET

found = False
for path in glob.glob("app/build/test-results/testDebugUnitTest/*.xml"):
    try:
        root = ET.parse(path).getroot()
    except Exception:
        continue
    for case in root.iter("testcase"):
        problem = case.find("failure")
        if problem is None:
            problem = case.find("error")
        if problem is None:
            continue
        found = True
        message = (problem.get("message") or problem.text or "failed")
        message = " ".join(message.split())[:3000]
        name = f"{case.get('classname')}.{case.get('name')}"
        file = case.get("file") or "app/src/test"
        print(f"::error file={file},title={name}::{message}")

if not found:
    log = pathlib.Path("test.log")
    text = log.read_text(errors="replace")[-6000:] if log.is_file() else "No test report"
    encoded = text.replace("%", "%25").replace("\r", "%0D").replace("\n", "%0A")
    print(f"::error title=Unit tests failed::{encoded}")
    print(text)
