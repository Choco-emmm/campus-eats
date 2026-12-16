# Android Build, Verification & Windows CLI

## Standard Gradle commands

Always invoke Gradle through `.\scripts\gradle.ps1` on Windows. It automatically resolves a Gradle 8.13-compatible JDK (17/21, bypassing system JDK 25) and `ANDROID_HOME`, works from any git worktree, and prints a concise JUnit failure summary when tests fail.

- **Full verification (CI parity)**: `.\scripts\gradle.ps1`. The default, pre-push and CI invoke the root task `verifyCampus`. Specify the task explicitly when adding Gradle flags.
- **Single test class (fast loop)**: `.\scripts\gradle.ps1 testDebugUnitTest --tests "com.campuseats.ui.MealCaptureUiTest"`
- **Android Lint only**: `.\scripts\gradle.ps1 lintDebug`
- **Debug APK only**: `.\scripts\gradle.ps1 assembleDebug`

After adding or bumping any dependency in `gradle/libs.versions.toml`, run once **without** `--offline` so artifact transforms resolve cleanly. If `:app:kspDebugKotlin` reports `Storage corrupted ... kspCaches` after switching JDK versions, delete `app\build\kspCaches` and re-run.

## Concurrent builds and recovery

Linked worktrees queue on an exclusive file lock in the common Git directory. Waiting displays the owner, checkout, tasks and elapsed time. Cleanup fails fast on the same lock. Separate clones run independently. After forced termination, check for surviving Gradle processes before cleanup. Direct Gradle and IDE builds do not take this lock.

`.\scripts\gradle.ps1 -Constrained` uses two workers, build cache and in-process Kotlin with one 5500 MiB Gradle heap. Concurrent cold builds previously exhausted the shared 4096 MiB Kotlin heap. On the Windows development host this profile completed verification in 66 s with 28 cache hits and a warm rerun forcing both test tasks in 114 s. These workloads differ. Use the profile for memory contention, not as a speed guarantee.

The wrapper prints the progress log path. The latest 30 runs under `campus-builds` in the common Git directory retain checkout, task events, times, commits and exit status. Read console output for compiler diagnostics. Changing HEAD invalidates success (exit 2). Avoid editing sources during a run.

### Resume an integration

From the intended repository in PowerShell 7.2+, record ticket progress after commits and remote actions. Supply the real log filename from verification.

```powershell
.\scripts\task-state.ps1 -Task batch1 -Record -Base HEAD -Integration codex/batch1 -Issue 123 -Branch codex/t123 -Pending merge,push,comment,close
.\scripts\task-state.ps1 -Task batch1 -Record -Issue 123 -Pending push,comment,close -BuildLog run-yyyyMMdd-HHmmss-fff-PID.log
.\scripts\task-state.ps1 -Task batch1 -Remote
```

Snapshots are shared across worktrees. Compare recorded and actual commits, build log, remote SHA, issue state and candidate resolution links. Read matching comments before deciding whether to post. Omit `-Remote` for offline inspection. Recovery never replays actions. For missing or invalid snapshots, reconstruct progress from Git and GitHub under a new task name.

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

Run these commands from the main checkout with PowerShell 7. Each command previews by default. Append `-Apply` only for an authorized cleanup after builds have stopped.

```powershell
pwsh -File .\scripts\clean-build.ps1
pwsh -File .\scripts\clean-build.ps1 -Worktree ticket-123
pwsh -File .\scripts\clean-build.ps1 -Worktree ticket-123 -RemoveWorktree -MergedInto codex/batch1
pwsh -File .\scripts\clean-build.ps1 -AllWorktrees
```

The default target is the current checkout. Managed names identify registered siblings under `campus-eats-worktrees/<name>` or `%USERPROFILE%/.codex/worktrees/<name>/<repo>` with the main checkout's leaf name. Duplicate names across layouts are rejected. Retirement requires HEAD merged into `-MergedInto` (default main checkout HEAD) and rejects ignored files outside build and cache directories.

Bulk mode includes the main checkout and skips locked worktrees. Only use it when all targets are idle. The script permanently deletes `build`, `app/build` and `release-tools/build`. Add `-IncludeCaches` for local `.gradle` and `.kotlin` after stopping Gradle. Old debug APKs are now opt-in with `-KeepApk 2` (current checkout only).

Retirement also checks Git status, cleans generated outputs and calls `git worktree remove` without force. Check for ignored personal files first, especially `local.properties` and signing material. Git removes ignored files with the checkout. The branch stays intact. This workflow only runs through the script. Plain Git has no pre-removal step installed here. If a lock persists, close the reported owner and retry. A failed cleanup may have removed some generated files.

Building several worktrees at once contends over their own `app/build` intermediates. On a file-lock error such as `classes.jar` in use, wait a few seconds and retry; do not change build configuration to work around it.

## Windows PowerShell 5.1 conventions

- Use PowerShell syntax (`;` + `$LASTEXITCODE`), never bash `&&` or bash heredocs.
- Always single-quote regex arguments containing `|` (for example `git grep -E 'foo|bar'`).
- Always quote `'@me'` in `gh` commands so PowerShell does not treat `@me` as variable splatting.
- Pass multi-line text to `gh` via `--body-file <path>`.
- Never use PowerShell string `.Replace()` for multi-line source edits (CRLF/backtick mismatches silently no-op); use file edit tools instead.
- For multi-line or double-quoted Python scripts, write a scratch `.py` file and run `python <path>` instead of inline `python -c`.
- For multi-field `gh ... --jq` queries, use `'[.a, .b] | @tsv'` rather than `"\(.a)"` string interpolation (PowerShell 5.1 strips inner quotes).

## Local CLI prerequisites

`git` and `gh` must be on the machine-level/user `PATH`; do not hardcode a personal drive path in scripts or docs. Verify in a fresh terminal with `git --version` and `gh --version`.

## Local ADB

- If `adb` is not on `PATH`, check `D:\dev\platform-tools\platform-tools\adb.exe` or `$env:ANDROID_HOME\platform-tools\adb.exe`.
- Prefer `uiautomator` text extraction over reading many full-screen PNGs, or run `.\scripts\adb-snap.ps1 -Name <label> -Filter <prefix>` to capture PNG + XML and print matching `testTag`/`text` center coordinates in one step. For ad-hoc Chinese UI dumps, dump to `/sdcard/window_dump.xml` and `adb pull` (`adb exec-out` can truncate multibyte text through PowerShell pipes).
- Real-device forensics & downgrade recipes:
  - **Large APK install (>50 MB)**: `adb push <apk> /data/local/tmp/app.apk` then `adb shell pm install -r /data/local/tmp/app.apk`. Streaming `adb install` over a relay/VPN link is prone to timeout mid-transfer.
  - **Downgrade install**: `adb install -r -d <apk>` (required when testing an older `versionCode`).
  - **Backup debuggable app data**: `adb exec-out run-as com.campuseats tar cf - databases files shared_prefs > backup.tar`.
  - **Read Room/SQLite user_version without sqlite3**: read the 4-byte big-endian integer at byte offset `60` of the `.db` header.
  - **`content query --where` quoting**: pass the entire remote shell command in single quotes so PowerShell does not strip inner quotes (e.g. `adb shell 'content query --uri ... --where "col=1"'`).
  - **Multi-image share (`ACTION_SEND_MULTIPLE`)**: `adb shell am start -a android.intent.action.SEND --eu` cannot construct `EXTRA_STREAM` as a `Parcelable` `ArrayList`; verify multi-image sharing via Robolectric/instrumented tests or manual gallery share.
- To verify the in-app update flow on a real device (local manifest server, `adb reverse`, installer permission gate), see the `真机联调更新链路` section in `docs/release.md`.
- **Pulling the Room DB**: use `.\scripts\pull-db.ps1` (options: `-Serial <id> -OutDir dist\db`), never a bare `run-as cat databases/campus_eats.db`. Room is in WAL mode, so the single `.db` file is a stale snapshot and rows written since the last checkpoint live in `-wal`; reading only the `.db` produces false "the write never persisted" conclusions. The script pulls db + `-wal` + `-shm` into one folder and force-stops the app first. For ad-hoc read-only queries over those files, use `.\scripts\dbquery.ps1 -What activities|leads|sources|audit|usage`.
- **Locating UI nodes on device**: debug builds set `Modifier.semantics { testTagsAsResourceId = true }`, so every Compose `testTag` shows up in `uiautomator dump` as `resource-id` (release builds do not expose them). Match on that instead of guessing pixel coordinates from text bounds — a mis-tap reads as "the button does nothing" and turns into a bogus bug report. Click with the node's own bounds centre, and re-dump after every tap before concluding anything.
- **Typing Chinese**: `adb shell input text` only accepts ASCII. Pinyin keystrokes land in the IME composition bar and must be committed with `input keyevent 66` (`ENTER`), otherwise the field stays empty or keeps stray letters; when the text content does not matter, type an ASCII placeholder instead.
- **Counting real model calls**: in debug builds each outbound BYOK request logs one line under tag `L2CALL` (model, image flag, HTTP status, elapsed ms, failures included); release builds log nothing. Run `adb logcat -c`, exercise the screen, then `adb logcat -d -s L2CALL` — zero lines means the cached result was served and no token was spent.

## Device lab (generic troubleshooting)

- **Relay / mesh VPN stuck at `Connecting`**: if the client's domain resolves to a proxy Fake-IP (`198.18.0.0/15`), check DNS rules or configure the connector with the relay's real address. Keep private relay addresses in the untracked `docs/agents/device-lab.local.md`.
- **ADB over relay is slow but stable**: install large APKs with `push` + `pm install` (see above), and take screenshots with `adb shell screencap -p /sdcard/s.png` + `adb pull` instead of `exec-out screencap`.
- **Locked device screenshots are black**: `FLAG_SECURE` blanks screencap/uiautomator on the lock screen. Wake the device and unlock first; a lock-screen dump only exposes the notification shade.
