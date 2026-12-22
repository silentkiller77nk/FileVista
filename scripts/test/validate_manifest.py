#!/usr/bin/env python3
"""Validator for fixtures/manifest.json and committed small fixtures."""

from __future__ import annotations

import json
import sys
from collections import Counter
from pathlib import Path

REPO_ROOT = Path(__file__).resolve().parents[2]
MANIFEST_PATH = REPO_ROOT / "fixtures" / "manifest.json"
MAX_COMMITTED_BYTES = 256 * 1024

VALID_STATES = {"OK", "ERROR", "UNSUPPORTED"}
VALID_SOURCES = {"generated", "runtime", "real", "synthetic"}
EDITABLE_EXTS = {"txt", "md"}

SUPPORTED_30 = {
    "bmp", "cpp", "cs", "css", "csv", "docx", "gif", "htm", "html", "java",
    "jpeg", "jpg", "js", "json", "kt", "log", "markdown", "md", "pdf", "png",
    "pptx", "py", "sql", "svg", "text", "ts", "txt", "webp", "xlsx", "xml",
}
REQUIRED_UNSUPPORTED = {"doc", "xls", "ppt", "rtf", "zip", ""}
REQUIRED_RECIPES = {
    "big_image_3160x3160_png",
    "huge_pixel_image_png",
    "big_text_1mb_txt",
    "zip_bomb_docx",
    "zip_100k_entries_docx",
    "deep_nested_json",
    "csv_50mb_single_line",
}
SYNTHETIC_OOXML_IDS = {
    "sample_docx",
    "sample_xlsx",
    "sample_pptx",
    "bad_corrupt_docx",
    "names_multidot_docx",
}


def validate_entry(entry: dict, errors: list[str], seen_ids: set[str]) -> None:
    eid = entry.get("id")
    if not eid or not isinstance(eid, str):
        errors.append(f"Missing/invalid id: {entry}")
        return
    if eid in seen_ids:
        errors.append(f"Duplicate id: {eid}")
    seen_ids.add(eid)

    if "file" not in entry and "recipe" not in entry:
        errors.append(f"[{eid}] Missing 'file' or 'recipe'")
    for req in ("ext", "group", "expectedKind", "expectedState", "editable", "source", "tags"):
        if req not in entry:
            errors.append(f"[{eid}] Missing required field '{req}'")
    if "expectSnippet" not in entry and "expectedDimensions" not in entry:
        errors.append(f"[{eid}] Missing 'expectSnippet' or 'expectedDimensions'")

    if entry.get("expectedState") not in VALID_STATES:
        errors.append(f"[{eid}] Invalid expectedState: {entry.get('expectedState')}")
    if entry.get("source") not in VALID_SOURCES:
        errors.append(f"[{eid}] Invalid source: {entry.get('source')}")

    ext = entry.get("ext", "")
    expected_editable = ext in EDITABLE_EXTS
    if entry.get("editable") is not expected_editable:
        errors.append(f"[{eid}] editable={entry.get('editable')} != expected {expected_editable} for ext='{ext}'")

    if eid in SYNTHETIC_OOXML_IDS and entry.get("source") != "synthetic":
        errors.append(f"[{eid}] Synthetic OOXML fixture must have source='synthetic'")

    if entry.get("source") in {"generated", "synthetic"}:
        rel = entry.get("file")
        if not rel:
            errors.append(f"[{eid}] Missing 'file' for source={entry.get('source')}")
        else:
            target = REPO_ROOT / rel
            if not target.is_file():
                errors.append(f"[{eid}] Missing referenced file: {rel}")
            elif target.stat().st_size > MAX_COMMITTED_BYTES:
                errors.append(f"[{eid}] File exceeds 256 KB ({target.stat().st_size} B): {rel}")


def main() -> int:
    if not MANIFEST_PATH.is_file():
        print(f"FAIL: Missing {MANIFEST_PATH}", file=sys.stderr)
        return 1

    try:
        data = json.loads(MANIFEST_PATH.read_text(encoding="utf-8"))
    except json.JSONDecodeError as exc:
        print(f"FAIL: Invalid JSON: {exc}", file=sys.stderr)
        return 1

    errors: list[str] = []
    seen_ids: set[str] = set()

    fixtures = data.get("fixtures")
    if not isinstance(fixtures, list) or len(fixtures) != 46:
        errors.append(f"Expected exactly 46 matrix rows in 'fixtures', got {len(fixtures) if isinstance(fixtures, list) else type(fixtures).__name__}")
        fixtures = fixtures if isinstance(fixtures, list) else []

    unsupported = data.get("unsupportedFixtures", [])
    real_rows = data.get("realFixtures", [])
    recipes = data.get("runtimeRecipes", [])

    for entry in fixtures + unsupported + real_rows:
        validate_entry(entry, errors, seen_ids)

    for rec in recipes:
        rid = rec.get("id")
        if not rid or rid in seen_ids:
            errors.append(f"Invalid/duplicate recipe id: {rid}")
        else:
            seen_ids.add(rid)

    present_exts = {e.get("ext") for e in fixtures}
    missing_supported = sorted(SUPPORTED_30 - present_exts)
    if missing_supported:
        errors.append(f"Missing supported extensions: {missing_supported}")

    all_unsup_exts = {e.get("ext") for e in fixtures + unsupported if e.get("expectedState") == "UNSUPPORTED"}
    missing_unsup = sorted(REQUIRED_UNSUPPORTED - all_unsup_exts)
    if missing_unsup:
        errors.append(f"Missing unsupported extensions: {missing_unsup}")

    present_recipes = {r.get("recipe") for r in recipes}
    missing_recipes = sorted(REQUIRED_RECIPES - present_recipes)
    if missing_recipes:
        errors.append(f"Missing runtime recipes: {missing_recipes}")

    blocked_rows = [e for e in real_rows if e.get("status") == "BLOCKED"]
    if len(real_rows) < 3 or len(blocked_rows) != len(real_rows):
        for r in real_rows:
            if r.get("status") != "BLOCKED" and not Path(r.get("file", "")).is_file():
                errors.append(f"[{r.get('id')}] Missing real file must be marked status='BLOCKED'")

    if errors:
        for err in errors:
            print(f"ERROR: {err}", file=sys.stderr)
        return 1

    groups = Counter(e.get("group") for e in fixtures + unsupported + real_rows)
    print(f"validate_manifest: PASS (matrix_rows={len(fixtures)}, unsupported={len(unsupported)}, real_blocked={len(blocked_rows)}, runtime_recipes={len(recipes)})")
    print(f"groups={dict(groups)}")
    print(f"supported_30_covered=30/30, unsupported_6_covered=6/6, editable_source_exts={sorted(EDITABLE_EXTS)}")
    for b in blocked_rows:
        print(f"BLOCKED [{b['id']}]: {b['file']} -> {b.get('reason')}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
