## Agent navigation

- **Windows cleanup**: use `pwsh -File .\scripts\clean-build.ps1` from the main checkout. Read `docs/agents/android-dev.md` before cleaning or retiring a worktree. Target only idle, authorized checkouts. Use the script's `-Worktree NAME -RemoveWorktree` workflow for managed worktrees. Never send build outputs to the Recycle Bin or force-remove a dirty worktree.

- **Issue tracker** (reading, claiming, linking, or closing GitHub issues/specs in `Choco-emmm/jinchi`): see `docs/agents/issue-tracker.md`.
- **Domain vocabulary & ADRs** (before exploring or naming domain concepts): read `GLOSSARY.md`, `docs/adr/`, and `docs/agents/domain.md`.
- **Architecture & seams** (locating packages, `AppContainer` ports, UI routes, or bumping Room schema versions): see `docs/architecture.md`.
- **Build, lint & Windows CLI** (Gradle, ADB, git hooks, PowerShell, recording or resuming multi-agent integrations): see `docs/agents/android-dev.md`.
- **Release & static distribution** (bumping versions, shipping an APK, server/CI secrets): see `docs/release.md`.
- **Testing & Robolectric/Compose** (writing or debugging JVM, Room, DataStore, or Compose UI tests): see `docs/agents/android-testing.md`.
- **AI vision troubleshooting** (vision capability overrides, probe cache, or image capture failures): see `docs/agents/ai-vision.md`.
