# ADR-0016 / spec #235 逐条 AC 验收矩阵

每张 issue 的 AC 逐条一行。**PASS** = 有自动化测试且真机/代码核对通过；**FAIL** = 已实现但行为不符；**NOT_IMPLEMENTED** = 功能尚未落地。
证据列填：真机截图路径（`.workbuddy/device-evidence/...`）、uiautomator dump 文件名、或 `文件:行` 代码位置。

## #236

| # | AC 摘要（原文） | 验证方式 | 现状 | 证据 | 自动化测试 | 真机结果 |
|---|---|---|---|---|---|---|
| 1 | 编辑**发团来源**界面不再出现独立的「信号即开团」开关，仅保留清晰的两层配置与白话说明。 | 代码+单测+真机 | PASS | `t236_source_card.png`/`.xml`, `t236_edit_dialog.png`/`.xml` | `WatchSourceEditDialog236UiTest` | PASS（卡片无「信号即开团」开关，弹窗清晰分两步配白话说明） |
| 2 | 旧版本开启了「信号即开团」的**发团来源**经数据库迁移或全量备份导入后自动变为「收到即触发」，原有自动成场行为不回退。 | 代码+单测+真机 | PASS | `CampusEatsDatabase.kt` (`MIGRATION_32_33`), `BackupService.kt` | `WatchSourceConfig236Test#migration32To33_promotesSignalCreatesActivityToAnyNotification`, `WatchSourceConfig236Test#backupImport_legacySignalCreatesActivity_migratesToAnyNotificationAndAutoCreatesActivity`, `BackupServiceTest` | PASS（API 29 真机 32→33 平滑迁移启动零崩溃） |
| 3 | 「按条件触发」里的触发词默认跟随全局开团词，修改或恢复全局词表后与外层卡片状态展示完全一致，不再出现外层显示跟随全局而内部为空输入框的矛盾。 | 代码+单测+真机 | PASS | `t236_source_card.xml`, `t236_edit_dialog.xml` | `WatchSourceConfig236Test#restoreGlobalKeywords_syncsBothKeywordListOpenAndTriggerKeywords`, `WatchSourceEditDialog236UiTest` | PASS（外层「词表：跟随全局开团词（11 词）」与弹窗内 11 个开团触发词严格一致） |
| 4 | 小屏下「编辑发团来源」弹窗可顺畅滚动，底部操作按钮固定在底部、单行清晰展示且不裁切输入框。 | 代码+单测+真机 | PASS | `t236_edit_dialog.png`/`.xml` | `WatchSourceEditDialog236UiTest` | PASS（底部「解绑 / 恢复全局词表 / 取消 / 保存」固定在滚动区外、单行不折行、不裁切） |
| 5 | Room 迁移测试、全量备份往返测试、编排触发测试与编辑弹窗 Compose UI 测试全部通过。 | 单测+Lint | PASS | `task-315.log`, `task-329.log` | `WatchSourceConfig236Test` (3), `BackupServiceTest` (71), `WatchSourceEditDialog236UiTest` (1), `SourceTriggerConfigUiTest` (2), `WatchSourceTriggerSummaryTest` (5), `WatchCaptureServiceTest` (36), `lintDebug` (0 errors) | PASS |

## #237

| # | AC 摘要（原文） | 验证方式 | 现状 | 证据 | 自动化测试 | 真机结果 |
|---|---|---|---|---|---|---|
| 1 | **商家详情页**与编辑**发团来源**入口均可保存与回显**发团规律说明**，数据库迁移与全量备份往返无损。 | 代码+单测+UI测试 | PASS | `MerchantDetailScreen.kt`, `MerchantRepository.kt`, `CampusEatsDatabase.kt` (v30) | `NoteRouting237Test#ac1_ac2_ruleNote_persistsInFullBackup_andStrippedInCampusTemplate`, `NoteRouting237UiTest#merchantDetailAndWatchSourceDialog_bothEditRuleNote` | 单测+Compose UI 全绿（真机留待合批 v33+ 复验以避免 Room 33→32 降级清库） |
| 2 | 同校清单模板按既有规则剥离**发团规律说明**（与**商家备注**同口径），模板文件中不含个人发团规律文本。 | 代码+单测 | PASS | `BackupService.kt` | `NoteRouting237Test#ac1_ac2_ruleNote_persistsInFullBackup_andStrippedInCampusTemplate` | PASS |
| 3 | 模型设置「允许将商家备注用于 AI 推荐与采购」默认开启；开启时**商家备注**出现在推荐/采购/偏好 AI 上下文中，关闭时彻底不出现；**商家备注**在任何情况下都不出现在后台**AI 托管**外发载荷中。 | 代码+单测+UI测试 | PASS | `ModelSettingsScreen.kt`, `RecommendationPromptBuilder.kt`, `PurchaseContextBuilder.kt`, `TasteProfileService.kt`, `GroupBuyCaptureService.kt` | `NoteRouting237Test#ac3_ac4_recommendationAndPurchaseContext_respectMerchantNotesToggle_andExcludeRuleNote`, `NoteRouting237Test#ac3_ac5_hostedBatch_respectsRedactionToggle_logsAuditAccurately_andNeverLeaksMerchantNotes`, `NoteRouting237UiTest#modelSettings_merchantNotesSwitch_defaultsOnAndToggles` | PASS |
| 4 | **发团规律说明**不进入**AI 每日推荐**或**AI 采购建议**上下文。 | 代码+单测 | PASS | `RecommendationPromptBuilder.kt`, `PurchaseContextBuilder.kt` | `NoteRouting237Test#ac3_ac4_recommendationAndPurchaseContext_respectMerchantNotesToggle_andExcludeRuleNote` | PASS |
| 5 | 关闭全局「发往 AI 前本地脱敏」后，后台**AI 托管**实际按原文外发且审计日志如实标记为未脱敏；开启时保留校园楼栋取餐点并隐藏手机号/长订单号/房间号。 | 代码+单测 | PASS | `GroupBuyCaptureService.kt`, `AuditedL2Transport.kt` | `NoteRouting237Test#ac3_ac5_hostedBatch_respectsRedactionToggle_logsAuditAccurately_andNeverLeaksMerchantNotes` | PASS |
| 6 | 推荐/采购授权测试、托管脱敏回归测试、Room 迁移测试与模型设置 UI 测试全部通过。 | 单测+Lint | PASS | `task-436.log` | `NoteRouting237Test` (3), `NoteRouting237UiTest` (2), `lintDebug` (0 errors) | PASS |

## #238

| # | AC 摘要（原文） | 验证方式 | 现状 | 证据 | 自动化测试 | 真机结果 |
|---|---|---|---|---|---|---|
| 1 | **AI 托管**与**AI 识图**外发载荷包含该**商家**的预订窗口摘要与**发团规律说明**，**AI 托管**额外包含今日已截团活动摘要。 | 代码+端到端单测 | PASS | `GroupBuyCaptureService.kt` (`buildHostedContext`, `buildVisionMerchantContext`), `GroupBuyRepository.kt` (`listTodayClosedOrCutoffActivities`) | `HostedContextAndCutoff238Test#ac1_ac2_hostedAndVisionPayloads_includeWindowsRuleNoteAndTodayClosed_andRoutePostCutoff` | PASS（端到端验证托管与识图均含窗口摘要+发团规律，托管含今日已截团摘要且不泄露私人备注） |
| 2 | 当天午饭已截团后，团长在群里发无日期的新开团通知时：**AI 托管**能按上下文与窗口正确归入明日午饭或加开场次，纯取餐提示则跳过不建活动。 | 代码+端到端单测 | PASS | `GroupBuyCaptureService.kt` (`hostedDraft` 锚点改取 `pickupAt ?: cutoffAt ?: openAt`) | `HostedContextAndCutoff238Test#ac1_ac2_hostedAndVisionPayloads_includeWindowsRuleNoteAndTodayClosed_andRoutePostCutoff` | PASS（无日期新开团落明日午饭，纯取餐提示 SKIP 不建活动） |
| 3 | 纯本地规则在当日活动已截团且当前时刻已落入下一场预订窗口时自动新建下一场活动；未落入下一场窗口时也不覆写或硬合并进已截团活动。 | 代码+端到端单测 | PASS | `GroupBuyCaptureService.kt` (`buildWatchDraft`), `GroupBuyRepository.kt` (`findMergeable`, `findProtected`) | `HostedContextAndCutoff238Test#ac3_localRules_afterTodayCutoff_createsNextWindowSessionOrNewSessionWithoutOverwritingClosed` | PASS（落入次日窗口建次日午饭；未落入窗口建新场不覆写旧截单活动） |
| 4 | 端到端编排测试与主动识图上下文测试全部通过。 | 单测+Lint | PASS | `task-492.log` | `HostedContextAndCutoff238Test` (2), `GroupBuyHostedCaptureTest`, `BookingRulesCaptureTest`, `WatchCaptureServiceTest` (合计 41/41 绿), `lintDebug` (0 errors) | PASS |

## #239

| # | AC 摘要（原文） | 验证方式 | 现状 | 证据 | 自动化测试 | 真机结果 |
|---|---|---|---|---|---|---|
| 1 | 开团列表顶部展示「可订中 / 待核实 / 全部 / 历史」4 个分段，缺时间信息的活动稳定出现在「待核实」中且显示正确角标数。 | 代码+单测+真机 | PASS | `ac1_chips.png`/`.xml`, `ac1_pending_list.png`/`.xml` | `ActivityListAssemblerTest`, `PendingVerificationSegmentUiTest` | PASS（4 档与待核实 2 角标、缺时间活动均正常） |
| 2 | 存在近 24 小时新捕获且未关闭的「待核实」活动时，首页开团区可见轻量提示或卡片并支持一键直达处理；超过 24 小时或已关闭后自动退出首页兜底区。 | 代码+单测+真机 | PASS | `ac2_home.png`/`.xml`, `ac2_jumped.png`/`.xml` | `HomeGroupSummaryTest`, `HomePendingVerificationSectionUiTest`, `PendingVerificationSegmentUiTest` | PASS（首页显示待核实开团卡片，点后直达并高亮待核实档） |
| 3 | 编辑**开团活动**点击「编辑商家」准确跳转至对应**商家详情页**。 | 代码+单测+真机 | PASS | `ac3_editor.png`/`.xml`, `ac3_merchant_detail.png`/`.xml` | `GroupBuyActivityPolishUiTest#editMerchantButton_opensMerchantDetail_notInlineForm` | PASS（直达商家详情页，无内联表单） |
| 4 | **商家详情页**展示该商家当前可订中/待开订/待核实的**开团活动**，无在开活动时自然隐藏或给轻量空态。 | 代码+单测+真机 | PASS | `ac4_merchant_active2.png`/`.xml`, `ac4_clicked.xml`, `ac4_empty_merchant.png`/`.xml` | `MerchantActiveActivitiesSectionUiTest` | PASS（有活动显示「正在开的团」且可点进；无活动整区隐藏） |
| 5 | 列表聚合纯函数单测与首页、开团页、活动编辑页、商家详情页 Compose UI 测试全部通过。 | 全量单测 | PASS | `r1c-239-rerun.log` | 1847 passed / 0 failed / 0 errors / 4 skipped | PASS |

## #240

| # | AC 摘要（原文） | 验证方式 | 现状 | 证据 | 自动化测试 | 真机结果 |
|---|---|---|---|---|---|---|
| 1 | 预订窗口编辑弹窗不再要求手敲 `HH:mm` 或手输 `0/1` 天；点击快捷预设可一步填入对应开订/截单时刻与跨日设置。 | 代码+单测+真机 | PASS | `t240_dialog_open.png`/`.xml`, `t240_preset.png`/`.xml` | `MerchantDetailBookingWindowUiTest#presetChip_fillsTimesAndCrossDayOffsetInOneTap_andUpdatesPreview` | PASS（无 `HH:mm`/`0/1` 输入框，一键预设填入 20:00→11:00 与前一天开订） |
| 2 | 点击开订或截单时间弹出时间选择器，选中「20:00 开订 / 11:00 截单」时自动切换为「前一天开订」。 | 代码+单测+真机 | PASS | `t240_timepicker.png`/`.xml` | `BookingRuleEditorModelTest#inferOpenDayOffset_switchesSameDayToPreviousDayWhenOpenAfterCutoff`, `MerchantDetailBookingWindowUiTest#timePicker_selecting2000OpenAnd1100Cutoff_autoSwitchesToPreviousDay` | PASS（点开订时间弹出 M3 `TimePicker`，20:00/11:00 自动切前一天开订） |
| 3 | 弹窗底部白话预览随重复周期、开订/截单时刻与提前天数实时更新，保存后规则与既有预订窗口解析器 100% 兼容。 | 代码+单测+真机 | PASS | `t240_preset.png`/`.xml` | `BookingRuleEditorModelTest#formatBookingRulePreview_rendersDailyWeeklyMonthlyAndOffsets`, `BookingRuleEditorModelTest#savedPresetRule_is100PercentCompatibleWithBookingWindowResolver`, `MerchantDetailBookingWindowUiTest#weeklyRuleWithCustomOffset_updatesPreviewAndPersists` | PASS（实时渲染「每天：前一天 20:00 开订 → 当天 11:00 截单」，解析器 100% 兼容） |
| 4 | 跨日自动推断与预览文案单测及预订窗口编辑器 Compose UI 测试全部通过。 | 单测+Lint | PASS | `task-195.log` | `BookingRuleEditorModelTest` (5), `MerchantDetailBookingWindowUiTest` (4), `lintDebug` (0 errors) | PASS（9/9 绿） |

## #241

| # | AC 摘要（原文） | 验证方式 | 现状 | 证据 | 自动化测试 | 真机结果 |
|---|---|---|---|---|---|---|
| 1 | **AI 识图**为尚未配置预订窗口的校园团餐商家落成带明确开订/截单时间的活动后，展示轻量预订窗口建议条；点击一键应用后立即写入商家预订窗口并可正常生效。 | 代码+单测+UI测试 | PASS | `BookingWindowSuggestionEvaluator.kt`, `BookingWindowSuggestionBar.kt`, `GroupBuyCaptureService.kt` | `BookingWindowSuggestion241Test#ac1_activeVision_unconfiguredMerchant_proposesNewWindowAndResolvesCleanly`, `BookingWindowSuggestion241UiTest#suggestionBar_oneTapApply_writesRuleAndDismisses` | PASS |
| 2 | 已有预订窗口且新活动时间与现有窗口基本一致时，不展示打扰建议条；明显偏离时展示更新建议条，用户忽略后原窗口规则保持原样不被静默改写。 | 代码+单测+UI测试 | PASS | `BookingWindowSuggestionEvaluator.kt` (`SIGNIFICANT_DEVIATION_MINUTES = 30`) | `BookingWindowSuggestion241Test#ac2_existingWindowConsistent_returnsNull_andSignificantDeviation_proposesUpdate`, `BookingWindowSuggestion241UiTest#suggestionBar_dismiss_leavesExistingRulesUntouched` | PASS |
| 3 | 同商家同餐段连续 ≥2 次开团呈现稳定时间规律且未配置窗口时，触发轻量建议条。 | 代码+单测 | PASS | `BookingWindowSuggestionEvaluator.kt` (`CONSISTENT_HISTORY_MIN_COUNT = 2`) | `BookingWindowSuggestion241Test#ac3_twoConsistentConsecutiveSessions_withoutConfiguredWindow_triggersSuggestion` | PASS |
| 4 | 建议评估纯函数单测与落活动后建议条一键应用 Compose UI 测试全部通过。 | 单测+Lint | PASS | `task-522.log` | `BookingWindowSuggestion241Test` (3), `BookingWindowSuggestion241UiTest` (2), 联动 `#238/#240` 共 16/16 绿, `lintDebug` (0 errors) | PASS |

