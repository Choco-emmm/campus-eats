package com.campuseats.ui.groupbuy

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.toMutableStateList
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.campuseats.capture.BookingWindowSuggestion
import com.campuseats.capture.IrregularSourceUpgradeHint
import com.campuseats.capture.StopClosureLeadClassifier
import com.campuseats.core.Money
import com.campuseats.parser.L2AssistOutcome
import com.campuseats.parser.L2Draft
import com.campuseats.storage.CaptureLead
import com.campuseats.storage.CaptureLeadSource
import com.campuseats.storage.ChannelEntry
import com.campuseats.storage.CampusMealSlot
import com.campuseats.storage.ActivitySummary
import com.campuseats.storage.ActivityCardState
import com.campuseats.storage.ActivityListAssembler
import com.campuseats.storage.ActivityListFilter
import com.campuseats.storage.ActivityListSegment
import com.campuseats.storage.ActivitySearchable
import com.campuseats.storage.resolveChannelEntry
import com.campuseats.storage.displayTitle
import com.campuseats.storage.ActivityStage
import com.campuseats.storage.ActivityStageRules
import com.campuseats.storage.GroupBuyActivity
import com.campuseats.storage.GroupBuyActivityMode
import com.campuseats.storage.GroupBuyDisposition
import com.campuseats.storage.GroupBuyOrder
import com.campuseats.storage.GroupBuyOrderDraft
import com.campuseats.storage.GroupBuyTimes
import com.campuseats.storage.LeadSlot
import com.campuseats.storage.LeadSlotSelection
import com.campuseats.storage.LeadTimeField
import com.campuseats.storage.MealIdentity
import com.campuseats.storage.toLeadSlot
import com.campuseats.storage.MerchantProfile
import com.campuseats.storage.PantryItemDraft
import com.campuseats.storage.PickupPoint
import com.campuseats.storage.TimeSource
import com.campuseats.storage.WatchSource
import com.campuseats.ui.components.StatusPill
import com.campuseats.storage.SupplyMode
import com.campuseats.ui.components.MerchantPickerSheet
import com.campuseats.ui.merchant.BookingRuleDialog
import com.campuseats.ui.theme.tabularNumerals
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private val DAY_HEADER_FORMATTER: DateTimeFormatter = DateTimeFormatter.ofPattern("M月d日")

/**
 * 「开团与线索」主内容：待核实捕获线索收件箱 + 正式开团活动时间线。
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun GroupBuysAndLeadsSection(
    activities: List<GroupBuyActivity>,
    leads: List<CaptureLead>,
    merchants: List<MerchantProfile>,
    zoneId: ZoneId,
    nowEpochMillis: Long,
    /** 进入区段时默认选中的分段；首页兜底直达时可指定「待核实」。 */
    initialSegment: ActivityListSegment = ActivityListSegment.BOOKABLE,
    onConvertLead: (CaptureLead, String?, List<LeadSlotSelection>, String?, Boolean, Boolean) -> Unit,
    onConfirmStopClosure: (CaptureLead, GroupBuyActivity) -> Unit = { _, _ -> },
    onDiscardLead: (CaptureLead) -> Unit,
    onOpenActivity: (GroupBuyActivity) -> Unit,
    onCreateActivity: () -> Unit,
    onSetDisposition: (GroupBuyActivity, GroupBuyDisposition) -> Unit,
    onConfirmReceipt: (GroupBuyActivity) -> Unit = { },
    onDeleteActivity: (GroupBuyActivity) -> Unit,
    onFollow: (GroupBuyActivity, Boolean) -> Unit = { _, _ -> },
    onSetReminder: (GroupBuyActivity, Int?, Long?) -> Unit = { _, _, _ -> },
    onLaunchChannel: (GroupBuyActivity) -> Unit = {},
    /** 线索绑定商家时的面板内快建；null 表示仅可选择已有商家。 */
    onQuickCreateMerchant: (suspend (String, SupplyMode) -> String?)? = null,
    recentMerchantIds: List<String> = emptyList(),
    defaultLeadMinutes: Int = 10,
    calendarSyncEnabled: Boolean = false,
    onChangeDefaultLeadMinutes: (Int) -> Unit = {},
    onToggleCalendarSync: (Boolean) -> Unit = {},
    onAssistLead: (CaptureLead) -> Unit = {},
    leadL2Outcomes: Map<String, L2AssistOutcome> = emptyMap(),
    leadL2Errors: Map<String, String> = emptyMap(),
    leadL2NeedsConfig: Set<String> = emptySet(),
    onOpenByokSettings: () -> Unit = {},
    leadSourceNames: Map<String, String> = emptyMap(),
    onIgnoreSource: (String) -> Unit = {},
    ordersByActivity: Map<String, List<GroupBuyOrder>> = emptyMap(),
    defaultDestinationProvince: String? = null,
    orderPhotoPort: com.campuseats.capture.MealPhotoPort? = null,
    orderRecognition: com.campuseats.order.OrderRecognitionService? = null,
    orderAiConfigured: Boolean = false,
    visionDecision: com.campuseats.core.VisionDecision? = null,
    onOpenAiSettings: () -> Unit = {},
    onSaveOrder: (GroupBuyOrderDraft) -> Unit = {},
    /** 顶栏直录：未绑定既有活动，按所选商家保存并由后台补建已跟团活动。 */
    onSaveQuickOrder: (GroupBuyOrderDraft, String) -> Unit = { draft, _ -> onSaveOrder(draft) },
    onDeleteOrder: (GroupBuyOrder) -> Unit = {},
    onCheckInOrder: (GroupBuyActivity, GroupBuyOrder, String, Long) -> Unit = { _, _, _, _ -> },
    todayEpochDay: Int = 0,
    importedOrderIds: Set<String> = emptySet(),
    onImportOrder: (GroupBuyActivity, GroupBuyOrder, List<PantryItemDraft>) -> Unit = { _, _, _ -> },
    pickupPointsForMerchant: (String?) -> List<PickupPoint> = { emptyList() },
    rememberedPickupPointIdForMerchant: (String?) -> String? = { null },
    /** 按活动定位其归属来源的「上次选点」；未注入时退回按商家取。 */
    rememberedPickupPointIdForActivity: (GroupBuyActivity) -> String? = {
        rememberedPickupPointIdForMerchant(it.merchantId)
    },
    onJoinCampus: (GroupBuyActivity?, String, String?, String?) -> Unit = { _, _, _, _ -> },
    pickupPointName: (String?) -> String? = { null },
    /** 按商家归属解析的发团来源群名，供关键词搜索；空表示该商家未绑定来源。 */
    sourceNamesByMerchant: Map<String, List<String>> = emptyMap(),
    /** #241：活动落盘后的预订窗口轻量建议条；非空时展示在时间线顶部，可一键应用或忽略。 */
    windowSuggestion: BookingWindowSuggestion? = null,
    onApplyWindowSuggestion: (BookingWindowSuggestion) -> Unit = {},
    onDismissWindowSuggestion: () -> Unit = {},
    /** #262：不规律本地来源近 7 天多次待核实时的按需升级 AI 托管提示。 */
    upgradeHintForActivity: (GroupBuyActivity) -> IrregularSourceUpgradeHint? = { null },
    onUpgradeSourceToAiHosted: (WatchSource) -> Unit = {},
    onDismissUpgradeHint: (String) -> Unit = {},
) {
    var convertingLead by remember { mutableStateOf<CaptureLead?>(null) }
    var bindingLead by remember { mutableStateOf<CaptureLead?>(null) }
    var stopClosureLead by remember { mutableStateOf<CaptureLead?>(null) }
    var rebindBindAsSource by remember { mutableStateOf(true) }
    var rebindRememberAlias by remember { mutableStateOf(false) }
    var quickChooserOpen by remember { mutableStateOf(false) }
    var quickActivityPickerOpen by remember { mutableStateOf(false) }
    var quickMerchantPickerOpen by remember { mutableStateOf(false) }
    var quickEditor by remember { mutableStateOf<QuickOrderTarget?>(null) }

    var selectedMode by remember { mutableStateOf<GroupBuyActivityMode?>(null) }
    var selectedTag by remember { mutableStateOf<String?>(null) }
    var segment by remember { mutableStateOf(initialSegment) }
    // 外部预选值变化时（首页兜底再次直达）同步分段，避免沿用上次手动选择。
    LaunchedEffect(initialSegment) { segment = initialSegment }
    var cutoffExpanded by remember { mutableStateOf(false) }
    var keyword by remember { mutableStateOf("") }

    val availableTags = remember(activities) {
        activities.flatMap { it.tags }.distinct()
    }

    val bucket = remember(activities, ordersByActivity, importedOrderIds, nowEpochMillis) {
        ActivityListAssembler.partition(activities, ordersByActivity, importedOrderIds, nowEpochMillis)
    }

    val segmentActivities = when (segment) {
        ActivityListSegment.BOOKABLE -> bucket.bookable
        ActivityListSegment.PENDING_VERIFICATION -> bucket.pending
        ActivityListSegment.ALL -> bucket.all
        ActivityListSegment.HISTORY -> bucket.history
    }

    val searchables = remember(segmentActivities, merchants, sourceNamesByMerchant) {
        segmentActivities.map { activity ->
            val profile = merchants.firstOrNull { it.merchant.id == activity.merchantId }
            ActivitySearchable(
                activity = activity,
                merchantName = profile?.merchant?.name,
                aliases = profile?.merchant?.aliases.orEmpty(),
                sourceNames = sourceNamesByMerchant[activity.merchantId].orEmpty(),
            )
        }
    }

    val filteredActivities = remember(searchables, selectedMode, selectedTag, keyword) {
        ActivityListFilter(
            mode = selectedMode,
            tag = selectedTag,
            keyword = keyword,
        ).apply(searchables).map { it.activity }
    }

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        var adjustingSuggestion by remember(windowSuggestion?.dedupeKey) {
            mutableStateOf<BookingWindowSuggestion?>(null)
        }
        if (windowSuggestion != null) {
            BookingWindowSuggestionBar(
                suggestion = windowSuggestion,
                onApply = onApplyWindowSuggestion,
                onAdjust = { adjustingSuggestion = it },
                onDismiss = onDismissWindowSuggestion,
            )
        }
        adjustingSuggestion?.let { activeSuggestion ->
            BookingRuleDialog(
                existing = activeSuggestion.proposedRule,
                onDismiss = { adjustingSuggestion = null },
                onSave = { editedRule ->
                    onApplyWindowSuggestion(
                        activeSuggestion.copy(
                            slot = editedRule.slot,
                            proposedRule = editedRule,
                        ),
                    )
                    adjustingSuggestion = null
                },
            )
        }
        ReminderSettingsCard(
            defaultLeadMinutes = defaultLeadMinutes,
            calendarSyncEnabled = calendarSyncEnabled,
            onChangeDefaultLeadMinutes = onChangeDefaultLeadMinutes,
            onToggleCalendarSync = onToggleCalendarSync,
        )

        // ---- 捕获线索收件箱 ----
        SectionHeader(
            title = "捕获线索收件箱",
            subtitle = "待核实 ${leads.size} 条",
        )

        if (leads.isEmpty()) {
            Card(
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = "暂无待核实的捕获线索。群消息与截屏抓取会先落在这里，确认后再转成正式开团活动。",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(14.dp),
                )
            }
        } else {
            leads.forEachIndexed { index, lead ->
                val outcome = leadL2Outcomes[lead.id]
                val sourceName = leadSourceNames[lead.id]?.takeIf { it.isNotBlank() }
                val stopCandidates = if (StopClosureLeadClassifier.isStopClosureLead(lead)) {
                    StopClosureLeadClassifier.candidates(lead, activities, zoneId)
                } else {
                    emptyList()
                }
                LeadCard(
                    index = index,
                    lead = lead,
                    sourceName = sourceName,
                    merchantName = merchants.firstOrNull { it.merchant.id == lead.merchantId }?.merchant?.name
                        ?: lead.candidateMerchantName,
                    zoneId = zoneId,
                    l2Outcome = outcome,
                    l2Error = leadL2Errors[lead.id],
                    l2NeedsConfig = lead.id in leadL2NeedsConfig,
                    stopCandidates = stopCandidates,
                    onAssist = { onAssistLead(lead) },
                    onOpenSettings = onOpenByokSettings,
                    onConvert = { convertingLead = lead },
                    onBatchConvert = { convertingLead = lead },
                    onBindMerchant = {
                        rebindBindAsSource = true
                        rebindRememberAlias = false
                        bindingLead = lead
                    },
                    onStopClosurePick = { stopClosureLead = lead },
                    onDiscard = { onDiscardLead(lead) },
                    onIgnoreSource = sourceName?.let { source -> { onIgnoreSource(source) } },
                )
            }
        }

        // ---- 开团活动时间线 ----
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            SectionHeader(title = "开团活动时间线", subtitle = "共 ${activities.size} 场")
            Button(
                onClick = { quickChooserOpen = true },
                modifier = Modifier.testTag("quick_record_order"),
            ) {
                Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text("记跟团")
            }
        }

        // 视图分区：默认只看可订中；待核实独立成档并带数量后缀；已截单在「全部」里折叠，历史分区承载归档场。
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            ActivityListSegment.entries.forEach { candidate ->
                FilterChip(
                    selected = segment == candidate,
                    onClick = {
                        segment = candidate
                        cutoffExpanded = false
                    },
                    label = {
                        Text(
                            if (candidate == ActivityListSegment.PENDING_VERIFICATION) {
                                "${candidate.displayName} ${bucket.pending.size}"
                            } else {
                                candidate.displayName
                            },
                        )
                    },
                    modifier = Modifier.testTag("segment_${candidate.name}"),
                )
            }
        }

        OutlinedTextField(
            value = keyword,
            onValueChange = { keyword = it },
            label = { Text("搜索商家 / 别名 / 群名 / 摘要") },
            singleLine = true,
            leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
            modifier = Modifier
                .fillMaxWidth()
                .testTag("activity_search"),
        )

        FilterChipsRow(
            selectedMode = selectedMode,
            onModeChange = { selectedMode = it },
            availableTags = availableTags,
            selectedTag = selectedTag,
            onTagChange = { selectedTag = it },
        )

        val timeline: @Composable (List<GroupBuyActivity>) -> Unit = { list ->
            ActivityTimeline(
                activities = list,
                merchants = merchants,
                zoneId = zoneId,
                nowEpochMillis = nowEpochMillis,
                onOpenActivity = onOpenActivity,
                onSetDisposition = onSetDisposition,
                onConfirmReceipt = onConfirmReceipt,
                onDeleteActivity = onDeleteActivity,
                onFollow = onFollow,
                onSetReminder = onSetReminder,
                onLaunchChannel = onLaunchChannel,
                ordersByActivity = ordersByActivity,
                defaultDestinationProvince = defaultDestinationProvince,
                orderPhotoPort = orderPhotoPort,
                orderRecognition = orderRecognition,
                orderAiConfigured = orderAiConfigured,
                visionDecision = visionDecision,
                onOpenAiSettings = onOpenAiSettings,
                onSaveOrder = onSaveOrder,
                onDeleteOrder = onDeleteOrder,
                onCheckInOrder = onCheckInOrder,
                todayEpochDay = todayEpochDay,
                importedOrderIds = importedOrderIds,
                onImportOrder = onImportOrder,
                onJoinCampus = { quickEditor = QuickOrderTarget.Existing(it) },
                pickupPointName = pickupPointName,
                upgradeHintForActivity = upgradeHintForActivity,
                onUpgradeSourceToAiHosted = onUpgradeSourceToAiHosted,
                onDismissUpgradeHint = onDismissUpgradeHint,
            )
        }

        if (filteredActivities.isEmpty()) {
            Card(
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = when {
                        activities.isEmpty() -> {
                            "还没有开团活动。可以从上面的捕获线索 1 键转化，或手动新建一场校园团餐 / 线上团购开团。"
                        }
                        segment == ActivityListSegment.PENDING_VERIFICATION -> {
                            "暂无待核实活动：缺开团/截单时刻或 AI 低置信度落库的活动会先放这里，补全时间后自动移出"
                        }
                        else -> "当前筛选条件下没有开团活动。"
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(14.dp),
                )
            }
        } else when (segment) {
            ActivityListSegment.BOOKABLE,
            ActivityListSegment.PENDING_VERIFICATION,
            ActivityListSegment.HISTORY -> timeline(filteredActivities)
            ActivityListSegment.ALL -> {
                val primary = filteredActivities.filter {
                    ActivityStageRules.derive(it, nowEpochMillis) != ActivityStage.CUTOFF
                }
                val cutoff = filteredActivities.filter {
                    ActivityStageRules.derive(it, nowEpochMillis) == ActivityStage.CUTOFF
                }
                if (primary.isNotEmpty()) timeline(primary)
                if (cutoff.isNotEmpty()) {
                    Card(
                        shape = RoundedCornerShape(16.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        modifier = Modifier.fillMaxWidth().testTag("cutoff_section"),
                    ) {
                        Row(
                            modifier = Modifier
                                .clickable { cutoffExpanded = !cutoffExpanded }
                                .padding(14.dp)
                                .fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "已截单（${cutoff.size}）",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Text(
                                text = if (cutoffExpanded) "收起" else "展开",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    if (cutoffExpanded) timeline(cutoff)
                }
            }
        }
    }

    val batchTarget = convertingLead
    if (batchTarget != null) {
        LeadBatchConvertDialog(
            lead = batchTarget,
            merchants = merchants,
            zoneId = zoneId,
            nowEpochMillis = nowEpochMillis,
            l2Draft = leadL2Outcomes[batchTarget.id]?.draft,
            onDismiss = { convertingLead = null },
            onConfirm = { merchantId, selections, summary, bindAsSource, rememberAlias ->
                convertingLead = null
                onConvertLead(batchTarget, merchantId, selections, summary, bindAsSource, rememberAlias)
            },
        )
    }

    val bindTarget = bindingLead
    if (bindTarget != null) {
        MerchantPickerSheet(
            merchants = merchants,
            selectedMerchantId = bindTarget.merchantId,
            onSelect = { merchantId ->
                bindingLead = null
                val l2Draft = leadL2Outcomes[bindTarget.id]?.draft
                val selections = when {
                    l2Draft != null && l2Draft.slots.isNotEmpty() ->
                        l2Draft.slots.map {
                            LeadSlotSelection(it.toLeadSlot(), timeSource = TimeSource.AI)
                        }
                    bindTarget.slots.isNotEmpty() ->
                        LeadSlotSelection.single(bindTarget.slots.first())
                    else -> emptyList()
                }
                onConvertLead(bindTarget, merchantId, selections, null, rebindBindAsSource, rebindRememberAlias)
            },
            onDismiss = { bindingLead = null },
            quickCreate = onQuickCreateMerchant,
            tagPrefix = "lead_merchant_picker",
            title = if (bindTarget.merchantId == null) "绑定到哪个商家？" else "改绑到哪个商家？",
            bindAsSource = rebindBindAsSource,
            onBindAsSourceChange = { rebindBindAsSource = it },
            rememberAlias = rebindRememberAlias,
            onRememberAliasChange = { rebindRememberAlias = it },
        )
    }

    val stopTarget = stopClosureLead
    if (stopTarget != null) {
        val stopCandidates = StopClosureLeadClassifier.candidates(stopTarget, activities, zoneId)
        ActivityPickerSheet(
            activities = activities,
            merchants = merchants,
            title = "确认停接归属 · 选择要关闭的场次",
            filter = { activity -> stopCandidates.any { it.id == activity.id } },
            emptyHint = "暂无匹配的未结束场次，可保留线索待回群核对",
            onDismiss = { stopClosureLead = null },
            onSelect = { activity ->
                stopClosureLead = null
                onConfirmStopClosure(stopTarget, activity)
            },
        )
    }

    if (quickChooserOpen) {
        QuickOrderEntryDialog(
            onDismiss = { quickChooserOpen = false },
            onPickActivity = {
                quickChooserOpen = false
                quickActivityPickerOpen = true
            },
            onPickMerchant = {
                quickChooserOpen = false
                quickMerchantPickerOpen = true
            },
        )
    }

    if (quickActivityPickerOpen) {
        ActivityPickerSheet(
            activities = activities,
            merchants = merchants,
            onDismiss = { quickActivityPickerOpen = false },
            onSelect = { activity ->
                quickActivityPickerOpen = false
                quickEditor = QuickOrderTarget.Existing(activity)
            },
        )
    }

    if (quickMerchantPickerOpen) {
        MerchantPickerSheet(
            merchants = merchants,
            selectedMerchantId = null,
            onSelect = { merchantId ->
                quickMerchantPickerOpen = false
                quickEditor = QuickOrderTarget.Merchant(merchantId)
            },
            onDismiss = { quickMerchantPickerOpen = false },
            quickCreate = onQuickCreateMerchant,
            tagPrefix = "quick_order_merchant",
            title = "选择商家",
        )
    }

    quickEditor?.let { target ->
        val activity = (target as? QuickOrderTarget.Existing)?.activity
        val merchantId = when (target) {
            is QuickOrderTarget.Existing -> target.activity.merchantId
            is QuickOrderTarget.Merchant -> target.merchantId
        }
        val mode = activity?.activityMode ?: merchants.firstOrNull { it.merchant.id == merchantId }
            ?.merchant?.supplyMode?.defaultActivityMode ?: return@let
        if (mode == GroupBuyActivityMode.CAMPUS_GROUP_MEAL) {
            CampusJoinDialog(
                activity = activity,
                points = pickupPointsForMerchant(merchantId),
                rememberedPointId = activity?.let(rememberedPickupPointIdForActivity)
                    ?: rememberedPickupPointIdForMerchant(merchantId),
                onDismiss = { quickEditor = null },
                onConfirm = { point, note ->
                    quickEditor = null
                    onJoinCampus(activity, merchantId, point, note)
                },
            )
            return@let
        }
        GroupBuyOrderEditorDialog(
            activityId = when (target) {
                is QuickOrderTarget.Existing -> target.activity.id
                is QuickOrderTarget.Merchant -> ""
            },
            existing = null,
            zoneId = zoneId,
            nowEpochMillis = nowEpochMillis,
            defaultDestinationProvince = defaultDestinationProvince,
            photoPort = orderPhotoPort,
            recognition = orderRecognition,
            aiConfigured = orderAiConfigured,
            visionDecision = visionDecision,
            onOpenAiSettings = onOpenAiSettings,
            onDismiss = { quickEditor = null },
            onSave = { draft ->
                quickEditor = null
                when (target) {
                    is QuickOrderTarget.Existing -> onSaveOrder(draft)
                    is QuickOrderTarget.Merchant -> onSaveQuickOrder(draft, target.merchantId)
                }
            },
            onDelete = { onDeleteOrder(it) },
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ReminderSettingsCard(
    defaultLeadMinutes: Int,
    calendarSyncEnabled: Boolean,
    onChangeDefaultLeadMinutes: (Int) -> Unit,
    onToggleCalendarSync: (Boolean) -> Unit,
) {
    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = "默认提前提醒 · 日历同步",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    com.campuseats.reminder.GroupBuyReminderPlanner.PRESET_LEAD_MINUTES.forEach { minutes ->
                        FilterChip(
                            selected = defaultLeadMinutes == minutes,
                            onClick = { onChangeDefaultLeadMinutes(minutes) },
                            label = { Text("$minutes 分") },
                            modifier = Modifier.testTag("default_lead_$minutes"),
                        )
                    }
                }
            }
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Switch(
                    checked = calendarSyncEnabled,
                    onCheckedChange = onToggleCalendarSync,
                    modifier = Modifier.testTag("calendar_sync_switch"),
                )
                Text(
                    text = "日历",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FilterChipsRow(
    selectedMode: GroupBuyActivityMode?,
    onModeChange: (GroupBuyActivityMode?) -> Unit,
    availableTags: List<String>,
    selectedTag: String?,
    onTagChange: (String?) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            FilterChip(
                selected = selectedMode == null,
                onClick = { onModeChange(null) },
                label = { Text("全部") },
                modifier = Modifier.testTag("filter_mode_ALL"),
            )
            GroupBuyActivityMode.entries.forEach { mode ->
                FilterChip(
                    selected = selectedMode == mode,
                    onClick = { onModeChange(mode) },
                    label = { Text(mode.displayName) },
                    modifier = Modifier.testTag("filter_mode_${mode.name}"),
                )
            }
        }
        if (availableTags.isNotEmpty()) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                availableTags.forEachIndexed { index, tag ->
                    FilterChip(
                        selected = selectedTag == tag,
                        onClick = { onTagChange(if (selectedTag == tag) null else tag) },
                        label = { Text(tag) },
                        modifier = Modifier.testTag("filter_tag_$index"),
                    )
                }
            }
        }
    }
}

@Composable
private fun SectionHeader(title: String, subtitle: String) {
    Column {
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
        )
        Text(
            text = subtitle,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LeadCard(
    index: Int,
    lead: CaptureLead,
    sourceName: String?,
    merchantName: String?,
    zoneId: ZoneId,
    l2Outcome: L2AssistOutcome?,
    l2Error: String?,
    l2NeedsConfig: Boolean,
    stopCandidates: List<GroupBuyActivity>,
    onAssist: () -> Unit,
    onOpenSettings: () -> Unit,
    onConvert: () -> Unit,
    onBatchConvert: () -> Unit,
    onBindMerchant: () -> Unit,
    onStopClosurePick: () -> Unit,
    onDiscard: () -> Unit,
    onIgnoreSource: (() -> Unit)?,
) {
    val stopClosure = StopClosureLeadClassifier.isStopClosureLead(lead)
    val stopKeyword = StopClosureLeadClassifier.hitStopKeyword(lead)
    val stopReason = StopClosureLeadClassifier.locatability(lead, stopCandidates)
    val stopBasis = buildList {
        stopKeyword?.let { add("停接词「$it」") }
        merchantName?.takeIf { it.isNotBlank() }?.let { add("归属商家：$it") }
        lead.slots.firstOrNull()?.let { slot -> add(slotLabel(slot, zoneId)) }
    }.joinToString("；")

    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("lead_card_$index"),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                StatusPill(
                    text = if (stopClosure) "停接线索" else lead.source.displayName,
                    containerColor = if (stopClosure) {
                        MaterialTheme.colorScheme.errorContainer
                    } else {
                        MaterialTheme.colorScheme.surfaceContainer
                    },
                    contentColor = if (stopClosure) {
                        MaterialTheme.colorScheme.onErrorContainer
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                )
                Text(
                    text = when {
                        stopClosure -> "${stopCandidates.size} 场候选活动"
                        lead.slots.size > 1 -> "${lead.slots.size} 个候选场次"
                        else -> "待补全"
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            Text(
                text = merchantName ?: "未匹配到商家",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
            )

            lead.rawText?.let { raw ->
                Text(
                    text = raw.take(120),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            sourceName?.let { source ->
                Text(
                    text = "来源：$source",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            lead.hitExplanation?.let { explanation ->
                Text(
                    text = explanation,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.testTag("lead_hit_$index"),
                )
            }

            if (stopClosure) {
                Text(
                    text = "触发依据：$stopBasis",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.testTag("lead_stop_basis_$index"),
                )
                Text(
                    text = stopReason.confirmationHint,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.testTag("lead_stop_reason_$index"),
                )
            } else {
                Text(
                    text = lead.confirmationHint(),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.testTag("lead_hint_$index"),
                )
            }

            l2Outcome?.let { outcome ->
                L2LeadDraftCard(index = index, outcome = outcome, zoneId = zoneId)
            }

            l2Error?.let { error ->
                Text(
                    text = error,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.testTag("lead_l2_error_$index"),
                )
            }

            if (l2NeedsConfig) {
                OutlinedButton(
                    onClick = onOpenSettings,
                    modifier = Modifier.testTag("lead_l2_settings_$index"),
                ) {
                    Text("前往配置 AI 模型")
                }
            }

            if (lead.slots.isNotEmpty()) {
                if (stopClosure) {
                    Text(
                        text = "消息候选场次",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    lead.slots.forEach { slot ->
                        SlotCandidatePill(slot = slot, zoneId = zoneId)
                    }
                }
            }

            if (stopClosure && stopCandidates.isNotEmpty()) {
                Text(
                    text = "在册候选活动",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    stopCandidates.forEach { activity ->
                        SlotCandidatePill(slot = activity.toCandidateSlot(zoneId), zoneId = zoneId)
                    }
                }
            }

            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilledTonalButton(
                    onClick = onAssist,
                    modifier = Modifier.testTag("lead_l2_$index"),
                ) {
                    Icon(Icons.Default.AutoAwesome, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("AI 辅助解析")
                }
                if (stopClosure) {
                    if (lead.merchantId == null) {
                        Button(
                            onClick = onBindMerchant,
                            modifier = Modifier.testTag("lead_stop_confirm_$index"),
                        ) {
                            Icon(Icons.Default.CheckCircle, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("绑定商家后确认停接")
                        }
                    } else {
                        Button(
                            onClick = onStopClosurePick,
                            modifier = Modifier.testTag("lead_stop_confirm_$index"),
                        ) {
                            Icon(Icons.Default.CheckCircle, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("确认停接归属")
                        }
                        OutlinedButton(
                            onClick = onBindMerchant,
                            modifier = Modifier.testTag("lead_rebind_$index"),
                        ) {
                            Text("改绑商家")
                        }
                    }
                } else {
                    Button(
                        onClick = if (lead.merchantId == null) onBindMerchant else onConvert,
                        modifier = Modifier.testTag("lead_convert_$index"),
                    ) {
                        Icon(Icons.Default.CheckCircle, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(if (lead.merchantId == null) "绑定商家" else "转为开团活动")
                    }
                    if (lead.merchantId != null) {
                        OutlinedButton(
                            onClick = onBindMerchant,
                            modifier = Modifier.testTag("lead_rebind_$index"),
                        ) {
                            Text("改绑商家")
                        }
                    }
                    if (lead.slots.size > 1) {
                        OutlinedButton(
                            onClick = onBatchConvert,
                            modifier = Modifier.testTag("lead_batch_$index"),
                        ) {
                            Text("批量勾选")
                        }
                    }
                }
                if (onIgnoreSource != null) {
                    TextButton(
                        onClick = onIgnoreSource,
                        modifier = Modifier.testTag("lead_ignore_source_$index"),
                    ) {
                        Text("忽略此来源")
                    }
                }
                TextButton(
                    onClick = onDiscard,
                    modifier = Modifier.testTag("lead_discard_$index"),
                ) {
                    Text("丢弃")
                }
            }
        }
    }
}

@Composable
private fun L2LeadDraftCard(index: Int, outcome: L2AssistOutcome, zoneId: ZoneId) {
    val draft = outcome.draft
    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("lead_l2_draft_$index"),
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(
                "AI 草稿 · 待确认，不会自动转活动",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                "候选商家：${draft.merchantName ?: "未识别到"}",
                style = MaterialTheme.typography.bodyMedium,
            )
            if (draft.slots.isNotEmpty()) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    draft.slots.forEach { slot ->
                        SlotCandidatePill(slot = slot.toLeadSlot(), zoneId = zoneId)
                    }
                }
            }
            draft.summary?.let { summary ->
                Text(
                    summary,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

/** 候选场次 Chip：归一化日期 / 餐段 / 时刻为主标签，原文片段附在下方便于回溯来源。 */
@Composable
private fun SlotCandidatePill(slot: LeadSlot, zoneId: ZoneId) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        StatusPill(
            text = slotLabel(slot, zoneId),
            containerColor = MaterialTheme.colorScheme.secondaryContainer,
            contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
        )
        slot.rawText?.takeIf { it.isNotBlank() }?.let { raw ->
            Text(
                text = raw,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

private fun slotLabel(slot: LeadSlot, zoneId: ZoneId): String {
    val date = LocalDate.ofEpochDay(slot.dateEpochDay)
    val open = slot.openMinuteOfDay?.let { "%02d:%02d".format(it / 60, it % 60) }
    val cutoff = slot.cutoffMinuteOfDay?.let { "%02d:%02d".format(it / 60, it % 60) }
    val pickup = slot.pickupMinuteOfDay?.let { "%02d:%02d".format(it / 60, it % 60) }
    return buildString {
        append(date.format(DateTimeFormatter.ofPattern("M/d")))
        slot.mealSlot?.let { append(" ${it.displayName}") }
        open?.let { append(" 开团 $it") }
        cutoff?.let { append(" 截单 $it") }
        pickup?.let { append(" 取餐 $it") }
    }
}

/** 在册活动映射为候选场次 Chip 展示；时刻与餐段缺省时由锚点时刻推演，与仓储归场口径一致。 */
private fun GroupBuyActivity.toCandidateSlot(zoneId: ZoneId): LeadSlot {
    val date = mealDateEpochDay
        ?: MealIdentity.mealDateEpochDay(openAtEpochMillis, cutoffAtEpochMillis, pickupAtEpochMillis, zoneId)
        ?: 0L
    fun minuteOf(millis: Long?): Int? = millis?.let {
        java.time.Instant.ofEpochMilli(it).atZone(zoneId).toLocalTime()
            .let { time -> time.hour * 60 + time.minute }
    }
    return LeadSlot(
        dateEpochDay = date,
        openMinuteOfDay = minuteOf(openAtEpochMillis),
        cutoffMinuteOfDay = minuteOf(cutoffAtEpochMillis),
        pickupMinuteOfDay = minuteOf(pickupAtEpochMillis),
        mealSlot = mealSlot,
        rawText = summary.takeIf { it.isNotBlank() },
    )
}

@Composable
private fun ActivityTimeline(
    activities: List<GroupBuyActivity>,
    merchants: List<MerchantProfile>,
    zoneId: ZoneId,
    nowEpochMillis: Long,
    onOpenActivity: (GroupBuyActivity) -> Unit,
    onSetDisposition: (GroupBuyActivity, GroupBuyDisposition) -> Unit,
    onConfirmReceipt: (GroupBuyActivity) -> Unit = { },
    onDeleteActivity: (GroupBuyActivity) -> Unit,
    onFollow: (GroupBuyActivity, Boolean) -> Unit,
    onSetReminder: (GroupBuyActivity, Int?, Long?) -> Unit,
    onLaunchChannel: (GroupBuyActivity) -> Unit,
    ordersByActivity: Map<String, List<GroupBuyOrder>>,
    defaultDestinationProvince: String?,
    orderPhotoPort: com.campuseats.capture.MealPhotoPort?,
    orderRecognition: com.campuseats.order.OrderRecognitionService?,
    orderAiConfigured: Boolean,
    visionDecision: com.campuseats.core.VisionDecision?,
    onOpenAiSettings: () -> Unit,
    onSaveOrder: (GroupBuyOrderDraft) -> Unit,
    onDeleteOrder: (GroupBuyOrder) -> Unit,
    onCheckInOrder: (GroupBuyActivity, GroupBuyOrder, String, Long) -> Unit,
    todayEpochDay: Int,
    importedOrderIds: Set<String>,
    onImportOrder: (GroupBuyActivity, GroupBuyOrder, List<PantryItemDraft>) -> Unit,
    onJoinCampus: (GroupBuyActivity) -> Unit,
    pickupPointName: (String?) -> String?,
    upgradeHintForActivity: (GroupBuyActivity) -> IrregularSourceUpgradeHint? = { null },
    onUpgradeSourceToAiHosted: (WatchSource) -> Unit = {},
    onDismissUpgradeHint: (String) -> Unit = {},
) {
    val nameById = merchants.associate { it.merchant.id to it.merchant.name }
    val channelsByMerchant = merchants.associate { it.merchant.id to it.channels }
    val grouped = activities
        .sortedBy { it.openAtEpochMillis ?: it.cutoffAtEpochMillis ?: it.pickupAtEpochMillis ?: it.createdAtEpochMillis }
        .groupBy { activity ->
            val anchor = activity.openAtEpochMillis
                ?: activity.cutoffAtEpochMillis
                ?: activity.pickupAtEpochMillis
                ?: activity.createdAtEpochMillis
            Instant.ofEpochMilli(anchor).atZone(zoneId).toLocalDate()
        }

    val today = Instant.ofEpochMilli(nowEpochMillis).atZone(zoneId).toLocalDate()

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        var flatIndex = 0
        grouped.forEach { (date, dayActivities) ->
            Text(
                text = date.format(DAY_HEADER_FORMATTER) + if (date == today) " · 今天" else "",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            dayActivities.forEach { activity ->
                ActivityCard(
                    index = flatIndex,
                    activity = activity,
                    merchantName = nameById[activity.merchantId] ?: "未知商家",
                    zoneId = zoneId,
                    nowEpochMillis = nowEpochMillis,
                    onClick = { onOpenActivity(activity) },
                    onSetDisposition = { onSetDisposition(activity, it) },
                    onConfirmReceipt = { onConfirmReceipt(activity) },
                    onDelete = { onDeleteActivity(activity) },
                    onFollow = { followed -> onFollow(activity, followed) },
                    onSetReminder = { lead, absolute -> onSetReminder(activity, lead, absolute) },
                    onLaunchChannel = { onLaunchChannel(activity) },
                    channelEntry = activity.resolveChannelEntry(channelsByMerchant[activity.merchantId].orEmpty()),
                    orders = ordersByActivity[activity.id].orEmpty(),
                    defaultDestinationProvince = defaultDestinationProvince,
                    orderPhotoPort = orderPhotoPort,
                    orderRecognition = orderRecognition,
                    orderAiConfigured = orderAiConfigured,
                    visionDecision = visionDecision,
                    onOpenAiSettings = onOpenAiSettings,
                    onSaveOrder = onSaveOrder,
                    onDeleteOrder = onDeleteOrder,
                    onCheckInOrder = { order, name, price -> onCheckInOrder(activity, order, name, price) },
                    todayEpochDay = todayEpochDay,
                    importedOrderIds = importedOrderIds,
                    onImportOrder = { targetOrder, drafts -> onImportOrder(activity, targetOrder, drafts) },
                    onJoinCampus = onJoinCampus,
                    pickupPointName = pickupPointName,
                    upgradeHint = upgradeHintForActivity(activity),
                    onUpgradeSourceToAiHosted = onUpgradeSourceToAiHosted,
                    onDismissUpgradeHint = onDismissUpgradeHint,
                )
                flatIndex += 1
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ActivityCard(
    index: Int,
    activity: GroupBuyActivity,
    merchantName: String,
    zoneId: ZoneId,
    nowEpochMillis: Long,
    onClick: () -> Unit,
    onSetDisposition: (GroupBuyDisposition) -> Unit,
    onConfirmReceipt: () -> Unit,
    onDelete: () -> Unit,
    onFollow: (Boolean) -> Unit,
    onSetReminder: (Int?, Long?) -> Unit,
    onLaunchChannel: () -> Unit,
    /** 活动三态选择解析出的可跳转入口；null 表示无入口，不显示跳转操作。 */
    channelEntry: ChannelEntry?,
    orders: List<GroupBuyOrder>,
    defaultDestinationProvince: String?,
    orderPhotoPort: com.campuseats.capture.MealPhotoPort?,
    orderRecognition: com.campuseats.order.OrderRecognitionService?,
    orderAiConfigured: Boolean,
    visionDecision: com.campuseats.core.VisionDecision?,
    onOpenAiSettings: () -> Unit,
    onSaveOrder: (GroupBuyOrderDraft) -> Unit,
    onDeleteOrder: (GroupBuyOrder) -> Unit,
    onCheckInOrder: (GroupBuyOrder, String, Long) -> Unit,
    todayEpochDay: Int,
    importedOrderIds: Set<String>,
    onImportOrder: (GroupBuyOrder, List<PantryItemDraft>) -> Unit,
    onJoinCampus: (GroupBuyActivity) -> Unit,
    pickupPointName: (String?) -> String?,
    upgradeHint: IrregularSourceUpgradeHint? = null,
    onUpgradeSourceToAiHosted: (WatchSource) -> Unit = {},
    onDismissUpgradeHint: (String) -> Unit = {},
) {
    var orderDialogOpen by remember(activity.id) { mutableStateOf(false) }
    val campus = activity.activityMode == GroupBuyActivityMode.CAMPUS_GROUP_MEAL
    var editingOrder by remember(activity.id) { mutableStateOf<GroupBuyOrder?>(null) }
    var checkInTarget by remember(activity.id) { mutableStateOf<GroupBuyOrder?>(null) }
    var importTarget by remember(activity.id) { mutableStateOf<GroupBuyOrder?>(null) }
    var reminderDialogOpen by remember(activity.id) { mutableStateOf(false) }
    var overflowOpen by remember(activity.id) { mutableStateOf(false) }
    val cardState = activity.cardState(nowEpochMillis)
    val cutoff = activity.cutoffAtEpochMillis
    val minutesLeft = cutoff?.let { (it - nowEpochMillis) / 60_000L }
    Card(
        onClick = onClick,
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("activity_card_$index"),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = merchantName,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    StatusPill(
                        text = activity.title(orders),
                        containerColor = MaterialTheme.colorScheme.primaryContainer,
                        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                    )
                    if (activity.isClosed) {
                        StatusPill(
                            text = "已停接",
                            containerColor = MaterialTheme.colorScheme.errorContainer,
                            contentColor = MaterialTheme.colorScheme.onErrorContainer,
                        )
                    }
                    StatusPill(
                        text = activity.disposition.displayName,
                        containerColor = MaterialTheme.colorScheme.surfaceContainer,
                        contentColor = MaterialTheme.colorScheme.onSurface,
                    )
                }
            }

            Text(
                text = buildString {
                    activity.openAtEpochMillis?.let { append("开团 ${GroupBuyTimes.instantText(it, zoneId)}") }
                    val cutoff = activity.cutoffAtEpochMillis
                    if (cutoff != null) {
                        if (isNotEmpty()) append(" · ")
                        append("截单 ${GroupBuyTimes.instantText(cutoff, zoneId)}")
                        if (activity.cutoffIsEstimated) append("（推算）")
                    } else {
                        if (isNotEmpty()) append(" · ")
                        append(GroupBuyTimes.cutoffMissingLabel(activity.bookingState))
                    }
                    activity.pickupAtEpochMillis?.let {
                        if (isNotEmpty()) append(" · ")
                        val label = if (activity.activityMode == GroupBuyActivityMode.CAMPUS_GROUP_MEAL) {
                            "取餐 "
                        } else {
                            "派送 "
                        }
                        append(label + GroupBuyTimes.instantText(it, zoneId))
                    }
                },
                style = MaterialTheme.typography.bodySmall.tabularNumerals(),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            val stage = ActivityStageRules.derive(activity, nowEpochMillis, zoneId)
            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                StatusPill(
                    text = activity.timeSource.displayName,
                    containerColor = MaterialTheme.colorScheme.secondaryContainer,
                    contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                    textModifier = Modifier.testTag("activity_time_source_${activity.id}"),
                )
                if (stage == ActivityStage.PENDING_VERIFICATION) {
                    StatusPill(
                        text = ActivityStage.PENDING_VERIFICATION.displayName,
                        containerColor = MaterialTheme.colorScheme.tertiaryContainer,
                        contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
                        textModifier = Modifier.testTag("activity_pending_badge_${activity.id}"),
                    )
                }
            }

            if (minutesLeft != null && minutesLeft in 0..30 && activity.acceptsReminders &&
                activity.activityMode == GroupBuyActivityMode.CAMPUS_GROUP_MEAL
            ) {
                Text(
                    text = "$minutesLeft 分钟后截单",
                    style = MaterialTheme.typography.labelMedium.tabularNumerals(),
                    color = MaterialTheme.colorScheme.error,
                )
            }

            if (activity.summary.isNotBlank()) {
                Text(
                    text = activity.summary,
                    style = MaterialTheme.typography.bodyMedium,
                )
            }

            if (stage == ActivityStage.PENDING_VERIFICATION && upgradeHint != null) {
                Surface(
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("activity_upgrade_hint_${upgradeHint.source.id}"),
                ) {
                    Column(
                        modifier = Modifier.padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            text = upgradeHint.message,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.End,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            TextButton(
                                onClick = { onDismissUpgradeHint(upgradeHint.source.id) },
                                modifier = Modifier.testTag("upgrade_hint_dismiss_${upgradeHint.source.id}"),
                            ) {
                                Text("忽略")
                            }
                            FilledTonalButton(
                                onClick = { onUpgradeSourceToAiHosted(upgradeHint.source) },
                                modifier = Modifier.testTag("upgrade_hint_enable_${upgradeHint.source.id}"),
                            ) {
                                Text("开启 AI 托管")
                            }
                        }
                    }
                }
            }

            channelEntry?.let { entry ->
                val prefix = if (activity.channelChoice is com.campuseats.storage.ActivityChannelChoice.Custom) {
                    "本场入口："
                } else {
                    "原渠道："
                }
                Row(
                    modifier = Modifier
                        .clickable { onLaunchChannel() }
                        .testTag("activity_channel_${activity.id}"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Icon(
                        Icons.Default.AutoAwesome,
                        contentDescription = null,
                        modifier = Modifier.size(14.dp),
                    )
                    Text(
                        text = "$prefix${entry.displayTitle()}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            }

            if (activity.tags.isNotEmpty()) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    activity.tags.forEach { tag ->
                        StatusPill(
                            text = tag,
                            containerColor = MaterialTheme.colorScheme.secondaryContainer,
                            contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                        )
                    }
                }
            }
            val providedNames = if (campus) activity.offeredPickupPointIds.mapNotNull { pickupPointName(it) } else emptyList()
            if (providedNames.size > 1) {
                Text(
                    text = "取餐点：" + providedNames.joinToString("、"),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.testTag("activity_pickup_label_${activity.id}"),
                )
            } else if (providedNames.size == 1) {
                Text(
                    text = "取餐点：${providedNames.first()}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.testTag("activity_pickup_label_${activity.id}"),
                )
            } else if (campus) {
                activity.pickupPointRaw?.takeIf { it.isNotBlank() }?.let { raw ->
                    Text(
                        text = "未匹配：$raw",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.testTag("activity_pickup_unmatched_${activity.id}"),
                    )
                }
            }

            // 主操作随主状态唯一：待开团关注 / 设提醒，可订记跟团，已跟团查看订单与取餐。
            when (cardState) {
                ActivityCardState.UPCOMING_PREVIEW -> {
                    if (!activity.followed) {
                        FilledTonalButton(
                            onClick = { onFollow(true) },
                            modifier = Modifier.testTag("card_main_preview_follow_${activity.id}"),
                        ) {
                            Text("关注")
                        }
                    } else {
                        FilledTonalButton(
                            onClick = { reminderDialogOpen = true },
                            modifier = Modifier.testTag("card_main_preview_reminder_${activity.id}"),
                        ) {
                            Icon(Icons.Default.NotificationsActive, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("设提醒")
                        }
                    }
                }
                ActivityCardState.BOOKABLE -> {
                    Button(
                        onClick = {
                            if (campus) onJoinCampus(activity) else {
                                editingOrder = null
                                orderDialogOpen = true
                            }
                        },
                        modifier = Modifier.testTag("record_order_${activity.id}"),
                    ) {
                        Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(if (campus) "已跟团" else "记跟团")
                    }
                }
                ActivityCardState.JOINED -> {
                    FilledTonalButton(
                        onClick = onClick,
                        modifier = Modifier.testTag("card_main_joined_${activity.id}"),
                    ) {
                        Text("查看订单 / 取餐")
                    }
                }
            }

            if (ActivityStageRules.shouldShowReceiptConfirm(activity, nowEpochMillis)) {
                FilledTonalButton(
                    onClick = onConfirmReceipt,
                    modifier = Modifier.testTag("confirm_receipt_${activity.id}"),
                ) {
                    Icon(Icons.Default.CheckCircle, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("已收到货")
                }
            }

            if (activity.disposition == GroupBuyDisposition.JOINED && (!campus || orders.isNotEmpty())) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = "跟团订单（${orders.size}）",
                        style = MaterialTheme.typography.labelMedium,
                    )
                    orders.forEachIndexed { orderIndex, order ->
                        if (!campus && (orderIndex == 0 || orders[orderIndex - 1].shipDateEpochDay != order.shipDateEpochDay)) {
                            Text(
                                text = order.shipDateEpochDay?.let {
                                    LocalDate.ofEpochDay(it).format(DateTimeFormatter.ofPattern("M/d")) + " 发货"
                                } ?: "未填发货日期",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = orderSummary(order, campus),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("order_summary_${activity.id}_$orderIndex"),
                            )
                            if (campus) {
                                TextButton(onClick = { onDeleteOrder(order) }) { Text("删除订单") }
                            } else TextButton(
                                onClick = {
                                    editingOrder = order
                                    orderDialogOpen = true
                                },
                                modifier = Modifier.testTag("edit_order_${activity.id}_$orderIndex"),
                            ) { Text("编辑") }
                            TextButton(
                                onClick = { checkInTarget = order },
                                modifier = Modifier.testTag("checkin_order_${activity.id}_$orderIndex"),
                            ) { Text("去打卡") }
                            if (!campus) TextButton(
                                onClick = { importTarget = order },
                                modifier = Modifier.testTag("import_order_${activity.id}_$orderIndex"),
                            ) {
                                Text(if (order.id in importedOrderIds) "补录入库" else "一键入库")
                            }
                        }
                        pickupPointName(order.pickupPointId)?.let { name ->
                            Text(
                                text = "取餐点：$name",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.testTag("order_pickup_label_${order.id}"),
                            )
                        }
                        if (order.id in importedOrderIds) {
                            StatusPill(
                                text = "已入库",
                                containerColor = MaterialTheme.colorScheme.secondaryContainer,
                                contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                                modifier = Modifier.testTag("order_imported_badge_${activity.id}_$orderIndex"),
                            )
                        }
                    }
                    if (!campus) TextButton(
                        onClick = {
                            editingOrder = null
                            orderDialogOpen = true
                        },
                        modifier = Modifier.testTag("add_order_${activity.id}"),
                    ) {
                        Text(if (orders.isEmpty()) "＋ 记录跟团订单" else "＋ 再记一单")
                    }
                }
            }

            // 次要操作：跳过留在卡片内；删除收进「更多」菜单，不与主操作争视线。
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (activity.disposition != GroupBuyDisposition.JOINED) {
                    TextButton(
                        onClick = { onSetDisposition(GroupBuyDisposition.SKIPPED) },
                        modifier = Modifier.testTag("skip_activity_${activity.id}"),
                    ) {
                        Text("跳过")
                    }
                } else {
                    Spacer(Modifier)
                }
                Box {
                    IconButton(
                        onClick = { overflowOpen = true },
                        modifier = Modifier.testTag("activity_overflow_${activity.id}"),
                    ) {
                        Icon(Icons.Default.MoreVert, contentDescription = "更多操作")
                    }
                    DropdownMenu(
                        expanded = overflowOpen,
                        onDismissRequest = { overflowOpen = false },
                    ) {
                        DropdownMenuItem(
                            text = { Text("删除活动") },
                            onClick = {
                                overflowOpen = false
                                onDelete()
                            },
                            modifier = Modifier.testTag("delete_activity_${activity.id}"),
                        )
                    }
                }
            }
        }
    }

    if (orderDialogOpen && !campus) {
        GroupBuyOrderEditorDialog(
            activityId = activity.id,
            existing = editingOrder,
            zoneId = zoneId,
            nowEpochMillis = nowEpochMillis,
            defaultDestinationProvince = defaultDestinationProvince,
            photoPort = orderPhotoPort,
            recognition = orderRecognition,
            aiConfigured = orderAiConfigured,
            visionDecision = visionDecision,
            onOpenAiSettings = onOpenAiSettings,
            onDismiss = {
                orderDialogOpen = false
                editingOrder = null
            },
            onSave = { draft ->
                orderDialogOpen = false
                editingOrder = null
                onSaveOrder(draft)
            },
            onDelete = { order ->
                orderDialogOpen = false
                editingOrder = null
                onDeleteOrder(order)
            },
        )
    }

    if (reminderDialogOpen) {
        val presets = com.campuseats.reminder.GroupBuyReminderPlanner.PRESET_LEAD_MINUTES
        AlertDialog(
            onDismissRequest = { reminderDialogOpen = false },
            title = { Text("开团提醒") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "相对开订时刻提前提醒，或到开订时刻提醒；二者二选一。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        presets.forEach { minutes ->
                            FilterChip(
                                selected = activity.openLeadMinutesOverride == minutes,
                                onClick = {
                                    onSetReminder(minutes, null)
                                    reminderDialogOpen = false
                                },
                                label = { Text("提前 $minutes 分") },
                                modifier = Modifier.testTag("reminder_lead_${activity.id}_$minutes"),
                            )
                        }
                    }
                    activity.openAtEpochMillis?.let { openAt ->
                        TextButton(
                            onClick = {
                                onSetReminder(null, openAt)
                                reminderDialogOpen = false
                            },
                            modifier = Modifier.testTag("reminder_absolute_${activity.id}"),
                        ) {
                            Text("到开订时刻提醒")
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { reminderDialogOpen = false }) { Text("关闭") } },
        )
    }

    checkInTarget?.let { order ->
        OrderCheckInDialog(
            order = order,
            onDismiss = { checkInTarget = null },
            onConfirm = { name, price, _ ->
                checkInTarget = null
                onCheckInOrder(order, name, price)
            },
        )
    }

    importTarget?.let { order ->
        OrderPantryImportDialog(
            order = order,
            merchantId = activity.merchantId,
            merchantName = merchantName,
            todayEpochDay = todayEpochDay,
            alreadyImported = order.id in importedOrderIds,
            onDismiss = { importTarget = null },
            onConfirm = { drafts ->
                importTarget = null
                onImportOrder(order, drafts)
            },
        )
    }
}

private fun orderSummary(order: GroupBuyOrder, campus: Boolean): String = buildString {
    if (order.items.isNotEmpty()) {
        append(order.items.joinToString("、") { "${it.name}×${it.quantity}" })
        append(" · ")
    }
    append("实付 ${Money.formatYuan(order.effectiveTotalCents)}")
    if (campus) return@buildString
    order.courier?.let { append(" · ${it.displayName}") }
    order.shipDateEpochDay?.let {
        append(" · ${LocalDate.ofEpochDay(it).format(DateTimeFormatter.ofPattern("M/d"))} 发货")
    }
    val etaStart = order.etaStartEpochDay
    if (etaStart != null) {
        val fmt = DateTimeFormatter.ofPattern("M/d")
        val end = order.etaEndEpochDay
        append(
            " · 预计 " + LocalDate.ofEpochDay(etaStart).format(fmt) +
                (end?.takeIf { it != etaStart }?.let { "–" + LocalDate.ofEpochDay(it).format(fmt) } ?: "") +
                " 收货" + if (order.etaManuallyOverridden) "(手填)" else ""
        )
    }
    if (!order.calendarSyncEnabled) append(" · 未同步日历")
}

/**
 * 一对多批量转化：逐项勾选并用 `HH:mm` 微调时间。
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun LeadBatchConvertDialog(
    lead: CaptureLead,
    merchants: List<MerchantProfile>,
    zoneId: ZoneId,
    nowEpochMillis: Long,
    l2Draft: L2Draft? = null,
    onDismiss: () -> Unit,
    onConfirm: (String?, List<LeadSlotSelection>, String?, Boolean, Boolean) -> Unit,
) {
    val initialMerchantId = lead.merchantId ?: merchants.firstOrNull()?.merchant?.id
    var selectedMerchantId by remember { mutableStateOf(initialMerchantId) }
    val draftSlots = l2Draft?.slots?.takeIf { it.isNotEmpty() }?.map { it.toLeadSlot() }
    // 必须用 SnapshotStateList：原地改 MutableList 不会触发重组，勾选与时间微调会静默失效。
    val selections = remember(lead.id, draftSlots) {
        LeadSlotSelection.defaultsOf(draftSlots ?: lead.slots).toMutableStateList()
    }
    var summary by remember(lead.id, l2Draft?.summary) {
        mutableStateOf(l2Draft?.summary ?: lead.rawText?.lineSequence()?.firstOrNull().orEmpty())
    }
    var bindAsSource by remember(lead.id) { mutableStateOf(true) }
    // 别名只在用户显式勾选后写入，默认不记，避免覆盖既有商家别名。
    var rememberAlias by remember(lead.id) { mutableStateOf(false) }
    val today = Instant.ofEpochMilli(nowEpochMillis).atZone(zoneId).toLocalDate()

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("批量转为开团活动") },
        text = {
            Column(
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier
                    .heightIn(max = 480.dp)
                    .verticalScroll(rememberScrollState()),
            ) {
                Text(
                    text = "勾选要生成的场次，时间可用 HH:mm 微调。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                selections.forEachIndexed { index, selection ->
                    val slot = selection.slot
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(
                            checked = selection.createActivity,
                            onCheckedChange = { checked ->
                                selections[index] = selection.copy(createActivity = checked)
                            },
                            modifier = Modifier.testTag("lead_slot_checkbox_$index"),
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            val mealDate = selection.mealDateEpochDay?.let(LocalDate::ofEpochDay)
                            Text(
                                text = mealDate?.format(DAY_HEADER_FORMATTER) ?: "用餐日待核实",
                                style = MaterialTheme.typography.bodyMedium,
                            )
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                listOf(-1L, 0L, 1L).forEach { offset ->
                                    val candidate = today.plusDays(offset)
                                    FilterChip(
                                        selected = selection.mealDateEpochDay == candidate.toEpochDay(),
                                        onClick = {
                                            selections[index] = selection.copy(
                                                mealDateEpochDay = candidate.toEpochDay()
                                            )
                                        },
                                        label = {
                                            Text(
                                                when (offset) {
                                                    -1L -> "昨天"
                                                    0L -> "今天"
                                                    else -> "明天"
                                                }
                                            )
                                        },
                                        modifier = Modifier.testTag(
                                            "lead_slot_date_${index}_${offset}"
                                        ),
                                    )
                                }
                                FilterChip(
                                    selected = selection.mealDateEpochDay == null,
                                    onClick = {
                                        selections[index] = selection.copy(mealDateEpochDay = null)
                                    },
                                    label = { Text("不清楚") },
                                    modifier = Modifier.testTag("lead_slot_date_${index}_unknown"),
                                )
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                SlotTimeField(
                                    label = "开团",
                                    initialMinuteOfDay = slot.openMinuteOfDay,
                                    tag = "lead_slot_open_$index",
                                ) { minute ->
                                    selections[index] = selections[index].copy(
                                        slot = selections[index].slot.copy(openMinuteOfDay = minute),
                                        manualTimes = selections[index].manualTimes + LeadTimeField.OPEN,
                                    )
                                }
                                SlotTimeField(
                                    label = "截单",
                                    initialMinuteOfDay = slot.cutoffMinuteOfDay,
                                    tag = "lead_slot_cutoff_$index",
                                ) { minute ->
                                    selections[index] = selections[index].copy(
                                        slot = selections[index].slot.copy(cutoffMinuteOfDay = minute),
                                        manualTimes = selections[index].manualTimes + LeadTimeField.CUTOFF,
                                    )
                                }
                                SlotTimeField(
                                    label = "取餐",
                                    initialMinuteOfDay = slot.pickupMinuteOfDay,
                                    tag = "lead_slot_pickup_$index",
                                ) { minute ->
                                    selections[index] = selections[index].copy(
                                        slot = selections[index].slot.copy(pickupMinuteOfDay = minute),
                                        manualTimes = selections[index].manualTimes + LeadTimeField.PICKUP,
                                    )
                                }
                            }
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                CampusMealSlot.entries.forEach { candidate ->
                                    FilterChip(
                                        selected = slot.mealSlot == candidate,
                                        onClick = {
                                            selections[index] = selections[index].copy(
                                                slot = slot.copy(
                                                    mealSlot = if (slot.mealSlot == candidate) null else candidate
                                                )
                                            )
                                        },
                                        label = { Text(candidate.displayName) },
                                        modifier = Modifier.testTag(
                                            "lead_slot_meal_${index}_${candidate.name}"
                                        ),
                                    )
                                }
                            }
                        }
                    }
                }
                OutlinedTextField(
                    value = summary,
                    onValueChange = { summary = it },
                    label = { Text("活动摘要 / 备注") },
                    minLines = 2,
                    maxLines = 5,
                    supportingText = {
                        Text(
                            if (ActivitySummary.isTooLong(summary)) {
                                "已填 ${summary.trim().length}/${ActivitySummary.MAX_LENGTH}，超长请精简"
                            } else {
                                "${summary.trim().length}/${ActivitySummary.MAX_LENGTH}"
                            }
                        )
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("lead_batch_summary"),
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(
                        checked = bindAsSource,
                        onCheckedChange = { bindAsSource = it },
                        modifier = Modifier.testTag("lead_bind_source_checkbox"),
                    )
                    Text(
                        "同时绑定为发团来源",
                        style = MaterialTheme.typography.labelMedium,
                    )
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(
                        checked = rememberAlias,
                        onCheckedChange = { rememberAlias = it },
                        modifier = Modifier.testTag("lead_alias_checkbox"),
                    )
                    Text(
                        "把候选名记为商家别名",
                        style = MaterialTheme.typography.labelMedium,
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onConfirm(selectedMerchantId, selections.toList(), summary, bindAsSource, rememberAlias) },
                enabled = selections.any { it.createActivity },
                modifier = Modifier.testTag("lead_batch_confirm"),
            ) {
                Text("生成 ${selections.count { it.createActivity }} 场")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        },
    )
}

@Composable
private fun SlotTimeField(
    label: String,
    initialMinuteOfDay: Int?,
    tag: String,
    onMinuteChange: (Int?) -> Unit,
) {
    var text by remember {
        mutableStateOf(initialMinuteOfDay?.let { "%02d:%02d".format(it / 60, it % 60) }.orEmpty())
    }
    OutlinedTextField(
        value = text,
        onValueChange = { raw ->
            text = raw
            onMinuteChange(parseMinuteOfDay(raw))
        },
        label = { Text(label, style = MaterialTheme.typography.labelSmall) },
        singleLine = true,
        modifier = Modifier
            .width(96.dp)
            .testTag(tag),
    )
}

private fun parseMinuteOfDay(raw: String): Int? {
    val cleaned = raw.trim().replace('：', ':')
    if (cleaned.isEmpty()) return null
    val parts = cleaned.split(':')
    if (parts.size != 2) return null
    val hour = parts[0].toIntOrNull() ?: return null
    val minute = parts[1].toIntOrNull() ?: return null
    if (hour !in 0..23 || minute !in 0..59) return null
    return hour * 60 + minute
}

@Composable
private fun QuickOrderEntryDialog(
    onDismiss: () -> Unit,
    onPickActivity: () -> Unit,
    onPickMerchant: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("记跟团", fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "可以挂到已有开团活动，也可以直接选一家商家记一笔；未绑定活动时会自动补建当日已跟团活动。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = {
            Button(
                onClick = onPickActivity,
                modifier = Modifier.testTag("quick_order_pick_activity"),
            ) { Text("选择已有活动") }
        },
        dismissButton = {
            TextButton(
                onClick = onPickMerchant,
                modifier = Modifier.testTag("quick_order_pick_merchant"),
            ) { Text("选商家直接记") }
        },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ActivityPickerSheet(
    activities: List<GroupBuyActivity>,
    merchants: List<MerchantProfile>,
    onDismiss: () -> Unit,
    onSelect: (GroupBuyActivity) -> Unit,
    title: String = "选择已有开团活动",
    filter: (GroupBuyActivity) -> Boolean = { true },
    emptyHint: String = "暂无可选活动",
) {
    val nameById = merchants.associate { it.merchant.id to it.merchant.name }
    // 只能挂到进行中的开团活动：已跳过 / 已关闭的场次不进入选择列表。
    val selectable = activities.filter {
        !it.isClosed && it.disposition != GroupBuyDisposition.SKIPPED && filter(it)
    }
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        modifier = Modifier.testTag("quick_activity_sheet"),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
            )
            if (selectable.isEmpty()) {
                Text(
                    text = emptyHint,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.testTag("activity_picker_empty"),
                )
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 360.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    items(selectable, key = { it.id }) { activity ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onSelect(activity) }
                                .padding(horizontal = 10.dp, vertical = 10.dp)
                                .testTag("quick_activity_row_${activity.id}"),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = nameById[activity.merchantId] ?: "未知商家",
                                    style = MaterialTheme.typography.bodyLarge,
                                    fontWeight = FontWeight.SemiBold,
                                )
                                Text(
                                    text = "${activity.title()} · ${activity.disposition.displayName}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            StatusPill(
                                text = activity.disposition.displayName,
                                containerColor = MaterialTheme.colorScheme.surfaceContainer,
                                contentColor = MaterialTheme.colorScheme.onSurface,
                            )
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CampusJoinDialog(
    activity: GroupBuyActivity?,
    points: List<PickupPoint>,
    rememberedPointId: String?,
    onDismiss: () -> Unit,
    onConfirm: (String?, String?) -> Unit,
) {
    val candidates = activity?.let { offeredPickupPointsFor(it, points) } ?: points
    var selected by remember(activity?.id) {
        mutableStateOf((activity?.actualPickupPointId ?: rememberedPointId)?.takeIf { id ->
            candidates.any { it.id == id }
        })
    }
    var note by remember(activity?.id) { mutableStateOf(activity?.pickupNote.orEmpty()) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("已跟团") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                if (candidates.isNotEmpty()) {
                    Text("实选取餐点（可选）")
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        candidates.forEach { point ->
                            FilterChip(
                                selected = selected == point.id,
                                onClick = { selected = point.id.takeUnless { it == selected } },
                                label = { Text(point.name) },
                                modifier = Modifier.testTag("campus_join_point_${point.id}"),
                            )
                        }
                    }
                }
                OutlinedTextField(
                    value = note,
                    onValueChange = { note = it },
                    label = { Text("取餐速记（可选）") },
                    placeholder = { Text("如：贝果，取餐号 23") },
                    singleLine = true,
                    modifier = Modifier.testTag("campus_join_note"),
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onConfirm(selected, note.trim().ifEmpty { null }) },
                modifier = Modifier.testTag("campus_join_save"),
            ) { Text("确认已跟团") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}

private sealed interface QuickOrderTarget {
    data class Existing(val activity: GroupBuyActivity) : QuickOrderTarget
    data class Merchant(val merchantId: String) : QuickOrderTarget
}

/**
 * 30 分钟临期校园团餐紧急条：无满足条件活动时完全不渲染。
 */
@Composable
fun UrgentGroupMealBanner(
    activities: List<GroupBuyActivity>,
    merchantNames: Map<String, String>,
    zoneId: ZoneId,
    nowEpochMillis: Long,
    onClick: (GroupBuyActivity) -> Unit,
) {
    if (activities.isEmpty()) return
    // 紧急条只服务校园团餐分支；线上团购即使 30 分钟内截单也不占首页。
    val campusFirst = activities.firstOrNull { it.activityMode == GroupBuyActivityMode.CAMPUS_GROUP_MEAL }
        ?: return
    val first = campusFirst
    val minutesLeft = ((first.cutoffAtEpochMillis ?: nowEpochMillis) - nowEpochMillis) / 60_000L
    val name = merchantNames[first.merchantId] ?: "校园团餐"
    Card(
        onClick = { onClick(first) },
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("urgent_banner"),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Icon(
                imageVector = Icons.Default.NotificationsActive,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onErrorContainer,
                modifier = Modifier.size(18.dp),
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "「$name」${if (minutesLeft <= 0) "正在截单" else "${minutesLeft} 分钟后截单"}",
                    style = MaterialTheme.typography.titleSmall.tabularNumerals(),
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onErrorContainer,
                )
                Text(
                    text = if (activities.size > 1) {
                        "还有 ${activities.size - 1} 场校园团餐即将截单 · 点击直达"
                    } else {
                        "点击直达渠道入口，别错过选品"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onErrorContainer,
                )
            }
        }
    }
}

