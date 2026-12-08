# Android Build, Verification & Windows CLI

## Standard Gradle commands

Always invoke Gradle through `.\scripts\gradle.ps1` on Windows. It automatically resolves a Gradle 8.13-compatible JDK (17/21, bypassing system JDK 25) and `ANDROID_HOME`, works from any git worktree, and prints a concise JUnit failure summary when tests fail.

- **Full verification (CI parity)**: `.\scripts\gradle.ps1` (runs `testDebugUnitTest lintDebug assembleDebug`)
- **Single test class (fast loop)**: `.\scripts\gradle.ps1 testDebugUnitTest --tests "com.campuseats.ui.MealCaptureUiTest"`
- **Android Lint only**: `.\scripts\gradle.ps1 lintDebug`
- **Debug APK only**: `.\scripts\gradle.ps1 assembleDebug`

After adding or bumping any dependency in `gradle/libs.versions.toml`, run once **without** `--offline` so artifact transforms resolve cleanly. If `:app:kspDebugKotlin` reports `Storage corrupted ... kspCaches` after switching JDK versions, delete `app\build\kspCaches` and re-run.

## Git hooks

Enable the tracked pre-push verification hook once per clone:

```powershell
git config core.hooksPath .githooks
```

## Windows PowerShell 5.1 conventions

- Use PowerShell syntax (`;` + `$LASTEXITCODE`), never bash `&&` or bash heredocs.
- Always single-quote regex arguments containing `|` (for example `git grep -E 'foo|bar'`).
- Always quote `'@me'` in `gh` commands so PowerShell does not treat `@me` as variable splatting.
- Pass multi-line text to `gh` via `--body-file <path>`.

## Local ADB

If `adb` is not on `PATH`, check `D:\dev\platform-tools\platform-tools\adb.exe` or `$env:ANDROID_HOME\platform-tools\adb.exe`. Prefer `uiautomator dump` text extraction over reading many full-screen PNGs.
