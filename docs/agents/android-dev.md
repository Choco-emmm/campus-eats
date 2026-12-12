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

## Git remote transport

`git push` to github.com can fail with `Failed to connect to github.com port 443` while `gh api` and `api.github.com` keep working. Push with the OpenSSL TLS backend instead:

```powershell
git -c http.sslBackend=openssl push
```

For a pure network retry, add `--no-verify` **only** after `.\scripts\gradle.ps1` has already passed in the same working tree — otherwise the hook re-runs the whole verification suite on every retry.

## Worktrees

Building several worktrees at once contends over their own `app/build` intermediates. On a file-lock error such as `classes.jar` in use, wait a few seconds and retry; do not change build configuration to work around it.

## Windows PowerShell 5.1 conventions

- Use PowerShell syntax (`;` + `$LASTEXITCODE`), never bash `&&` or bash heredocs.
- Always single-quote regex arguments containing `|` (for example `git grep -E 'foo|bar'`).
- Always quote `'@me'` in `gh` commands so PowerShell does not treat `@me` as variable splatting.
- Pass multi-line text to `gh` via `--body-file <path>`.
- Never use PowerShell string `.Replace()` for multi-line source edits (CRLF/backtick mismatches silently no-op); use file edit tools instead.

## Local ADB

- If `adb` is not on `PATH`, check `D:\dev\platform-tools\platform-tools\adb.exe` or `$env:ANDROID_HOME\platform-tools\adb.exe`.
- Prefer `uiautomator` text extraction over reading many full-screen PNGs. Use `adb exec-out uiautomator dump /dev/tty` for a single-round-trip XML dump, then extract `text` / `content-desc` attributes via regex instead of printing the raw XML (raw dumps easily burn 10k+ tokens; some devices append a trailing `UI hierchary dumped to: /dev/tty` line, and PowerShell pipes may need UTF-8 output encoding for Chinese text).
- Real-device forensics & downgrade recipes:
  - **Downgrade install**: `adb install -r -d <apk>` (required when testing an older `versionCode`).
  - **Backup debuggable app data**: `adb exec-out run-as com.campuseats tar cf - databases files shared_prefs > backup.tar`.
  - **Read Room/SQLite user_version without sqlite3**: read the 4-byte big-endian integer at byte offset `60` of the `.db` header.
  - **`content query --where` quoting**: pass the entire remote shell command in single quotes so PowerShell does not strip inner quotes (e.g. `adb shell 'content query --uri ... --where "col=1"'`).
  - **Multi-image share (`ACTION_SEND_MULTIPLE`)**: `adb shell am start -a android.intent.action.SEND --eu` cannot construct `EXTRA_STREAM` as a `Parcelable` `ArrayList`; verify multi-image sharing via Robolectric/instrumented tests or manual gallery share.
- To verify the in-app update flow on a real device (local manifest server, `adb reverse`, installer permission gate), see the `真机联调更新链路` section in `docs/release.md`.
- **Pulling the Room DB**: use `.\scripts\pull-db.ps1` (options: `-Serial <id> -OutDir dist\db`), never a bare `run-as cat databases/campus_eats.db`. Room is in WAL mode, so the single `.db` file is a stale snapshot and rows written since the last checkpoint live in `-wal`; reading only the `.db` produces false "the write never persisted" conclusions. The script pulls db + `-wal` + `-shm` into one folder and force-stops the app first.
- **Locating UI nodes on device**: `MainActivity` sets `Modifier.semantics { testTagsAsResourceId = true }`, so every Compose `testTag` shows up in `uiautomator dump` as `resource-id`. Match on that instead of guessing pixel coordinates from text bounds — a mis-tap reads as "the button does nothing" and turns into a bogus bug report. Click with the node's own bounds centre, and re-dump after every tap before concluding anything.
- **Typing Chinese**: `adb shell input text` only accepts ASCII. Pinyin keystrokes land in the IME composition bar and must be committed with `input keyevent 66` (`ENTER`), otherwise the field stays empty or keeps stray letters; when the text content does not matter, type an ASCII placeholder instead.
- **Counting real model calls**: each outbound BYOK request logs one line under tag `L2CALL` (model, image flag, HTTP status, elapsed ms, failures included). Run `adb logcat -c`, exercise the screen, then `adb logcat -d -s L2CALL` — zero lines means the cached result was served and no token was spent.
