# FileVista Agent Rules

## Hard Constraints
- **Stack**: Kotlin + Jetpack Compose + Material 3 + Android Storage Access Framework (SAF) only.
- **Offline**: Strictly offline. Never add `INTERNET` or broad storage permissions, ads, analytics, or network clients.
- **Environment**: Use JDK 21 (`C:\Users\s0764\AppData\Local\Java\jdk-21`) via `. .\scripts\env.ps1`. Debug package is `com.filevista.app.debug`.
- **Testing**: Emulator-only (no physical device exists; never claim real-device results).

## Roles & Scope (`FILEVISTA_ROLE`)
- `builder`: Edits `app/src/main/**` and `PHASE_0_REPORT.md` only.
- `qa`: Edits `app/src/test/**`, `app/src/androidTest/**`, `fixtures/**`, `scripts/test/**`, and `PHASE_0_REPORT.md` only.
- `release`: Edits Gradle/version catalog files, `app/proguard-rules.pro`, and `PHASE_0_REPORT.md` only.
- `architect`: Edits `PHASE_0_REPORT.md` only.
- `reviewer`: Read-only (fresh session); zero file edits.
- `human`: Full access. Non-human roles must never edit `scripts/guard/**`, `.githooks/**`, `AGENTS.md`, or `.agents/**`.

## Workflow & Evidence
- One task at a time on a clean branch; one task = one commit with a `Role: <role>` trailer.
- Never weaken tests (`@Ignore`, `@Disabled`, `assumeTrue(false)`, `Thread.sleep`, or reducing `@Test` count).
- Never claim `PASS` without pasted command/emulator output and `verify_report.py` verification.
