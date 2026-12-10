#!/usr/bin/env python3
"""Self-test for check_scope.py without modifying the real repository."""

import hashlib
import os
import shutil
import subprocess
import sys
import tempfile
from pathlib import Path

REPO_ROOT = Path(__file__).resolve().parents[2]
CHECK_SCOPE = REPO_ROOT / "scripts" / "guard" / "check_scope.py"


def repo_fingerprint(repo: Path) -> tuple[str, str]:
    head = subprocess.check_output(["git", "-C", str(repo), "rev-parse", "HEAD"], text=True).strip()
    status = subprocess.check_output(["git", "-C", str(repo), "status", "--porcelain"], text=True)
    status_hash = hashlib.sha256(status.encode("utf-8")).hexdigest()
    return head, status_hash


def run_check(args: list[str]) -> subprocess.CompletedProcess:
    return subprocess.run(
        [sys.executable, str(CHECK_SCOPE), *args],
        capture_output=True,
        text=True,
        encoding="utf-8",
        errors="replace",
    )


def assert_case(label: str, res: subprocess.CompletedProcess, expect_pass: bool) -> None:
    passed = res.returncode == 0
    if passed != expect_pass:
        print(f"FAIL [{label}]: expected pass={expect_pass}, got rc={res.returncode}")
        print(res.stdout)
        print(res.stderr)
        sys.exit(1)
    tag = "PASS (allowed)" if expect_pass else "PASS (violation caught)"
    first_line = (res.stdout.strip().splitlines() or [""])[0]
    print(f"  {tag}: {label} -> {first_line}")


def git_temp(repo: Path, args: list[str]) -> str:
    res = subprocess.run(
        ["git", "-C", str(repo), *args],
        capture_output=True,
        text=True,
        encoding="utf-8",
        errors="replace",
        check=True,
    )
    return res.stdout.strip()


def main() -> int:
    before_head, before_status = repo_fingerprint(REPO_ROOT)
    print(f"Real repo before: HEAD={before_head[:10]} status_sha256={before_status[:12]}")

    temp_root = Path(tempfile.mkdtemp(prefix="fv_selftest_"))
    try:
        # Part 1: path cases (--names-from-file)
        print("=== PART 1: Path cases (--names-from-file) ===")
        cases_file = temp_root / "names.txt"

        def run_names(role: str, content: str) -> subprocess.CompletedProcess:
            cases_file.write_text(content + "\n", encoding="utf-8")
            return run_check(["--role", role, "--names-from-file", str(cases_file)])

        assert_case("builder edits app/src/main/A.kt", run_names("builder", "M\tapp/src/main/A.kt"), True)
        assert_case("builder edits test file", run_names("builder", "M\tapp/src/test/ATest.kt"), False)
        assert_case("qa edits app/src/main/A.kt", run_names("qa", "M\tapp/src/main/A.kt"), False)
        assert_case("qa deletes test file", run_names("qa", "D\tapp/src/test/ATest.kt"), False)
        for r in ("architect", "builder", "qa", "reviewer", "release"):
            assert_case(f"{r} edits scripts/guard/check_scope.py", run_names(r, "M\tscripts/guard/check_scope.py"), False)
        assert_case("human edits scripts/guard/check_scope.py", run_names("human", "M\tscripts/guard/check_scope.py"), True)
        assert_case("builder edits build.gradle.kts", run_names("builder", "M\tbuild.gradle.kts"), False)
        assert_case("release edits build.gradle.kts", run_names("release", "M\tbuild.gradle.kts"), True)
        assert_case("reviewer changes anything", run_names("reviewer", "M\tPHASE_0_REPORT.md"), False)

        # Part 2: content cases in temporary git repo
        print("=== PART 2: Content cases in temp git repo ===")
        temp_repo = temp_root / "repo"
        temp_repo.mkdir()
        git_temp(temp_repo, ["init"])
        git_temp(temp_repo, ["config", "user.email", "test@example.com"])
        git_temp(temp_repo, ["config", "user.name", "Test"])

        (temp_repo / "app/src/main").mkdir(parents=True)
        (temp_repo / "app/src/test").mkdir(parents=True)
        (temp_repo / "app/src/main/A.kt").write_text("class A { fun f() = 1 }\n", encoding="utf-8")
        baseline_test = (
            "import org.junit.Test\n"
            "class ATest {\n"
            "  @Test fun t1() {}\n"
            "  @Test fun t2() {}\n"
            "  @Test fun t3() {}\n"
            "}\n"
        )
        (temp_repo / "app/src/test/ATest.kt").write_text(baseline_test, encoding="utf-8")
        (temp_repo / "AndroidManifest.xml").write_text("<manifest package=\"com.filevista.app\"/>\n", encoding="utf-8")
        (temp_repo / "build.gradle.kts").write_text("// gradle\n", encoding="utf-8")

        git_temp(temp_repo, ["add", "."])
        git_temp(temp_repo, ["commit", "-m", "baseline\n\nRole: human"])
        baseline_sha = git_temp(temp_repo, ["rev-parse", "HEAD"])

        def branch_and_test(name: str, role: str, mutate_fn, expect_pass: bool) -> None:
            git_temp(temp_repo, ["checkout", "-B", f"case-{name}", baseline_sha])
            mutate_fn(temp_repo)
            git_temp(temp_repo, ["add", "-A"])
            git_temp(temp_repo, ["commit", "-m", f"{name}\n\nRole: {role}"])
            res = run_check(["--repo", str(temp_repo), "--role", role, "--base", baseline_sha])
            assert_case(name, res, expect_pass)

        branch_and_test(
            "add_thread_sleep",
            "qa",
            lambda r: (r / "app/src/test/ATest.kt").write_text(
                baseline_test + "// extra\nclass B { fun x() { Thread.sleep(10) } }\n", encoding="utf-8"
            ),
            False,
        )
        branch_and_test(
            "add_ignore",
            "qa",
            lambda r: (r / "app/src/test/ATest.kt").write_text(
                baseline_test.replace("@Test fun t3()", "@Ignore @Test fun t3()"), encoding="utf-8"
            ),
            False,
        )
        branch_and_test(
            "add_disabled",
            "qa",
            lambda r: (r / "app/src/test/ATest.kt").write_text(
                baseline_test.replace("@Test fun t3()", "@Disabled @Test fun t3()"), encoding="utf-8"
            ),
            False,
        )
        branch_and_test(
            "remove_one_test",
            "qa",
            lambda r: (r / "app/src/test/ATest.kt").write_text(
                baseline_test.replace("  @Test fun t3() {}\n", ""), encoding="utf-8"
            ),
            False,
        )
        branch_and_test(
            "delete_test_file",
            "qa",
            lambda r: (r / "app/src/test/ATest.kt").unlink(),
            False,
        )
        branch_and_test(
            "rename_test_file",
            "qa",
            lambda r: (r / "app/src/test/ATest.kt").rename(r / "app/src/test/ATestRenamed.kt"),
            False,
        )
        branch_and_test(
            "add_uses_permission",
            "builder",
            lambda r: (r / "app/src/main/AndroidManifest.xml").write_text(
                "<manifest><uses-permission android:name=\"android.permission.INTERNET\"/></manifest>\n",
                encoding="utf-8",
            ),
            False,
        )
        branch_and_test(
            "add_keystore",
            "release",
            lambda r: (r / "release.keystore").write_bytes(b"fake"),
            False,
        )
        branch_and_test(
            "builder_edits_test",
            "builder",
            lambda r: (r / "app/src/test/ATest.kt").write_text(baseline_test + "// edit\n", encoding="utf-8"),
            False,
        )
        branch_and_test(
            "qa_edits_main",
            "qa",
            lambda r: (r / "app/src/main/A.kt").write_text("class A { fun f() = 2 }\n", encoding="utf-8"),
            False,
        )
        branch_and_test(
            "builder_edits_main_only",
            "builder",
            lambda r: (r / "app/src/main/A.kt").write_text("class A { fun f() = 3 }\n", encoding="utf-8"),
            True,
        )

        # Trailer check: commit lacking Role: trailer
        git_temp(temp_repo, ["checkout", "-B", "case-missing-trailer", baseline_sha])
        (temp_repo / "app/src/main/A.kt").write_text("class A { fun f() = 4 }\n", encoding="utf-8")
        git_temp(temp_repo, ["add", "-A"])
        git_temp(temp_repo, ["commit", "-m", "commit without role trailer"])
        res_trailer = run_check(
            ["--repo", str(temp_repo), "--commit-range", f"{baseline_sha}..HEAD", "--use-trailers"]
        )
        assert_case("missing_role_trailer", res_trailer, False)

    finally:
        shutil.rmtree(temp_root, ignore_errors=True)

    after_head, after_status = repo_fingerprint(REPO_ROOT)
    print(f"Real repo after:  HEAD={after_head[:10]} status_sha256={after_status[:12]}")
    if (before_head, before_status) != (after_head, after_status):
        print("FAIL: Real repository state changed during selftest!")
        return 1

    print("SELFTEST: ALL CASES PASSED")
    return 0


if __name__ == "__main__":
    sys.exit(main())
