package com.campuseats.ui.groupbuy

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.AddPhotoAlternate
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.campuseats.storage.ActivitySummary
import com.campuseats.storage.ActivityTags
import com.campuseats.storage.ActivityChannelChoice
import com.campuseats.storage.ActivityCustomEntry
import com.campuseats.storage.BookingState
import com.campuseats.storage.CampusMealSlot
import com.campuseats.storage.ChannelPlatform
import com.campuseats.storage.displayTitle
import com.campuseats.storage.GroupBuyActivity
import com.campuseats.storage.GroupBuyActivityDraft
import com.campuseats.storage.GroupBuyActivityMode
import com.campuseats.storage.GroupBuyDisposition
import com.campuseats.storage.GroupBuyTimes
import com.campuseats.storage.MealSlotTimeGuard
import com.campuseats.storage.MerchantProfile
import com.campuseats.storage.PickupPoint
import com.campuseats.storage.SupplyMode
import com.campuseats.ui.components.MerchantSelectorField
import com.campuseats.ui.theme.tabularNumerals
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

/**
 * 手动新建 / 编辑开团活动：首屏只保留商家、日期时间、摘要与处置；
 * 提醒提前量与停接开关折叠进「提醒与更多设置」，保存固定在底部操作栏。
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun GroupBuyActivityEditorScreen(
    merchants: List<MerchantProfile>,
    existing: GroupBuyActivity?,
    zoneId: ZoneId,
    nowEpochMillis: Long,
    defaultLeadMinutes: Int = 10,
    onBack: () -> Unit,
    onSave: suspend (GroupBuyActivityDraft) -> Unit,
    onDelete: ((String) -> Unit)? = null,
    recentMerchantIds: List<String> = emptyList(),
    /** 本机已有活动标签，供编辑时复用；按归一结果去重展示。 */
    existingTags: List<String> = emptyList(),
    onQuickCreateMerchant: (suspend (String, SupplyMode) -> String?)? = null,
    /** 跳转归属商家的商家详情页（不是编辑表单）；便于顺手维护预订窗口、来源与渠道入口。 */
    onOpenMerchantDetail: (String) -> Unit = {},
    /** 按当前归属商家解析其发团来源支持的常用取餐点。 */
    pickupPointsForMerchant: (String?) -> List<PickupPoint> = { emptyList() },
    /** 按当前归属商家读取该来源上次选择的取餐点 id。 */
    rememberedPickupPointIdForMerchant: (String?) -> String? = { null },
    /** 把未匹配的原文加入常用取餐点；返回新建的点，选择器自动选中。 */
    onAddPickupFavorite: suspend (String) -> PickupPoint? = { null },
    /** 归属商家尚未配置来源支持取餐点时跳去配置；参数为当前归属商家 id。 */
    onConfigurePickupPoints: (String?) -> Unit = {},
) {
    val nowZoned = Instant.ofEpochMilli(nowEpochMillis).atZone(zoneId)
    val today = nowZoned.toLocalDate()

    val scope = rememberCoroutineScope()
    // 保存防重入：异步保存完成前忽略重复点击，避免重复提交同一场活动。
    val existingId = existing?.id
    var saveInFlight by remember(existingId) { mutableStateOf(false) }

    var merchantId by remember(existingId) {
        mutableStateOf(existing?.merchantId ?: merchants.firstOrNull()?.merchant?.id)
    }
    // 三段时刻各自归属日期：允许前晚开订、次日截单与取餐，或提前数天开订。
    var openDate by remember(existingId) { mutableStateOf(dateOf(existing?.openAtEpochMillis, zoneId) ?: today) }
    var cutoffDate by remember(existingId) { mutableStateOf(dateOf(existing?.cutoffAtEpochMillis, zoneId) ?: today) }
    var pickupDate by remember(existingId) { mutableStateOf(dateOf(existing?.pickupAtEpochMillis, zoneId) ?: today) }
    // 校园团餐用餐日与用餐段：归场依据；未明确时保留可人工核实，不静默猜测。
    var mealDate by remember(existingId) {
        mutableStateOf(existing?.mealDateEpochDay?.let(LocalDate::ofEpochDay) ?: today)
    }
    var mealSlot by remember(existingId) { mutableStateOf(existing?.mealSlot) }
    var openMinute by remember(existingId) { mutableStateOf(minuteOfDay(existing?.openAtEpochMillis, zoneId)) }
    var cutoffMinute by remember(existingId) { mutableStateOf(minuteOfDay(existing?.cutoffAtEpochMillis, zoneId)) }
    var pickupMinute by remember(existingId) { mutableStateOf(minuteOfDay(existing?.pickupAtEpochMillis, zoneId)) }
    var cutoffAuto by remember(existingId) { mutableStateOf(existing?.cutoffIsEstimated ?: true) }
    var summary by remember(existingId) { mutableStateOf(existing?.summary.orEmpty()) }
    var closed by remember(existingId) { mutableStateOf(existing?.isClosed ?: false) }
    var disposition by remember(existingId) {
        mutableStateOf(existing?.disposition ?: GroupBuyDisposition.PENDING)
    }
    var openOverride by remember(existingId) { mutableStateOf(existing?.openLeadMinutesOverride) }
    var cutoffOverride by remember(existingId) { mutableStateOf(existing?.cutoffLeadMinutesOverride) }
    var showAdvanced by remember(existingId) { mutableStateOf(false) }
    // null = 未手动选择：新建时跟随商家供给形态，编辑时沿用活动自身形态（不会被换商家改掉）。
    var modeOverride by remember(existingId) {
        mutableStateOf(existing?.activityMode)
    }
    var tags by remember(existingId) { mutableStateOf(existing?.tags ?: emptyList()) }
    var tagInput by remember { mutableStateOf("") }
    // 这场活动提供的取餐点集合；主点取首个选中。旧活动只有主点时回填为唯一提供点。
    var providedPointIds by remember(existingId) {
        mutableStateOf(
            existing?.providedPickupPointIds?.takeIf { it.isNotEmpty() }
                ?: listOfNotNull(existing?.pickupPointId),
        )
    }
    var pickupPointRaw by remember(existingId) { mutableStateOf(existing?.pickupPointRaw) }
    var timeSource by remember(existingId) {
        mutableStateOf(existing?.timeSource ?: com.campuseats.storage.TimeSource.MANUAL)
    }
    // 活动渠道入口三态：无入口 / 引用商家入口 / 本场专用入口。
    val initialChannelChoice = existing?.channelChoice ?: ActivityChannelChoice.None
    val initialChannelMode = when (initialChannelChoice) {
        is ActivityChannelChoice.None -> ChannelChoiceMode.NONE
        is ActivityChannelChoice.Referenced -> ChannelChoiceMode.REFERENCED
        is ActivityChannelChoice.Custom -> ChannelChoiceMode.CUSTOM
    }
    var channelMode by remember(existingId) { mutableStateOf(initialChannelMode) }
    var referencedEntryId by remember(existingId) {
        mutableStateOf((initialChannelChoice as? ActivityChannelChoice.Referenced)?.entryId)
    }
    var customPlatform by remember(existingId) {
        mutableStateOf((initialChannelChoice as? ActivityChannelChoice.Custom)?.entry?.platform ?: ChannelPlatform.MEITUAN)
    }
    var customLabel by remember(existingId) {
        mutableStateOf((initialChannelChoice as? ActivityChannelChoice.Custom)?.entry?.label.orEmpty())
    }
    var customTarget by remember(existingId) {
        mutableStateOf((initialChannelChoice as? ActivityChannelChoice.Custom)?.entry?.rawTarget.orEmpty())
    }
    var showDeleteConfirm by remember(existingId) { mutableStateOf(false) }
    var datePickerTarget by remember { mutableStateOf<DateTarget?>(null) }
    var timePickerTarget by remember { mutableStateOf<TimeTarget?>(null) }

    val pickupCandidates = pickupPointsForMerchant(merchantId)

    val selectedProfile = merchants.firstOrNull { it.merchant.id == merchantId }
    // 快建或首屏无商家时，商家列表流入后自动选中第一家，避免保存按钮永久禁用。
    LaunchedEffect(merchants, merchantId) {
        if (merchantId != null && merchants.none { it.merchant.id == merchantId }) {
            merchantId = null
        }
        if (merchantId == null) {
            merchantId = merchants.firstOrNull()?.merchant?.id
        }
    }
    val supplyMode = selectedProfile?.merchant?.supplyMode ?: SupplyMode.CAMPUS_GROUP_MEAL
    val activityMode = modeOverride ?: GroupBuyActivityMode.fromSupplyMode(supplyMode)
    val isCampusMeal = activityMode == GroupBuyActivityMode.CAMPUS_GROUP_MEAL
    // 截单未手填且为校园团餐时，按「取餐 - 30 分」实时推算展示
    val effectiveCutoffMinute = cutoffMinute
        ?: if (cutoffAuto && isCampusMeal && pickupMinute != null) {
            Math.floorMod(pickupMinute!! - 30, 24 * 60)
        } else {
            null
        }
    // 软纠偏：凌晨早段或与餐段倒挂的时刻仅温和提示 + 一键顺延 12 小时，不阻断保存；
    // 若已命中商家该餐段预订窗口（锁定规则），说明是该店正常节奏（如烘焙凌晨 03:00 截单），不再打扰。
    val matchedBookingWindow = selectedProfile?.merchant?.bookingWindowRules
        ?.filter { it.isConfigured }
        ?.let { rules ->
            mealSlot?.let { slot -> rules.firstOrNull { it.slot == slot } }
                ?: rules.singleOrNull()
        }
    val timeWarnings: List<SlotTimeWarning> = if (!isCampusMeal) {
        emptyList()
    } else {
        buildList {
            pickupMinute?.let { pickup ->
                val matchesRule = matchedBookingWindow?.pickupMinuteOfDay == pickup
                if (!matchesRule && MealSlotTimeGuard.isRejectedPickup(mealSlot, pickup)) {
                    add(
                        SlotTimeWarning(
                            field = TimeFieldKey.PICKUP,
                            label = "取餐",
                            currentMinute = pickup,
                            correctedMinute = Math.floorMod(pickup + 12 * 60, 24 * 60),
                        ),
                    )
                }
            }
            cutoffMinute?.let { cutoff ->
                val matchesRule = matchedBookingWindow?.cutoffMinuteOfDay == cutoff
                if (!matchesRule && MealSlotTimeGuard.isDawn(cutoff)) {
                    add(
                        SlotTimeWarning(
                            field = TimeFieldKey.CUTOFF,
                            label = "截单",
                            currentMinute = cutoff,
                            correctedMinute = Math.floorMod(cutoff + 12 * 60, 24 * 60),
                        ),
                    )
                }
            }
        }
    }

    val openAt = openMinute?.let { atDate(openDate, it, zoneId) }
    val pickup = pickupMinute?.let { atDate(pickupDate, it, zoneId) }
    val cutoff = when {
        cutoffMinute != null -> atDate(cutoffDate, cutoffMinute!!, zoneId)
        cutoffAuto && isCampusMeal -> pickup?.minus(ESTIMATED_CUTOFF_LEAD_MILLIS)
        else -> null
    }
    val invalidTimeline = isCampusMeal && listOfNotNull(openAt, cutoff, pickup).zipWithNext().any { (a, b) -> a > b }

    fun selectMealDate(date: LocalDate) {
        if (pickupDate == mealDate) pickupDate = date
        if (cutoffDate == mealDate && cutoffMinute == null) cutoffDate = date
        mealDate = date
    }

    fun resolveChannelChoice(): ActivityChannelChoice = when (channelMode) {
        ChannelChoiceMode.NONE -> ActivityChannelChoice.None
        ChannelChoiceMode.REFERENCED ->
            referencedEntryId?.let { ActivityChannelChoice.Referenced(it) } ?: ActivityChannelChoice.None
        ChannelChoiceMode.CUSTOM ->
            if (customTarget.isBlank()) ActivityChannelChoice.None
            else ActivityChannelChoice.Custom(
                ActivityCustomEntry(customPlatform, customLabel.trim(), customTarget.trim()),
            )
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background,
                ),
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                    }
                },
                title = {
                    Text(
                        text = if (existing == null) "新建开团活动" else "编辑开团活动",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                    )
                },
                actions = {
                    if (existing != null && onDelete != null) {
                        IconButton(
                            onClick = { showDeleteConfirm = true },
                            modifier = Modifier.testTag("delete_group_activity_button"),
                        ) {
                            Icon(Icons.Default.Delete, contentDescription = "删除这场活动")
                        }
                    }
                },
            )
        },
        bottomBar = {
            Surface(tonalElevation = 3.dp, shadowElevation = 8.dp) {
                Button(
                    onClick = {
                        if (saveInFlight) return@Button
                        val resolvedChannel = resolveChannelChoice()
                        val draft = GroupBuyActivityDraft(
                            id = existingId,
                            merchantId = merchantId.orEmpty(),
                            activityMode = activityMode,
                            channelEntryId = (resolvedChannel as? ActivityChannelChoice.Referenced)?.entryId,
                            customEntry = (resolvedChannel as? ActivityChannelChoice.Custom)?.entry,
                            openAtEpochMillis = openAt,
                            cutoffAtEpochMillis = cutoff,
                            cutoffIsEstimated = cutoff != null && cutoffMinute == null,
                            pickupAtEpochMillis = if (isCampusMeal) pickup else existing?.pickupAtEpochMillis,
                            summary = summary,
                            isClosed = closed,
                            disposition = disposition,
                            openLeadMinutesOverride = openOverride,
                            cutoffLeadMinutesOverride = cutoffOverride,
                            tags = ActivityTags.normalize(tags),
                            pickupPointId = providedPointIds.firstOrNull(),
                            pickupPointRaw = pickupPointRaw,
                            actualPickupPointId = existing?.actualPickupPointId,
                            pickupNote = existing?.pickupNote,
                            providedPickupPointIds = providedPointIds,
                            timeSource = timeSource,
                            mealDateEpochDay = if (isCampusMeal) mealDate.toEpochDay() else null,
                            mealSlot = if (isCampusMeal) mealSlot else null,
                            mealSlotResolved = mealSlot != null,
                            bookingKey = existing?.bookingKey,
                            bookingState = if (closed) BookingState.CLOSED else BookingState.ACCEPTING,
                        )
                        saveInFlight = true
                        scope.launch {
                            try {
                                onSave(draft)
                            } finally {
                                saveInFlight = false
                            }
                        }
                    },
                    enabled = merchantId != null && !saveInFlight && !invalidTimeline,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 10.dp)
                        .testTag("save_activity_button"),
                ) {
                    if (saveInFlight) {
                        CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                    } else {
                        Text(if (existing == null) "保存开团活动" else "保存修改")
                    }
                }
            }
        },
    ) { innerPadding ->
        if (merchants.isEmpty()) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text("还没有可归属的商家", style = MaterialTheme.typography.titleMedium)
                Text(
                    text = "开团活动必须归属到一个商家。可以直接在下面新建，建完会自动选中并回到当前表单。",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                MerchantSelectorField(
                    merchants = merchants,
                    selectedMerchantId = merchantId,
                    label = "归属商家",
                    onSelect = { merchantId = it },
                    recentMerchantIds = recentMerchantIds,
                    quickCreate = onQuickCreateMerchant,
                    tagPrefix = "activity_merchant_picker",
                )
            }
            return@Scaffold
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("归属商家", style = MaterialTheme.typography.labelMedium)
                TextButton(
                    onClick = {
                        selectedProfile?.let { onOpenMerchantDetail(it.merchant.id) }
                    },
                    enabled = selectedProfile != null,
                    modifier = Modifier.testTag("activity_edit_merchant"),
                ) {
                    Text("编辑商家")
                }
            }
            MerchantSelectorField(
                merchants = merchants,
                selectedMerchantId = merchantId,
                label = "选择这场开团归属的商家",
                onSelect = { merchantId = it },
                recentMerchantIds = recentMerchantIds,
                quickCreate = onQuickCreateMerchant,
                tagPrefix = "activity_merchant_picker",
            )

            if (isCampusMeal) {
                ActivityPickupPointMultiSelector(
                    supportedPoints = pickupCandidates,
                    selectedIds = providedPointIds,
                    recognizedText = pickupPointRaw,
                    onToggle = { id ->
                        providedPointIds = if (id in providedPointIds) {
                            providedPointIds - id
                        } else {
                            providedPointIds + id
                        }
                    },
                    onAddFavorite = onAddPickupFavorite,
                    onConfigurePickupPoints = { onConfigurePickupPoints(merchantId) },
                    tagPrefix = "activity_pickup_point",
                )
            }

            Text("开团类型", style = MaterialTheme.typography.labelMedium)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                GroupBuyActivityMode.entries.forEach { item ->
                    FilterChip(
                        selected = activityMode == item,
                        onClick = { modeOverride = item },
                        label = { Text(item.title) },
                        modifier = Modifier.testTag("activity_mode_${item.name}"),
                    )
                }
            }
            Text(
                text = if (isCampusMeal) {
                    "到点自提：填取餐时刻，截单可按提前 30 分钟推算，30 分钟内会进首页临期提醒。"
                } else {
                    "线上团购不设取餐时刻，也不会进入首页校园团餐临期提醒。"
                },
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.testTag("activity_mode_hint"),
            )

            Text("跳转入口", style = MaterialTheme.typography.labelMedium)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ChannelChoiceMode.entries.forEach { mode ->
                    FilterChip(
                        selected = channelMode == mode,
                        onClick = {
                            channelMode = mode
                        },
                        label = {
                            Text(
                                when (mode) {
                                    ChannelChoiceMode.NONE -> "无入口"
                                    ChannelChoiceMode.REFERENCED -> "引用商家入口"
                                    ChannelChoiceMode.CUSTOM -> "本场专用入口"
                                },
                            )
                        },
                        modifier = Modifier.testTag("activity_channel_mode_${mode.name}"),
                    )
                }
            }

            when (channelMode) {
                ChannelChoiceMode.NONE -> Text(
                    text = "不设置跳转入口，活动卡片不显示跳转操作。",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                ChannelChoiceMode.REFERENCED -> {
                    val referencedChannels = selectedProfile?.channels.orEmpty()
                    if (referencedChannels.isEmpty()) {
                        Text(
                            text = "该商家还没有配置渠道入口，可先去「编辑商家」添加。",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    } else {
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            referencedChannels.forEach { channel ->
                                FilterChip(
                                    selected = referencedEntryId == channel.id,
                                    onClick = { referencedEntryId = channel.id },
                                    label = { Text(channel.displayTitle()) },
                                    modifier = Modifier.testTag("activity_channel_ref_${channel.id}"),
                                )
                            }
                        }
                        Text(
                            text = "引用跟随商家入口更新；入口被删除后活动回落为无入口。",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }

                ChannelChoiceMode.CUSTOM -> {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        ChannelPlatform.entries.forEach { platform ->
                            FilterChip(
                                selected = customPlatform == platform,
                                onClick = { customPlatform = platform },
                                label = { Text(platform.displayName) },
                                modifier = Modifier.testTag("activity_channel_custom_platform_${platform.name}"),
                            )
                        }
                    }
                    OutlinedTextField(
                        value = customLabel,
                        onValueChange = { customLabel = it },
                        label = { Text("入口别名（选填）") },
                        placeholder = { Text("默认使用平台名：${customPlatform.displayName}") },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("activity_channel_custom_label"),
                    )
                    OutlinedTextField(
                        value = customTarget,
                        onValueChange = { customTarget = it },
                        label = { Text("链接 / 口令 / 群名 *") },
                        minLines = 2,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("activity_channel_custom_target"),
                    )
                    Text(
                        text = "专用入口仅这场活动使用，不会写入商家渠道列表。",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            Text("活动标签", style = MaterialTheme.typography.labelMedium)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                tags.forEachIndexed { index, tag ->
                    FilterChip(
                        selected = true,
                        onClick = { tags = tags.filter { it != tag } },
                        label = { Text(tag) },
                        modifier = Modifier.testTag("activity_tag_chip_$index"),
                    )
                }
                existingTags.filter { candidate ->
                    tags.none { ActivityTags.normalizeKey(it) == ActivityTags.normalizeKey(candidate) }
                }.forEachIndexed { index, tag ->
                    FilterChip(
                        selected = false,
                        onClick = { tags = (tags + ActivityTags.normalize(listOf(tag))).distinct() },
                        label = { Text(tag) },
                        modifier = Modifier.testTag("activity_tag_suggestion_$index"),
                    )
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = tagInput,
                    onValueChange = { tagInput = it },
                    label = { Text("新增标签（可选）", style = MaterialTheme.typography.labelSmall) },
                    singleLine = true,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("activity_tag_input"),
                )
                TextButton(
                    onClick = {
                        ActivityTags.normalize(listOf(tagInput)).forEach { candidate ->
                            if (tags.none { ActivityTags.normalizeKey(it) == ActivityTags.normalizeKey(candidate) }) {
                                tags = tags + candidate
                            }
                        }
                        tagInput = ""
                    },
                    modifier = Modifier.testTag("activity_tag_add"),
                ) {
                    Text("添加")
                }
            }

            Text(if (isCampusMeal) "用餐日" else "日期", style = MaterialTheme.typography.labelMedium)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(0L, 1L, 2L).forEach { offset ->
                    val date = today.plusDays(offset)
                    val suffix = when (offset) {
                        0L -> " 今天"
                        1L -> " 明天"
                        else -> " 后天"
                    }
                    FilterChip(
                        selected = mealDate == date,
                        onClick = { selectMealDate(date) },
                        label = { Text("${date.format(DateTimeFormatter.ofPattern("M/d"))}$suffix") },
                        modifier = Modifier.testTag("activity_date_$offset"),
                    )
                }
                val isCustomDate = mealDate != today && mealDate != today.plusDays(1) && mealDate != today.plusDays(2)
                FilterChip(
                    selected = isCustomDate,
                    onClick = { datePickerTarget = DateTarget.MEAL },
                    label = {
                        Text(if (isCustomDate) mealDate.format(DateTimeFormatter.ofPattern("M/d")) else "其他日期")
                    },
                    modifier = Modifier.testTag("activity_date_other"),
                )
            }

            if (isCampusMeal) {
                Text("用餐段", style = MaterialTheme.typography.labelMedium)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = mealSlot == null,
                        onClick = { mealSlot = null },
                        label = { Text("未指定") },
                        modifier = Modifier.testTag("activity_slot_unspecified"),
                    )
                    CampusMealSlot.entries.forEach { slot ->
                        FilterChip(
                            selected = mealSlot == slot,
                            onClick = {
                                val next = if (mealSlot == slot) null else slot
                                mealSlot = next
                                if (next != null) {
                                    if (cutoffMinute == null) cutoffMinute = defaultCutoffMinute(next)
                                    if (pickupMinute == null) pickupMinute = defaultPickupMinute(next)
                                }
                            },
                            label = { Text(slot.displayName) },
                            modifier = Modifier.testTag("activity_slot_${slot.name}"),
                        )
                    }
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                TimeCard(
                    label = "开团时刻",
                    value = openMinute,
                    dateText = openDate.format(DateTimeFormatter.ofPattern("M/d")),
                    badge = timeSource.displayName,
                    onClick = { timePickerTarget = TimeTarget.OPEN },
                    onClear = { openMinute = null },
                    tag = "activity_open_time",
                    modifier = Modifier.weight(1f),
                )
                TimeCard(
                    label = "截单时刻",
                    value = effectiveCutoffMinute,
                    dateText = cutoffDate.format(DateTimeFormatter.ofPattern("M/d")),
                    badge = if (cutoffMinute == null && effectiveCutoffMinute != null) {
                        "推算"
                    } else {
                        timeSource.displayName
                    },
                    placeholder = GroupBuyTimes.CUTOFF_UNKNOWN_LABEL,
                    onClick = { timePickerTarget = TimeTarget.CUTOFF },
                    onClear = {
                        cutoffMinute = null
                        cutoffAuto = true
                    },
                    tag = "activity_cutoff_time",
                    modifier = Modifier.weight(1f),
                )
                if (isCampusMeal) {
                    TimeCard(
                        label = "取餐时刻",
                        value = pickupMinute,
                        dateText = pickupDate.format(DateTimeFormatter.ofPattern("M/d")),
                        badge = timeSource.displayName,
                        onClick = { timePickerTarget = TimeTarget.PICKUP },
                        onClear = {
                            pickupMinute = null
                            if (cutoffAuto) cutoffMinute = null
                        },
                        tag = "activity_pickup_time",
                        modifier = Modifier.weight(1f),
                    )
                }
            }

            if (isCampusMeal) {
                if (invalidTimeline) {
                    Text("请检查日期和时刻，开团不能晚于截单或取餐，截单不能晚于取餐。", color = MaterialTheme.colorScheme.error)
                }
                timeWarnings.forEach { warning ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("activity_time_warning_${warning.field.key}"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(
                            Icons.Default.Warning,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.tertiary,
                            modifier = Modifier.size(16.dp),
                        )
                        Text(
                            text = if (MealSlotTimeGuard.isDawn(warning.currentMinute)) {
                                "${warning.label}时间为凌晨 ${minuteText(warning.currentMinute)}，若指下午可顺延 12 小时"
                            } else {
                                "${warning.label}时间为 ${minuteText(warning.currentMinute)}，若填反了上下午可顺延 12 小时"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(
                            onClick = {
                                when (warning.field) {
                                    TimeFieldKey.PICKUP -> pickupMinute = warning.correctedMinute
                                    TimeFieldKey.CUTOFF -> cutoffMinute = warning.correctedMinute
                                }
                            },
                            modifier = Modifier.testTag("activity_time_correct_${warning.field.key}"),
                        ) {
                            Text("改为 ${minuteText(warning.correctedMinute)}")
                        }
                    }
                }
            }

            SegmentDateRow(
                label = "开团日期",
                date = openDate,
                today = today,
                onSelect = { openDate = it },
                onCustom = { datePickerTarget = DateTarget.OPEN },
                tagPrefix = "activity_open",
            )
            SegmentDateRow(
                label = "截单日期",
                date = cutoffDate,
                today = today,
                onSelect = { cutoffDate = it },
                onCustom = { datePickerTarget = DateTarget.CUTOFF },
                tagPrefix = "activity_cutoff",
            )
            if (isCampusMeal) {
                SegmentDateRow(
                    label = "取餐日期",
                    date = pickupDate,
                    today = today,
                    onSelect = { pickupDate = it },
                    onCustom = { datePickerTarget = DateTarget.PICKUP },
                    tagPrefix = "activity_pickup",
                )
            }

            if (isCampusMeal) {
                Text(
                    text = "只填取餐时刻时，截单时刻会按提前 30 分钟推算并标记为「推算」。",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                Text(
                    text = "未填截单时刻时，截单时间以群通知为准。",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            OutlinedTextField(
                value = summary,
                onValueChange = { summary = it },
                label = { Text("活动摘要 / 备注") },
                minLines = 3,
                maxLines = 5,
                supportingText = {
                    Text(
                        if (ActivitySummary.isTooLong(summary)) {
                            "已填 ${summary.trim().length}/${ActivitySummary.MAX_LENGTH}，超长请精简后再保存"
                        } else {
                            "${summary.trim().length}/${ActivitySummary.MAX_LENGTH}"
                        }
                    )
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("activity_summary"),
            )

            if (existing != null) {
                Text("开团处置", style = MaterialTheme.typography.labelMedium)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    GroupBuyDisposition.entries.forEach { item ->
                        FilterChip(
                            selected = disposition == item,
                            onClick = { disposition = item },
                            label = { Text(item.displayName) },
                            modifier = Modifier.testTag("activity_disposition_${item.name}"),
                        )
                    }
                }
            }

            Card(
                shape = MaterialTheme.shapes.large,
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { showAdvanced = !showAdvanced }
                        .padding(horizontal = 14.dp, vertical = 12.dp)
                        .testTag("activity_advanced_toggle_card"),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("提醒与更多设置", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                        Text(
                            text = advancedSummary(openOverride, cutoffOverride, defaultLeadMinutes, closed),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Icon(
                        imageVector = if (showAdvanced) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                        contentDescription = if (showAdvanced) "收起" else "展开",
                    )
                }

                if (showAdvanced) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 14.dp, end = 14.dp, bottom = 14.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        LeadMinutesSelector(
                            label = "开团前提醒",
                            selected = openOverride,
                            defaultMinutes = defaultLeadMinutes,
                            tagPrefix = "activity_open_lead",
                            onChange = { openOverride = it },
                        )
                        LeadMinutesSelector(
                            label = "截单前提醒",
                            selected = cutoffOverride,
                            defaultMinutes = defaultLeadMinutes,
                            tagPrefix = "activity_cutoff_lead",
                            onChange = { cutoffOverride = it },
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("已停接 / 截单", style = MaterialTheme.typography.bodyMedium)
                                Text(
                                    text = "商家已停止接龙时打开，后续不再提醒",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Switch(
                                checked = closed,
                                onCheckedChange = { closed = it },
                                modifier = Modifier.testTag("activity_closed_switch"),
                            )
                        }
                    }
                }
            }

            Spacer(Modifier.height(12.dp))
        }
    }

    if (showDeleteConfirm && existing != null && onDelete != null) {
        AlertDialog(
            onDismissRequest = { showDeleteConfirm = false },
            title = { Text("删除这场活动？") },
            text = { Text("删除后这场开团活动与其提醒会一并移除，且无法恢复。") },
            confirmButton = {
                TextButton(
                    onClick = {
                        showDeleteConfirm = false
                        onDelete(existing.id)
                    },
                    modifier = Modifier.testTag("delete_activity_confirm"),
                ) {
                    Text("删除")
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteConfirm = false }) { Text("取消") }
            },
        )
    }

    datePickerTarget?.let { target ->
        val initialDate = when (target) {
            DateTarget.MEAL -> mealDate
            DateTarget.OPEN -> openDate
            DateTarget.CUTOFF -> cutoffDate
            DateTarget.PICKUP -> pickupDate
        }
        val initialMillis = initialDate.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
        val dateState = rememberDatePickerState(initialSelectedDateMillis = initialMillis)
        DatePickerDialog(
            onDismissRequest = { datePickerTarget = null },
            confirmButton = {
                TextButton(
                    onClick = {
                        dateState.selectedDateMillis?.let { millis ->
                            val picked = Instant.ofEpochMilli(millis).atZone(ZoneOffset.UTC).toLocalDate()
                            when (target) {
                                DateTarget.MEAL -> selectMealDate(picked)
                                DateTarget.OPEN -> openDate = picked
                                DateTarget.CUTOFF -> cutoffDate = picked
                                DateTarget.PICKUP -> pickupDate = picked
                            }
                        }
                        datePickerTarget = null
                    },
                    modifier = Modifier.testTag("activity_date_picker_confirm"),
                ) { Text("确定") }
            },
            dismissButton = {
                TextButton(onClick = { datePickerTarget = null }) { Text("取消") }
            },
        ) {
            DatePicker(state = dateState)
        }
    }

    timePickerTarget?.let { target ->
        val initial = when (target) {
            TimeTarget.OPEN -> openMinute
            TimeTarget.CUTOFF -> cutoffMinute ?: mealSlot?.let(::defaultCutoffMinute)
            TimeTarget.PICKUP -> pickupMinute ?: mealSlot?.let(::defaultPickupMinute)
        } ?: (nowZoned.hour * 60 + nowZoned.minute)
        key(target) {
            val pickerState = rememberTimePickerState(
                initialHour = initial / 60,
                initialMinute = initial % 60,
                is24Hour = true,
            )
            fun apply(minuteOfDay: Int) {
                when (target) {
                    TimeTarget.OPEN -> openMinute = minuteOfDay
                    TimeTarget.CUTOFF -> {
                        cutoffMinute = minuteOfDay
                        cutoffAuto = false
                    }
                    TimeTarget.PICKUP -> {
                        pickupMinute = minuteOfDay
                    }
                }
                // 人工点选任一时刻后，该活动时刻记为人工锁定，后续 AI / 规则不再覆盖。
                timeSource = com.campuseats.storage.TimeSource.MANUAL
                timePickerTarget = null
            }
            AlertDialog(
                onDismissRequest = { timePickerTarget = null },
                title = {
                    Text(
                        when (target) {
                            TimeTarget.OPEN -> "选择开团时刻"
                            TimeTarget.CUTOFF -> "选择截单时刻"
                            TimeTarget.PICKUP -> "选择取餐时刻"
                        }
                    )
                },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            val quickNow = nowZoned.hour * 60 + nowZoned.minute
                            QuickTimeChip("＋30 分", quickNow + 30, "quick_30", ::apply)
                            QuickTimeChip("＋1 小时", quickNow + 60, "quick_60", ::apply)
                            QuickTimeChip("11:30", 11 * 60 + 30, "quick_1130", ::apply)
                            QuickTimeChip("12:00", 12 * 60, "quick_1200", ::apply)
                            QuickTimeChip("17:30", 17 * 60 + 30, "quick_1730", ::apply)
                            QuickTimeChip("18:00", 18 * 60, "quick_1800", ::apply)
                        }
                        TimePicker(state = pickerState)
                    }
                },
                confirmButton = {
                    TextButton(
                        onClick = { apply(pickerState.hour * 60 + pickerState.minute) },
                        modifier = Modifier.testTag("activity_time_confirm"),
                    ) { Text("确定") }
                },
                dismissButton = {
                    TextButton(onClick = { timePickerTarget = null }) { Text("取消") }
                },
            )
        }
    }
}

private const val ESTIMATED_CUTOFF_LEAD_MILLIS = 30L * 60_000L

private enum class TimeTarget { OPEN, CUTOFF, PICKUP }

private enum class DateTarget { MEAL, OPEN, CUTOFF, PICKUP }

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SegmentDateRow(
    label: String,
    date: LocalDate,
    today: LocalDate,
    onSelect: (LocalDate) -> Unit,
    onCustom: () -> Unit,
    tagPrefix: String,
) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(label, style = MaterialTheme.typography.labelMedium)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf(-1L, 0L, 1L).forEach { offset ->
                val candidate = today.plusDays(offset)
                val suffix = when (offset) {
                    -1L -> " 昨天"
                    0L -> " 今天"
                    else -> " 明天"
                }
                FilterChip(
                    selected = date == candidate,
                    onClick = { onSelect(candidate) },
                    label = { Text("${candidate.format(DateTimeFormatter.ofPattern("M/d"))}$suffix") },
                    modifier = Modifier.testTag("${tagPrefix}_date_${offset + 1}"),
                )
            }
            val isCustom = date != today.minusDays(1) && date != today && date != today.plusDays(1)
            FilterChip(
                selected = isCustom,
                onClick = onCustom,
                label = {
                    Text(if (isCustom) date.format(DateTimeFormatter.ofPattern("M/d")) else "其他日期")
                },
                modifier = Modifier.testTag("${tagPrefix}_date_other"),
            )
        }
    }
}

@Composable
private fun QuickTimeChip(
    label: String,
    minuteOfDay: Int,
    tag: String,
    onPick: (Int) -> Unit,
) {
    FilterChip(
        selected = false,
        onClick = { onPick(Math.floorMod(minuteOfDay, 24 * 60)) },
        label = { Text(label) },
        modifier = Modifier.testTag("activity_time_$tag"),
    )
}

@Composable
private fun TimeCard(
    label: String,
    value: Int?,
    onClick: () -> Unit,
    onClear: () -> Unit,
    tag: String,
    modifier: Modifier = Modifier,
    badge: String? = null,
    placeholder: String = "未设置",
    dateText: String? = null,
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = modifier
            .clickable(onClick = onClick)
            .testTag(tag),
    ) {
        Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                )
                if (value != null) {
                    IconButton(
                        onClick = onClear,
                        modifier = Modifier
                            .size(24.dp)
                            .testTag("${tag}_clear"),
                    ) {
                        Text("×", style = MaterialTheme.typography.titleMedium)
                    }
                }
            }
            Spacer(Modifier.height(2.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    Icons.Default.Schedule,
                    contentDescription = null,
                    modifier = Modifier.size(14.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.width(4.dp))
                Text(
                    text = value?.let(::minuteText) ?: placeholder,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = if (value == null) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
                )
                if (dateText != null && value != null) {
                    Spacer(Modifier.width(4.dp))
                    Text(
                        text = dateText,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            if (badge != null) {
                Text(
                    text = badge,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LeadMinutesSelector(
    label: String,
    selected: Int?,
    defaultMinutes: Int,
    tagPrefix: String,
    onChange: (Int?) -> Unit,
) {
    val presets = remember(defaultMinutes) {
        com.campuseats.reminder.GroupBuyReminderPlanner.PRESET_LEAD_MINUTES
            .filter { it != defaultMinutes }
    }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(label, style = MaterialTheme.typography.labelMedium)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(
                selected = selected == null,
                onClick = { onChange(null) },
                label = { Text("默认 ${defaultMinutes} 分") },
                modifier = Modifier.testTag("${tagPrefix}_default"),
            )
            presets.forEach { preset ->
                FilterChip(
                    selected = selected == preset,
                    onClick = { onChange(preset) },
                    label = { Text("${preset} 分") },
                    modifier = Modifier.testTag("${tagPrefix}_$preset"),
                )
            }
        }
        var customText by remember(selected) {
            mutableStateOf(selected?.takeIf { it !in presets }?.toString().orEmpty())
        }
        OutlinedTextField(
            value = customText,
            onValueChange = { raw ->
                customText = raw
                val minutes = raw.trim().toIntOrNull()
                onChange(if (minutes != null && minutes in 0..120) minutes else null)
            },
            label = { Text("自定义分钟数（可选）", style = MaterialTheme.typography.labelSmall) },
            singleLine = true,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("${tagPrefix}_custom"),
        )
    }
}

private fun advancedSummary(
    openOverride: Int?,
    cutoffOverride: Int?,
    defaultMinutes: Int,
    closed: Boolean,
): String {
    val open = openOverride?.let { "开团前 $it 分" } ?: "开团前 默认 $defaultMinutes 分"
    val cutoff = cutoffOverride?.let { "截单前 $it 分" } ?: "截单前 默认 $defaultMinutes 分"
    val closedText = if (closed) " · 已停接" else ""
    return "$open · $cutoff$closedText"
}

private enum class ChannelChoiceMode { NONE, REFERENCED, CUSTOM }

private fun minuteOfDay(epochMillis: Long?, zoneId: ZoneId): Int? {
    if (epochMillis == null) return null
    val time = Instant.ofEpochMilli(epochMillis).atZone(zoneId)
    return time.hour * 60 + time.minute
}

private fun dateOf(epochMillis: Long?, zoneId: ZoneId): LocalDate? {
    if (epochMillis == null) return null
    return Instant.ofEpochMilli(epochMillis).atZone(zoneId).toLocalDate()
}

private fun atDate(date: LocalDate, minuteOfDay: Int, zoneId: ZoneId): Long =
    date.atTime(LocalTime.of(minuteOfDay / 60, minuteOfDay % 60))
        .atZone(zoneId)
        .toInstant()
        .toEpochMilli()

private fun minuteText(minuteOfDay: Int): String = "%02d:%02d".format(minuteOfDay / 60, minuteOfDay % 60)

/** 选定餐段后，截单 / 取餐选择器的合理初值。 */
private fun defaultCutoffMinute(slot: CampusMealSlot): Int = when (slot) {
    CampusMealSlot.BREAKFAST -> 7 * 60
    CampusMealSlot.LUNCH -> 10 * 60
    CampusMealSlot.DINNER -> 16 * 60
}

private fun defaultPickupMinute(slot: CampusMealSlot): Int = when (slot) {
    CampusMealSlot.BREAKFAST -> 7 * 60 + 30
    CampusMealSlot.LUNCH -> 12 * 60
    CampusMealSlot.DINNER -> 17 * 60 + 30
}

private enum class TimeFieldKey(val key: String) {
    CUTOFF("cutoff"),
    PICKUP("pickup"),
}

private data class SlotTimeWarning(
    val field: TimeFieldKey,
    val label: String,
    val currentMinute: Int,
    val correctedMinute: Int,
)

/**
 * 「开团与线索」顶置场景化快捷入库条。
 */
@Composable
fun GroupQuickCaptureBar(
    onCreateActivity: () -> Unit,
    leadCount: Int,
    onPickScreenshot: () -> Unit = {},
) {
    Card(
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("group_quick_capture"),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = "快捷入库",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    text = if (leadCount > 0) "$leadCount 条线索待核实" else "手动新建一场开团活动",
                    style = MaterialTheme.typography.labelSmall.tabularNumerals(),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = onPickScreenshot,
                    modifier = Modifier.testTag("group_capture_pick"),
                ) {
                    Icon(Icons.Default.AddPhotoAlternate, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("截屏识别")
                }
                OutlinedButton(
                    onClick = onCreateActivity,
                    modifier = Modifier.testTag("create_group_activity_button"),
                ) {
                    Text("新建活动")
                }
            }
        }
    }
}
