# Android & Compose Testing Guide

## Shared test helpers

Check `app/src/test/java/com/campuseats/testutil/` before writing boilerplate:

- **`TestFixtures.kt`**: `merchantProfile(...)`, `mealRecord(...)`, `newInMemoryDb(context)`, `newTestDataStore(dir, scope)`.
- **`ComposeHarness.kt`**: `setThemedContent { ... }`, `setScrollableThemedContent { ... }`, `waitForTag(...).assertIsDisplayed()`, `scrollAndClickTag(...)`.
- **Port fakes**: `FakeClock`, `FakeExternalLaunchPort`, `FakeReminderPort`, `FakeGroupBuyReminderPort`, `FakeCalendarPort`, `FakeNotificationGateway`, `FakeOcrEngine`, `FakeL2ParserClient`, `FakeL2Transport`, `FakeSecretStore`.
- **High-frequency entry signatures** (read target constructors and a sibling test first so tests compile on the first run):
  - `MerchantRepository.createMerchant(MerchantDraft(..., channels = emptyList()))`
  - `GroupBuyRepository.upsert(GroupBuyActivityDraft(...))`
  - `GroupBuyCaptureService.ingestNotification(...)` / `ingestHostedBatch(HostedBatchRequest(sourceKey = ...))`
  - `WatchSourceType.GROUP_CHAT`, `ParseMode.LOCAL_ONLY` / `ParseMode.AI_HOSTED`, `SupplyMode.code`

## Fast feedback loop

When a test fails, narrow immediately with `--tests "com.campuseats.<pkg>.<TestClass>"`, iterate until green, and run the full `.\scripts\gradle.ps1` once at the end.

## Robolectric, Compose & DataStore rules (Do / Avoid)

| Area | Do | Avoid |
|---|---|---|
| **DataStore on Windows** | Use `TestFixtures.newTestDataStore(...)` (`OkioStorage`) | `FileStorage` / default `PreferenceDataStoreFactory.create` (throws `IOException` on Windows atomic rename) |
| **Scrollable screens** | Mount `Scaffold` / already-scrollable screens with `setThemedContent`; use `setScrollableThemedContent` only for bare sections | Wrapping a `Scaffold` or `LazyColumn` screen in `Modifier.verticalScroll(...)` (crashes with infinite max height) |
| **Async state in Robolectric** | Drive coroutines / flows and wait for the target tag/text with `composeRule.waitForTag(...)` or `waitForText(...)` before asserting. For existing nodes changing state use `waitForNode(hasTestTag(...) and hasText(...))`. For simultaneous conditions use `waitForCondition(description) { ... }` | Relying on `composeRule.waitUntil` alone (Robolectric does not always pump the main Looper while polling) |
| **Node matching** | Prefer `testTag`, or disambiguate duplicate text with `onAllNodesWithText(...).onFirst()` | Bare `onNodeWithText(...)` when header + card share the same label |
| **Off-screen & dialogs** | Call `performScrollTo()` + `assertIsDisplayed()` before clicking off-screen nodes (`performClick()` on a clipped node fails silently without throwing or firing); use `assertExists()` on `AlertDialog` nodes if `assertIsDisplayed()` flakes; give `ModalBottomSheet` `rememberModalBottomSheetState(skipPartiallyExpanded = true)` + `verticalScroll` | Assuming off-screen Compose nodes or bottom-sheet buttons are visible without scrolling |
| **Merged semantics** | Pass `useUnmergedTree = true` when asserting `testTag`s inside clickable `Card`s or `BadgedBox` / `Badge` children | Calling `onNodeWithTag(...)` with default merged tree on nested card/badge tags |

## Automated mechanical guardrails

`ArchitectureGuardrailTest` runs as part of `testDebugUnitTest` and fails the build if:
- Production code outside `core/Clock.kt` calls `System.currentTimeMillis()`, `Instant.now`, `LocalDate.now`, `LocalDateTime.now`, or `ZonedDateTime.now`.
- `CampusEatsDatabase` `@Database(version = N)` does not have a matching exported `app/schemas/.../N.json`.
- Production source contains hardcoded OpenAI-style secret keys (`sk-...`).
- Production comments reference ephemeral tickets/specs/sessions (`Ticket #N`, `Spec #N`, `User Story N`, `PR #N`, `Issue #N`, or placeholder-for-next-ticket notes); permanent `ADR-NNNN` and `GLOSSARY.md` references remain allowed.
- Production code outside `core/PlatformLaunchSpecs.kt` duplicates third-party package names (`com.tencent.mm`, `com.sankuai.meituan`, `com.taobao.taobao`, `com.koudai.weidian.buyer`, `com.tencent.wework`) or deep-link URI schemes (`imeituan://`, `meituanwaimai://`, `tbopen://`, `weidian://`).
- Compose UI outside `ui/theme/` hardcodes colors (`Color(0x…)` or `Color.White`/`Black`/`Gray`/primaries) instead of `MaterialTheme.colorScheme` / `LocalSemanticColors`, which silently breaks the dark scheme.
- New `Android*Port` implementations lack a dedicated Robolectric/JVM test file (`*Test.kt`).
- Nested `Scaffold(...)` screens accepting `showTopBar: Boolean` omit `contentWindowInsets` (causes double status-bar gap on real devices).
- `CampusEatsApp.kt` exceeds its line-count ratchet (`1200` lines), forcing new feature orchestration into `ui/<feature>/`.

`NavigationBaselineUiTest` checks the assembled graph against `NavigationBaseline.kt`, including registration order, duplicate destinations, argument contracts and static routes shadowed by parameterized paths.

## Flake handling & targeted reruns

The wrapper reports independent results per module. Each class and full test name (including parameters) counts once. The last attempt determines the outcome. Inspect the named retries even on green builds. Cached, skipped, absent or stale tasks provide no fresh counts. Force both test tasks without rebuilding every dependency with `.\scripts\gradle.ps1 :app:testDebugUnitTest --rerun :release-tools:test --rerun verifyCampus`.

Run `pwsh -File scripts/test-build-tools.ps1` and `pwsh -File scripts/test-clean-build.ps1` on Windows for offline tooling checks. Pass `-ProfileScratch` with an existing directory on another drive to the cleanup test to exercise cross-drive retirement.

The app uses one Gradle test worker (`maxParallelForks = 1`, also the Gradle default) to keep Robolectric classes serial even on CI. The existing Gradle and Kotlin heap settings cover build processes. Keep test heap defaults unless there is evidence of test-worker memory pressure.

`org.gradle.test-retry` allows one retry for Robolectric Compose classes only. Reserve the `UiTest` suffix for these classes. Existing exceptions are listed by full class name in `app/build.gradle.kts`. Keep other tests out of that filter. Five or more failures in a round stop retries for the task, and a successful retry stays green. Do not stack a JUnit retry rule on top. Inspect first-attempt failures and wait for observable UI outcomes before changing timeouts.

After a red run, rerun only the failed classes:

```powershell
.\scripts\retest-failed.ps1
```

The script reads `app/build/test-results/testDebugUnitTest/TEST-*.xml`, collects classes with failures/errors, and invokes the single-class filter. Known intermittent classes: `PurchaseAdviceUiTest` (Windows temp-file handle release) and `KeywordLexiconUiTest` (Compose settle timing). If either flakes on a clean rerun, fix the test rather than adding retries.
