package com.campuseats.ui.groupbuy

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.campuseats.capture.GroupBuyCaptureOutcome
import com.campuseats.capture.MealPhotoPort
import com.campuseats.core.AppContainer
import com.campuseats.core.Money
import com.campuseats.core.VisionDecision
import com.campuseats.order.OrderRecognitionService
import com.campuseats.storage.ActivityChannelChoice
import com.campuseats.storage.ActivityStage
import com.campuseats.storage.ActivityStageRules
import com.campuseats.storage.CampusMealSlot
import com.campuseats.storage.ChannelEntry
import com.campuseats.storage.GroupBuyActivity
import com.campuseats.storage.GroupBuyActivityMode
import com.campuseats.storage.GroupBuyDisposition
import com.campuseats.storage.GroupBuyOrder
import com.campuseats.storage.GroupBuyOrderDraft
import com.campuseats.storage.GroupBuyTimes
import com.campuseats.storage.MealRecordDraft
import com.campuseats.storage.MealSlot
import com.campuseats.storage.MerchantProfile
import com.campuseats.storage.PantryItemDraft
import com.campuseats.storage.PickupPoint
import com.campuseats.storage.SupplyMode
import com.campuseats.storage.UserPreferences
import com.campuseats.storage.displayTitle
import com.campuseats.storage.resolveChannelEntry
import com.campuseats.ui.components.ChannelGuideCoordinator
import com.campuseats.ui.components.MealPhotoPreviewDialog
import com.campuseats.ui.components.MealPhotoThumbnail
import com.campuseats.ui.components.StatusPill
import com.campuseats.ui.pantry.PantryEditorDialog
import com.campuseats.ui.theme.tabularNumerals
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private val DETAIL_MD_FORMATTER: DateTimeFormatter = DateTimeFormatter.ofPattern("M/d")
private val DETAIL_MEAL_DAY_FORMATTER: DateTimeFormatter = DateTimeFormatter.ofPattern("M月d日")

private sealed interface DetailActivityState {
    data object Loading : DetailActivityState
    data object NotFound : DetailActivityState
    data class Ready(val activity: GroupBuyActivity) : DetailActivityState
}

/**
 * 开团活动详情页宿主：负责订阅单场活动并执行确认无误、校园跟团/取餐、囤货入库、
 * 线上订单增删改与一键入库，将读写编排收拢在 groupbuy 特征包内。
 */
@Composable
fun GroupBuyActivityDetailHost(
    activityId: String,
    container: AppContainer,
    merchants: List<MerchantProfile>,
    merchantNames: Map<String, String>,
    ordersByActivity: Map<String, List<GroupBuyOrder>>,
    pickupPoints: List<PickupPoint>,
    importedOrderIds: Set<String>,
    preferences: UserPreferences,
    visionDecision: VisionDecision?,
    guide: ChannelGuideCoordinator,
    pickupMemory: (GroupBuyActivity) -> ActivityPickupMemory?,
    onBack: () -> Unit,
    onEdit: (String) -> Unit,
    onLogMeal: (MealRecordDraft) -> Unit,
    onSavePantryDraft: (PantryItemDraft) -> Unit,
    onOpenAiSettings: () -> Unit,
    onQuickCreateMerchant: (suspend (String, SupplyMode) -> String?)?,
    onShowMessage: (String) -> Unit,
) {
    val scope = rememberCoroutineScope()
    val state by produceState<DetailActivityState>(DetailActivityState.Loading, activityId) {
        container.groupBuyRepository.observeActivity(activityId).collect { loaded ->
            value = if (loaded == null) DetailActivityState.NotFound else DetailActivityState.Ready(loaded)
        }
    }
    val activity = (state as? DetailActivityState.Ready)?.activity
    val profile = activity?.let { act -> merchants.firstOrNull { it.merchant.id == act.merchantId } }
    val merchantName = activity?.let { merchantNames[it.merchantId] ?: profile?.merchant?.name ?: "未知商家" } ?: ""
    val orders = activity?.let { ordersByActivity[it.id].orEmpty() }.orEmpty()
    val aiConfigured = preferences.l2BaseUrl.isNotBlank() &&
        preferences.l2ModelName.isNotBlank() &&
        container.l2SecretStore.read() != null
    val hasPendingHostedRerun = activity?.let {
        !it.isClosed && preferences.hostedReruns[it.id] != null
    } ?: false

    val reason by produceState<String?>(null, activity) {
        value = activity?.takeUnless { it.manuallyEdited }
            ?.let { container.captureAuditLogRepository.findLatestByActivityId(it.id) }
            ?.let { audit ->
                audit.title?.let { name ->
                    "来源：$name" + (audit.hitKeyword?.let { " · 命中开团词「$it」" } ?: "")
                }
            }
    }
    GroupBuyActivityDetailScreen(
        captureReason = reason,
        activity = activity,
        isLoading = state is DetailActivityState.Loading,
        merchants = merchants,
        merchantName = merchantName,
        channels = profile?.channels.orEmpty(),
        orders = orders,
        pickupPoints = pickupPoints,
        rememberedPickupPointId = activity?.let { pickupMemory(it)?.lastPickupPointId },
        importedOrderIds = importedOrderIds,
        zoneId = container.clock.zoneId(),
        nowEpochMillis = container.clock.nowEpochMillis(),
        todayEpochDay = container.clock.today().toEpochDay().toInt(),
        defaultDestinationProvince = preferences.defaultProvince,
        orderPhotoPort = container.mealPhotoPort,
        orderRecognition = container.orderRecognitionService,
        orderAiConfigured = aiConfigured,
        visionDecision = visionDecision,
        hasPendingHostedRerun = hasPendingHostedRerun,
        onRetryHosted = {
            val target = activity ?: return@GroupBuyActivityDetailScreen
            scope.launch {
                runCatching { container.groupBuyCaptureService.retryHostedActivity(target.id) }
                    .onSuccess { outcome ->
                        val landed = outcome is GroupBuyCaptureOutcome.AutoPromoted ||
                            outcome is GroupBuyCaptureOutcome.CutoffUpdated
                        if (landed) {
                            onShowMessage("已重新解析并更新活动")
                        } else {
                            onShowMessage("AI 托管暂未连上，可稍后再试")
                        }
                    }
                    .onFailure { onShowMessage("AI 托管暂未连上，可稍后再试") }
            }
        },
        onBack = onBack,
        onEdit = { activity?.let { onEdit(it.id) } },
        onConfirmWithoutEditing = {
            val target = activity ?: return@GroupBuyActivityDetailScreen
            scope.launch {
                runCatching {
                    val confirmed = container.groupBuyRepository.confirmWithoutEditing(target.id)
                    container.groupBuyReminderScheduler.onActivitySaved(confirmed.id)
                }.onSuccess {
                    onShowMessage("已确认无误")
                }.onFailure {
                    onShowMessage(it.message ?: "确认失败")
                }
            }
        },
        onLaunchChannel = {
            val target = activity ?: return@GroupBuyActivityDetailScreen
            val entry = target.resolveChannelEntry(profile?.channels.orEmpty())
            if (entry != null) {
                guide.launchChannel(entry, profile?.merchant?.name, skipGuide = preferences.copyGuideDirectJump)
            } else {
                onShowMessage(if (profile == null) "该商家已不存在" else "暂无可用渠道入口")
            }
        },
        onJoinCampus = { pointId, note ->
            val target = activity ?: return@GroupBuyActivityDetailScreen
            scope.launch {
                runCatching {
                    container.groupBuyRepository.joinCampusActivity(
                        target.id,
                        pointId,
                        note,
                        pickupMemory(target)?.sourceId,
                    )
                }.onSuccess {
                    onShowMessage(
                        if (target.disposition == GroupBuyDisposition.JOINED) "已更新取餐信息" else "已跟团",
                    )
                }.onFailure {
                    onShowMessage(it.message ?: "保存跟团信息失败")
                }
            }
        },
        onCompleteCampus = {
            val target = activity ?: return@GroupBuyActivityDetailScreen
            scope.launch {
                runCatching {
                    container.groupBuyRepository.completeCampusActivity(target.id)
                }.onSuccess {
                    container.groupBuyReminderScheduler.onActivityDismissed(target.id)
                    container.preferencesRepository.clearHostedRerun(target.id)
                    onShowMessage("已取餐，本场结束")
                }.onFailure {
                    onShowMessage(it.message ?: "结束失败")
                }
            }
        },
        onLogMeal = onLogMeal,
        onSavePantryDraft = onSavePantryDraft,
        onQuickCreateMerchant = onQuickCreateMerchant,
        onSaveOrder = { draft ->
            scope.launch {
                runCatching {
                    container.groupBuyOrderFulfillmentService.save(draft, merchantName)
                }.onSuccess {
                    onShowMessage("已保存跟团订单")
                }.onFailure {
                    onShowMessage(it.message ?: "保存跟团订单失败")
                }
            }
        },
        onDeleteOrder = { order ->
            scope.launch {
                runCatching {
                    container.groupBuyOrderFulfillmentService.delete(order)
                }.onSuccess {
                    onShowMessage("已删除跟团订单")
                }.onFailure {
                    onShowMessage(it.message ?: "删除跟团订单失败")
                }
            }
        },
        onImportOrder = { order, drafts ->
            scope.launch {
                runCatching {
                    container.pantryRepository.importOrderItems(order.id, drafts)
                }.onSuccess {
                    onShowMessage("已入库 ${it.size} 条囤货条目")
                }.onFailure {
                    onShowMessage(it.message ?: "入库失败")
                }
            }
        },
        onConfirmReceipt = {
            val target = activity ?: return@GroupBuyActivityDetailScreen
            scope.launch {
                runCatching {
                    container.groupBuyRepository.confirmReceipt(target.id)
                }.onSuccess {
                    container.groupBuyReminderScheduler.onActivityDismissed(target.id)
                    container.preferencesRepository.clearHostedRerun(target.id)
                    onShowMessage("已记录收货，本场结束")
                }.onFailure {
                    onShowMessage(it.message ?: "收货记录失败")
                }
            }
        },
        onOpenAiSettings = onOpenAiSettings,
    )
}

/**
 * 读/写分离的「开团活动详情」页：上方为只读活动详情（以及待核实快速确认条），
 * 下方按活动形态分流为校园团餐轻量闭环或线上团购跟团订单全量履约管理。
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun GroupBuyActivityDetailScreen(
    activity: GroupBuyActivity?,
    isLoading: Boolean = false,
    merchants: List<MerchantProfile>,
    merchantName: String,
    channels: List<ChannelEntry>,
    orders: List<GroupBuyOrder>,
    pickupPoints: List<PickupPoint>,
    rememberedPickupPointId: String?,
    importedOrderIds: Set<String>,
    zoneId: ZoneId,
    nowEpochMillis: Long,
    todayEpochDay: Int,
    defaultDestinationProvince: String? = null,
    orderPhotoPort: MealPhotoPort? = null,
    orderRecognition: OrderRecognitionService? = null,
    orderAiConfigured: Boolean = false,
    visionDecision: VisionDecision? = null,
    hasPendingHostedRerun: Boolean = false,
    onRetryHosted: () -> Unit = {},
    onBack: () -> Unit,
    onEdit: () -> Unit,
    onConfirmWithoutEditing: () -> Unit = {},
    onLaunchChannel: () -> Unit = {},
    onJoinCampus: (String?, String?) -> Unit = { _, _ -> },
    onCompleteCampus: () -> Unit = {},
    onLogMeal: (MealRecordDraft) -> Unit = {},
    onSavePantryDraft: (PantryItemDraft) -> Unit = {},
    onQuickCreateMerchant: (suspend (String, SupplyMode) -> String?)? = null,
    onSaveOrder: (GroupBuyOrderDraft) -> Unit = {},
    onDeleteOrder: (GroupBuyOrder) -> Unit = {},
    onImportOrder: (GroupBuyOrder, List<PantryItemDraft>) -> Unit = { _, _ -> },
    onConfirmReceipt: () -> Unit = {},
    onOpenAiSettings: () -> Unit = {},
    captureReason: String? = null,
) {
    var joinDialogOpen by remember(activity?.id) { mutableStateOf(false) }
    var pantryDialogOpen by remember(activity?.id) { mutableStateOf(false) }
    var orderDialogOpen by remember(activity?.id) { mutableStateOf(false) }
    var editingOrder by remember(activity?.id) { mutableStateOf<GroupBuyOrder?>(null) }
    var checkInTarget by remember(activity?.id) { mutableStateOf<GroupBuyOrder?>(null) }
    var importTarget by remember(activity?.id) { mutableStateOf<GroupBuyOrder?>(null) }
    var previewImages by remember { mutableStateOf<List<String>>(emptyList()) }
    var previewIndex by remember { mutableIntStateOf(0) }

    val pointNameById = remember(pickupPoints) {
        pickupPoints.associate { it.id to it.name }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        Scaffold(
            containerColor = MaterialTheme.colorScheme.background,
            topBar = {
                TopAppBar(
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.background,
                    ),
                    navigationIcon = {
                        IconButton(
                            onClick = onBack,
                            modifier = Modifier.testTag("activity_detail_back"),
                        ) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                        }
                    },
                    title = {
                        Text(
                            text = "开团活动详情",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                        )
                    },
                    actions = {
                        if (activity != null) {
                            TextButton(
                                onClick = onEdit,
                                modifier = Modifier.testTag("activity_detail_edit"),
                            ) {
                                Text("编辑")
                            }
                        }
                    },
                )
            },
        ) { innerPadding ->
            if (isLoading) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding),
                )
            } else if (activity == null) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                        .padding(24.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text(
                        text = "该开团活动已删除或不存在",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.testTag("activity_detail_missing"),
                    )
                    OutlinedButton(
                        onClick = onBack,
                        modifier = Modifier.testTag("activity_detail_missing_back"),
                    ) {
                        Text("返回")
                    }
                }
            } else {
                val stage = ActivityStageRules.derive(activity, nowEpochMillis, zoneId)
                val isCampus = activity.activityMode == GroupBuyActivityMode.CAMPUS_GROUP_MEAL
                val channelEntry = activity.resolveChannelEntry(channels)

                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                        .verticalScroll(rememberScrollState())
                        .padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 72.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    if (hasPendingHostedRerun) {
                        HostedRerunBar(onRetry = onRetryHosted)
                    }

                    if (stage == ActivityStage.PENDING_VERIFICATION) {
                        PendingVerificationBar(
                            onConfirmOk = onConfirmWithoutEditing,
                            onEditComplete = onEdit,
                        )
                    }

                    ReadOnlyActivityHeader(
                        activity = activity,
                        merchantName = merchantName,
                        stage = stage,
                        orders = orders,
                        channelEntry = channelEntry,
                        pickupPoints = pickupPoints,
                        zoneId = zoneId,
                        onLaunchChannel = onLaunchChannel,
                    )
                    captureReason?.let {
                        Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }

                    if (isCampus) {
                        CampusMealDetailBlock(
                            activity = activity,
                            orders = orders,
                            pointNameById = pointNameById,
                            onOpenJoinDialog = { joinDialogOpen = true },
                            onLogMeal = {
                                onLogMeal(
                                    MealRecordDraft(
                                        merchantId = activity.merchantId,
                                        mealSlot = when (activity.mealSlot) {
                                            CampusMealSlot.LUNCH -> MealSlot.LUNCH
                                            CampusMealSlot.DINNER -> MealSlot.DINNER
                                            null -> null
                                        },
                                        eatenAtEpochMillis = activity.pickupAtEpochMillis
                                            ?: activity.cutoffAtEpochMillis,
                                    ),
                                )
                            },
                            onOpenPantryDialog = { pantryDialogOpen = true },
                            onCompleteCampus = onCompleteCampus,
                            onCheckInLegacyOrder = { checkInTarget = it },
                            onDeleteLegacyOrder = onDeleteOrder,
                        )
                    } else {
                        OnlineGroupBuyDetailBlock(
                            activity = activity,
                            orders = orders,
                            importedOrderIds = importedOrderIds,
                            showReceiptConfirm = ActivityStageRules.shouldShowReceiptConfirm(
                                activity,
                                nowEpochMillis,
                                zoneId,
                            ),
                            onConfirmReceipt = onConfirmReceipt,
                            onAddOrder = {
                                editingOrder = null
                                orderDialogOpen = true
                            },
                            onEditOrder = {
                                editingOrder = it
                                orderDialogOpen = true
                            },
                            onDeleteOrder = onDeleteOrder,
                            onCheckInOrder = { checkInTarget = it },
                            onImportOrder = { importTarget = it },
                            onPreviewPhoto = { paths, idx ->
                                previewImages = paths
                                previewIndex = idx
                            },
                        )
                    }
                }
            }
        }

        if (previewImages.isNotEmpty()) {
            MealPhotoPreviewDialog(
                paths = previewImages,
                initialIndex = previewIndex,
                onDismiss = { previewImages = emptyList() },
            )
        }
    }

    if (joinDialogOpen && activity != null) {
        CampusJoinDialog(
            activity = activity,
            points = pickupPoints,
            rememberedPointId = rememberedPickupPointId,
            onDismiss = { joinDialogOpen = false },
            onConfirm = { pointId, note ->
                joinDialogOpen = false
                onJoinCampus(pointId, note)
            },
        )
    }

    if (pantryDialogOpen && activity != null) {
        PantryEditorDialog(
            existing = null,
            merchants = merchants,
            todayEpochDay = todayEpochDay,
            initialMerchantId = activity.merchantId,
            onQuickCreateMerchant = onQuickCreateMerchant,
            onDismiss = { pantryDialogOpen = false },
            onSave = { draft ->
                pantryDialogOpen = false
                onSavePantryDraft(draft)
            },
        )
    }

    if (orderDialogOpen && activity != null && activity.activityMode == GroupBuyActivityMode.ONLINE_GROUP_BUY) {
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

    checkInTarget?.let { order ->
        val current = activity ?: return@let
        OrderCheckInDialog(
            order = order,
            onDismiss = { checkInTarget = null },
            onConfirm = { name, price, _ ->
                checkInTarget = null
                onLogMeal(
                    MealRecordDraft(
                        merchantId = current.merchantId,
                        itemNames = listOf(name),
                        paidPriceCents = price,
                    ),
                )
            },
        )
    }

    importTarget?.let { order ->
        val current = activity ?: return@let
        OrderPantryImportDialog(
            order = order,
            merchantId = current.merchantId,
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

@Composable
private fun HostedRerunBar(onRetry: () -> Unit) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.secondaryContainer,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("activity_detail_hosted_rerun_bar"),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = "AI 托管暂未连上，已本地暂存",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSecondaryContainer,
            )
            OutlinedButton(
                onClick = onRetry,
                modifier = Modifier.testTag("activity_detail_retry_hosted"),
            ) {
                Text("重试 AI 解析")
            }
        }
    }
}

@Composable
private fun PendingVerificationBar(
    onConfirmOk: () -> Unit,
    onEditComplete: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.tertiaryContainer,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("activity_detail_pending_bar"),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = "该活动处于待核实阶段：可直接确认时间与内容无误，或前往编辑补全。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onTertiaryContainer,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = onConfirmOk,
                    modifier = Modifier.testTag("activity_detail_confirm_ok"),
                ) {
                    Text("确认无误")
                }
                OutlinedButton(
                    onClick = onEditComplete,
                    modifier = Modifier.testTag("activity_detail_edit_complete"),
                ) {
                    Text("编辑补全")
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ReadOnlyActivityHeader(
    activity: GroupBuyActivity,
    merchantName: String,
    stage: ActivityStage,
    orders: List<GroupBuyOrder>,
    channelEntry: ChannelEntry?,
    pickupPoints: List<PickupPoint>,
    zoneId: ZoneId,
    onLaunchChannel: () -> Unit,
) {
    val isCampus = activity.activityMode == GroupBuyActivityMode.CAMPUS_GROUP_MEAL
    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("activity_detail_header"),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = merchantName,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                StatusPill(
                    text = activity.title(orders),
                    containerColor = MaterialTheme.colorScheme.primaryContainer,
                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                )
                StatusPill(
                    text = stage.displayName,
                    containerColor = MaterialTheme.colorScheme.secondaryContainer,
                    contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                    modifier = Modifier.testTag("activity_detail_stage_pill"),
                )
                StatusPill(
                    text = activity.disposition.displayName,
                    containerColor = MaterialTheme.colorScheme.surfaceContainer,
                    contentColor = MaterialTheme.colorScheme.onSurface,
                )
                StatusPill(
                    text = activity.timeSource.displayName,
                    containerColor = MaterialTheme.colorScheme.secondaryContainer,
                    contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                    modifier = Modifier.testTag("activity_detail_time_source"),
                )
                if (activity.isClosed) {
                    StatusPill(
                        text = "已停接",
                        containerColor = MaterialTheme.colorScheme.errorContainer,
                        contentColor = MaterialTheme.colorScheme.onErrorContainer,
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
                        append(if (isCampus) "取餐 " else "派送 ")
                        append(GroupBuyTimes.instantText(it, zoneId))
                    }
                },
                style = MaterialTheme.typography.bodySmall.tabularNumerals(),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            if (isCampus && (activity.mealDateEpochDay != null || activity.mealSlot != null)) {
                val mealParts = buildList {
                    activity.mealDateEpochDay?.let {
                        add(LocalDate.ofEpochDay(it).format(DETAIL_MEAL_DAY_FORMATTER))
                    }
                    activity.mealSlot?.let { add(it.displayName) }
                }
                Text(
                    text = "用餐场次：${mealParts.joinToString(" ")}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            if (isCampus) {
                val offeredIdSet = activity.offeredPickupPointIds.toSet()
                val offeredNames = pickupPoints.filter { it.id in offeredIdSet }.map { it.name }
                if (offeredNames.isNotEmpty()) {
                    Text(
                        text = "提供取餐点：${offeredNames.joinToString("、")}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.testTag("activity_detail_offered_points"),
                    )
                } else {
                    activity.pickupPointRaw?.takeIf { it.isNotBlank() }?.let { raw ->
                        Text(
                            text = "未匹配取餐点：$raw",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                            modifier = Modifier.testTag("activity_detail_unmatched_point"),
                        )
                    }
                }
            }

            if (activity.summary.isNotBlank()) {
                Text(
                    text = activity.summary,
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.testTag("activity_detail_summary"),
                )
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

            channelEntry?.let { entry ->
                val prefix = if (activity.channelChoice is ActivityChannelChoice.Custom) {
                    "本场入口："
                } else {
                    "原渠道："
                }
                Row(
                    modifier = Modifier
                        .clickable(onClick = onLaunchChannel)
                        .padding(vertical = 2.dp)
                        .testTag("activity_detail_channel"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Icon(
                        imageVector = Icons.Default.AutoAwesome,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                        tint = MaterialTheme.colorScheme.primary,
                    )
                    Text(
                        text = "$prefix${entry.displayTitle()}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CampusMealDetailBlock(
    activity: GroupBuyActivity,
    orders: List<GroupBuyOrder>,
    pointNameById: Map<String, String>,
    onOpenJoinDialog: () -> Unit,
    onLogMeal: () -> Unit,
    onOpenPantryDialog: () -> Unit,
    onCompleteCampus: () -> Unit,
    onCheckInLegacyOrder: (GroupBuyOrder) -> Unit,
    onDeleteLegacyOrder: (GroupBuyOrder) -> Unit,
) {
    val isJoined = activity.disposition == GroupBuyDisposition.JOINED
    val actualPointName = activity.actualPickupPointId?.let { pointNameById[it] }

    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("activity_detail_campus_section"),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                text = "校园团餐 · 取餐与记录",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                text = if (isJoined) "跟团状态：已跟团" else "跟团状态：${activity.disposition.displayName}",
                style = MaterialTheme.typography.bodyMedium,
            )
            if (isJoined || actualPointName != null || !activity.pickupNote.isNullOrBlank()) {
                Text(
                    text = "实选取餐点：${actualPointName ?: "未选择"}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.testTag("activity_detail_actual_point"),
                )
                activity.pickupNote?.takeIf { it.isNotBlank() }?.let { note ->
                    Text(
                        text = "取餐速记：$note",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.testTag("activity_detail_pickup_note"),
                    )
                }
            }

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Button(
                    onClick = onLogMeal,
                    modifier = Modifier.testTag("activity_detail_log_meal"),
                ) {
                    Text("去记一餐")
                }
                OutlinedButton(
                    onClick = onOpenPantryDialog,
                    modifier = Modifier.testTag("activity_detail_add_pantry"),
                ) {
                    Text("记入囤货")
                }
                FilledTonalButton(
                    onClick = onOpenJoinDialog,
                    modifier = Modifier.testTag("activity_detail_campus_join"),
                ) {
                    Text(if (isJoined) "修改取餐点 / 速记" else "已跟团")
                }
                if (isJoined && !activity.isClosed) {
                    FilledTonalButton(
                        onClick = onCompleteCampus,
                        modifier = Modifier.testTag("activity_detail_complete"),
                    ) {
                        Icon(Icons.Default.CheckCircle, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("已取餐 / 结束")
                    }
                }
            }
        }
    }

    if (orders.isNotEmpty()) {
        Card(
            shape = RoundedCornerShape(16.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    text = "历史跟团订单（${orders.size}）",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                )
                orders.forEachIndexed { index, order ->
                    if (index > 0) HorizontalDivider()
                    val itemText = if (order.items.isNotEmpty()) {
                        order.items.joinToString("、") { "${it.name}×${it.quantity}" } +
                            " · 实付 ${Money.formatYuan(order.effectiveTotalCents)}"
                    } else {
                        "实付 ${Money.formatYuan(order.effectiveTotalCents)}"
                    }
                    Text(
                        text = itemText,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.testTag("detail_legacy_order_summary_$index"),
                    )
                    order.pickupPointId?.let { pointNameById[it] }?.let { name ->
                        Text(
                            text = "取餐点：$name",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TextButton(
                            onClick = { onCheckInLegacyOrder(order) },
                            modifier = Modifier.testTag("detail_checkin_order_$index"),
                        ) {
                            Text("去打卡")
                        }
                        TextButton(
                            onClick = { onDeleteLegacyOrder(order) },
                            modifier = Modifier.testTag("detail_delete_order_$index"),
                        ) {
                            Text("删除订单", color = MaterialTheme.colorScheme.error)
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun OnlineGroupBuyDetailBlock(
    activity: GroupBuyActivity,
    orders: List<GroupBuyOrder>,
    importedOrderIds: Set<String>,
    showReceiptConfirm: Boolean,
    onConfirmReceipt: () -> Unit,
    onAddOrder: () -> Unit,
    onEditOrder: (GroupBuyOrder) -> Unit,
    onDeleteOrder: (GroupBuyOrder) -> Unit,
    onCheckInOrder: (GroupBuyOrder) -> Unit,
    onImportOrder: (GroupBuyOrder) -> Unit,
    onPreviewPhoto: (List<String>, Int) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = "跟团订单（${orders.size}）",
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (showReceiptConfirm) {
                FilledTonalButton(
                    onClick = onConfirmReceipt,
                    modifier = Modifier.testTag("detail_confirm_receipt"),
                ) {
                    Icon(Icons.Default.CheckCircle, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("已收到货")
                }
            }
            Button(
                onClick = onAddOrder,
                modifier = Modifier.testTag("detail_add_order"),
            ) {
                Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text(if (orders.isEmpty()) "记跟团订单" else "再记一单")
            }
        }
    }

    if (orders.isEmpty()) {
        Card(
            shape = RoundedCornerShape(16.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(
                text = "暂无跟团订单，可点击「记跟团订单」记录商品明细、订单截图或物流预计收货日。",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(14.dp),
            )
        }
    } else {
        orders.forEachIndexed { orderIndex, order ->
            Card(
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("detail_order_card_$orderIndex"),
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (order.orderImagePaths.isNotEmpty()) {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            order.orderImagePaths.forEachIndexed { photoIdx, path ->
                                MealPhotoThumbnail(
                                    path = path,
                                    index = photoIdx,
                                    tagPrefix = "detail_order_${orderIndex}_photo",
                                    onClick = { onPreviewPhoto(order.orderImagePaths, photoIdx) },
                                )
                            }
                        }
                    }

                    if (order.items.isNotEmpty()) {
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            order.items.forEach { item ->
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                ) {
                                    Text(
                                        text = "${item.name} ×${item.quantity}",
                                        style = MaterialTheme.typography.bodyMedium,
                                    )
                                    Text(
                                        text = Money.formatYuan(item.subtotalCents),
                                        style = MaterialTheme.typography.bodyMedium.tabularNumerals(),
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = buildString {
                                append("实付 ${Money.formatYuan(order.effectiveTotalCents)}")
                                if (order.totalManuallyOverridden) append("（手改）")
                            },
                            style = MaterialTheme.typography.titleSmall.tabularNumerals(),
                            fontWeight = FontWeight.SemiBold,
                        )
                        if (order.id in importedOrderIds) {
                            StatusPill(
                                text = "已入库",
                                containerColor = MaterialTheme.colorScheme.secondaryContainer,
                                contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                                modifier = Modifier.testTag("detail_order_imported_badge_$orderIndex"),
                            )
                        }
                    }

                    val metaParts = buildList {
                        add(
                            order.shipDateEpochDay?.let {
                                LocalDate.ofEpochDay(it).format(DETAIL_MD_FORMATTER) + " 发货"
                            } ?: "未填发货日期",
                        )
                        order.courier?.let { add(it.displayName) }
                        order.origin?.takeIf { it.isNotBlank() }?.let { add("发货地：$it") }
                        order.etaStartEpochDay?.let { start ->
                            val end = order.etaEndEpochDay
                            val rangeText = LocalDate.ofEpochDay(start).format(DETAIL_MD_FORMATTER) +
                                (end?.takeIf { it != start }?.let {
                                    "–" + LocalDate.ofEpochDay(it).format(DETAIL_MD_FORMATTER)
                                } ?: "")
                            add("预计 $rangeText 收货" + if (order.etaManuallyOverridden) "（手填）" else "")
                        }
                    }
                    Text(
                        text = metaParts.joinToString(" · "),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )

                    StatusPill(
                        text = if (order.calendarSyncEnabled && order.etaStartEpochDay != null) {
                            "已同步日历"
                        } else {
                            "未同步日历"
                        },
                        containerColor = MaterialTheme.colorScheme.surfaceContainer,
                        contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    )

                    order.notes?.takeIf { it.isNotBlank() }?.let { note ->
                        Text(
                            text = "备注：$note",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }

                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        TextButton(
                            onClick = { onEditOrder(order) },
                            modifier = Modifier.testTag("detail_edit_order_$orderIndex"),
                        ) {
                            Text("编辑")
                        }
                        TextButton(
                            onClick = { onDeleteOrder(order) },
                            modifier = Modifier.testTag("detail_delete_order_$orderIndex"),
                        ) {
                            Text("删除", color = MaterialTheme.colorScheme.error)
                        }
                        TextButton(
                            onClick = { onCheckInOrder(order) },
                            modifier = Modifier.testTag("detail_checkin_order_$orderIndex"),
                        ) {
                            Text("去打卡")
                        }
                        TextButton(
                            onClick = { onImportOrder(order) },
                            modifier = Modifier.testTag("detail_import_order_$orderIndex"),
                        ) {
                            Text(if (order.id in importedOrderIds) "补录入库" else "一键入库")
                        }
                    }
                }
            }
        }
    }
}
