# 0016 · Issue #239 验收矩阵：开团活动四档筛选（可订中 / 待核实 / 全部 / 历史）

- 基线：`origin/master` `8a1d68f`（PR #254 合并提交）
- 分支：`fix/239-activity-stage-filter`
- 范围：四档分段、首页待核实兜底入口、活动编辑页「编辑商家」跳转商家详情、商家详情「正在开的团」区块。
- 约束：不改 `ActivityStageRules.derive` 语义；不回退 #244 低置信度直落待核实落库逻辑；不新增第三方依赖；不动 Room schema。

| AC 摘要 | 验证方式（真机 / 代码+单测） | 期望结果 | 单测覆盖用例名 | 真机结果 |
| --- | --- | --- | --- | --- |
| AC1 开团列表顶部分段展示「可订中 / 待核实 / 全部 / 历史」4 档；缺时间信息的活动稳定出现在「待核实」，角标数量正确 | 代码+单测；真机 uiautomator dump 分段条（`segment_BOOKABLE` / `segment_PENDING_VERIFICATION` / `segment_ALL` / `segment_HISTORY`） | 分段顺序固定为 可订中 → 待核实 → 全部 → 历史；待核实与可订中互斥；「全部」含待核实；待核实 chip 文案为「待核实 N」数量后缀 | `ActivityListAssemblerTest#pending_missingTimesWithUnknownBooking_goesToPending`；`ActivityListAssemblerTest#pending_aiLowConfidenceSummary_goesToPending`；`ActivityListAssemblerTest#pendingAndBookableAreDisjoint_allContainsPending`；`PendingVerificationSegmentUiTest#fourSegmentsRender_pendingChipCarriesCountSuffix`；`PendingVerificationSegmentUiTest#pendingSegmentShowsOnlyPendingActivity` | **PASS**（API 29 真机：`ac1_chips.png`/`ac1_chips.xml` 见 4 档「可订中 / 待核实 2 / 全部 / 历史」；`ac1_pending_list.png`/`ac1_pending_list.xml` 见缺时间活动「广工青团雪媚娘 · 截单以群通知为准」） |
| AC2 首页存在近 24 小时新捕获且未关闭的「待核实」活动时，开团区可见轻量提示卡片（标「时间待补」），一键直达处理；超过 24 小时或已关闭后自动退出首页兜底区 | 代码+单测；真机 dump `home_pending_verification` 卡片文案 | 卡片显示「待核实开团」「时间待补」「有 N 场待核实开团，去补全时间 →」；点击跳开团页并预选「待核实」档；超 24h / 已关闭 / 可订中活动不出现在兜底区；列表为空时整区隐藏 | `HomeGroupSummaryTest#pendingVerification_recentMissingTimesIsShown`；`HomeGroupSummaryTest#pendingVerification_olderThan24hIsHidden`；`HomeGroupSummaryTest#pendingVerification_closedActivityIsHidden`；`HomeGroupSummaryTest#pendingVerification_bookableActivityIsHidden`；`HomePendingVerificationSectionUiTest#pendingActivities_showEntryWithCountAndClickOpensGroupTab`；`HomePendingVerificationSectionUiTest#emptyList_hidesEntireSection`；`PendingVerificationSegmentUiTest#initialSegment_pending_selectedWithoutManualClick` | **PASS**（API 29 真机：`ac2_home.png`/`ac2_home.xml` 见「待核实开团 / 时间待补 / 有 2 场待核实开团，去补全时间 →」；`ac2_jumped.png`/`ac2_jumped.xml` 点后直达开团页且「待核实 2」自动高亮选中；超 24h/已关闭退出由单测覆盖） |
| AC3 编辑开团活动页点「编辑商家」准确跳转到该商家详情页（不是内联编辑弹窗 / 表单） | 代码+单测；真机点 `activity_edit_merchant` 后进入商家详情路由 | 回调带出归属商家 id；不渲染内联商家编辑面板；活动草稿保留在本页 | `GroupBuyActivityPolishUiTest#editMerchantButton_opensMerchantDetail_notInlineForm` | **PASS**（API 29 真机：`ac3_editor.png`/`ac3_editor.xml` 点「编辑商家」→ `ac3_merchant_detail.png`/`ac3_merchant_detail.xml` 直达「广工青团雪媚娘」商家详情页，无内联表单） |
| AC4 商家详情页新增「正在开的团」区块，展示该商家可订中 / 待开订 / 待核实活动，支持点进查看或跟团；无在开活动时整区隐藏 | 代码+单测；真机 dump `merchant_active_activities_section` 与 `merchant_active_activity_$index` 条目 | 仅列本商家、未归档且阶段为可订中 / 临近截单 / 待开订 / 待核实的活动；显示阶段 pill 与「N 场」；点击进入活动编辑 / 详情；无在开活动时区块不渲染 | `MerchantActiveActivitiesSectionUiTest#activeActivities_listedForMerchant_withStagePillAndClickOpensActivity`；`MerchantActiveActivitiesSectionUiTest#noActiveActivity_hidesEntireSection` | **PASS**（API 29 真机：`ac4_merchant_active2.png`/`ac4_merchant_active2.xml` 见「正在开的团 · 1 场 · 待核实」；`ac4_clicked.xml` 点击打开活动编辑页；`ac4_empty_merchant.png`/`ac4_empty_merchant.xml` 无在开活动商家整区隐藏） |
| AC5 列表聚合纯函数单测 + 首页 / 开团页 / 活动编辑页 / 商家详情页 Compose UI 测试全部通过；断网、无真实 AI Key 的 JVM 环境可跑绿 | 代码+单测（`testDebugUnitTest`，Robolectric）；不依赖外网与真实 AI Key | 归档 / ENDED 活动只进历史、不进待核实；可订中照旧按截单 → 开订 → 取餐排序；上述各页 UI 断言全绿 | `ActivityListAssemblerTest#history_endedAndArchived_neverGoesToPending`；`ActivityListAssemblerTest#bookable_sortedByCutoffOpenPickup`；AC1–AC4 所列全部 UI 测试 | **PASS**（全量 `--rerun-tasks` 1847 passed / 0 failed / 0 errors / 4 skipped） |

## 真机 dump 关键字段清单（供 uiautomator 核对）

- 分段条 chip（`FilterChip`）：
  - `segment_BOOKABLE` → 文案「可订中」
  - `segment_PENDING_VERIFICATION` → 文案「待核实 N」（N 为待核实活动数，例：「待核实 3」）
  - `segment_ALL` → 文案「全部」
  - `segment_HISTORY` → 文案「历史」
- 待核实空态文案：「暂无待核实活动：缺开团/截单时刻或 AI 低置信度落库的活动会先放这里，补全时间后自动移出」
- 首页兜底卡片：tag `home_pending_verification`；文案「待核实开团」「时间待补」「有 N 场待核实开团，去补全时间 →」
- 活动编辑页按钮：tag `activity_edit_merchant`；文案「编辑商家」
- 商家详情区块：tag `merchant_active_activities_section`；标题 tag `merchant_active_activities_header`，文案「正在开的团」；条目 tag `merchant_active_activity_$index`；阶段 pill 文案取 `ActivityStage.displayName`（可订中 / 临近截单 / 待开订 / 待核实）。
