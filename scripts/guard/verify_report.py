#!/usr/bin/env python3
"""Verify that PHASE_0_REPORT.md TESTS: line matches fresh JUnit XMLs and is not STALE."""

import argparse
import os
import re
import sys
import xml.etree.ElementTree as ET
from datetime import datetime, timezone
from pathlib import Path

TESTS_LINE_RE = re.compile(
    r"^TESTS:\s*classes=(\d+)\s+tests=(\d+)\s+failures=(\d+)\s+errors=(\d+)\s+skipped=(\d+)\s+generated_at=(\S+)\s*$"
)

GRADLE_FILES = [
    "build.gradle.kts",
    "app/build.gradle.kts",
    "libs.versions.toml",
    "gradle/libs.versions.toml",
    "gradle-wrapper.properties",
    "gradle/wrapper/gradle-wrapper.properties",
]


def parse_utc_iso(value: str) -> float:
    if not value.endswith("Z"):
        raise ValueError(f"generated_at must end with 'Z' (UTC): {value}")
    dt = datetime.fromisoformat(value[:-1] + "+00:00")
    if dt.tzinfo is None:
        dt = dt.replace(tzinfo=timezone.utc)
    return dt.timestamp()


def main() -> int:
    parser = argparse.ArgumentParser(description="Verify report test counts and freshness.")
    parser.add_argument("--report", required=True, help="Path to report markdown file")
    parser.add_argument("--xml-dir", required=True, help="Directory with JUnit XML test results")
    parser.add_argument("--src-root", default="app/src", help="Source root directory (default: app/src)")
    args = parser.parse_args()

    report_path = Path(args.report)
    xml_dir = Path(args.xml_dir)
    src_root = Path(args.src_root)

    if not report_path.is_file():
        print(f"FAIL: Report file not found: {report_path}")
        return 1

    tests_lines = [
        ln.strip()
        for ln in report_path.read_text(encoding="utf-8", errors="replace").splitlines()
        if ln.strip().startswith("TESTS:")
    ]
    if not tests_lines:
        print("FAIL: No line starting with 'TESTS:' found in report.")
        return 1

    last_line = tests_lines[-1]
    m = TESTS_LINE_RE.match(last_line)
    if not m:
        print(f"FAIL: Malformed TESTS line: {last_line}")
        return 1

    rep_classes, rep_tests, rep_failures, rep_errors, rep_skipped = (int(m.group(i)) for i in range(1, 6))
    try:
        generated_at_epoch = parse_utc_iso(m.group(6))
    except ValueError as exc:
        print(f"FAIL: {exc}")
        return 1

    if not xml_dir.is_dir():
        print(f"FAIL: XML directory not found: {xml_dir}")
        return 1

    xml_files = sorted(xml_dir.glob("*.xml"))
    if not xml_files:
        print(f"FAIL: No *.xml files found in {xml_dir}")
        return 1

    sum_classes = len(xml_files)
    sum_tests = 0
    sum_failures = 0
    sum_errors = 0
    sum_skipped = 0
    xml_mtimes: list[float] = []

    for xf in xml_files:
        xml_mtimes.append(os.path.getmtime(xf))
        root = ET.parse(xf).getroot()
        ts_attr = root.attrib.get("timestamp", "<none>")
        print(f"INFO: {xf.name} xml_timestamp={ts_attr}")
        sum_tests += int(root.attrib.get("tests", 0))
        sum_failures += int(root.attrib.get("failures", 0))
        sum_errors += int(root.attrib.get("errors", 0))
        sum_skipped += int(root.attrib.get("skipped", 0))

    if (rep_classes, rep_tests, rep_failures, rep_errors, rep_skipped) != (
        sum_classes,
        sum_tests,
        sum_failures,
        sum_errors,
        sum_skipped,
    ):
        print(
            "FAIL: Report counts do not match XML sums: "
            f"report=({rep_classes},{rep_tests},{rep_failures},{rep_errors},{rep_skipped}) "
            f"vs xml=({sum_classes},{sum_tests},{sum_failures},{sum_errors},{sum_skipped})"
        )
        return 1

    oldest_xml = min(xml_mtimes)
    newest_xml = max(xml_mtimes)

    if newest_xml > generated_at_epoch + 60.0:
        print(
            f"FAIL: XML mtime ({newest_xml:.1f}) is more than 60s newer than generated_at ({generated_at_epoch:.1f})"
        )
        return 1

    if generated_at_epoch - oldest_xml > 1800.0:
        print(
            f"FAIL: generated_at ({generated_at_epoch:.1f}) is more than 30 min after oldest XML ({oldest_xml:.1f})"
        )
        return 1

    # Check STALE against src_root/** and gradle files
    newest_src = 0.0
    newest_src_path = ""
    if src_root.exists():
        for root_dir, _, files in os.walk(src_root):
            for name in files:
                fp = Path(root_dir) / name
                mt = os.path.getmtime(fp)
                if mt > newest_src:
                    newest_src = mt
                    newest_src_path = str(fp)

    # Check gradle files relative to repo root (inferred from src_root if app/src, else CWD)
    candidate_roots = [Path.cwd()]
    if src_root.name == "src" and src_root.parent.name == "app":
        candidate_roots.insert(0, src_root.parent.parent)
    elif src_root.parent != src_root:
        candidate_roots.append(src_root.parent)

    seen_gradle: set[Path] = set()
    for base in candidate_roots:
        for rel in GRADLE_FILES:
            gp = (base / rel).resolve()
            if gp.is_file() and gp not in seen_gradle:
                seen_gradle.add(gp)
                mt = os.path.getmtime(gp)
                if mt > newest_src:
                    newest_src = mt
                    newest_src_path = str(gp)

    if newest_src > oldest_xml:
        print(f"FAIL: STALE test results — {newest_src_path} ({newest_src:.1f}) is newer than oldest XML ({oldest_xml:.1f})")
        return 1

    print(
        f"verify_report: PASS (classes={sum_classes}, tests={sum_tests}, "
        f"failures={sum_failures}, errors={sum_errors}, skipped={sum_skipped})"
    )
    return 0


if __name__ == "__main__":
    sys.exit(main())
