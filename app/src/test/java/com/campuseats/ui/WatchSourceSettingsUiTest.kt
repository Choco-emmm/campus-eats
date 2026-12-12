package com.campuseats.ui

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import com.campuseats.parser.ParseMode
import com.campuseats.parser.StoredKeywordList
import com.campuseats.parser.TriggerAttachmentKind
import com.campuseats.parser.TriggerMode
import com.campuseats.parser.WatchSourceType
import com.campuseats.storage.CaptureAuditLog
import com.campuseats.ui.settings.WatchSourceAddCallback
import com.campuseats.storage.ChannelEntry
import com.campuseats.storage.ChannelPlatform
import com.campuseats.storage.Merchant
import com.campuseats.storage.MerchantProfile
import com.campuseats.storage.MerchantStance
import com.campuseats.storage.PickupPoint
import com.campuseats.storage.SupplyMode
import com.campuseats.storage.WatchSource
import com.campuseats.testutil.waitForText
import com.campuseats.ui.settings.NotifyCaptureSettingsScreen
import com.campuseats.ui.settings.WatchSourceTriggerConfigCallback
import com.google.common.truth.Truth.assertThat
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.ZoneId

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class WatchSourceSettingsUiTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val now = 1_760_000_000_000L

    private fun profile(id: String, name: String): MerchantProfile = MerchantProfile(
        merchant = Merchant(
            id = id,
            name = name,
            aliases = emptyList(),
            supplyMode = SupplyMode.CAMPUS_GROUP_MEAL,
            stance = MerchantStance.TO_EXPLORE,
            noteUrl = null,
            isArchived = false,
            deletedAtEpochMillis = null,
            createdAtEpochMillis = now,
            updatedAtEpochMillis = now,
        ),
        channels = listOf(
            ChannelEntry(
                id = "c-$id",
                merchantId = id,
                platform = ChannelPlatform.WECHAT_GROUP,
                label = "群接龙",
                rawTarget = "campus-eats://group/$id",
                isPreferred = true,
                createdAtEpochMillis = now,
            )
        ),
        groups = emptyList(),
    )

    private fun render(
        global: StoredKeywordList = StoredKeywordList.seed(),
        watchSources: List<WatchSource> = emptyList(),
        merchants: List<MerchantProfile> = emptyList(),
        points: List<PickupPoint> = emptyList(),
        auditLogs: List<CaptureAuditLog> = emptyList(),
        alertsEnabled: Boolean = true,
        onToggleAlerts: (Boolean) -> Unit = {},
        onAdd: WatchSourceAddCallback = { _, _, _, _, _, _, _, _, _, _, _ -> },
        onRemove: (String) -> Unit = {},
        onUpdatePoints: (String, List<String>) -> Unit = { _, _ -> },
        onUpdateKeywords: (String, StoredKeywordList) -> Unit = { _, _ -> },
        onUpdateTriggerConfig: WatchSourceTriggerConfigCallback = { _, _, _, _, _, _, _ -> },
        onOpenMerchant: (String) -> Unit = {},
    ) {
        composeRule.setContent {
            NotifyCaptureSettingsScreen(
                permissionGranted = true,
                ignoredSources = emptyList(),
                watchSources = watchSources,
                merchants = merchants,
                pickupPoints = points,
                globalKeywords = global,
                captureAlertsEnabled = alertsEnabled,
                onToggleCaptureAlerts = onToggleAlerts,
                onAddWatchSource = onAdd,
                onRemoveWatchSource = onRemove,
                onUpdateWatchSupportedPoints = onUpdatePoints,
                onUpdateWatchKeywords = onUpdateKeywords,
                onUpdateWatchTriggerConfig = onUpdateTriggerConfig,
                onOpenMerchant = onOpenMerchant,
                auditLogs = auditLogs,
                zoneId = ZoneId.of("Asia/Shanghai"),
                onBack = {},
                onOpenPermissionSettings = {},
                onRemoveIgnoredSource = {},
                onClearAuditLogs = {},
            )
        }
    }

    @Test
    fun addsWatchSourceWithPickedMerchantAndType() {
        var added: Pair<Triple<String, String, WatchSourceType>, Pair<StoredKeywordList, List<String>>>? = null
        render(
            merchants = listOf(profile("m-1", "吐司店")),
            onAdd = { merchantId, name, type, keywords, pointIds, _, _, _, _, _, _ ->
                added = Triple(merchantId, name, type) to (keywords to pointIds)
            },
        )

        composeRule.onNodeWithTag("watch_source_name").performScrollTo().performTextInput("吐司店团购群")
        composeRule.onNodeWithTag("watch_type_MERCHANT_DM").performScrollTo().performClick()
        composeRule.onNodeWithTag("watch_merchant_m-1").performScrollTo().performClick()
        composeRule.onNodeWithTag("watch_add").performScrollTo().performClick()

        assertThat(added?.first?.first).isEqualTo("m-1")
        assertThat(added?.first?.second).isEqualTo("吐司店团购群")
        assertThat(added?.first?.third).isEqualTo(WatchSourceType.MERCHANT_DM)
        assertThat(added?.second?.second).isEmpty()
        // 绑定即复制当前全局词表快照。
        assertThat(added?.second?.first?.open).isEqualTo(StoredKeywordList.seed().open)
    }

    @Test
    fun addFormMultiSelectsPickupPointsAndPassesOrderedSet() {
        var addedPointIds: List<String>? = null
        render(
            merchants = listOf(profile("m-1", "吐司店")),
            points = listOf(point("pp-1", "三饭"), point("pp-2", "南门")),
            onAdd = { _, _, _, _, pointIds, _, _, _, _, _, _ -> addedPointIds = pointIds },
        )

        composeRule.onNodeWithTag("watch_source_name").performScrollTo().performTextInput("吐司店团购群")
        composeRule.onNodeWithTag("watch_merchant_m-1").performScrollTo().performClick()
        composeRule.onNodeWithTag("watch_add_point_${"pp-2".hashCode()}").performScrollTo().performClick()
        composeRule.onNodeWithTag("watch_add_point_${"pp-1".hashCode()}").performScrollTo().performClick()
        composeRule.onNodeWithTag("watch_add").performScrollTo().performClick()

        assertThat(addedPointIds).containsExactly("pp-1", "pp-2")
    }

    @Test
    fun addFormDeselectingChipClearsPointSelection() {
        var addedPointIds: List<String>? = null
        render(
            merchants = listOf(profile("m-1", "吐司店")),
            points = listOf(point("pp-1", "三饭")),
            onAdd = { _, _, _, _, pointIds, _, _, _, _, _, _ -> addedPointIds = pointIds },
        )

        composeRule.onNodeWithTag("watch_source_name").performScrollTo().performTextInput("吐司店团购群")
        composeRule.onNodeWithTag("watch_merchant_m-1").performScrollTo().performClick()
        composeRule.onNodeWithTag("watch_add_point_${"pp-1".hashCode()}").performScrollTo().performClick()
        composeRule.onNodeWithTag("watch_add_point_${"pp-1".hashCode()}").performScrollTo().performClick()
        composeRule.onNodeWithTag("watch_add").performScrollTo().performClick()

        assertThat(addedPointIds).isEmpty()
    }

    private fun point(id: String, name: String): PickupPoint = PickupPoint(
        id = id,
        name = name,
        aliases = emptyList(),
        sortOrder = 0,
        createdAtEpochMillis = now,
        updatedAtEpochMillis = now,
    )

    @Test
    fun existingSourceShowsPointsSummaryAndCanClearThem() {
        val target = WatchSource(
            id = "w-3",
            merchantId = "m-1",
            sourceName = "吐司店团购群",
            sourceType = WatchSourceType.GROUP_CHAT,
            enabled = true,
            keywordList = StoredKeywordList(),
            pickupPointIds = listOf("pp-1", "pp-2"),
            createdAtEpochMillis = now,
        )
        var updatedPointIds: List<String>? = null
        render(
            watchSources = listOf(target),
            merchants = listOf(profile("m-1", "吐司店")),
            points = listOf(point("pp-1", "三饭"), point("pp-2", "南门")),
            onUpdatePoints = { _, pointIds -> updatedPointIds = pointIds },
        )

        composeRule.onNodeWithText("取餐点：三饭、南门").performScrollTo()
        composeRule.onNodeWithTag("watch_points_${"w-3".hashCode()}").performScrollTo().performClick()
        composeRule.onNodeWithTag("watch_point_edit_${"pp-1".hashCode()}").performClick()
        composeRule.onNodeWithTag("watch_point_edit_${"pp-2".hashCode()}").performClick()
        composeRule.onNodeWithTag("watch_points_save").performClick()

        assertThat(updatedPointIds).isEmpty()
    }

    @Test
    fun existingWatchSourceShowsGroupListAndCanEditThem() {
        val target = WatchSource(
            id = "w-2",
            merchantId = "m-1",
            sourceName = "吐司店团购群",
            sourceType = WatchSourceType.GROUP_CHAT,
            enabled = true,
            keywordList = StoredKeywordList(block = listOf("食堂通知")),
            createdAtEpochMillis = now,
        )
        var updated: Pair<String, StoredKeywordList>? = null
        render(
            watchSources = listOf(target),
            merchants = listOf(profile("m-1", "吐司店")),
            onUpdateKeywords = { id, keywords -> updated = id to keywords },
        )

        composeRule.onNodeWithText("群词表：开团 0 · 停接 0 · 屏蔽 1").performScrollTo()
        composeRule.onNodeWithTag("watch_keywords_${"w-2".hashCode()}").performScrollTo().performClick()
        composeRule.onNodeWithTag("watch_keywords_block_input").performTextReplacement("食堂通知，外卖红包")
        composeRule.onNodeWithTag("watch_keywords_save").performClick()

        assertThat(updated?.first).isEqualTo("w-2")
        assertThat(updated?.second?.block).containsExactly("食堂通知", "外卖红包").inOrder()
    }

    @Test
    fun existingWatchSourceRestoreGlobalOverridesGroupList() {
        val global = StoredKeywordList(
            open = listOf("开团", "接龙"),
            stop = listOf("截单"),
            block = listOf("广告"),
        )
        val target = WatchSource(
            id = "w-4",
            merchantId = "m-1",
            sourceName = "吐司店团购群",
            sourceType = WatchSourceType.GROUP_CHAT,
            enabled = true,
            keywordList = StoredKeywordList(open = listOf("出炉"), stop = emptyList(), block = emptyList()),
            createdAtEpochMillis = now,
        )
        var restored: StoredKeywordList? = null
        render(
            global = global,
            watchSources = listOf(target),
            merchants = listOf(profile("m-1", "吐司店")),
            onUpdateKeywords = { _, keywords -> restored = keywords },
        )

        composeRule.onNodeWithTag("watch_keywords_${"w-4".hashCode()}").performScrollTo().performClick()
        composeRule.onNodeWithTag("watch_keywords_restore_global").performClick()

        assertThat(restored).isEqualTo(global)
        assertThat(restored?.open).doesNotContain("出炉")
    }

    @Test
    fun existingWatchSourceCanBeRemovedFromSettings() {
        val target = WatchSource(
            id = "w-1",
            merchantId = "m-1",
            sourceName = "吐司店团购群",
            sourceType = WatchSourceType.GROUP_CHAT,
            enabled = true,
            keywordList = StoredKeywordList(),
            createdAtEpochMillis = now,
        )
        var removed: String? = null
        render(watchSources = listOf(target), merchants = listOf(profile("m-1", "吐司店")), onRemove = { removed = it })

        composeRule.onNodeWithText("吐司店团购群").performScrollTo()
        composeRule.onNodeWithTag("watch_remove_${"w-1".hashCode()}").performScrollTo().performClick()

        assertThat(removed).isEqualTo("w-1")
    }

    @Test
    fun sourceRowJumpFiresOpenMerchantCallback() {
        val target = WatchSource(
            id = "w-1",
            merchantId = "m-1",
            sourceName = "吐司店团购群",
            sourceType = WatchSourceType.GROUP_CHAT,
            enabled = true,
            keywordList = StoredKeywordList(),
            createdAtEpochMillis = now,
        )
        var openedMerchantId: String? = null
        render(
            watchSources = listOf(target),
            merchants = listOf(profile("m-1", "吐司店")),
            onOpenMerchant = { openedMerchantId = it },
        )

        composeRule.onNodeWithTag("watch_open_${"w-1".hashCode()}").performScrollTo().performClick()
        assertThat(openedMerchantId).isEqualTo("m-1")
    }

    @Test
    fun alertsSwitchReflectsAndTogglesPreference() {
        var enabled: Boolean? = null
        render(alertsEnabled = true, onToggleAlerts = { enabled = it })

        composeRule.onNodeWithTag("capture_alerts_switch").performScrollTo().performClick()

        assertThat(enabled).isFalse()
    }

    private class Recorded(
        val merchantId: String,
        val sourceName: String,
        val triggerMode: TriggerMode,
        val parseMode: ParseMode,
        val triggerAtAll: Boolean,
        val senders: List<String>,
        val attachments: List<TriggerAttachmentKind>,
        val keywords: List<String>,
    )

    private fun recentLog(id: String, title: String) = CaptureAuditLog(
        id = id,
        sourceName = null,
        channelId = null,
        title = title,
        bodyPreview = null,
        outcome = "LeadCreated",
        cleaned = false,
        leadId = "lead-$id",
        activityId = null,
        rejectReason = null,
        createdAtEpochMillis = now,
    )

    @Test
    fun recentSourceSelect_fillsGroupNameAndSubmitsConditionalLocalDefaults() {
        // AC5：最近来源列出可绑定会话，选用后自动带入精准群名；AC1：新来源默认按条件触发 + 纯本地。
        var added: Recorded? = null
        render(
            merchants = listOf(profile("m-1", "吐司店")),
            auditLogs = listOf(recentLog("1", "吐司店团购群")),
            onAdd = { mid, name, _, _, _, tm, pm, atAll, senders, attachments, keywords ->
                added = Recorded(mid, name, tm, pm, atAll, senders, attachments, keywords)
            },
        )

        composeRule.onNodeWithTag("watch_recent_${"吐司店团购群".hashCode()}")
            .performScrollTo()
            .performClick()
        composeRule.onNodeWithTag("watch_merchant_m-1").performScrollTo().performClick()
        composeRule.onNodeWithTag("watch_add").performScrollTo().performClick()

        assertThat(added?.merchantId).isEqualTo("m-1")
        assertThat(added?.sourceName).isEqualTo("吐司店团购群")
        assertThat(added?.triggerMode).isEqualTo(TriggerMode.CONDITIONAL)
        assertThat(added?.parseMode).isEqualTo(ParseMode.LOCAL_ONLY)
        assertThat(added?.triggerAtAll).isFalse()
        assertThat(added?.senders).isEmpty()
        assertThat(added?.attachments).isEmpty()
        assertThat(added?.keywords).isEmpty()
    }

    @Test
    fun wizardSubmitsSelectedTriggerParseModeAndConditions() {
        // AC1：触发方式 / 解析方式可分别切换；AC3：按条件触发的发送人、附件、触发词随向导一次提交。
        var added: Recorded? = null
        render(
            merchants = listOf(profile("m-1", "吐司店")),
            onAdd = { mid, name, _, _, _, tm, pm, atAll, senders, attachments, keywords ->
                added = Recorded(mid, name, tm, pm, atAll, senders, attachments, keywords)
            },
        )

        composeRule.onNodeWithTag("watch_source_name").performScrollTo().performTextInput("吐司店团购群")
        composeRule.onNodeWithTag("watch_merchant_m-1").performScrollTo().performClick()
        composeRule.onNodeWithTag("watch_parse_mode_AI_HOSTED").performScrollTo().performClick()
        composeRule.onNodeWithTag("watch_trigger_at_all").performScrollTo().performClick()
        composeRule.onNodeWithTag("watch_trigger_senders").performTextInput("客服小王, 阿莉")
        composeRule.onNodeWithTag("watch_trigger_attachment_MINI_PROGRAM").performScrollTo().performClick()
        composeRule.onNodeWithTag("watch_trigger_keywords").performTextInput("接龙, 开团")
        composeRule.onNodeWithTag("watch_add").performScrollTo().performClick()

        assertThat(added?.sourceName).isEqualTo("吐司店团购群")
        assertThat(added?.triggerMode).isEqualTo(TriggerMode.CONDITIONAL)
        assertThat(added?.parseMode).isEqualTo(ParseMode.AI_HOSTED)
        assertThat(added?.triggerAtAll).isTrue()
        assertThat(added?.senders).containsExactly("客服小王", "阿莉")
        assertThat(added?.attachments).containsExactly(TriggerAttachmentKind.MINI_PROGRAM)
        assertThat(added?.keywords).containsExactly("接龙", "开团")
    }

    @Test
    fun wizardSelectsAnyNotificationTriggerModeAndSubmitsIt() {
        // AC4：收到即触发方式可在向导中选定并提交，不依赖关键词或条件勾选。
        var added: Recorded? = null
        render(
            merchants = listOf(profile("m-1", "吐司店")),
            onAdd = { mid, name, _, _, _, tm, pm, atAll, senders, attachments, keywords ->
                added = Recorded(mid, name, tm, pm, atAll, senders, attachments, keywords)
            },
        )

        composeRule.onNodeWithTag("watch_source_name").performScrollTo().performTextInput("客服小王")
        composeRule.onNodeWithTag("watch_merchant_m-1").performScrollTo().performClick()
        composeRule.onNodeWithTag("watch_trigger_mode_ANY_NOTIFICATION").performScrollTo().performClick()
        composeRule.onNodeWithTag("watch_add").performScrollTo().performClick()

        assertThat(added?.triggerMode).isEqualTo(TriggerMode.ANY_NOTIFICATION)
        assertThat(added?.parseMode).isEqualTo(ParseMode.LOCAL_ONLY)
    }

    @Test
    fun activeConditionSource_doesNotShowPausedParseBadge() {
        val active = WatchSource(
            id = "w-5",
            merchantId = "m-1",
            sourceName = "吐司店团购群",
            sourceType = WatchSourceType.GROUP_CHAT,
            enabled = true,
            triggerMode = TriggerMode.CONDITIONAL,
            triggerKeywords = listOf("开团"),
            createdAtEpochMillis = now,
        )
        render(watchSources = listOf(active), merchants = listOf(profile("m-1", "吐司店")))
        composeRule.onNodeWithText("未设置触发条件 · 暂不解析").assertDoesNotExist()
    }

    @Test
    fun emptyConditionSource_showsPausedParseBadge() {
        // 空条件来源在列表上必须显式标出「未设置触发条件 · 暂不解析」，不能静默失效。
        val paused = WatchSource(
            id = "w-5",
            merchantId = "m-1",
            sourceName = "吐司店团购群",
            sourceType = WatchSourceType.GROUP_CHAT,
            enabled = true,
            triggerMode = TriggerMode.CONDITIONAL,
            triggerKeywords = emptyList(),
            createdAtEpochMillis = now,
        )
        render(watchSources = listOf(paused), merchants = listOf(profile("m-1", "吐司店")))
        composeRule.onNodeWithText("未设置触发条件 · 暂不解析").assertExists()
    }

    @Test
    fun configuredSource_triggerButtonOpensDialog_savingAnyNotificationWritesBackAndSummaryUpdates() {
        // 已配置来源点「触发」打开既有弹窗；改选收到即触发保存后回写仓储，行摘要同步切换。
        val target = WatchSource(
            id = "w-6",
            merchantId = "m-1",
            sourceName = "吐司店团购群",
            sourceType = WatchSourceType.GROUP_CHAT,
            enabled = true,
            triggerMode = TriggerMode.CONDITIONAL,
            parseMode = ParseMode.LOCAL_ONLY,
            triggerKeywords = listOf("开团"),
            createdAtEpochMillis = now,
        )
        var submitted: Recorded? = null
        val rendered = mutableStateOf(listOf(target))

        composeRule.setContent {
            NotifyCaptureSettingsScreen(
                permissionGranted = true,
                ignoredSources = emptyList(),
                watchSources = rendered.value,
                merchants = listOf(profile("m-1", "吐司店")),
                pickupPoints = emptyList(),
                globalKeywords = StoredKeywordList(),
                captureAlertsEnabled = true,
                onToggleCaptureAlerts = {},
                onAddWatchSource = { _, _, _, _, _, _, _, _, _, _, _ -> },
                onRemoveWatchSource = {},
                onToggleWatchSource = { _, _ -> },
                onUpdateWatchKeywords = { _, _ -> },
                onUpdateWatchSupportedPoints = { _, _ -> },
                onUpdateWatchTriggerConfig = { id, mode, parse, atAll, senders, attachments, keywords ->
                    submitted = Recorded(id, "吐司店团购群", mode, parse, atAll, senders, attachments, keywords)
                    rendered.value = rendered.value.map { source ->
                        if (source.id == id) {
                            source.copy(
                                triggerMode = mode,
                                parseMode = parse,
                                triggerAtAll = atAll,
                                triggerSenders = senders,
                                triggerAttachments = attachments,
                                triggerKeywords = keywords,
                            )
                        } else {
                            source
                        }
                    }
                },
                onOpenMerchant = {},
                auditLogs = emptyList(),
                zoneId = ZoneId.of("Asia/Shanghai"),
                onBack = {},
                onOpenPermissionSettings = {},
                onRemoveIgnoredSource = {},
                onClearAuditLogs = {},
            )
        }

        composeRule.onNodeWithText("按条件 · 命中 1 词 · 纯本地").performScrollTo()
        composeRule.onNodeWithTag("watch_trigger_${"w-6".hashCode()}").performScrollTo().performClick()
        composeRule.onNodeWithText("「吐司店团购群」的触发条件").assertExists()
        composeRule.onNodeWithTag("watch_trigger_edit_mode_ANY_NOTIFICATION").performClick()
        composeRule.onNodeWithTag("watch_trigger_edit_save").performClick()

        assertThat(submitted?.merchantId).isEqualTo("w-6")
        assertThat(submitted?.triggerMode).isEqualTo(TriggerMode.ANY_NOTIFICATION)
        assertThat(submitted?.parseMode).isEqualTo(ParseMode.LOCAL_ONLY)
        assertThat(submitted?.keywords).containsExactly("开团")
        composeRule.waitForText("收到即触发 · 纯本地")
        composeRule.onNodeWithText("按条件 · 命中 1 词 · 纯本地").assertDoesNotExist()
    }

    @Test
    fun emptyConditionSource_redBadgeStillOpensTriggerDialog() {
        // 空条件红字入口保留：新「触发」按钮不取代红字，红字仍可点开同一弹窗。
        val paused = WatchSource(
            id = "w-7",
            merchantId = "m-1",
            sourceName = "空条件群",
            sourceType = WatchSourceType.GROUP_CHAT,
            enabled = true,
            triggerMode = TriggerMode.CONDITIONAL,
            createdAtEpochMillis = now,
        )
        render(watchSources = listOf(paused), merchants = listOf(profile("m-1", "吐司店")))

        composeRule.onNodeWithTag("watch_empty_condition_${"w-7".hashCode()}")
            .performScrollTo()
            .performClick()
        composeRule.onNodeWithText("「空条件群」的触发条件").assertExists()
    }
}
