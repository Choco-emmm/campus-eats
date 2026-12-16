# Campus Eats Architecture Map

Single-module Android app (`:app`, Kotlin + Jetpack Compose Material 3 + Room + DataStore, `minSdk = 29`, `targetSdk = 35`). See `docs/adr/` for architectural decisions and `GLOSSARY.md` for domain terms.

## Package layout (`app/src/main/java/com/campuseats/`)

| Package | Responsibility |
|---|---|
| `core/` | Manual DI container (`AppContainer.kt`), `Clock`, `Money`, `ChannelLauncher`, `PlatformBridge` |
| `storage/` | Domain models (`DomainModels`, `MealModels`, `GroupBuyModels`, `PriceCheckModels`) and repositories (`Merchant`, `MealRecord`, `GroupBuy`, `CaptureLead`, `PriceCheckPlan`, `CaptureAuditLog`, `UserPreferences`) |
| `storage/db/` | Room `CampusEatsDatabase` + entities + DAOs + `RoomConverters`; exported schemas live in `app/schemas/` |
| `storage/backup/` | Dual-mode JSON export/import (`BackupService`, `BackupDtos`, `BackupStore`, `AndroidBackupDocumentStore`) |
| `capture/` | Offline OCR (`OcrEngine`, `MlKitChineseOcrEngine`), `BillParser`, `MealCaptureService`, `GroupBuyCaptureService`, `ShareTextParser`, `MerchantShareImporter`, `L2AssistedParseService`, `MealPhotoStore` |
| `parser/` | Pure-Kotlin L1 rules (`GroupBuyL1Parser`, `GroupBuyTimeParser`, `MerchantMatcher`, `MessageAggregator`, `SoftDeduplicator`, `Redactor`) + optional BYOK L2 (`OpenAiCompatibleL2Client`, `AndroidSecretStore`) |
| `recommend/` & `groupbuy/` | Flip-card recommendation engine (`RecommendationEngine`, `RecommendationService`) and urgent group-meal banner provider |
| `reminder/` | Price-check & group-buy `AlarmManager` schedulers, triggers, receivers, and `CalendarContract` fallback |
| `notify/` | `CampusEatsNotificationListenerService`, default-capture + source-blocklist `NotificationChannelPolicy`, `NotificationOrchestrator`, `NotificationGateway` |
| `ui/` | Root shell & routes (`CampusEatsApp.kt`), 4-tab `home/HomeScreen.kt` + `home/ProfileTab.kt`, feature screens (`merchant/`, `eat/`, `meal/`, `groupbuy/`, `pricecheck/`, `capture/`, `share/`, `settings/`), shared `components/` & `theme/` |

## Injectable seams (`core/AppContainer.kt`)

All external side effects are injected through `AppContainer` constructor parameters and have deterministic doubles in `app/src/test/java/com/campuseats/testutil/`:
- `Clock` (`FakeClock`)
- `ExternalLaunchPort` (`FakeExternalLaunchPort`)
- `ReminderPort` / `GroupBuyReminderPort` / `CalendarPort` (`FakeReminderPort`, `FakeGroupBuyReminderPort`, `FakeCalendarPort`)
- `ExpiryAlarmPort` / `AdviceAlarmPort` (`FakeExpiryAlarmPort`, `FakeAdviceAlarmPort`)
- `NotificationGateway` (`FakeNotificationGateway`)
- `OcrEngine` (`FakeOcrEngine`)
- `SecretStore` / `L2Transport` / `L2ParserClient` (`FakeSecretStore`, `FakeL2Transport`, `FakeL2ParserClient`)
- `MealPhotoPort` / `BackupFileStore` / `AndroidBackupDocumentStore` / `LocalKeywordStore` (implemented by `UserPreferencesRepository`, in-memory double `InMemoryLocalKeywordStore`)

## UI routing & slots

- `ui/CampusEatsApp.kt` owns `AppRoutes` and the `NavHost`, passing `HomeScreenSlots` into `ui/home/HomeScreen.kt`.
- A single `NavHost` uses one shared back stack. The root registers home as the start destination. Four feature graphs own the remaining 28 of 29 destinations.
  - `ui/groupbuy/GroupBuyNavGraph.kt` (5)
  - `ui/merchant/MerchantNavGraph.kt` (7)
  - `ui/settings/SettingsNavGraph.kt` (10)
  - `ui/meal/MealAndPantryNavGraph.kt` (6)
- Registration interleaves segments from these files. Follow `registerDestinations` in the root for the actual order. `NavigationBaselineUiTest` checks it and the arguments against `NavigationBaseline.kt`.
- `ui/home/DefaultHomeSlots.kt` assembles default tab content with `ui/groupbuy/GroupBuyHomeSlots.kt`. Keep both in the app composition so filters and lead drafts survive navigation. The root retains external input handling, shared state, calendar permission, insets and messages, with a 1,200-line limit.
- Root navigation is the four first-level tabs `今日` / `开团·囤货` / `商家` / `我的` (`HomeTab` in `ui/home/HomeScreen.kt`; ADR-0017 替代 ADR-0008 五 Tab). 用餐记录不再独占底部 Tab，经今日顶栏图标与我的页「用餐复盘」卡片双入口进入 `AppRoutes.MEAL_LEDGER`。The `商家` tab body is mounted through the `merchantManagementBody` slot and owned by `ui/merchant/MerchantManagementTab.kt` (filter state stays in the merchant feature package); the `MERCHANTS` sub-route reuses the same tab composable for entries reached from home / group-buy banners.
- Keep new feature state and route subgraphs extracted into their feature packages rather than growing `CampusEatsApp.kt`.
- Incoming `ACTION_SEND` / `ACTION_SEND_MULTIPLE` images 与顶栏常驻「+」、各 Tab 快捷识图统一交给 `capture/SmartCaptureRouter`（意图判定 + `ContextHint` 先验），再由它分派到 `capture/`（开团活动 / 用餐记录）、`order/` 或 `favorites/import`；UI 侧状态由 `ui/capture/SmartCaptureHost` 持有。`ui/share/ShareImportScreen.kt` 与 `ShareOrderPickScreen.kt` 仅作旧系统分享链路/测试直挂保留，生产不再直接绑定某个 OCR 流程。
- `TodayActionHomeBody` fixes the 今日 action-home first-screen order: 单行异常 / 紧急状态条（仅在出现时占位）→ 此刻能跟的团（无团折叠为单行）→ 今日待办（待取餐 + 临期囤货合区，无事项整区隐藏）→ 下一顿吃什么（`ui/eat/WhatToEatSection` 宿主，预留规则按钮槽位）。Secondary sections stay on `surfaceContainer` without elevation; only the flip card uses `surface` + outline + elevation.
- Theme tokens live in `ui/theme/`: warm light scheme plus a warm roasted-coffee dark scheme following `isSystemInDarkTheme()` (`CampusEatsTheme(darkTheme = …)` pins it for tests). Prices, countdowns and counters use `TextStyle.tabularNumerals()`.

## Room schema rule for parallel branches

Parallel feature branches must not pre-allocate competing final `CampusEatsDatabase` version numbers. When merging branches that both alter Room tables, the integrator assigns `version = max + 1` once on the integration branch and exports a single consolidated schema JSON under `app/schemas/com.campuseats.storage.db.CampusEatsDatabase/`.

## Historical design artifacts

- Anonymized device samples: `docs/samples/device-capture-samples.md`
- Approved home-screen HTML prototype: git branch `prototype/home-interaction` (`prototypes/home-interaction-prototype.html`)
- Feasibility research notes: git branches `research/wechat-capture-feasibility` and `research/meituan-taobao-deals-feasibility`
