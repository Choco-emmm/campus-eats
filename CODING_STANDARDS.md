# Coding Standards (Code Review)

Consulted during `/code-review`. Mechanical rules (wall-clock calls, Room schema export, secret patterns, ephemeral ticket/spec comments, duplicated platform package/URI-scheme literals, Android Lint) are enforced automatically by `ArchitectureGuardrailTest` and `lintDebug`; this document covers **judgement calls** reviewers must verify on every diff.

## 1. Spec-to-test traceability (green suite is not enough)

- Read the originating ticket/spec via `gh issue view <n> --json body`.
- Map every acceptance criterion and edge case in the ticket to a named test in the diff.
- Reject if any criterion is untested or only superficially covered, even when the full test suite passes.
- A criterion that cannot be asserted at the agreed seam (system animation scale, cross-tab visual cohesion) must be registered in the PR or review report as an explicit known limitation, naming the mechanism that covers it (framework pipeline, global token). It does not pass by silence.

## 2. Contain central-file growth

- `ui/CampusEatsApp.kt` and `core/AppContainer.kt` are merge-conflict hotspots.
- Reject adding new feature-level `collectAsState` orchestration, dialog state, or multi-step callbacks inline inside `CampusEatsApp.kt`; extract feature coordinators or NavGraph extensions into the feature's `ui/<feature>/` package.
- Group new DI bindings by feature module helper rather than expanding flat constructor/property lists unnecessarily.

## 3. Port boundaries & deterministic testability

- Any Android framework or I/O side effect (intents, alarms, calendar, notifications, OCR, network, filesystem, Keystore) must cross an explicit port injected via `AppContainer`, with a corresponding fake in `testutil/`.
- User-initiated port operations (such as launching the APK installer, opening external channels, or importing/exporting data) must not silently swallow exceptions; map failure branches to explicit outcomes and surface them to the user.
- Pure parsing, scoring, deduplication, and planning logic under `parser/` and `recommend/` stays free of Android framework dependencies.

## 4. Privacy, offline-first & safety invariants (ADR-0002)

- Zero outbound network requests unless the user explicitly configured an external LLM and either manually triggered a request or explicitly opted a **发团来源** into source-scoped **AI 托管** (ADR-0018) — the only other allowed egress is the update manifest check and APK download defined by ADR-0005 (24-hour cooldown, disabled when `UPDATE_MANIFEST_URL` is blank).
- BYOK API keys stay strictly inside `SecretStore` (Android Keystore in production); verify keys never enter Room, DataStore preferences, JSON exports, error strings, or logs.
- Notification capture is strictly read-only (never calls `cancelNotification`); rejected or ignored messages are dropped without writing logs, and the local capture log records only persisted outcomes with a 7-day rolling retention.
- Backup/restore imports create a readable rollback snapshot before mutating user data in both merge and full-restore modes.

## 5. Domain vocabulary

- Types, UI labels, and test names use canonical terms from `GLOSSARY.md` (single source of truth; check `_Avoid_` entries there rather than relying on memory).
- User-facing UI copy uses「本地规则识别」「AI 辅助解析」「AI 托管」「AI 识图」rather than internal engineering shorthands (`L1`, `L2`, `BYOK`).

## 6. Named constants over inline magic literals

- Centralize identifiers reused across branches or files (third-party package names, deep-link URI schemes, route argument keys, Compose `testTag`s, user-facing status/label templates) into enum properties, dedicated constant objects (such as `core/PlatformLaunchSpecs.kt`), or `strings.xml`.
- Keep business control flow reading in named domain constants rather than scattered inline strings.

## 7. Purposeful comments (explain why, not what)

- Let clear type names, function names, and control flow express *what* the code does.
- Reserve comments for non-obvious *why* (external platform quirks, invariants, ordering constraints, or architectural trade-offs that code cannot state on its own); remove KDoc and inline comments that merely narrate self-explanatory code.
