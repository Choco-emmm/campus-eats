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
| `ui/` | Root shell & routes (`CampusEatsApp.kt`), 5-tab `home/HomeScreen.kt` + `home/ProfileTab.kt`, feature screens (`merchant/`, `eat/`, `meal/`, `groupbuy/`, `pricecheck/`, `capture/`, `share/`, `settings/`), shared `components/` & `theme/` |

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
- Root navigation is the five first-level tabs `首页` / `开团` / `商家` / `用餐记录` / `我的` (`HomeTab` in `ui/home/HomeScreen.kt`). The `商家` tab body is mounted through the `merchantManagementBody` slot and owned by `ui/merchant/MerchantManagementTab.kt` (filter state stays in the merchant feature package); the `MERCHANTS` sub-route reuses the same tab composable for entries reached from home / group-buy banners.
- Keep new feature state and route subgraphs extracted into their feature packages rather than growing `CampusEatsApp.kt`.
- Incoming `ACTION_SEND` / `ACTION_SEND_MULTIPLE` images land on `ui/share/ShareImageChooserSheet.kt` (识团 / 录跟团订单 / 记一餐 / 批量导入收藏) and only then fan out to `capture/` or `favorites/import`; never bind the share intent straight to one OCR flow.
- `WhatToEatTabBody` fixes the「今天吃什么」first-screen order: urgent cutoff banner (only when one exists) → flip card / empty guide → secondary quick-capture strip → price-check plans. Secondary sections stay on `surfaceContainer` without elevation; only the flip card uses `surface` + outline + elevation.
- Theme tokens live in `ui/theme/`: warm light scheme plus a warm roasted-coffee dark scheme following `isSystemInDarkTheme()` (`CampusEatsTheme(darkTheme = …)` pins it for tests). Prices, countdowns and counters use `TextStyle.tabularNumerals()`.

## Room schema rule for parallel branches

Parallel feature branches must not pre-allocate competing final `CampusEatsDatabase` version numbers. When merging branches that both alter Room tables, the integrator assigns `version = max + 1` once on the integration branch and exports a single consolidated schema JSON under `app/schemas/com.campuseats.storage.db.CampusEatsDatabase/`.

## Historical design artifacts

- Anonymized device samples: `docs/samples/device-capture-samples.md`
- Approved home-screen HTML prototype: git branch `prototype/home-interaction` (`prototypes/home-interaction-prototype.html`)
- Feasibility research notes: git branches `research/wechat-capture-feasibility` and `research/meituan-taobao-deals-feasibility`
