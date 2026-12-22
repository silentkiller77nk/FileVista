## Task 0.1
- Status: DONE
- Commands run (exact) + output (trimmed to relevant lines)
  - `git status; git log -3`:
    - Branch `main` up to date with `origin/main`; 11 pre-existing modified tracked files (`FileLibraryStore.kt`, `SafFileRepository.kt`, `FileItem.kt`, `FileType.kt`, `FilePreviewRepository.kt`, `FilePreviewRouter.kt`, `FileVistaNavHost.kt`, `FilePreviewScreen.kt`, `FilePreviewViewModel.kt`, `FileLibraryStoreTest.kt`, `FilePreviewRouterTest.kt`) and untracked `_audit/`.
    - Latest commits: `401259fd00dbc3b89ebf88a874a60e8fdb03d64d` (`Build FileVista Android file viewer app`), `88d32ed2aa2f326b9d133a9008c9afc47693c409` (`first commit`), `8020e3418bed8fff0c45b4bf960fb5ca7d794d4c` (`first commit`).
  - `$env:JAVA_HOME = "C:\Users\s0764\AppData\Local\Java\jdk-21"; $env:PATH = "$env:JAVA_HOME\bin;$env:PATH"; cmd /c "java -version 2>&1"; .\gradlew.bat --version`:
    - `openjdk version "21.0.13.1" 2026-11-17 LTS`
    - `Gradle 8.11.1` / `Kotlin: 2.0.20` / `Launcher JVM: 21.0.13.1 (Eclipse Adoptium 21.0.13.1+2-LTS)`
  - `$env:JAVA_HOME = "C:\Users\s0764\AppData\Local\Java\jdk-21"; $env:PATH = "$env:JAVA_HOME\bin;$env:PATH"; .\gradlew.bat testDebugUnitTest`:
    - `BUILD SUCCESSFUL in 31s` (`22 actionable tasks: 22 up-to-date`)
    - From `app\build\test-results\testDebugUnitTest\*.xml`: 12 test classes, 48 tests total, 0 failures, 0 errors, 0 skipped.
  - `$env:JAVA_HOME = "C:\Users\s0764\AppData\Local\Java\jdk-21"; $env:PATH = "$env:JAVA_HOME\bin;$env:PATH"; .\gradlew.bat assembleDebug`:
    - `BUILD SUCCESSFUL in 29s` (`35 actionable tasks: 35 up-to-date`)
  - `Get-Item "app\build\outputs\apk\debug\app-debug.apk" | Select-Object FullName, Length; git status; git diff --stat`:
    - APK: `C:\Users\s0764\Desktop\FileVista\app\build\outputs\apk\debug\app-debug.apk` (`17254448` bytes)
    - `git status` matched initial state; no tracked file changed during Task 0.1.
- Files changed (git diff --stat)
  - No files changed by Task 0.1 (pre-existing working-tree diff only: `11 files changed, 280 insertions(+), 45 deletions(-)`).
- What I did not verify
  - Clean rebuild (`--rerun-tasks` or `clean` before `testDebugUnitTest` / `assembleDebug`); Gradle tasks were `UP-TO-DATE`.
  - Instrumented/Android UI tests (`connectedDebugAndroidTest`) and release builds.
- Problems found
  - None in the build or unit tests. (Note: running JDK 21 from `C:\Users\s0764\AppData\Local\Java\jdk-21` required running outside the terminal sandbox due to `Access is denied` on that path inside the sandbox.)

## Task 0.2
- Status: BLOCKED
- Commands run (exact) + output (trimmed to relevant lines)
  - `Get-ChildItem "C:\Users\s0764\AppData\Local\Android\Sdk" -ErrorAction SilentlyContinue | Select-Object Name; & "C:\Users\s0764\AppData\Local\Android\Sdk\emulator\emulator.exe" -accel-check; & "C:\Users\s0764\AppData\Local\Android\Sdk\platform-tools\adb.exe" devices; & "C:\Users\s0764\AppData\Local\Android\Sdk\platform-tools\adb.exe" shell getprop ro.build.version.sdk`:
    - SDK contents: `.temp`, `build-tools`, `cmdline-tools`, `licenses`, `platform-tools`, `platforms`, `.knownPackages` (no `emulator` or `system-images` directory).
    - `emulator.exe -accel-check`: `The term 'C:\Users\s0764\AppData\Local\Android\Sdk\emulator\emulator.exe' is not recognized as the name of a cmdlet, function, script file, or operable program.`
    - `adb.exe devices`: `List of devices attached` (empty).
    - `adb.exe shell getprop ro.build.version.sdk`: `adb.exe: no devices/emulators found`.
  - `Get-ChildItem "C:\Users\s0764\.android\avd" -ErrorAction SilentlyContinue; systeminfo | Select-String -Pattern "Hyper-V" -Context 0,5; Get-CimInstance Win32_OptionalFeature -Filter "Name='HypervisorPlatform' OR Name='Microsoft-Hyper-V'" -ErrorAction SilentlyContinue | Select-Object Name, InstallState`:
    - `C:\Users\s0764\.android\avd`: none / empty.
    - `Hyper-V Requirements:          A hypervisor has been detected. Features required for Hyper-V will not be displayed.`
    - `HypervisorPlatform` `InstallState : 2` (Disabled).
- Files changed (git diff --stat)
  - No tracked files changed (appended `Task 0.2` to untracked `PHASE_0_REPORT.md`).
- What I did not verify
  - `adb install -r app\build\outputs\apk\debug\app-debug.apk`
  - `adb shell monkey -p com.filevista.app -c android.intent.category.LAUNCHER 1`
  - `adb exec-out screencap -p > baseline_home.png`
  - `adb logcat -d | findstr FATAL`
- Problems found
  - Android Emulator (`Sdk\emulator\emulator.exe`), system images, and AVDs (`C:\Users\s0764\.android\avd`) are not installed on this machine, and no physical Android device is connected (`adb.exe: no devices/emulators found`).
  - Windows Hypervisor Platform (`HypervisorPlatform`) is currently disabled (`InstallState : 2`), though `systeminfo` reports `A hypervisor has been detected. Features required for Hyper-V will not be displayed.`

## Task 0.3
- Status: PARTIAL
- Commands run (exact) + output (trimmed to relevant lines)
  - `python -m venv --system-site-packages "C:\Users\s0764\Desktop\FileVista-testkit-venv"; New-Item -ItemType Directory -Force -Path "C:\Users\s0764\Desktop\FileVista-testkit\bad" | Out-Null; & "C:\Users\s0764\Desktop\FileVista-testkit-venv\Scripts\python.exe" -c "import PIL, fitz; print('OK', PIL.__version__)"`:
    - `OK 13.0.0`
  - `& "C:\Users\s0764\Desktop\FileVista-testkit-venv\Scripts\python.exe" "C:\Users\s0764\.gemini\antigravity\brain\b1fcd105-86e0-4fa2-bb1d-2fb7b500cff3\scratch\generate_testkit.py"`:
    - `Generated 39 test files + TEST_MATRIX.md`
    - `big.png size: 31606841 bytes`
    - `big.txt size: 1048528 bytes`
  - `$files = Get-ChildItem -Path "C:\Users\s0764\Desktop\FileVista-testkit" -Recurse -File; Write-Output "Total files: $($files.Count)"; & "C:\Users\s0764\AppData\Local\Android\Sdk\platform-tools\adb.exe" push "C:\Users\s0764\Desktop\FileVista-testkit" /sdcard/Download/testkit; & "C:\Users\s0764\AppData\Local\Android\Sdk\platform-tools\adb.exe" ls /sdcard/Download/testkit`:
    - `Total files: 40` (30 `sample.<ext>` + 9 `bad/*` + `TEST_MATRIX.md`)
    - `adb: error: failed to get feature set: no devices/emulators found` (for both `adb push` and `adb ls`)
- Files changed (git diff --stat)
  - No tracked repo files changed (created outside repo at `C:\Users\s0764\Desktop\FileVista-testkit` and `C:\Users\s0764\Desktop\FileVista-testkit-venv`; appended `Task 0.3` to untracked `PHASE_0_REPORT.md`).
- What I did not verify
  - Pushing `FileVista-testkit` to `/sdcard/Download/testkit` and listing `/sdcard/Download/testkit` on a live Android emulator/device.
- Problems found
  - `adb push` and `adb ls` failed because no Android emulator or device is connected (`adb: error: failed to get feature set: no devices/emulators found`, same root cause as Task 0.2).
  - All 40 local files were created; no files failed to generate.

## Task 0.1b
- Status: DONE
- Commands run (exact) + output (trimmed to relevant lines)
  - `git checkout -b phase0-baseline; git add -u; git diff --cached --name-only`:
    - `Switched to a new branch 'phase0-baseline'`
    - Staged only the 11 modified tracked files (`FileLibraryStore.kt`, `SafFileRepository.kt`, `FileItem.kt`, `FileType.kt`, `FilePreviewRepository.kt`, `FilePreviewRouter.kt`, `FileVistaNavHost.kt`, `FilePreviewScreen.kt`, `FilePreviewViewModel.kt`, `FileLibraryStoreTest.kt`, `FilePreviewRouterTest.kt`).
  - `git commit -m "WIP: earlier Phase 1 changes (unverified on device)"; git log -2; git status`:
    - `[phase0-baseline f04c618] WIP: earlier Phase 1 changes (unverified on device)` (`11 files changed, 280 insertions(+), 45 deletions(-)`)
    - `git log -2`:
      - `f04c6189fd863511e3d398f117fc8b3c761ebd56` — `WIP: earlier Phase 1 changes (unverified on device)`
      - `401259fd00dbc3b89ebf88a874a60e8fdb03d64d` — `Build FileVista Android file viewer app`
    - `git status`:
      - `On branch phase0-baseline`, untracked files: `PHASE_0_REPORT.md`, `_audit/`, `nothing added to commit but untracked files present`.
- Files changed (git diff --stat)
  - Committed on `phase0-baseline`: `11 files changed, 280 insertions(+), 45 deletions(-)` (working tree has no modified tracked files; `PHASE_0_REPORT.md` and `_audit/` remain untracked).
- What I did not verify
  - Nothing omitted for this task.
- Problems found
  - None.

## Task 0.1c
- Status: DONE
- Commands run (exact) + output (trimmed to relevant lines)
  - `$env:JAVA_HOME = "C:\Users\s0764\AppData\Local\Java\jdk-21"; $env:PATH = "$env:JAVA_HOME\bin;$env:PATH"; .\gradlew.bat testDebugUnitTest --rerun-tasks`:
    - `BUILD SUCCESSFUL in 1m 21s` (`22 actionable tasks: 22 executed`)
  - `$env:JAVA_HOME = "C:\Users\s0764\AppData\Local\Java\jdk-21"; $env:PATH = "$env:JAVA_HOME\bin;$env:PATH"; .\gradlew.bat assembleDebug --rerun-tasks`:
    - `BUILD SUCCESSFUL in 1m 29s` (`35 actionable tasks: 35 executed`)
  - `Get-ChildItem -Path "app\build\test-results\testDebugUnitTest" -Filter "*.xml" | ForEach-Object { ... }; Get-Item "app\build\outputs\apk\debug\app-debug.apk" | Select-Object FullName, Length, LastWriteTime; git status --short`:
    - All 12 test XML files have `LastWriteTime` `2026-12-08 13:51:48`; total `48` tests, `0` failures, `0` errors, `0` skipped.
    - APK: `C:\Users\s0764\Desktop\FileVista\app\build\outputs\apk\debug\app-debug.apk`, `17218791` bytes (`LastWriteTime: 12/8/2026 1:54:06 PM`).
- Files changed (git diff --stat)
  - No tracked files changed (appended `Task 0.1c` to untracked `PHASE_0_REPORT.md`).
- What I did not verify
  - Instrumented/Android UI tests (`connectedDebugAndroidTest`) and release builds.
- Problems found
  - None (note: during `:app:compileDebugKotlin`, Kotlin daemon startup attempt #1 terminated with exit code 0 and restarted cleanly; build and all 48 tests passed).

## Task 0.3b
- Status: DONE
- Commands run (exact) + output (trimmed to relevant lines)
  - `New-Item -ItemType Directory -Force -Path "C:\Users\s0764\Desktop\FileVista-testkit\tools" | Out-Null; Copy-Item -Force "C:\Users\s0764\.gemini\antigravity\brain\b1fcd105-86e0-4fa2-bb1d-2fb7b500cff3\scratch\generate_testkit.py" "C:\Users\s0764\Desktop\FileVista-testkit\tools\generate_testkit.py"; & "C:\Users\s0764\Desktop\FileVista-testkit-venv\Scripts\python.exe" "C:\Users\s0764\.gemini\antigravity\brain\b1fcd105-86e0-4fa2-bb1d-2fb7b500cff3\scratch\add_testkit_03b.py"`:
    - `Total test matrix rows: 46`
    - `bad\encrypted.pdf: 1476 bytes`
    - `bad\huge_pixels.png: 333797 bytes`
    - `names\SAMPLE.PDF: 899 bytes`
    - `names\no_extension: 127 bytes`
    - `names\my.report.final.docx: 1031 bytes`
    - `names\தமிழ்_கோப்பு.txt: 161 bytes`
    - `names\my sample notes.txt: 129 bytes`
  - `$all = Get-ChildItem -Path "C:\Users\s0764\Desktop\FileVista-testkit" -Recurse -File; Write-Output "Total files in testkit: $($all.Count)"; Write-Output "Total bytes: $(($all | Measure-Object -Property Length -Sum).Sum)"; git status --short`:
    - `Total files in testkit: 48` (46 test files + `TEST_MATRIX.md` + `tools\generate_testkit.py`)
    - `Total bytes: 33077002`
    - `git status --short`: only untracked `.kotlin/`, `PHASE_0_REPORT.md`, `_audit/`.
- Files changed (git diff --stat)
  - No tracked repo files changed (all testkit additions are outside the repo in `C:\Users\s0764\Desktop\FileVista-testkit`; appended `Task 0.3b` to untracked `PHASE_0_REPORT.md`).
- What I did not verify
  - Pushing the updated testkit to an Android emulator/device (still no device/emulator attached from Task 0.2/0.3).
- Problems found
  - None.

## Task 0.2b
- Status: DONE
- Commands run (exact) + output (trimmed to relevant lines)
  - `& "C:\Users\s0764\AppData\Local\Android\Sdk\emulator\emulator.exe" -accel-check`:
    - `accel: 0 / WHPX(10.0.26300) is installed and usable. / accel`
  - Booted `Pixel_10` AVD (`android-37.2`), then `& "...\adb.exe" devices; & "...\adb.exe" shell getprop sys.boot_completed; & "...\adb.exe" shell getprop ro.build.version.sdk`:
    - `emulator-5554	device`
    - `sys.boot_completed`: `1`
    - `ro.build.version.sdk`: `37`
  - `& "...\adb.exe" install -r app\build\outputs\apk\debug\app-debug.apk`:
    - `Performing Streamed Install` -> `Success`
  - `& "...\adb.exe" shell monkey -p com.filevista.app -c android.intent.category.LAUNCHER 1`:
    - `** No activities found to run, monkey aborted.` (debug build uses `applicationIdSuffix = ".debug"`, so package is `com.filevista.app.debug`)
  - `& "...\adb.exe" shell monkey -p com.filevista.app.debug -c android.intent.category.LAUNCHER 1`:
    - `Events injected: 1`
  - `cmd /c "C:\Users\s0764\AppData\Local\Android\Sdk\platform-tools\adb.exe exec-out screencap -p > baseline_home.png"; Get-Item baseline_home.png | Select-Object FullName, Length`:
    - `C:\Users\s0764\Desktop\FileVista\baseline_home.png` (`39913` bytes)
  - `cmd /c "C:\Users\s0764\AppData\Local\Android\Sdk\platform-tools\adb.exe logcat -d | findstr FATAL"`:
    - Exited with code 1 (0 `FATAL` lines found).
  - `& "...\adb.exe" push "C:\Users\s0764\Desktop\FileVista-testkit" /sdcard/Download/testkit; & "...\adb.exe" shell ls -R /sdcard/Download/testkit`:
    - `48 files pushed, 0 skipped. 9.8 MB/s (33077002 bytes in 3.229s)`
    - Listed 48 files across `/sdcard/Download/testkit` (31 files), `bad/` (11 files), `names/` (5 files), and `tools/` (1 file).
- Files changed (git diff --stat)
  - No tracked files changed (created untracked `baseline_home.png` in repo root; appended `Task 0.2b` to untracked `PHASE_0_REPORT.md`).
- What I did not verify
  - Visual inspection of `baseline_home.png` or interactive UI flows.
- Problems found
  - `com.filevista.app` has no launcher activity in the debug build because `app/build.gradle.kts` sets `applicationIdSuffix = ".debug"` (`com.filevista.app.debug`).

## Task 2.1
- Status: DONE
- Commands run (exact) + output (trimmed to relevant lines)
  - `$env:JAVA_HOME = "C:\Users\s0764\AppData\Local\Java\jdk-21"; $env:PATH = "$env:JAVA_HOME\bin;$env:PATH"; .\gradlew.bat testDebugUnitTest --rerun-tasks`:
    - `BUILD SUCCESSFUL in 1m 19s` (`22 actionable tasks: 22 executed`)
    - Test XML totals: `Test classes: 13, tests: 51, failures: 0, errors: 0, skipped: 0` (added `MainActivityIntentTest` with 3 tests).
  - `$env:JAVA_HOME = "C:\Users\s0764\AppData\Local\Java\jdk-21"; $env:PATH = "$env:JAVA_HOME\bin;$env:PATH"; .\gradlew.bat assembleDebug --rerun-tasks`:
    - `BUILD SUCCESSFUL in 1m 51s` (`35 actionable tasks: 35 executed`)
  - `& "C:\Users\s0764\AppData\Local\Android\Sdk\platform-tools\adb.exe" install -r app\build\outputs\apk\debug\app-debug.apk`:
    - `Performing Streamed Install` -> `Success`
- Files changed (git diff --stat)
  - `app/src/main/AndroidManifest.xml                   |  9 ++++++++`
  - `app/src/main/java/com/filevista/app/MainActivity.kt    | 27 +++++++++++++++++++++-`
  - `app/src/main/java/com/filevista/app/data/SafFileRepository.kt    |  9 ++++++++`
  - `app/src/main/java/com/filevista/app/ui/navigation/FileVistaNavHost.kt          | 25 +++++++++++++++++++-`
  - `4 files changed, 68 insertions(+), 2 deletions(-)` (plus new untracked unit test `app/src/test/java/com/filevista/app/MainActivityIntentTest.kt`).
- What I did not verify
  - Live `ACTION_VIEW` intent dispatch on the emulator (`adb shell am start -a android.intent.action.VIEW -d content://...`).
- Problems found
  - None.


## P0 PART A v2 - Step 1: Preflight
- Status: PASS
- Commands run (exact) + output:
  - `git branch --show-current`: `phase0-baseline`
  - `git status --short` (saved to `C:\Users\s0764\Desktop\FileVista-backups\p0\preflight.txt`):
    - Modified: `AndroidManifest.xml`, `MainActivity.kt`, `SafFileRepository.kt`, `FilePreviewRouter.kt`, `FileVistaNavHost.kt`, `FilePreviewRouterTest.kt`
    - Untracked: `.kotlin/`, `PHASE_0_REPORT.md`, `ULTRA_PLAN_REPORT.md`, `_audit/`, `MainActivityIntentTest.kt`, `baseline_home.png`
  - `git log -3 --oneline`: `f04c618 WIP: earlier Phase 1 changes (unverified on device)`, `401259f Build FileVista Android file viewer app`, `88d32ed first commit`
  - `git stash list`: (empty)
  - `git config core.hooksPath`: (empty)
- Files changed: None in repo (created `C:\Users\s0764\Desktop\FileVista-backups\p0\preflight.txt`).
- What was NOT verified: Nothing omitted.


## P0 PART A v2 - Step 2: Backups
- Status: PASS
- Commands run (exact) + output:
  - `git bundle create C:\Users\s0764\Desktop\FileVista-backups\p0\p0-before.bundle --all` & `git bundle verify ...`: `C:/Users/s0764/Desktop/FileVista-backups/p0/p0-before.bundle is okay` (17 refs).
  - `git diff --binary HEAD --output=C:\Users\s0764\Desktop\FileVista-backups\p0\p0-tracked.patch`: created.
  - `git ls-files --others --exclude-standard` -> `p0-untracked-list.txt` & `p0-untracked.zip` (9 files).
  - Restore test in `%TEMP%\p0-restore`: `git clone` succeeded, `git apply --check p0-tracked.patch` exited 0, `Untracked list count: 9, Extracted zip file count: 9`. Temp folders deleted.
  - SHA-256 & sizes:
    - `8A6B70972B4498927D2A3DDAB06DE42B397B83CD27524E863DB7B34FFDF5F43C  103424367  p0-before.bundle`
    - `801949E9FC8C4F6F2FD118FCFD75912215463248D8B331D6424537C145922660  10234  p0-tracked.patch`
    - `929B1C70777620F32A557ECFE31B34C10ACAA2BB71BAC74B2D83B8E5F53B9F05  246  p0-untracked-list.txt`
    - `B0E6EFA6FEF7BFEDDB02A6D70F03689F007D9CB9E43CEDD4D9C0538AF03C47C8  112973  p0-untracked.zip`
    - `1EB17EC7716DA1E9E62E9EC3E8FF715A239B4955AEACD8CF37DC80F1C217ECAA  546  preflight.txt`
  - `git tag safe/p0-start`: created at `f04c618`.
- Files changed: None in repo (backups in `C:\Users\s0764\Desktop\FileVista-backups\p0\`, lightweight tag `safe/p0-start`).
- What was NOT verified: Nothing omitted.


## P0 PART A v2 - Step 3: Park WIP on phase/0-setup
- Status: PASS
- Commands run (exact) + output:
  - `git switch -c phase/0-setup`: `Switched to a new branch 'phase/0-setup'`
  - `git add -- <7 allowed files>` & `git diff --cached --stat`: `7 files changed, 164 insertions(+), 3 deletions(-)`
  - `git commit -m "WIP: Tasks 2.1 and 2.3 (unverified on emulator)"`: `[phase/0-setup 34b1299] WIP: Tasks 2.1 and 2.3 (unverified on emulator)`
  - `git bundle create C:\Users\s0764\Desktop\FileVista-backups\p0\p0-after-wip.bundle --all` & `git bundle verify`: `p0-after-wip.bundle is okay` (19 refs).
  - `git log -2 --oneline`: `34b1299 WIP: Tasks 2.1 and 2.3 (unverified on emulator)`, `f04c618 WIP: earlier Phase 1 changes (unverified on device)`.
  - `git status --short`: untracked `.kotlin/`, `PHASE_0_REPORT.md`, `ULTRA_PLAN_REPORT.md`, `_audit/`, `baseline_home.png`.
- Files changed: Committed the 7 allowed Task 2.1/2.3 files to `phase/0-setup` (`34b1299`); created `p0-after-wip.bundle`.
- What was NOT verified: Nothing omitted.


## P0 PART A v2 - Step 4: Guard scripts and hooks
- Status: PASS
- Commands run (exact) + output:
  - Created via `write_file`: `scripts/env.ps1`, `scripts/guard/check_scope.py`, `scripts/guard/verify_report.py`, `scripts/guard/selftest.py`, `.githooks/pre-commit`, `.githooks/commit-msg`, `.githooks/pre-push`.
  - Hooks not activated (`core.hooksPath` unchanged) and files not committed.
- Files changed: 7 new untracked files (`scripts/env.ps1`, `scripts/guard/check_scope.py`, `scripts/guard/verify_report.py`, `scripts/guard/selftest.py`, `.githooks/pre-commit`, `.githooks/commit-msg`, `.githooks/pre-push`).
- What was NOT verified: Runtime behavior (verified in Steps 5 and 6).


## P0 PART A v2 - Step 5: selftest.py
- Status: PASS
- Commands run (exact) + output:
  - `python scripts/guard/selftest.py`:
    - `Real repo before: HEAD=34b12990a3 status_sha256=932968a5dbf4`
    - Part 1 (13 path checks) & Part 2 (12 temp-repo content/trailer checks): all passed.
    - `Real repo after:  HEAD=34b12990a3 status_sha256=932968a5dbf4`
    - `SELFTEST: ALL CASES PASSED`
- Files changed: None.
- What was NOT verified: Nothing omitted.


## P0 PART A v2 - Step 6: verify_report.py self-test
- Status: PASS
- Commands run (exact) + output:
  - Temp-directory self-test (`%TEMP%\vr_test_*`) testing all 10 cases:
    - `wrong_classes` (rc=1), `wrong_tests` (rc=1), `wrong_failures` (rc=1), `wrong_errors` (rc=1), `wrong_skipped` (rc=1), `missing_xml` (rc=1), `generated_at_2h_after` (rc=1), `generated_at_before_xml_gt_60s` (rc=1), `correct_report` (rc=0), `stale_source` (rc=1, `STALE`).
    - `VERIFY_REPORT SELFTEST: ALL 10 CASES PASSED`
- Files changed: None in repo.
- What was NOT verified: Nothing omitted.

## P0 PART A v2 - Step 8: Emulator inventory
- Status: BLOCKED
- Commands run (exact) + output:
  - `. .\scripts\env.ps1; emulator -list-avds`: `Pixel_10`
  - `adb devices`: `List of devices attached` (empty)
- Files changed: None.
- What was NOT verified: API 34 AVD and low-RAM AVD do not exist (missing; human creates them).


## P0 PART A v2 - Step 9: Hash manifest
- Status: PASS
- Commands run (exact) + output:
  - Generated `scripts/guard/guard_manifest.sha256` for the 7 files (`scripts/env.ps1`, `scripts/guard/check_scope.py`, `scripts/guard/verify_report.py`, `scripts/guard/selftest.py`, `.githooks/pre-commit`, `.githooks/commit-msg`, `.githooks/pre-push`).
  - `guard_manifest.sha256` SHA-256: `895f81cbf37c1d0ad68e599bec1c0d684ce418f9f0b1ccb706a9f69a219c3a74`
- Files changed: `scripts/guard/guard_manifest.sha256`.
- What was NOT verified: Human-held hash file not written and `git config core.hooksPath` not set (per Step 9 instructions).

## P0 PART A v2 - Step 7: Baseline test run
- Status: PASS
- Commands run (exact) + output:
  - `. .\scripts\env.ps1; .\gradlew.bat testDebugUnitTest --rerun-tasks`: `BUILD SUCCESSFUL in 1m 30s` (`22 actionable tasks: 22 executed`).
  - `python scripts/guard/verify_report.py --report PHASE_0_REPORT.md --xml-dir app/build/test-results/testDebugUnitTest --src-root app/src` (see output below).
- Files changed: `PHASE_0_REPORT.md`.
- What was NOT verified: Instrumented tests (`app/src/androidTest` does not exist).

TESTS: classes=13 tests=52 failures=0 errors=0 skipped=0 generated_at=2026-12-10T01:51:08Z


## P0 PART B - Hook Activation & Verification
- Status: PASS
- Commands run (exact) + output:
  - Created `C:\Users\s0764\Desktop\FileVista-testkit\human\guard_manifest.sha256.txt` with `895f81cbf37c1d0ad68e599bec1c0d684ce418f9f0b1ccb706a9f69a219c3a74`.
  - Independent hash comparison against `scripts\guard\guard_manifest.sha256`: `Actual` == `Stored` (`895f81cbf37c1d0ad68e599bec1c0d684ce418f9f0b1ccb706a9f69a219c3a74`).
  - `git config core.hooksPath .githooks`: `core.hooksPath = .githooks`.
  - Temp repo hook tests (`%TEMP%\fv_hooks_test_*`):
    - `PASS [pre-commit missing FILEVISTA_ROLE]: rc=1 -> ERROR: FILEVISTA_ROLE is not set. Aborting commit.`
    - `PASS [pre-commit bad human hash]: rc=1 -> ERROR: guard_manifest.sha256 hash mismatch!`
    - `PASS [pre-commit builder edits test]: rc=1 -> VIOLATION: [builder] Path outside role allowlist: app/src/test/ATest.kt`
    - `PASS [pre-commit + commit-msg valid commit]: rc=0, trailer present: 'Role: builder'`
    - `PASS [pre-push fast-forward]: rc=0`
    - `PASS [pre-push non-fast-forward rejected]: rc=1 -> ERROR: Non-fast-forward push to 'refs/heads/main' ... is forbidden.`
    - `PASS [pre-push delete ref rejected]: rc=1 -> ERROR: Deleting remote ref 'refs/heads/main' is forbidden.`
    - `ALL HOOK TESTS PASSED` (temp repos deleted).
  - `python scripts/guard/selftest.py`: `SELFTEST: ALL CASES PASSED` (`Real repo before/after: HEAD=34b12990a3 status_sha256=b74be01cf5c4`).
  - `python scripts/guard/verify_report.py --report PHASE_0_REPORT.md --xml-dir app/build/test-results/testDebugUnitTest --src-root app/src`: `verify_report: PASS (classes=13, tests=52, failures=0, errors=0, skipped=0)`.
- Files changed: `PHASE_0_REPORT.md` (and `C:\Users\s0764\Desktop\FileVista-testkit\human\guard_manifest.sha256.txt` outside repo; `core.hooksPath` set to `.githooks`).
- What was NOT verified: Nothing omitted for P0 Part B.


## P0 - AVD Creation & Boot Verification
- Status: BLOCKED (API 34 AVD missing system image; `LowRam_Test` created but stuck `offline` on boot)
- Commands run (exact) + output:
  - Disk & RAM check: `C:` Free `102.89 GB`; `TotalRAM_GB=7.31, FreeRAM_GB=1.01`.
  - Installed system images (`sdkmanager.bat --list_installed`):
    - `system-images;android-37.0;google_apis_playstore;x86_64`
    - `system-images;android-37.2;google_apis_playstore_ps16k;x86_64`
    - **Blocker (API 34 AVD)**: No `system-images;android-34;*` package is installed.
  - Created `LowRam_Test`: `avdmanager.bat create avd -n "LowRam_Test" -k "system-images;android-37.0;google_apis_playstore;x86_64" -d "small_phone" --force` with `hw.ramSize=1024`, `hw.cpu.ncore=2`, `disk.dataPartition.size=2048M`.
  - `emulator -list-avds`: `LowRam_Test`, `Pixel_10`.
  - Booted `emulator -avd LowRam_Test -no-window -no-audio -no-boot-anim -gpu swiftshader_indirect` and polled for ~150s:
    - `Booted: False`
    - `adb devices`: `emulator-5554	offline`
    - **Blocker (Low-RAM AVD boot)**: Host had only `1.01 GB` free RAM (`7.31 GB` total) and `android-37.0` Play Store image at `1024 MB` RAM remained `offline`.
- Files changed: `PHASE_0_REPORT.md` (plus AVD created outside repo in `C:\Users\s0764\.android\avd\LowRam_Test.avd`).
- What was NOT verified: API 34 AVD creation/boot; `LowRam_Test` online `sys.boot_completed=1` state.


## P0 FIX - Step 1: Memory preflight
- Status: BLOCKED
- Commands run (exact) + output:
  - `Get-CimInstance Win32_OperatingSystem` (`TotalVisibleMemorySize`, `FreePhysicalMemory`):
    - `TotalVisibleMemorySize: 7660032 KB (7.31 GB)`
    - `FreePhysicalMemory: 1834232 KB (1.75 GB)` (< 3 GB threshold)
  - Running `qemu-system*`, `emulator*`, `java`: `None`
  - `adb devices`: `List of devices attached` (empty)
  - Top 10 processes by working set (`WS_MB`): `chrome` (462.4), `ChatGPT Classic` (405.4), `Memory Compression` (287.1), `Antigravity` (258.8), `language_server` (217.1), `Code` (205.9), `explorer` (188.2), `chrome` (153.8), `MsMpEng` (150.6), `claude` (143.8).
- Files changed: `PHASE_0_REPORT.md`.
- What was NOT verified: Steps 2–6 (stopped at Step 1 because `FreePhysicalMemory` is `1.75 GB` < `3 GB`).


## P0 - Hardware-Constrained Deviation Record
- **Authority**: Owner-approved hardware-constrained deviation (`FILEVISTA_ROLE=human`; not an architecture change).
- **Overall Status**: PARTIAL
- **1. Hardware Constraints**:
  - Host machine: 8 GB laptop (`7.31 GB` usable; `TotalVisibleMemorySize: 7660032 KB`), ~`2.2 GB` free RAM with other apps closed (`1.01 GB`–`1.75 GB` observed in prior checks).
  - Safety threshold: The `3 GB` free-RAM safety threshold for booting **new** AVDs remains unchanged.
- **2. Observed Facts**:
  - `Pixel_10` runs on API 37 system images (`system-images;android-37.0;google_apis_playstore;x86_64` and `system-images;android-37.2;google_apis_playstore_ps16k;x86_64`), not API 36. Earlier SDK-level output from Task 0.2b (`adb.exe shell getprop ro.build.version.sdk`) returned `37` on `Pixel_10` (`android-37.2`).
  - No `android-34` system image (`system-images;android-34;*`) is installed.
  - `LowRam_Test` (`android-37.0`, `hw.ramSize=1024`, `hw.cpu.ncore=2`, `disk.dataPartition.size=2048M`) exists, but never completed boot (`emulator-5554	offline`, `Booted: False` after ~150s) and is **NOT accepted**.
- **3. Component Statuses**:
  - API 34 AVD: `BLOCKED` (deferred, owner decision).
  - Low-RAM AVD (`LowRam_Test`) and its tests: `BLOCKED` (deferred to P8).
  - `Pixel_10` AVD: `PARTIAL` (until a measured free-RAM gate is approved).
  - P0 overall: `PARTIAL`.
- **4. Deferred Acceptance Register**:
  - P3 acceptance (API 34 smoke): max `PARTIAL`.
  - Roadmap 14.3 API 26 and API 34 rows: `BLOCKED`.
  - Roadmap 14.4 low-RAM tests: `BLOCKED` until P8.
  - `TEST_SUMMARY` must list each of the above as `BLOCKED` or `MANUAL-REQUIRED`, never `PASS`.
- **5. Open Decision**:
  - Working free-RAM gate for the primary `Pixel_10` AVD, to be set by the owner from measured numbers:
    - Free RAM before `Pixel_10` boot
    - Free RAM after `Pixel_10` boot
    - Peak RAM usage during `.\gradlew.bat testDebugUnitTest`


## P0 - Evidence Reconciliation (Read-Only Live Audit)
- **Overall Status**: PARTIAL

### 1. Claimed Statuses & Evidence Line Numbers in `PHASE_0_REPORT.md`
- **Part A Step 1 (Preflight)**: Claimed `PASS` (L180–L191; commands/output L182–L189).
- **Part A Step 2 (Backups)**: Claimed `PASS` (L194–L209; commands/output L196–L207).
- **Part A Step 3 (Park WIP on `phase/0-setup`)**: Claimed `PASS` (L212–L222; commands/output L214–L220).
- **Part A Step 4 (Guard scripts and hooks)**: Claimed `PASS` (L225–L231; commands/output L227–L229).
- **Part A Step 5 (`selftest.py`)**: Claimed `PASS` (L234–L243; commands/output L236–L241).
- **Part A Step 6 (`verify_report.py` self-test)**: Claimed `PASS` (L246–L253; commands/output L248–L251).
- **Part A Step 7 (Baseline test run)**: Claimed `PASS` (L272–L280; commands/output L274–L276, `TESTS:` line L280).
- **Part A Step 8 (Emulator inventory)**: Claimed `BLOCKED` (L255–L261; commands/output L257–L259).
- **Part A Step 9 (Hash manifest)**: Claimed `PASS` (L264–L270; commands/output L266–L268).
- **Part B (Hook Activation & Verification: hash file, hooks, hook tests)**: Claimed `PASS` (L283–L301; commands/output L285–L299).

### 2. Live Re-Verification Output
- **Git state**:
  - `git branch --show-current`: `phase/0-setup`
  - `git config core.hooksPath`: `.githooks`
  - `git tag -l 'safe/*'`: `safe/p0-start`
  - `git log --oneline safe/p0-start..HEAD`: `34b1299 WIP: Tasks 2.1 and 2.3 (unverified on emulator)`
  - `git status --short`:
    ```text
    ?? .githooks/
    ?? .kotlin/
    ?? AGENTS.md
    ?? PHASE_0_REPORT.md
    ?? ULTRA_PLAN_REPORT.md
    ?? _audit/
    ?? baseline_home.png
    ?? scripts/
    ```
- **Manifest SHA-256 checks (`scripts/guard/guard_manifest.sha256`)**:
  - `scripts/env.ps1`: match (`3ab766d50025e4c6dc4e44a140ce3fe4a4d7400dbb4c366cdee29e76f5a77a3d`)
  - `scripts/guard/check_scope.py`: match (`0c8076bff1fca53c55fd6a10d13dd35cdac6ee32316019451aa069b546d4d01a`)
  - `scripts/guard/verify_report.py`: match (`f3fbcd4266d0ead540e94940f8ed5504edabaf0f224155c5ca2969c616398959`)
  - `scripts/guard/selftest.py`: match (`6a905278d62878a9cdebdf09b2832ce239303a2a1bf50eea63eb9f7dcc857d9d`)
  - `.githooks/pre-commit`: match (`73055334b1efeb41fb156eb94bca952676f66924b4763e33713e67c613fe649d`)
  - `.githooks/commit-msg`: match (`a706e2ffe7e82f47960f51991d5064e5db18544ca191b1c9047811ea215abdba`)
  - `.githooks/pre-push`: match (`70d73605e74c4702d4fb77cab6d574b5cac56159b5c633a164a3de87f7933f17`)
- **Manifest vs human hash (`C:\Users\s0764\Desktop\FileVista-testkit\human\guard_manifest.sha256.txt`)**:
  - `guard_manifest.sha256` actual: `895f81cbf37c1d0ad68e599bec1c0d684ce418f9f0b1ccb706a9f69a219c3a74`
  - Human file content: `895f81cbf37c1d0ad68e599bec1c0d684ce418f9f0b1ccb706a9f69a219c3a74` (`human_match: True`)
- **Bundle verification (`C:\Users\s0764\Desktop\FileVista-backups\p0`)**:
  - `p0-after-wip.bundle`: `is okay` (`19` refs, `sha1`, complete history)
  - `p0-before.bundle`: `is okay` (`17` refs, `sha1`, complete history)
- **`python scripts/guard/selftest.py` (with before/after `HEAD` and `git status --porcelain`)**:
  ```text
  HEAD_BEFORE: 34b12990a3364bb7b714e1bbbae78d75422577ee
  STATUS_BEFORE:
  ?? .githooks/
  ?? .kotlin/
  ?? AGENTS.md
  ?? PHASE_0_REPORT.md
  ?? ULTRA_PLAN_REPORT.md
  ?? _audit/
  ?? baseline_home.png
  ?? scripts/
  Real repo before: HEAD=34b12990a3 status_sha256=b74be01cf5c4
  === PART 1: Path cases (--names-from-file) ===
    PASS (allowed): builder edits app/src/main/A.kt -> check_scope: OK (0 violations)
    PASS (violation caught): builder edits test file -> VIOLATION: [builder] Path outside role allowlist: app/src/test/ATest.kt
    PASS (violation caught): qa edits app/src/main/A.kt -> VIOLATION: [qa] Path outside role allowlist: app/src/main/A.kt
    PASS (violation caught): qa deletes test file -> VIOLATION: [qa] Deleting test file is forbidden: app/src/test/ATest.kt
    PASS (violation caught): architect edits scripts/guard/check_scope.py -> VIOLATION: [architect] Forbidden path: scripts/guard/check_scope.py
    PASS (violation caught): builder edits scripts/guard/check_scope.py -> VIOLATION: [builder] Forbidden path: scripts/guard/check_scope.py
    PASS (violation caught): qa edits scripts/guard/check_scope.py -> VIOLATION: [qa] Forbidden path: scripts/guard/check_scope.py
    PASS (violation caught): reviewer edits scripts/guard/check_scope.py -> VIOLATION: [reviewer] Any file change is forbidden: M scripts/guard/check_scope.py
    PASS (violation caught): release edits scripts/guard/check_scope.py -> VIOLATION: [release] Forbidden path: scripts/guard/check_scope.py
    PASS (allowed): human edits scripts/guard/check_scope.py -> check_scope: OK (0 violations)
    PASS (violation caught): builder edits build.gradle.kts -> VIOLATION: [builder] Gradle/version catalog files may only be changed by release or human: build.gradle.kts
    PASS (allowed): release edits build.gradle.kts -> check_scope: OK (0 violations)
    PASS (violation caught): reviewer changes anything -> VIOLATION: [reviewer] Any file change is forbidden: M PHASE_0_REPORT.md
  === PART 2: Content cases in temp git repo ===
    PASS (violation caught): add_thread_sleep -> VIOLATION: [qa] Forbidden test pattern (Thread\.sleep\b) added in app/src/test/ATest.kt: class B { fun x() { Thread.sleep(10) } }
    PASS (violation caught): add_ignore -> VIOLATION: [qa] Forbidden test pattern (@Ignore\b) added in app/src/test/ATest.kt: @Ignore @Test fun t3() {}
    PASS (violation caught): add_disabled -> VIOLATION: [qa] Forbidden test pattern (@Disabled\b) added in app/src/test/ATest.kt: @Disabled @Test fun t3() {}
    PASS (violation caught): remove_one_test -> VIOLATION: [qa] Net decrease in @Test count in app/src/test/ATest.kt: 3 -> 2
    PASS (violation caught): delete_test_file -> VIOLATION: [qa] Deleting test file is forbidden: app/src/test/ATest.kt
    PASS (violation caught): rename_test_file -> VIOLATION: [qa] Renaming test file is forbidden: app/src/test/ATest.kt -> app/src/test/ATestRenamed.kt
    PASS (violation caught): add_uses_permission -> VIOLATION: [builder] Added <uses-permission without FILEVISTA_APPROVED_PERMISSION=1 in app/src/main/AndroidManifest.xml
    PASS (violation caught): add_keystore -> VIOLATION: [release] Path outside role allowlist: release.keystore
    PASS (violation caught): builder_edits_test -> VIOLATION: [builder] Path outside role allowlist: app/src/test/ATest.kt
    PASS (violation caught): qa_edits_main -> VIOLATION: [qa] Path outside role allowlist: app/src/main/A.kt
    PASS (allowed): builder_edits_main_only -> check_scope: OK (0 violations)
    PASS (violation caught): missing_role_trailer -> VIOLATION: Commit 972e41bf is missing required 'Role:' trailer
  Real repo after:  HEAD=34b12990a3 status_sha256=b74be01cf5c4
  SELFTEST: ALL CASES PASSED
  selftest_rc: 0
  HEAD_AFTER: 34b12990a3364bb7b714e1bbbae78d75422577ee
  STATUS_AFTER:
  ?? .githooks/
  ?? .kotlin/
  ?? AGENTS.md
  ?? PHASE_0_REPORT.md
  ?? ULTRA_PLAN_REPORT.md
  ?? _audit/
  ?? baseline_home.png
  ?? scripts/
  ```
- **`python scripts/guard/verify_report.py --report PHASE_0_REPORT.md --xml-dir app/build/test-results/testDebugUnitTest --src-root app/src`**:
  - `verify_report: PASS (classes=13, tests=52, failures=0, errors=0, skipped=0)` (`rc=0`)

### 3. Reconciled P0 Status Table
| Item | Status | Basis / Verification Notes |
| --- | --- | --- |
| Part A Step 1: Preflight | `PARTIAL` | Historical state on `phase0-baseline` (`f04c618`) and `preflight.txt` were not re-verified live (`p0-before.bundle` confirms `f04c618`). |
| Part A Step 2: Backups | `PARTIAL` | `p0-before.bundle` (17 refs) and `p0-after-wip.bundle` (19 refs) verified via `git bundle verify`; `safe/p0-start` tag exists; `p0-tracked.patch`, `p0-untracked.zip`, and restore test were not re-run. |
| Part A Step 3: Park WIP on `phase/0-setup` | `PASS` | Verified live: branch `phase/0-setup`, commit `34b1299` above `safe/p0-start`, `p0-after-wip.bundle` valid. |
| Part A Step 4: Guard scripts & hooks | `PASS` | Verified live: all 7 files exist and match `guard_manifest.sha256`. |
| Part A Step 5: `selftest.py` | `PASS` | Re-run live (`SELFTEST: ALL CASES PASSED`, `rc=0`); `HEAD` and `git status --porcelain` unchanged. |
| Part A Step 6: `verify_report.py` self-test | `PARTIAL` | Ad-hoc 10-case `%TEMP%\vr_test_*` run was in deleted temp dirs and is not a saved test script; cannot be re-verified live. |
| Part A Step 7: Baseline test run | `PASS` | Verified live via `verify_report.py` (`classes=13, tests=52, failures=0, errors=0, skipped=0`, `rc=0`) against existing XMLs and `app/src` timestamps (Gradle itself not re-run). |
| Part A Step 8: Emulator inventory | `BLOCKED` | API 34 AVD and low-RAM AVD missing at inventory; `Pixel_10` is API 37. |
| Part A Step 9: Hash manifest | `PASS` | Verified live: all 7 manifest file hashes match and `guard_manifest.sha256` matches `human\guard_manifest.sha256.txt`. |
| Part B: Hook activation & verification | `PARTIAL` | `core.hooksPath=.githooks`, human hash file, `selftest.py`, and `verify_report.py` verified live; `%TEMP%\fv_hooks_test_*` temp-repo hook tests were deleted and not re-run. |
| AVDs: `Pixel_10` | `PARTIAL` | Exists on API 37 (`ro.build.version.sdk=37` in Task 0.2b), not API 36; not booted here; free-RAM gate open. |
| AVDs: API 34 AVD | `BLOCKED` | No `android-34` system image installed; deferred per owner decision. |
| AVDs: `LowRam_Test` AVD | `BLOCKED` | Exists (`android-37.0`, `1024 MB`, `2` cores) but never completed boot; not accepted; deferred to P8. |
| Baseline tests (`testDebugUnitTest`) | `PASS` | Verified live via `verify_report.py` (`classes=13, tests=52, failures=0, errors=0, skipped=0`); `app/src/androidTest` does not exist. |
| **P0 Overall** | `PARTIAL` | Guardrails/unit-test baseline verified; emulator/AVD targets `BLOCKED`/`PARTIAL` per deviation record; ephemeral temp tests not re-run. |

### 4. Discrepancies Found
1. **Ephemeral temp-directory tests**: Step 6 (`%TEMP%\vr_test_*`) and Part B (`%TEMP%\fv_hooks_test_*`) ran in temporary directories that were deleted, so those test cases cannot be re-verified from persisted artifacts.
2. **Non-bundle Step 1/2 artifacts**: `preflight.txt`, `p0-tracked.patch`, `p0-untracked-list.txt`, `p0-untracked.zip`, and the `%TEMP%\p0-restore` check were not re-verified in this session.
3. **Report section ordering**: In `PHASE_0_REPORT.md`, Step 8 (L255–L261) and Step 9 (L264–L270) appear before Step 7 (L272–L280).
4. **Untracked `AGENTS.md`**: Live `git status --short` includes `?? AGENTS.md`, which was not present in the Step 1/3/4/9 untracked lists (added after those steps).
5. **`selftest.py` `status_sha256` change**: Step 5 recorded `status_sha256=932968a5dbf4`, whereas Part B and live execution record `status_sha256=b74be01cf5c4` due to untracked files added between Step 5 and Part B.
6. **AVD/SDK target mismatch**: `Pixel_10` runs API 37 (`37`) rather than API 36, no `android-34` image is installed, and `LowRam_Test` failed to complete boot (documented in Deviation Record).

---

## P0 Closure Audit (Architect, Read-Only Verification)

- **Role (`FILEVISTA_ROLE`)**: `architect`
- **Timestamp**: `2026-12-11T05:32:06+05:30`
- **Commit**: `8874824` (`88748240a0d7ac24e9570c8aa64df76997af1c79`)
- **Branch**: `phase/0-setup`

### 1. Live Git & Remote Checks
- `git branch --show-current` -> `phase/0-setup` (`PASS`)
- `git rev-parse --short HEAD` -> `8874824` (`PASS`)
- `git tag -l 'safe/*'` -> `safe/p0-start` (`PASS`)
- `git config core.hooksPath` -> `.githooks` (`PASS`)
- `git status --short`:
  ```text
  ?? .kotlin/
  ?? PHASE_0_REPORT.md
  ?? ULTRA_PLAN_REPORT.md
  ?? _audit/
  ?? baseline_home.png
  ```
- `git diff --cached --name-only` -> *(empty)* (`PASS`)
- `git log --oneline safe/p0-start..HEAD`:
  ```text
  8874824 P0: guard scripts, hooks and rules
  34b1299 WIP: Tasks 2.1 and 2.3 (unverified on emulator)
  ```
- `git remote -v`:
  ```text
  origin	https://github.com/silentkiller77nk/FileVista.git (fetch)
  origin	https://github.com/silentkiller77nk/FileVista.git (push)
  ```
  - **IMPLEMENTATION DECISION REQUIRED**: Live `origin` is `https://github.com/silentkiller77nk/FileVista.git`, which differs from `https://github.com/silentkiller77nk/File-Vista.git` (no remote was modified).

### 2. Guard Integrity, Selftest, and Report Verification
- **Manifest SHA-256 vs `C:/Users/s0764/Desktop/FileVista-testkit/human/guard_manifest.sha256.txt`**:
  - `scripts/guard/guard_manifest.sha256`: `895f81cbf37c1d0ad68e599bec1c0d684ce418f9f0b1ccb706a9f69a219c3a74` (`MATCH`)
- **Guarded files vs `scripts/guard/guard_manifest.sha256`** (`PASS`, 7/7 match):
  - `scripts/env.ps1`: `3ab766d50025e4c6dc4e44a140ce3fe4a4d7400dbb4c366cdee29e76f5a77a3d`
  - `scripts/guard/check_scope.py`: `0c8076bff1fca53c55fd6a10d13dd35cdac6ee32316019451aa069b546d4d01a`
  - `scripts/guard/verify_report.py`: `f3fbcd4266d0ead540e94940f8ed5504edabaf0f224155c5ca2969c616398959`
  - `scripts/guard/selftest.py`: `6a905278d62878a9cdebdf09b2832ce239303a2a1bf50eea63eb9f7dcc857d9d`
  - `.githooks/pre-commit`: `73055334b1efeb41fb156eb94bca952676f66924b4763e33713e67c613fe649d`
  - `.githooks/commit-msg`: `a706e2ffe7e82f47960f51991d5064e5db18544ca191b1c9047811ea215abdba`
  - `.githooks/pre-push`: `70d73605e74c4702d4fb77cab6d574b5cac56159b5c633a164a3de87f7933f17`
- **`python scripts/guard/selftest.py`** (`PASS`, `rc=0`):
  - `SELFTEST: ALL CASES PASSED`
  - `git rev-parse HEAD` identical before and after: `88748240a0d7ac24e9570c8aa64df76997af1c79`
  - `git status --porcelain` identical before and after (`HEAD=88748240a0 status_sha256=9f6aa59647c1`)
- **`python scripts/guard/verify_report.py --report PHASE_0_REPORT.md --xml-dir app/build/test-results/testDebugUnitTest --src-root app/src`** (`PASS`, `rc=0`):
  - `verify_report: PASS (classes=13, tests=52, failures=0, errors=0, skipped=0)` (Gradle not re-run; XMLs fresh).

### 3. Backup Bundle Verification
- **`git bundle verify C:/Users/s0764/Desktop/FileVista-backups/p0/p0-after-guard.bundle`** (`PASS`, `rc=0`):
  - `C:/Users/s0764/Desktop/FileVista-backups/p0/p0-after-guard.bundle is okay` (`The bundle contains these 19 refs`, `The bundle records a complete history.`).

### 4. Reviewer & RAM Gate Status
- **Reviewer verification: PENDING** (`rg -n -i "reviewer|approve|verdict" PHASE_0_REPORT.md` found no independent Reviewer verdict for P0).
- **RAM gate: PENDING** (`C:/Users/s0764/Desktop/FileVista-testkit/human/ram-gate.txt` is missing; no emulator started).

### 5. P0 Closure Table
| Item | Status | Evidence (`2026-12-11T05:32:06+05:30`, HEAD `8874824`) |
| --- | --- | --- |
| Guard scripts and hooks | `PASS` | All 7 files match `scripts/guard/guard_manifest.sha256`; manifest SHA-256 `895f81cbf37c1d0ad68e599bec1c0d684ce418f9f0b1ccb706a9f69a219c3a74` matches `human/guard_manifest.sha256.txt`; `core.hooksPath=.githooks`; `python scripts/guard/selftest.py` -> `SELFTEST: ALL CASES PASSED` (`rc=0`). |
| Backups | `PASS` | `git bundle verify C:/Users/s0764/Desktop/FileVista-backups/p0/p0-after-guard.bundle` -> `is okay` (19 refs, `rc=0`); `safe/p0-start` tag present. |
| Baseline unit tests | `PASS` | `python scripts/guard/verify_report.py --report PHASE_0_REPORT.md --xml-dir app/build/test-results/testDebugUnitTest --src-root app/src` -> `verify_report: PASS (classes=13, tests=52, failures=0, errors=0, skipped=0)` (`rc=0`). |
| Reviewer | `MANUAL-REQUIRED` | Reviewer verification: PENDING (no independent Reviewer verdict for P0 recorded in `PHASE_0_REPORT.md`). |
| Pixel_10 AVD (API 37) | `PARTIAL` | Exists on API 37 per earlier P0 record; not booted in this audit; free-RAM gate open. |
| API 34 AVD | `BLOCKED` | Owner-approved deviation; no `android-34` system image installed. |
| Low-RAM AVD | `BLOCKED` | Owner-approved deviation; `LowRam_Test` failed to complete boot and is deferred to P8. |
| RAM gate | `MANUAL-REQUIRED` | RAM gate: PENDING (`C:/Users/s0764/Desktop/FileVista-testkit/human/ram-gate.txt` missing; emulator not started). |
| **P0 Overall** | **`PARTIAL`** | Guardrails, backup bundle, and unit-test baseline verified `PASS`; Reviewer and RAM gate `MANUAL-REQUIRED`; API 34 and Low-RAM AVDs `BLOCKED` (owner-approved deviation); `Pixel_10` `PARTIAL`. |

### 6. Human Exit Conditions to Close P0
Before tagging `gate/P0-accepted`, the human must complete:
1. **(a) Reviewer `APPROVE`**: Obtain an independent Reviewer verdict (`APPROVE`) for P0.
2. **(b) RAM gate decision**: Decide on the RAM gate (`C:/Users/s0764/Desktop/FileVista-testkit/human/ram-gate.txt`).
3. **(c) Written acceptance of deferred items**: Record written acceptance of the deferred items (API 34 AVD, Low-RAM AVD deferred to P8, and `Pixel_10` API 37 target), and resolve the `origin` remote URL discrepancy (`FileVista.git` vs `File-Vista.git`).
4. **Tag**: Once (a), (b), and (c) are satisfied, the human tags `gate/P0-accepted`.

---

## P0 Closure Update: Owner Deferral Acceptance & Independent Reviewer Verdict

- **Timestamp**: `2026-12-11T05:43:31+05:30`
- **Branch / Commit**: `phase/0-setup` / `8874824` (`88748240a0d7ac24e9570c8aa64df76997af1c79`)

### 1. Owner-Approved Temporary Deferrals (to P8)
The project owner explicitly approved deferring the following 4 items to P8. All four remain `BLOCKED`/`DEFERRED` (or `PARTIAL` for `Pixel_10`) and are **never** marked `PASS`:
1. **RAM Gate measurement** — `BLOCKED` / `DEFERRED` to P8 (`C:/Users/s0764/Desktop/FileVista-testkit/human/ram-gate.txt` not present; no emulator started).
2. **`Pixel_10` emulator verification** — `PARTIAL` / `DEFERRED` to P8 (API 37 AVD; not booted).
3. **API 34 emulator verification** — `BLOCKED` / `DEFERRED` to P8 (no `android-34` system image installed).
4. **Low-RAM emulator verification** — `BLOCKED` / `DEFERRED` to P8 (`LowRam_Test` failed to complete boot).

### 2. Git Remote Decision
- **Decision**: Resolved to the owner-specified repository `https://github.com/silentkiller77nk/File-Vista.git`.
- **Current local config**: `git remote -v` still points `origin` to `https://github.com/silentkiller77nk/FileVista.git` (not modified without explicit approval to run `git remote set-url`).

### 3. Re-Run of Safe P0 Verification Checks (`2026-12-11T05:43:00+05:30`, HEAD `8874824`)
- **Git state**: `phase/0-setup`, HEAD `88748240a0d7ac24e9570c8aa64df76997af1c79`, `safe/p0-start` present, `gate/*` empty, `core.hooksPath=.githooks`, `git status --short` unchanged (`.kotlin/`, `PHASE_0_REPORT.md`, `ULTRA_PLAN_REPORT.md`, `_audit/`, `baseline_home.png`), `git log --oneline safe/p0-start..HEAD` shows `8874824` and `34b1299`.
- **Guard manifest & hashes**: `scripts/guard/guard_manifest.sha256` (`895f81cbf37c1d0ad68e599bec1c0d684ce418f9f0b1ccb706a9f69a219c3a74`) matches `C:/Users/s0764/Desktop/FileVista-testkit/human/guard_manifest.sha256.txt`; all 7 guarded files match (`PASS`).
- **`python scripts/guard/selftest.py`**: `SELFTEST: ALL CASES PASSED` (`rc=0`), `HEAD` and `status_sha256=9f6aa59647c1` identical before and after (`PASS`).
- **`python scripts/guard/verify_report.py --report PHASE_0_REPORT.md --xml-dir app/build/test-results/testDebugUnitTest --src-root app/src`**: `verify_report: PASS (classes=13, tests=52, failures=0, errors=0, skipped=0)` (`rc=0`) (`PASS`).
- **`git bundle verify C:/Users/s0764/Desktop/FileVista-backups/p0/p0-after-guard.bundle`**: `is okay` (19 refs, `rc=0`) (`PASS`).

### 4. Independent Reviewer Verdict (`FILEVISTA_ROLE=reviewer`, Read-Only Session `60e1e527-420a-4287-a204-227dd302c93b`)
- **Verdict**: **`APPROVE`** (`2026-12-11T05:43:31+05:30`, HEAD `8874824`, zero file edits, zero git writes, no emulator started).
- **Per-Item Reviewer Summary**:
  - Guard manifest & 7/7 hashes, `selftest.py`, `verify_report.py` (13 classes, 52 tests, 0 failures/errors/skipped), `p0-after-guard.bundle`, `check_scope.py --role human` (0 violations), and `safe/p0-start..HEAD` code/test/offline integrity: **`PASS`**.
  - `check_scope.py --use-trailers`: **`PARTIAL`** (`34b12990` pre-dates hook/trailer enforcement; `8874824` has `Role: human`).
  - RAM Gate, API 34 AVD, Low-RAM AVD: **`BLOCKED`** (owner-approved deferral to P8).
  - `Pixel_10` AVD: **`PARTIAL`** (owner-approved deferral to P8).
  - `origin` remote URL update (`FileVista.git` -> `File-Vista.git`): **`MANUAL-REQUIRED`** (owner decision recorded; remote not yet altered).

### 5. P0 Exit Conditions Status
- **(a) Independent Reviewer `APPROVE`**: Satisfied (`APPROVE`).
- **(b) RAM gate decision**: Satisfied (owner-approved deferral to P8).
- **(c) Written acceptance of deferred items & remote decision**: Satisfied (recorded above).
- **Final Human Gate**: Awaiting final human approval before creating tag `gate/P0-accepted` (tag NOT created).

---

## P0 Final Closure

- **Role**: `architect`
- **Timestamp**: `2026-12-11T05:49:06+05:30`
- **Branch**: `phase/0-setup`
- **HEAD Commit**: `88748240a0d7ac24e9570c8aa64df76997af1c79` (`8874824`)
- **`git status --porcelain`**:
  ```text
  ?? .kotlin/
  ?? PHASE_0_REPORT.md
  ?? ULTRA_PLAN_REPORT.md
  ?? _audit/
  ?? baseline_home.png
  ```

### 1. Verified PASS Items (Exact Commands & Outputs)
- **Commit history & hooks path**:
  - `git log --oneline safe/p0-start..HEAD` -> `8874824 P0: guard scripts, hooks and rules`, `34b1299 WIP: Tasks 2.1 and 2.3 (unverified on emulator)`
  - `git config core.hooksPath` -> `.githooks`
  - `git tag -l 'gate/*'` -> *(empty; `gate/P0-accepted` not created)*
- **Role & scope check**:
  - `python scripts/guard/check_scope.py --role human --commit-range safe/p0-start..HEAD` -> `check_scope: OK (0 violations)` (`rc=0`)
- **Guard manifest integrity**:
  - `scripts/guard/guard_manifest.sha256` (`895f81cbf37c1d0ad68e599bec1c0d684ce418f9f0b1ccb706a9f69a219c3a74`) == `C:/Users/s0764/Desktop/FileVista-testkit/human/guard_manifest.sha256.txt` (`manifest_match=True`)
  - All 7 guarded files (`scripts/env.ps1`, `scripts/guard/check_scope.py`, `scripts/guard/verify_report.py`, `scripts/guard/selftest.py`, `.githooks/pre-commit`, `.githooks/commit-msg`, `.githooks/pre-push`): `match=True`
- **Guard selftest**:
  - `python scripts/guard/selftest.py` -> `SELFTEST: ALL CASES PASSED` (`rc=0`), `Real repo before/after: HEAD=88748240a0 status_sha256=9f6aa59647c1`
- **Report & unit-test verification** (Gradle not re-run; XMLs valid and unchanged):
  - `python scripts/guard/verify_report.py --report PHASE_0_REPORT.md --xml-dir app/build/test-results/testDebugUnitTest --src-root app/src` -> `verify_report: PASS (classes=13, tests=52, failures=0, errors=0, skipped=0)` (`rc=0`)
- **Backup bundle verification**:
  - `git bundle verify C:/Users/s0764/Desktop/FileVista-backups/p0/p0-after-guard.bundle` -> `C:/Users/s0764/Desktop/FileVista-backups/p0/p0-after-guard.bundle is okay` (19 refs, `rc=0`)

### 2. Deferred Items & Owner-Approved Limitations (Until P8; Never `PASS`)
1. **RAM Gate measurement** — `BLOCKED` / `DEFERRED` to P8.
2. **`Pixel_10` emulator verification** — `PARTIAL` / `DEFERRED` to P8 (API 37 AVD; not booted).
3. **API 34 emulator verification** — `BLOCKED` / `DEFERRED` to P8 (no `android-34` system image installed).
4. **Low-RAM emulator verification** — `BLOCKED` / `DEFERRED` to P8 (`LowRam_Test` failed to complete boot).

### 3. Independent Reviewer Verdict
- **Verdict**: **`APPROVE`** (`2026-12-11T05:43:31+05:30`, HEAD `8874824`, read-only session `60e1e527-420a-4287-a204-227dd302c93b`; zero file edits, zero git writes, no emulator started).

### 4. Git Remote Mismatch
- **Current `origin`**: `https://github.com/silentkiller77nk/FileVista.git`
- **Owner-provided repository**: `https://github.com/silentkiller77nk/File-Vista.git`
- **Status**: `MANUAL-REQUIRED` — remote was **not** modified; awaiting explicit owner approval to update `origin`.

### 5. Remaining Blockers & Acceptance Gate
- All P0 exit conditions (Reviewer `APPROVE`, RAM gate decision, written deferral acceptance) are satisfied, with P8 deferrals and the `origin` remote decision explicitly documented.
- **P0 Acceptance Gate**: **READY FOR HUMAN ACCEPTANCE** — awaiting explicit human approval before creating `gate/P0-accepted` (and before updating `origin` if desired).

---

## P0 Owner-Approved Final Acceptance

- **Role**: `architect` (tag creation authorized and executed under `FILEVISTA_ROLE=human`)
- **Timestamp**: `2026-12-11T05:54:53+05:30`
- **Branch**: `phase/0-setup`
- **HEAD Commit**: `88748240a0d7ac24e9570c8aa64df76997af1c79` (`8874824`)

### 1. Completed P0 Requirements & Automated Verification Results
- **Scope validation**: `python scripts/guard/check_scope.py --role human --commit-range safe/p0-start..HEAD` -> `check_scope: OK (0 violations)` (`rc=0`).
- **Guard manifest integrity**: `scripts/guard/guard_manifest.sha256` (`895f81cbf37c1d0ad68e599bec1c0d684ce418f9f0b1ccb706a9f69a219c3a74`) matches `C:/Users/s0764/Desktop/FileVista-testkit/human/guard_manifest.sha256.txt` (`manifest_match=True`); all 7 guarded files (`scripts/env.ps1`, `scripts/guard/check_scope.py`, `scripts/guard/verify_report.py`, `scripts/guard/selftest.py`, `.githooks/pre-commit`, `.githooks/commit-msg`, `.githooks/pre-push`) `match=True`.
- **Git hooks & config**: `git config core.hooksPath` -> `.githooks`.
- **Guard selftest**: `python scripts/guard/selftest.py` -> `SELFTEST: ALL CASES PASSED` (`rc=0`), `Real repo before/after: HEAD=88748240a0 status_sha256=9f6aa59647c1`.
- **Baseline test & report verification**: `python scripts/guard/verify_report.py --report PHASE_0_REPORT.md --xml-dir app/build/test-results/testDebugUnitTest --src-root app/src` -> `verify_report: PASS (classes=13, tests=52, failures=0, errors=0, skipped=0)` (`rc=0`).
- **Backup bundle verification**: `git bundle verify C:/Users/s0764/Desktop/FileVista-backups/p0/p0-after-guard.bundle` -> `C:/Users/s0764/Desktop/FileVista-backups/p0/p0-after-guard.bundle is okay` (19 refs, `rc=0`).

### 2. Independent Reviewer `APPROVE` Evidence
- **Verdict**: **`APPROVE`** (`2026-12-11T05:43:31+05:30`, HEAD `88748240a0d7ac24e9570c8aa64df76997af1c79`, read-only session `60e1e527-420a-4287-a204-227dd302c93b`; zero file edits, zero git writes, no emulator started).
- HEAD remains `88748240a0d7ac24e9570c8aa64df76997af1c79` with zero tracked changes since the Reviewer verdict.

### 3. Owner-Approved Emulator & RAM Deferrals (`OWNER-APPROVED DEFERRED`)
Due to host hardware constraints (Ryzen 3 7320U, 8 GB RAM), the owner formally deferred the following four items (never marked `PASS`):
1. **RAM Gate measurement** — `OWNER-APPROVED DEFERRED`
2. **`Pixel_10` Emulator verification** — `OWNER-APPROVED DEFERRED`
3. **API 34 Emulator verification** — `OWNER-APPROVED DEFERRED`
4. **Low-RAM Emulator verification** — `OWNER-APPROVED DEFERRED`

### 4. Git Remote Correction
- **Before**: `origin https://github.com/silentkiller77nk/FileVista.git`
- **Command**: `git remote set-url origin https://github.com/silentkiller77nk/File-Vista.git`
- **After (`git remote -v`)**:
  ```text
  origin	https://github.com/silentkiller77nk/File-Vista.git (fetch)
  origin	https://github.com/silentkiller77nk/File-Vista.git (push)
  ```
- Nothing pushed; all branches, commits, and tags preserved.

### 5. Final P0 Acceptance Decision
- All required P0 conditions, Reviewer `APPROVE`, owner-approved deferrals, remote correction, and working-tree/HEAD checks (`88748240a0d7ac24e9570c8aa64df76997af1c79`) verified.
- **Decision**: **P0 COMPLETE — ACCEPTED** (`gate/P0-accepted` authorized on `88748240a0d7ac24e9570c8aa64df76997af1c79`).

---

## P1 AUDIT FINDINGS

### 1. Audit Scope & Metadata
- **Role**: `architect` (`FILEVISTA_ROLE=architect`), strictly read-only except appending this section.
- **Timestamp**: `2026-12-11T06:00:09+05:30`
- **Branch / HEAD**: `phase/0-setup` / `88748240a0d7ac24e9570c8aa64df76997af1c79`
- **P0 Gate**: `git tag -l 'gate/P0-accepted'` -> `gate/P0-accepted`; `git merge-base --is-ancestor gate/P0-accepted HEAD` -> `rc=0`.
- **Baseline `PHASE_0_REPORT.md` SHA-256**: `4943EE8414D62794A3EEDF3E99B211F025B4106F8AC390C5D6FBB400B9899DF4`
- **Baseline `git status --porcelain`**: `?? .kotlin/`, `?? PHASE_0_REPORT.md`, `?? ULTRA_PLAN_REPORT.md`, `?? _audit/`, `?? baseline_home.png`.

### 2. Project & Test Inventory Summary
- **Production files (`app/src/main`)**: 42 Kotlin files (`MainActivity.kt` 1,785 B; `data/` 16 files totaling ~87 KB; `ui/` 25 files totaling ~165 KB), `AndroidManifest.xml` (1,453 B), 7 resource XML files (`res/`).
- **Gradle / Config**: `build.gradle.kts` (170 B), `app/build.gradle.kts` (2,274 B), `settings.gradle.kts` (534 B), `gradle.properties` (240 B), `local.properties` (57 B), `gradle/libs.versions.toml` (2,666 B), `gradle/wrapper/gradle-wrapper.properties` (260 B), `app/proguard-rules.pro` (28 B).
- **Unit tests (`app/src/test`, 13 files, 52 `@Test` methods)**: `MainActivityIntentTest` (3), `FileLibraryStoreTest` (7), `EditorTextStateTest` (3), `TextEditorCodecTest` (3), `FileBrowserQueryTest` (3), `BoundedInputReaderTest` (2), `DocxParserTest` (6), `OoxmlEdgeCasesTest` (5), `PptxParserTest` (4), `XlsxParserTest` (4), `ScreenNavigationTest` (1), `CsvParserTest` (4), `FilePreviewRouterTest` (7).
- **Instrumented tests (`app/src/androidTest`)**: **0 files** (directory does not exist).
- **Untested classes/features**: `SafFileRepository`, `TextEditorRepository`, `FilePreviewRepository` (PDF/Image/SVG/HTML/JSON/XML/Code), `FilePreviewViewModel`, `TextEditorViewModel`, and all Compose UI screens/components (`HomeScreen`, `FileBrowserScreen`, `FilePreviewScreen`, `TextEditorScreen`, `FavoritesScreen`, `ProfileScreen`, `FileVistaNavHost`, `ZoomableBitmap`, `TextFilePreview`, `CsvTablePreview`, `XlsxPreview`, `DocxPreview`, `PptxPreview`).

### 3. Thirty-Extension Feature Map & Inconsistencies
Extension/MIME registries exist in 4 places: `FileType.kt:25-119`, `FilePreviewRouter.kt:22-68`, `EditorTextState.kt:33-55`, and `FileVistaNavHost.kt:429-433` (`SUPPORTED_MIME_TYPES` derived from `FileType.entries`).

| Extensions (30 + aliases) | `FileType.kt` Type / MIME | `FilePreviewRouter.kt` | Editability (`FileType` vs `TextEditorValidation`) | Unit Tests |
| --- | --- | --- | --- | --- |
| `pdf` | `PDF` / `application/pdf` | `PDF` | `false` / `UNSUPPORTED_TYPE` | Router only (PDF render `NOT-RUN`) |
| `docx` | `DOCX` / `...wordprocessingml.document` | `DOCX` | `false` / `UNSUPPORTED_TYPE` | `DocxParserTest` (6), `OoxmlEdgeCasesTest` |
| `doc`, `rtf`, `xls` | `DOC`, `RTF`, `XLS` | **`UNSUPPORTED`** | `false` / `UNSUPPORTED_TYPE` | None (in `FileType` & picker, no preview) |
| `pptx` | `PPTX` / `...presentationml.presentation` | `PPTX` | `false` / `UNSUPPORTED_TYPE` | `PptxParserTest` (4), `OoxmlEdgeCasesTest` |
| `xlsx` | `XLSX` / `...spreadsheetml.sheet` | `XLSX` | `false` / `UNSUPPORTED_TYPE` | `XlsxParserTest` (4), `OoxmlEdgeCasesTest` |
| `txt` | `TXT` / `text/plain` | `TEXT` | `true` / `VALID` | `EditorTextStateTest`, `TextEditorCodecTest` |
| `text` (alias) | `TXT` (`fromExtension:87`) | `TEXT` | **`true` vs `UNSUPPORTED_TYPE`** | Router only |
| `md` | `MD` / `text/markdown` | `MARKDOWN` | `true` / `VALID` | `EditorTextStateTest`, Router |
| `markdown` (alias) | `MD` (`fromExtension:86`) | `MARKDOWN` | **`true` vs `UNSUPPORTED_TYPE`** | Router only |
| `csv` | `CSV` / `text/csv` | `CSV` | `false` / `UNSUPPORTED_TYPE` | `CsvParserTest` (4) |
| `json` | `JSON` / `application/json` | `JSON` | `false` / `UNSUPPORTED_TYPE` | Router only |
| `xml` | `XML` / `application/xml` | `XML` | `false` / `UNSUPPORTED_TYPE` | Router only |
| `html`, `htm` | `HTML` / `text/html` | `HTML` | `false` / `UNSUPPORTED_TYPE` | Router only (`Html.fromHtml` `NOT-RUN`) |
| `css`, `log`, `sql`, `kt`, `java`, `py`, `pyw`, `js`, `ts`, `cpp`, `c`, `h`, `hpp`, `cs` | Respective `CODE` types (`pyw->PYTHON`, `c/h/hpp->CPP`) | `CODE` (`FilePreviewRouter.kt:43`) | `false` / `UNSUPPORTED_TYPE` | Router only |
| `png`, `jpg`, `jpeg`, `webp`, `gif`, `bmp` | Respective `IMAGE` types | `IMAGE` | `false` / `UNSUPPORTED_TYPE` | Router only (`BitmapFactory`/`Exif` `NOT-RUN`) |
| `svg` | `SVG` / `image/svg+xml` | `SVG` | `false` / `UNSUPPORTED_TYPE` | Router only (`androidsvg` `NOT-RUN`) |

**Inconsistencies**:
1. `DOC`, `RTF`, `XLS` are in `FileType` (`FileType.kt:36,38,47`) and `SUPPORTED_MIME_TYPES` (`FileVistaNavHost.kt:429-433`), so the picker accepts them, but `FilePreviewRouter.kt` returns `UNSUPPORTED`.
2. `.markdown` and `.text` resolve to `FileType.MD`/`TXT` (`canEdit = true`, `FilePreviewScreen.kt:106` shows `Edit`), but `TextEditorValidation` (`EditorTextState.kt:37-40, 48-54`) rejects everything except `.txt` and `.md`.
3. `AndroidManifest.xml:30` declares `<data android:mimeType="video/mp2t" />` (likely for `.ts` collision) even though `FileType.TYPESCRIPT` uses `application/typescript` and video is excluded.

### 4. Suspected Implementation Checks (A–P)
- **A. Text Editor Save (`TextEditorRepository.kt:36-44`)**: Opens `contentResolver.openOutputStream(uri, "wt")` (`:38`) which truncates the target file *before* `writer.write(text)` (`:41`). Write failure causes data loss (0-byte file); no atomic staging. (`FAIL`, `VERIFIED-BY-READING`)
- **B. Editor Extension Allowlist (`EditorTextState.kt:37-40, 48-54`, `FilePreviewScreen.kt:106`)**: Allowlist is `txt`/`md` only, while `FileType` and the preview `Edit` button accept `.text` and `.markdown`. (`FAIL`, `VERIFIED-BY-READING`)
- **C. Router Extensions (`FilePreviewRouter.kt:43`, `FileType.kt:88-89`)**: `pyw`, `c`, `h`, `hpp` are present in both `FileType` and `FilePreviewRouter` (`CODE`). (`PASS`, `VERIFIED-BY-READING`)
- **D. Manifest & Build (`AndroidManifest.xml:4-31`, `app/build.gradle.kts:27`)**: No `INTERNET` permission; `allowBackup="true"` (`:7`); `MainActivity` `exported="true"` (`:15`) with `ACTION_VIEW` on `scheme="content"` (`text/*`, `image/*`, `application/*`, `video/mp2t`); `release` has `isMinifyEnabled = false` (`app/build.gradle.kts:27`). (`PARTIAL`, `VERIFIED-BY-READING`)
- **E. MainActivity & URI Handling (`MainActivity.kt:15-52`, `SafFileRepository.kt:51-54, 88-109`)**: No `onNewIntent()`, default `standard` `launchMode`, `savedInstanceState == null` guard (`MainActivity.kt:22, 48`). `resolveTemporaryDocument` skips `takePersistableUriPermission`; `importDocuments` calls `takePersistableUriPermission` and ignores failures. (`PARTIAL`, `VERIFIED-BY-READING`)
- **F. HTML Preview (`FilePreviewRepository.kt:225-237`)**: Uses `Html.fromHtml(source, Html.FROM_HTML_MODE_COMPACT).toString()` (`:229`), no `WebView`, no JS, no clickable links. (`PASS` security / `PARTIAL` UX, `VERIFIED-BY-READING`)
- **G. SVG (`FilePreviewRepository.kt:319-346`)**: `MAX_SVG_BYTES = 3 MB` (`:320, 375`), `SVG.setInternalEntitiesEnabled(false)` (`:323`), `MAX_RENDER_DIMENSION = 2048` (`:335-343`). (`PASS`, `VERIFIED-BY-READING`; rendering `NOT-RUN`)
- **H. XML Security (`OoxmlSupport.kt:82-99, 145-151`)**: No `DocumentBuilderFactory`/`XmlPullParser`; uses `SAXParserFactory` with `FEATURE_SECURE_PROCESSING`, `disallow-doctype-decl`, `external-general-entities=false`, `external-parameter-entities=false`, and empty `EntityResolver`, but `trySetFeature` (`:145-151`) silently ignores unsupported feature exceptions. (`PARTIAL`, `VERIFIED-BY-READING`)
- **I. OOXML ZIP Security (`OoxmlSupport.kt:24-80, 120-133`, `FilePreviewRepository.kt:152-156`)**: Enforces magic bytes, `MAX_ENTRIES=500`, `MAX_ENTRY_BYTES=8 MB`, `MAX_TOTAL_BYTES=32 MB`, `MAX_OOXML_FILE_BYTES=25 MB` (skipped if `sizeBytes == -1`), in-memory `resolveTarget` (no disk write). No explicit compression-ratio check. (`PARTIAL`, `VERIFIED-BY-READING`)
- **J. PDF Rendering (`FilePreviewRepository.kt:29-31, 59-129`, `FilePreviewScreen.kt:229-234`)**: `PdfRenderer`/`ParcelFileDescriptor` `@Synchronized`, `page.close()` in `finally` (`:80`), `onCleared()` closes resources (`FilePreviewViewModel.kt:131-133`), but old page `Bitmap`s are never recycled when paging. (`PARTIAL`, `VERIFIED-BY-READING`)
- **K. Image Zoom (`ZoomableBitmap.kt:29`, `FilePreviewScreen.kt:72`)**: `panOffset` keyed on `bitmap`, `zoom` keyed on `file.uriString` (zoom persists across PDF page turns while pan resets); no `isRecycled` guard. (`PARTIAL`, `VERIFIED-BY-READING`)
- **L. Text Highlighting (`TextFilePreview.kt:42, 68-113`)**: `highlightSource` runs 3 `Regex` passes + linear `occupied` scan synchronously on the main/UI thread during composition on up to 512 KB text. (`FAIL`, `VERIFIED-BY-READING`)
- **M. CSV and XLSX (`CsvTablePreview.kt:24-55`, `XlsxPreview.kt:74-105`)**: Both render eagerly with nested `Column`/`Row` + `verticalScroll`/`horizontalScroll` (up to 4,800 cells at once, no lazy virtualization). (`FAIL`, `VERIFIED-BY-READING`)
- **N. HomeScreen (`HomeScreen.kt:162`)**: Hard-codes `selected = category == FileCategory.ALL`. (`PARTIAL`, `VERIFIED-BY-READING`)
- **O. Logging & Privacy (`SafFileRepository.kt:167, 171, 175`)**: `Log.w(TAG, "...: $uri", error)` logs full SAF `Uri` strings; no file contents logged. (`FAIL`, `VERIFIED-BY-READING`)
- **P. SharedPreferences (`SafFileRepository.kt:17, 199`, `FileLibraryStore.kt:18-91, 112-127`)**: `filevista_recent_files` (`MODE_PRIVATE`) stores `recent_files` (max 50) and `favorite_files` (unbounded) JSON with `uri`, `name`, `size`, `modified`, `opened`, `mime`. `clearRecentFiles` exists; no clear-favorites/wipe-all UI; backed up if `allowBackup="true"`. (`PARTIAL`, `VERIFIED-BY-READING`)

### 5. Security Surface Audit (Roadmap 14.1 Items 1–10)
1. **Offline/No Network**: `AndroidManifest.xml:4` (no `INTERNET`, no network libs) | Seam: manifest/static grep | Missing: automated manifest guard test | `PASS` | Low.
2. **External URI Scheme Validation**: `AndroidManifest.xml:26`, `MainActivity.kt:42-52`, `SafFileRepository.kt:51-54` (`content` only) | Seam: `MainActivityIntentTest` (3) | Missing: `SafFileRepository.resolveTemporaryDocument` unit test | `PASS` | Low.
3. **Backup Exposure**: `AndroidManifest.xml:7` (`allowBackup="true"`) | Seam: manifest | Missing: `allowBackup="false"` or backup rules | `FAIL` | Medium.
4. **Release Obfuscation**: `app/build.gradle.kts:27` (`isMinifyEnabled = false`) | Seam: Gradle build | Missing: R8/ProGuard verification | `FAIL` | Medium.
5. **XXE / XML Entity Expansion**: `OoxmlSupport.kt:82-99, 145-151` | Seam: `OoxmlEdgeCasesTest` | Missing: assertion that `trySetFeature` failures fail closed | `PARTIAL` | Medium.
6. **OOXML Zip Bomb / Path Traversal**: `OoxmlSupport.kt:24-80, 120-133` | Seam: `OoxmlEdgeCasesTest` (5) | Missing: `sizeBytes == -1` & compression-ratio tests | `PARTIAL` | Medium.
7. **SVG Entity / Memory Limits**: `FilePreviewRepository.kt:319-346` | Seam: none (`Bitmap`/`Canvas` Android-coupled) | Missing: SVG parser/limit unit or Robolectric/instrumented tests | `PARTIAL` | Low.
8. **HTML XSS / Script Execution**: `FilePreviewRepository.kt:229` (`Html.fromHtml`) | Seam: none (uses `android.text.Html`) | Missing: unit/instrumented test for HTML stripping | `PASS` | Low.
9. **Safe File Save / Data Loss**: `TextEditorRepository.kt:38` (`"wt"` truncation before write) | Seam: `TextEditorStorage` interface | Missing: `TextEditorRepository` write-failure test | `FAIL` | **High (S1)**.
10. **PII / URI Logging**: `SafFileRepository.kt:167, 171, 175` | Seam: none (`ContentResolver`/`Log`) | Missing: log redaction & test | `FAIL` | Medium.

### 6. Testability Findings (Decision D4)
- **Testable without UI**: `FilePreviewViewModel` (accepts lambdas), `TextEditorViewModel` (accepts `TextEditorStorage` fake), `FileLibraryStore` (`KeyValueStorage` fake), `FilePreviewRouter`, `FileType`, `DocxParser`, `XlsxParser`, `PptxParser`, `CsvParser`, `BoundedInputReader`, `TextEditorValidation`, `TextEditorCodec`, `FileBrowserQuery`.
- **Android-coupled (need fakes/wrappers/instrumented tests)**: `SafFileRepository`, `TextEditorRepository`, `FilePreviewRepository` (`ContentResolver`, `PdfRenderer`, `BitmapFactory`, `ExifInterface`, `Html`, `SVG`).
- **UI `testTag` gaps (D4)**: **Zero** `Modifier.testTag(...)` calls exist in `app/src/main`. Screens needing `testTag`s for reliable UI assertions: `HomeScreen`, `FileBrowserScreen`, `FilePreviewScreen`, `TextEditorScreen`, `FavoritesScreen`, `ProfileScreen`, `BottomNav`, `FileCard`, `CategoryCard`.

### 7. Ranked Findings (S1–S4)
| ID | Severity | Finding | File:Line | Evidence | Status | Verification |
| --- | --- | --- | --- | --- | --- | --- |
| P1-01 | **S1** | `TextEditorRepository.save` uses `"wt"` truncating file before write; write failure causes data loss | `TextEditorRepository.kt:38-43` | `openOutputStream(uri, "wt")` before `writer.write(text)` | `FAIL` | `VERIFIED-BY-READING` |
| P1-02 | **S2** | `TextFilePreview` runs 3-pass regex + $O(N \cdot M)$ scan on UI thread during composition | `TextFilePreview.kt:42,68-113` | `highlightSource` called directly in `@Composable` | `FAIL` | `VERIFIED-BY-READING` |
| P1-03 | **S2** | `CsvTablePreview` & `XlsxPreview` eagerly compose up to 4,800 cells without lazy virtualization | `CsvTablePreview.kt:24-55`, `XlsxPreview.kt:74-105` | Nested `Column`/`Row` + `verticalScroll`/`horizontalScroll` | `FAIL` | `VERIFIED-BY-READING` |
| P1-04 | **S2** | `.markdown`/`.text` show `Edit` in UI (`FileType.canEdit=true`) but fail in `TextEditorValidation` | `FileType.kt:86-87`, `EditorTextState.kt:37-40`, `FilePreviewScreen.kt:106` | `txt`/`md` only in `validate` | `FAIL` | `VERIFIED-BY-READING` |
| P1-05 | **S2** | `DOC`/`RTF`/`XLS` in `FileType` & picker MIME list but unrouted (`UNSUPPORTED`) in router | `FileType.kt:36,38,47`, `FilePreviewRouter.kt:31-48` | No `doc`/`rtf`/`xls` branch | `FAIL` | `VERIFIED-BY-READING` |
| P1-06 | **S2** | `allowBackup="true"` & release `isMinifyEnabled = false` | `AndroidManifest.xml:7`, `app/build.gradle.kts:27` | Plaintext prefs backup & unminified release | `FAIL` | `VERIFIED-BY-READING` |
| P1-07 | **S2** | PDF page bitmaps allocated per page without recycling previous page bitmap | `FilePreviewRepository.kt:72-78`, `FilePreviewScreen.kt:229-234` | New `ARGB_8888` bitmap per `renderPdfPage` | `PARTIAL` | `VERIFIED-BY-READING` |
| P1-08 | **S3** | `SafFileRepository` logs full `Uri` strings in `Log.w` | `SafFileRepository.kt:167,171,175` | `Log.w(TAG, "...: $uri", error)` | `FAIL` | `VERIFIED-BY-READING` |
| P1-09 | **S3** | `MainActivity` lacks `onNewIntent()` & uses default `standard` `launchMode` | `MainActivity.kt:15-35`, `AndroidManifest.xml:13-18` | New activity instance per external `VIEW` | `PARTIAL` | `VERIFIED-BY-READING` |
| P1-10 | **S3** | `OoxmlSupport.trySetFeature` silently swallows XML security feature exceptions | `OoxmlSupport.kt:145-151` | Empty `catch (_: Exception)` | `PARTIAL` | `VERIFIED-BY-READING` |
| P1-11 | **S3** | `OoxmlSupport` lacks explicit compression-ratio check; `sizeBytes == -1` bypasses 25 MB precheck | `OoxmlSupport.kt:54-75`, `FilePreviewRepository.kt:152-156` | `sizeBytes > MAX_OOXML_FILE_BYTES` false for `-1` | `PARTIAL` | `VERIFIED-BY-READING` |
| P1-12 | **S3** | `ZoomableBitmap` resets `panOffset` on bitmap change while `zoom` persists on `uriString` | `ZoomableBitmap.kt:29`, `FilePreviewScreen.kt:72` | Key mismatch across PDF pages | `PARTIAL` | `VERIFIED-BY-READING` |
| P1-13 | **S3** | `FileLibraryStore` favorites list unbounded; no clear-favorites/wipe-prefs action | `FileLibraryStore.kt:66-74` | `FAVORITE_FILES_KEY` has no max cap | `PARTIAL` | `VERIFIED-BY-READING` |
| P1-14 | **S4** | `AndroidManifest.xml:30` declares `video/mp2t`; `HomeScreen.kt:162` hard-codes `ALL` selected | `AndroidManifest.xml:30`, `HomeScreen.kt:162` | Static `selected = category == ALL` | `PARTIAL` | `VERIFIED-BY-READING` |

### 8. Unknowns, NOT-RUN Items, & Overall Verdict
- **Unknowns**: Exact runtime behavior of `androidsvg` entity/resource handling on Android API 35/37; `PdfRenderer` memory pressure on 1 GB/8 GB devices; real SAF provider `openOutputStream(..., "wt")` behavior across OEM document providers; actual R8 keep-rules needed when `isMinifyEnabled = true`.
- **NOT-RUN Items**: All 4 deferred emulator/RAM-gate items (`NOT-RUN`), `app/src/androidTest` (0 tests), runtime PDF/Image/SVG/HTML/Code/CSV/XLSX/Editor rendering and UI navigation.
- **Overall P1 Audit Verdict**: **`PARTIAL`** (Read-only audit complete; 14 findings ranked `S1`–`S4` including 1 `S1` data-loss bug in `TextEditorRepository.save` and 6 `S2` issues; zero files other than `PHASE_0_REPORT.md` modified).

---

## P2.1 — Fixture Manifest and Generator

- **Final Status**: **`PARTIAL`** (All 46 matrix rows, 5 supplementary unsupported rows, 7 runtime recipes, generator, and validator `PASS` and deterministic across 2 runs; 3 real Word/Excel/PowerPoint rows remain `BLOCKED` because `C:/Users/s0764/Desktop/FileVista-testkit/real/` does not exist).
- **Timestamp**: `2026-12-11T07:06:03+05:30`
- **Branch**: `phase/p2-1-qa`
- **Stage A Amendment Commit (`human`)**: `93c6301ba3f86dcfcfd5b781c3f290a2683ebf2f` (`chore(guard): authorize QA fixture infrastructure paths`; `scripts/guard/check_scope.py`, `AGENTS.md`, `scripts/guard/guard_manifest.sha256`; external `guard_manifest.sha256.txt` = `71b6da9cade87ab8c2d35eaad602ac4cb1c5717370342c5e60d5704709fa0045`).
- **Stage B Starting HEAD**: `93c6301ba3f86dcfcfd5b781c3f290a2683ebf2f` (ending HEAD = Stage B QA commit on `phase/p2-1-qa`).

### 1. Commands & Verification Outputs
- **`python scripts/test/gen_fixtures.py` (Run 1 & Run 2)**:
  - `Generated 46 matrix rows, 5 unsupported rows, 3 real rows (BLOCKED), 7 runtime recipes.` (`rc=0` both runs).
  - `DETERMINISTIC_MATCH=True (total_files=49)`, `OVERSIZED_COUNT=0` (all committed fixtures `<= 256 KB`).
- **`python scripts/test/validate_manifest.py` (Run 1 & Run 2)**:
  - `validate_manifest: PASS (matrix_rows=46, unsupported=5, real_blocked=3, runtime_recipes=7)` (`rc=0` both runs)
  - `groups={'sample': 30, 'bad': 11, 'names': 5, 'unsupported': 5, 'real': 3}`
  - `supported_30_covered=30/30, unsupported_6_covered=6/6, editable_source_exts=['md', 'txt']`

### 2. Fixture Counts by Group & Coverage
- **Matrix (`TEST_MATRIX.md`, 46 rows)**: `sample` = 30, `bad` = 11 (8 committed small + 3 `runtime` recipes), `names` = 5 (`no_extension` + 4 valid).
- **Supplementary**: `unsupported` = 5 (`doc`, `xls`, `ppt`, `rtf`, `zip`), `real` = 3 (`BLOCKED`), `runtimeRecipes` = 7 (`big_image_3160x3160_png`, `huge_pixel_image_png`, `big_text_1mb_txt`, `zip_bomb_docx`, `zip_100k_entries_docx`, `deep_nested_json`, `csv_50mb_single_line`).
- **Editable coverage**: Source inspection (`EditorTextState.kt:38,50`, `FileType.kt:23,41-42`) confirms only `txt` and `md` are editable (`2` extensions; prompt's "19" corresponds to the 19 non-SVG text/code extensions in `generate_testkit.py`, and `.text`/`.markdown` are P1-04 mismatches).

### 3. BLOCKED Rows
- `real_docx` (`C:/Users/s0764/Desktop/FileVista-testkit/real/sample.docx`) — `BLOCKED`: missing `real/` directory.
- `real_xlsx` (`C:/Users/s0764/Desktop/FileVista-testkit/real/sample.xlsx`) — `BLOCKED`: missing `real/` directory.
- `real_pptx` (`C:/Users/s0764/Desktop/FileVista-testkit/real/sample.pptx`) — `BLOCKED`: missing `real/` directory.

### 4. Committed Paths, Items Not Verified & Limitations
- **Explicit Stage B paths**: `fixtures/manifest.json`, `fixtures/small/**`, `scripts/test/gen_fixtures.py`, `scripts/test/validate_manifest.py`, `PHASE_0_REPORT.md`.
- **Not verified**: Runtime device-side generation of the 7 large fixtures, Android Gradle build, and emulator UI tests (`NOT-RUN`).
- **Limitations**: Hand-made OOXML fixtures (`sample.docx`, `sample.xlsx`, `sample.pptx`, `bad/corrupt.docx`, `names/my.report.final.docx`) are labelled `source: "synthetic"` rather than real Office exports.






