#!/usr/bin/env python3
"""Scope and content guard for FileVista roles."""

import argparse
import fnmatch
import os
import re
import subprocess
import sys
from pathlib import Path

VALID_ROLES = {"architect", "builder", "qa", "reviewer", "release", "human"}

ALWAYS_FORBIDDEN_NON_HUMAN = [
    "scripts/guard/*",
    "scripts/guard/**",
    ".githooks/*",
    ".githooks/**",
    "AGENTS.md",
    ".agents/*",
    ".agents/**",
]

ROLE_ALLOWLISTS = {
    "architect": ["PHASE_0_REPORT.md"],
    "builder": ["app/src/main/**", "PHASE_0_REPORT.md"],
    "qa": ["app/src/test/**", "app/src/androidTest/**", "fixtures/**", "scripts/test/**", "PHASE_0_REPORT.md"],
    "reviewer": [],
    "release": [
        "build.gradle.kts",
        "app/build.gradle.kts",
        "gradle/**",
        "app/proguard-rules.pro",
        "PHASE_0_REPORT.md",
    ],
    "human": ["**"],
}

TEST_FORBIDDEN_PATTERNS = [
    re.compile(r"@Ignore\b"),
    re.compile(r"@Disabled\b"),
    re.compile(r"assumeTrue\s*\(\s*false\s*\)"),
    re.compile(r"Thread\.sleep\b"),
]

TEST_ANNOTATION_RE = re.compile(r"(?m)^\s*@Test\b|@Test\b")
USES_PERMISSION_RE = re.compile(r"<\s*uses-permission\b")
SECRET_FILE_PATTERNS = ["*.jks", "*.keystore", "*.p12", "local.properties"]


def run_git(repo: Path, args: list[str], check: bool = True) -> subprocess.CompletedProcess:
    return subprocess.run(
        ["git", "-C", str(repo), *args],
        capture_output=True,
        text=True,
        encoding="utf-8",
        errors="replace",
        check=check,
    )


def norm(path: str) -> str:
    return path.replace("\\", "/").lstrip("./")


def match_pattern(path: str, pattern: str) -> bool:
    p = norm(path)
    pat = norm(pattern)
    if pat == "**":
        return True
    if pat.endswith("/**"):
        prefix = pat[:-3]
        return p == prefix or p.startswith(prefix + "/")
    return fnmatch.fnmatch(p, pat)


def is_test_path(path: str) -> bool:
    p = norm(path)
    return p.startswith("app/src/test/") or p.startswith("app/src/androidTest/")


def is_gradle_path(path: str) -> bool:
    p = norm(path)
    name = p.rsplit("/", 1)[-1]
    return (
        name.endswith(".gradle")
        or name.endswith(".gradle.kts")
        or name == "libs.versions.toml"
        or p.startswith("gradle/")
    )


def is_report_path(path: str) -> bool:
    p = norm(path)
    name = p.rsplit("/", 1)[-1].upper()
    return (
        p == "TEST_MATRIX.md"
        or (name.endswith(".MD") and ("REPORT" in name or name.startswith("PHASE_")))
    )


def check_path(role: str, status: str, path: str, old_path: str | None = None) -> list[str]:
    violations: list[str] = []
    p = norm(path)
    op = norm(old_path) if old_path else None

    if role == "reviewer":
        violations.append(f"[reviewer] Any file change is forbidden: {status} {p}")
        return violations

    if role != "human":
        for pat in ALWAYS_FORBIDDEN_NON_HUMAN:
            if match_pattern(p, pat) or (op and match_pattern(op, pat)):
                violations.append(f"[{role}] Forbidden path: {p}")
                return violations

        if is_report_path(p) and p != "PHASE_0_REPORT.md":
            violations.append(f"[{role}] Only PHASE_0_REPORT.md is writable among report files: {p}")

        if is_gradle_path(p) and role != "release":
            violations.append(f"[{role}] Gradle/version catalog files may only be changed by release or human: {p}")

        allowed = ROLE_ALLOWLISTS[role]
        if not any(match_pattern(p, pat) for pat in allowed):
            violations.append(f"[{role}] Path outside role allowlist: {p}")

    # Secret/local files forbidden for staged or added (and any non-human)
    for pat in SECRET_FILE_PATTERNS:
        if match_pattern(p, pat) or fnmatch.fnmatch(p.rsplit("/", 1)[-1], pat):
            if status.startswith("A") or status.startswith("M") or status.startswith("R") or status.startswith("C"):
                violations.append(f"[{role}] Forbidden secret/local file: {p}")

    # Deleting or renaming test files is always a violation (for non-human, and even in general)
    if role != "human":
        if status.startswith("D") and is_test_path(p):
            violations.append(f"[{role}] Deleting test file is forbidden: {p}")
        if status.startswith("R") and ((op and is_test_path(op)) or is_test_path(p)):
            violations.append(f"[{role}] Renaming test file is forbidden: {op} -> {p}")

    return violations


def parse_name_status(lines: list[str]) -> list[tuple[str, str, str | None]]:
    entries: list[tuple[str, str, str | None]] = []
    for raw in lines:
        line = raw.strip()
        if not line:
            continue
        parts = line.split("\t")
        if len(parts) < 2:
            parts = line.split()
        status = parts[0]
        if status.startswith("R") or status.startswith("C"):
            if len(parts) >= 3:
                entries.append((status, parts[2], parts[1]))
            else:
                entries.append((status, parts[1], None))
        else:
            entries.append((status, parts[1], None))
    return entries


def read_git_blob(repo: Path, rev: str, path: str) -> str | None:
    res = run_git(repo, ["show", f"{rev}:{norm(path)}"], check=False)
    if res.returncode != 0:
        return None
    return res.stdout


def count_at_tests(content: str | None) -> int:
    if not content:
        return 0
    return len(re.findall(r"@Test\b", content))


def check_diff_content(
    repo: Path,
    role: str,
    diff_args: list[str],
    old_rev: str | None,
    new_rev: str | None,
    entries: list[tuple[str, str, str | None]],
) -> list[str]:
    if role == "human":
        return []

    violations: list[str] = []
    diff_res = run_git(repo, ["diff", "-U0", "--no-color", *diff_args], check=False)
    if diff_res.returncode != 0:
        return [f"Failed to run git diff: {diff_res.stderr.strip()}"]

    current_file: str | None = None
    approved_perm = os.environ.get("FILEVISTA_APPROVED_PERMISSION") == "1"

    for line in diff_res.stdout.splitlines():
        if line.startswith("+++ b/"):
            current_file = norm(line[6:])
            continue
        if line.startswith("+++ /dev/null"):
            current_file = None
            continue
        if not line.startswith("+") or line.startswith("+++"):
            continue
        added = line[1:]
        if current_file and is_test_path(current_file):
            for pat in TEST_FORBIDDEN_PATTERNS:
                if pat.search(added):
                    violations.append(
                        f"[{role}] Forbidden test pattern ({pat.pattern}) added in {current_file}: {added.strip()}"
                    )
        if current_file and not approved_perm and USES_PERMISSION_RE.search(added):
            violations.append(
                f"[{role}] Added <uses-permission without FILEVISTA_APPROVED_PERMISSION=1 in {current_file}"
            )

    # Check net decrease of @Test count on modified/deleted test files
    for status, path, old_path in entries:
        p = norm(path)
        op = norm(old_path) if old_path else p
        if not (is_test_path(p) or is_test_path(op)):
            continue
        if status.startswith("M"):
            old_text = read_git_blob(repo, old_rev, op) if old_rev else None
            new_text = read_git_blob(repo, new_rev, p) if new_rev is not None else None
            old_count = count_at_tests(old_text)
            new_count = count_at_tests(new_text)
            if new_count < old_count:
                violations.append(
                    f"[{role}] Net decrease in @Test count in {p}: {old_count} -> {new_count}"
                )
        elif status.startswith("D"):
            old_text = read_git_blob(repo, old_rev, p) if old_rev else None
            old_count = count_at_tests(old_text)
            if old_count > 0:
                violations.append(
                    f"[{role}] Deleted test file {p} removed {old_count} @Test method(s)"
                )

    return violations


def check_entries_and_diff(
    repo: Path,
    role: str,
    name_status_args: list[str],
    diff_args: list[str],
    old_rev: str | None,
    new_rev: str | None,
) -> list[str]:
    ns_res = run_git(repo, ["diff", "-M", "--name-status", *name_status_args], check=False)
    if ns_res.returncode != 0:
        return [f"Failed to list changed files: {ns_res.stderr.strip()}"]
    entries = parse_name_status(ns_res.stdout.splitlines())
    violations: list[str] = []
    for status, path, old_path in entries:
        violations.extend(check_path(role, status, path, old_path))
    violations.extend(check_diff_content(repo, role, diff_args, old_rev, new_rev, entries))
    return violations


def extract_role_trailer(commit_msg: str) -> str | None:
    # Check trailing non-empty lines for "Role: <role>"
    lines = [ln.strip() for ln in commit_msg.splitlines() if ln.strip()]
    for ln in reversed(lines):
        m = re.match(r"^Role:\s*(\S+)\s*$", ln)
        if m:
            return m.group(1)
    return None


def main() -> int:
    parser = argparse.ArgumentParser(description="Check FileVista role scope and diff rules.")
    parser.add_argument("--role", choices=sorted(VALID_ROLES), required=False)
    parser.add_argument("--repo", default=".", help="Repository path (default: current dir)")
    mode = parser.add_mutually_exclusive_group(required=True)
    mode.add_argument("--staged", action="store_true")
    mode.add_argument("--base", metavar="REF")
    mode.add_argument("--names-from-file", metavar="FILE")
    mode.add_argument("--commit-range", metavar="BASE..HEAD")
    parser.add_argument("--use-trailers", action="store_true")

    args = parser.parse_args()
    repo = Path(args.repo).resolve()
    violations: list[str] = []

    if args.names_from_file:
        if not args.role:
            print("ERROR: --role is required with --names-from-file", file=sys.stderr)
            return 1
        lines = Path(args.names_from_file).read_text(encoding="utf-8").splitlines()
        for status, path, old_path in parse_name_status(lines):
            violations.extend(check_path(args.role, status, path, old_path))

    elif args.staged:
        if not args.role:
            print("ERROR: --role is required with --staged", file=sys.stderr)
            return 1
        has_head = run_git(repo, ["rev-parse", "--verify", "HEAD"], check=False).returncode == 0
        old_rev = "HEAD" if has_head else None
        violations.extend(
            check_entries_and_diff(
                repo,
                args.role,
                ["--cached"],
                ["--cached"],
                old_rev,
                "",  # empty rev reads from index: git show :path
            )
        )

    elif args.base:
        if not args.role:
            print("ERROR: --role is required with --base", file=sys.stderr)
            return 1
        violations.extend(
            check_entries_and_diff(
                repo,
                args.role,
                [args.base, "HEAD"],
                [args.base, "HEAD"],
                args.base,
                "HEAD",
            )
        )

    elif args.commit_range:
        revs_res = run_git(repo, ["rev-list", "--reverse", args.commit_range], check=False)
        if revs_res.returncode != 0:
            print(f"ERROR: invalid commit range {args.commit_range}: {revs_res.stderr.strip()}", file=sys.stderr)
            return 1
        commits = [c.strip() for c in revs_res.stdout.splitlines() if c.strip()]
        for sha in commits:
            commit_role = args.role
            if args.use_trailers:
                msg = run_git(repo, ["log", "-1", "--format=%B", sha]).stdout
                trailer_role = extract_role_trailer(msg)
                if not trailer_role:
                    violations.append(f"Commit {sha[:8]} is missing required 'Role:' trailer")
                    continue
                if trailer_role not in VALID_ROLES:
                    violations.append(f"Commit {sha[:8]} has invalid Role trailer: {trailer_role}")
                    continue
                commit_role = trailer_role
            if not commit_role:
                violations.append(f"No role specified for commit {sha[:8]}")
                continue
            parent_res = run_git(repo, ["rev-parse", "--verify", f"{sha}^"], check=False)
            if parent_res.returncode == 0:
                old_rev = f"{sha}^"
                violations.extend(
                    check_entries_and_diff(
                        repo, commit_role, [old_rev, sha], [old_rev, sha], old_rev, sha
                    )
                )
            else:
                # Root commit
                ns_res = run_git(repo, ["diff-tree", "--no-commit-id", "--name-status", "-r", "--root", sha])
                for status, path, old_path in parse_name_status(ns_res.stdout.splitlines()):
                    violations.extend(check_path(commit_role, status, path, old_path))

    if violations:
        for v in violations:
            print(f"VIOLATION: {v}")
        return 1

    print("check_scope: OK (0 violations)")
    return 0


if __name__ == "__main__":
    sys.exit(main())
