package com.campuseats.ui

import android.Manifest
import android.content.pm.PackageManager
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.campuseats.capture.CaptureKind
import com.campuseats.capture.ContextHint
import com.campuseats.capture.IrregularSourceUpgradeEvaluator
import com.campuseats.capture.ShareTextParser
import com.campuseats.core.AppContainer
import com.campuseats.core.ChannelLaunchStatus
import com.campuseats.core.VisionDecision
import com.campuseats.core.VisionEntryDisabledReason
import com.campuseats.core.VisionRecognitionPolicy
import com.campuseats.notify.NotificationHealthStatus
import com.campuseats.parser.L2AssistOutcome
import com.campuseats.parser.WatchSourceType
import com.campuseats.recommend.RecommendationFilters
import com.campuseats.reminder.PriceCheckChainLauncher
import com.campuseats.storage.CaptureLead
import com.campuseats.storage.GroupBuyActivity
import com.campuseats.storage.HomeGroupSummary
import com.campuseats.storage.LeadSlotSelection
import com.campuseats.storage.MealRecordDraft
import com.campuseats.storage.MerchantProfile
import com.campuseats.storage.PickupPoint
import com.campuseats.storage.PriceCheckPlan
import com.campuseats.storage.SupplyMode
import com.campuseats.storage.TimeSource
import com.campuseats.storage.UserPreferences
import com.campuseats.storage.resolveChannelEntry
import com.campuseats.storage.toLeadSlot
import com.campuseats.ui.capture.CaptureRedirectBanner
import com.campuseats.ui.capture.EatQuickCaptureBar
import com.campuseats.ui.capture.KindPickerRow
import com.campuseats.ui.capture.MealL2AssistUi
import com.campuseats.ui.capture.QuickImportDialog
import com.campuseats.ui.capture.SmartCaptureSheet
import com.campuseats.ui.capture.rememberSmartCaptureHost
import com.campuseats.ui.components.MerchantPickerSheet
import com.campuseats.ui.components.rememberChannelGuideCoordinator
import com.campuseats.ui.eat.DailyRecommendationSection
import com.campuseats.ui.eat.RecommendationPoolRulesSheet
import com.campuseats.ui.eat.WhatToEatSection
import com.campuseats.ui.eat.rememberDailyRecommendationHost
import com.campuseats.ui.groupbuy.ActivityPickupMemory
import com.campuseats.ui.groupbuy.GroupBuysAndLeadsSection
import com.campuseats.ui.groupbuy.GroupQuickCaptureBar
import com.campuseats.ui.groupbuy.LocalCalendarPermission
import com.campuseats.ui.groupbuy.UrgentGroupMealBanner
import com.campuseats.ui.groupbuy.activityDeletionHandler
import com.campuseats.ui.groupbuy.activityPickupMemory
import com.campuseats.ui.groupbuy.groupActivityDestinations
import com.campuseats.ui.groupbuy.groupCaptureDestination
import com.campuseats.ui.groupbuy.recordLeadConversionLearning
import com.campuseats.ui.groupbuy.rememberCalendarCoordinator
import com.campuseats.ui.groupbuy.rememberSourceUpgrades
import com.campuseats.ui.groupbuy.shareOrderDestination
import com.campuseats.ui.groupbuy.supportedPickupPointsFor
import com.campuseats.ui.home.HomeScreen
import com.campuseats.ui.home.HomeScreenSlots
import com.campuseats.ui.home.rememberActivityStageTime
import com.campuseats.ui.meal.mealDestinations
import com.campuseats.ui.meal.pantryImportDestination
import com.campuseats.ui.merchant.MerchantManagementTab
import com.campuseats.ui.merchant.NotificationSourceWizardHost
import com.campuseats.ui.merchant.groupListImportDestination
import com.campuseats.ui.merchant.merchantDestinations
import com.campuseats.ui.merchant.rememberNotificationSourceWizardHost
import com.campuseats.ui.merchant.rememberWatchSourceBindingCoordinator
import com.campuseats.ui.merchant.shareImportDestination
import com.campuseats.ui.merchant.showQuickCreateRetraction
import com.campuseats.ui.pantry.PantryTabContent
import com.campuseats.ui.pantry.rememberPantryTrackedHost
import com.campuseats.ui.pricecheck.PriceCheckSection
import com.campuseats.ui.purchase.PurchaseAdviceEntryCard
import com.campuseats.ui.purchase.PurchaseAdviceGuideBar
import com.campuseats.ui.purchase.PurchaseAdviceSheet
import com.campuseats.ui.purchase.rememberPurchaseAdviceHost
import com.campuseats.ui.settings.KeepAliveHintBar
import com.campuseats.ui.settings.ProvinceDialog
import com.campuseats.ui.settings.rememberProvincePickerController
import com.campuseats.ui.settings.notificationSettingsDestination
import com.campuseats.ui.settings.scheduleAndPreferenceDestinations
import com.campuseats.ui.settings.settingsDestinations
import com.campuseats.ui.taste.TasteProfileEntryCard
import com.campuseats.ui.theme.CampusEatsTheme
import com.campuseats.ui.update.AppUpdateLaunchEffect
import com.campuseats.ui.update.HomeUpdateBanner
import com.campuseats.ui.update.ProfileUpdateEntry
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

object AppRoutes {
    const val HOME = "home"
    const val MERCHANTS = "merchants"
    const val MERCHANT_NEW = "merchant/new?supplyMode={supplyMode}"
    const val MERCHANT_DETAIL = "merchant/{merchantId}"
    const val MERCHANT_EDIT = "merchant/{merchantId}/edit"
    const val MEAL_NEW = "meal/new?merchantId={merchantId}"
    const val MEAL_NEW_UNBOUND = "meal/new/unbound"
    const val MEAL_EDIT = "meal/{recordId}/edit?merchantId={merchantId}"
    const val GROUP_ACTIVITY_NEW = "groupbuy/new"
    const val GROUP_ACTIVITY_DETAIL = "groupbuy/{activityId}"
    const val GROUP_ACTIVITY_EDIT = "groupbuy/{activityId}/edit"
    const val SHARE_IMPORT = "share/import"
    const val SHARE_ORDER = "share/order"
    const val FAVORITES_IMPORT = "favorites/import"
    const val PANTRY_IMPORT = "pantry/import?uri={uri}"
    const val GROUP_LIST_IMPORT = "group-list/import?uri={uri}"
    const val PRICE_CHECK_NEW = "pricecheck/new"
    const val PRICE_CHECK_EDIT = "pricecheck/{planId}/edit"
    const val MEAL_CAPTURE = "capture/meal?uri={uri}"
    const val TASTE_PROFILE = "taste/profile"
    const val BACKUP = "settings/backup"
    const val BYOK_SETTINGS = "settings/l2"
    const val SETTINGS_NOTIFY = "settings/notify"
    const val SETTINGS_SCHEDULE = "settings/schedule"
    const val SETTINGS_PICKUP_POINTS = "settings/pickup-points"
    const val SETTINGS_KEYWORDS = "settings/keywords"
    const val UPDATE = "settings/update"
    const val GROUP_CAPTURE = "capture/groupbuy?uri={uri}"
    const val MEAL_LEDGER = "meals"

    fun newMerchant(supplyMode: SupplyMode = SupplyMode.DELIVERY): String =
        "merchant/new?supplyMode=${supplyMode.code}"

    fun merchantDetail(merchantId: String): String = "merchant/$merchantId"
    fun merchantEdit(merchantId: String): String = "merchant/$merchantId/edit"
    fun newMealRecord(merchantId: String): String = "meal/new?merchantId=$merchantId"
    fun newUnboundMealRecord(): String = MEAL_NEW_UNBOUND
    fun editMealRecord(recordId: String, merchantId: String?): String =
        if (merchantId.isNullOrBlank()) "meal/$recordId/edit" else "meal/$recordId/edit?merchantId=$merchantId"
    fun newGroupActivity(): String = "groupbuy/new"
    fun groupActivityDetail(activityId: String): String = "groupbuy/$activityId"
    fun editGroupActivity(activityId: String): String = "groupbuy/$activityId/edit"
    fun priceCheckEdit(planId: String): String = "pricecheck/$planId/edit"
    fun mealCapture(uri: String): String = "capture/meal?uri=${Uri.encode(uri)}"

    fun groupCapture(uri: String): String = "capture/groupbuy?uri=${Uri.encode(uri)}"

    fun pantryImport(uri: String): String = "pantry/import?uri=${Uri.encode(uri)}"

    fun groupListImport(uri: String): String = "group-list/import?uri=${Uri.encode(uri)}"
}

// Tests observe the completed DSL before NavGraph indexes destinations by ID.
internal val LocalGraphObserver = staticCompositionLocalOf<((NavGraphBuilder, NavHostController) -> Unit)?> { null }

@Composable
fun CampusEatsApp(
    container: AppContainer,
    homeSlots: HomeScreenSlots? = null,
    merchantRecordsSlot: (@Composable (String) -> Unit)? = null,
    sharedText: String? = null,
    sharedImageUris: List<String> = emptyList(),
    openGroupActivityId: String? = null,
    openPurchaseAdvice: Boolean = false,
) {
    CompositionLocalProvider(LocalCalendarPermission provides container.calendarPermissionPort) {
        CampusEatsContent(container, homeSlots, merchantRecordsSlot, sharedText, sharedImageUris,
            openGroupActivityId, openPurchaseAdvice)
    }
}

@Composable
private fun CampusEatsContent(
    container: AppContainer,
    homeSlots: HomeScreenSlots?,
    merchantRecordsSlot: (@Composable (String) -> Unit)?,
    sharedText: String?,
    sharedImageUris: List<String>,
    openGroupActivityId: String?,
    openPurchaseAdvice: Boolean,
) {
    CampusEatsTheme {
        val navController = rememberNavController()
        val graphObserver = LocalGraphObserver.current
        val snackbarHostState = remember { SnackbarHostState() }
        val scope = rememberCoroutineScope()
        val context = LocalContext.current

        var consumedAlertActivityId by rememberSaveable { mutableStateOf<String?>(null) }
        LaunchedEffect(openGroupActivityId) {
            val target = openGroupActivityId
            if (target != null && target != consumedAlertActivityId) {
                navController.currentBackStackEntryFlow.first()
                consumedAlertActivityId = target
                navController.navigate(AppRoutes.groupActivityDetail(target))
            }
        }

        val mealPrefillState = remember { mutableStateOf<MealRecordDraft?>(null) }

        fun showMessage(message: String) {
            scope.launch {
                snackbarHostState.showSnackbar(message = message, duration = SnackbarDuration.Short)
            }
        }

        val calendar = rememberCalendarCoordinator(container, ::showMessage)

        // 智能捕获协调：分桶预填 / 纠偏条 / 类型选择条 / 面板与相机状态由宿主持有。
        val captureHost = rememberSmartCaptureHost(
            container = container,
            scope = scope,
            onNavigate = { kind, input ->
                when (kind) {
                    CaptureKind.GROUP_BUY ->
                        navController.navigate(AppRoutes.groupCapture(input.imageUri.orEmpty()))
                    CaptureKind.MEAL ->
                        navController.navigate(AppRoutes.mealCapture(input.imageUri.orEmpty()))
                    CaptureKind.ORDER -> navController.navigate(AppRoutes.SHARE_ORDER)
                    CaptureKind.FAVORITES -> navController.navigate(AppRoutes.FAVORITES_IMPORT)
                }
            },
            onShowMessage = ::showMessage,
        )


        val activeMerchants by container.merchantRepository.observeMerchants()
            .collectAsState(initial = emptyList())
        val groups by container.merchantRepository.observeGroups()
            .collectAsState(initial = emptyList())

        val groupBuyActivities by remember {
            container.groupBuyRepository.observeActivities()
        }.collectAsState(initial = emptyList())
        val mealRecords by remember {
            container.mealRecordRepository.observeAllRecords()
        }.collectAsState(initial = emptyList())
        val todayEpochDay = container.clock.today().toEpochDay().toInt()
        val groupBuyOrders by remember {
            container.groupBuyOrderRepository.observeOrders()
        }.collectAsState(initial = emptyList())
        val ordersByActivity = remember(groupBuyOrders) {
            groupBuyOrders
                .groupBy { it.activityId }
                .mapValues { (_, list) ->
                    list.sortedWith(compareBy(nullsLast()) { it.shipDateEpochDay })
                }
        }
        val pendingLeads by remember {
            container.captureLeadRepository.observePendingLeads()
        }.collectAsState(initial = emptyList())
        val unboundDiscardCounts by remember {
            container.preferencesRepository.observeUnboundGroupDiscardCounts()
        }.collectAsState(initial = emptyMap())
        val auditLogs by remember {
            container.captureAuditLogRepository.observeLogs()
        }.collectAsState(initial = emptyList())
        val inboxEntries by remember {
            container.durableInboxConsumerService.observeInbox()
        }.collectAsState(initial = emptyList())
        val aiAuditLogs by remember {
            container.aiEgressAuditRepository.observeLogs()
        }.collectAsState(initial = emptyList())
        val todayUsage by remember {
            container.aiTokenUsageRepository.observeTodayByModule()
        }.collectAsState(initial = emptyMap())
        val monthUsage by remember {
            container.aiTokenUsageRepository.observeMonthByModule()
        }.collectAsState(initial = emptyMap())
        val urgentActivities by remember {
            container.groupBuyRepository.observeUrgentActivities()
        }.collectAsState(initial = emptyList())

        val priceCheckPlans by remember {
            container.priceCheckPlanRepository.observePlans()
        }.collectAsState(initial = emptyList())
        val preferences by remember {
            container.preferencesRepository.observePreferences()
        }.collectAsState(initial = UserPreferences())
        // 升级后种子新增默认词的一次性提示；确认后记录指纹，不再静默写入任何词表。
        var seedHintAcknowledged by remember { mutableStateOf(false) }
        val showNewSeedHint by produceState(
            initialValue = false,
            preferences.globalKeywords,
            seedHintAcknowledged,
        ) {
            value = !seedHintAcknowledged &&
                runCatching { container.preferencesRepository.shouldShowNewDefaultKeywordHint() }
                    .getOrDefault(false)
        }
        val notificationHealth by remember {
            container.preferencesRepository.observeNotificationHealth()
        }.collectAsState(initial = NotificationHealthStatus.EMPTY)
        val visionDecision by produceState<VisionDecision?>(initialValue = null, preferences.visionMode) {
            value = runCatching { container.visionEnvironmentResolver.current() }
                .map { VisionRecognitionPolicy.decide(it.mode, it.configured, it.support, it.isOnline) }
                .getOrNull()
        }
        val watchSources by remember {
            container.watchSourceRepository.observeAll()
        }.collectAsState(initial = emptyList())
        val aiCredentialsConfigured = preferences.l2BaseUrl.isNotBlank() &&
            preferences.l2ModelName.isNotBlank() &&
            !container.l2SecretStore.read().isNullOrBlank()
        val upgrades = rememberSourceUpgrades(
            container, watchSources, groupBuyActivities, aiCredentialsConfigured, ::showMessage,
        )
        val deleteActivity = activityDeletionHandler(
            container, snackbarHostState, upgrades.hints, upgrades.upgrade, upgrades.dismiss,
        )
        val pickupPoints by remember {
            container.pickupPointRepository.observeAll()
        }.collectAsState(initial = emptyList())

        fun supportedPickupPoints(merchantId: String?): List<PickupPoint> =
            supportedPickupPointsFor(
                watchSources, pickupPoints, merchantId,
                merchant = activeMerchants.firstOrNull { it.merchant.id == merchantId }?.merchant,
            )

        // 定位活动归属的发团来源：多来源商家按关联入口名 / 活动摘要匹配，定位不到就当作没有记忆。
        fun pickupMemory(activity: GroupBuyActivity): ActivityPickupMemory? {
            val channels = activeMerchants.firstOrNull { it.merchant.id == activity.merchantId }
                ?.channels.orEmpty()
            val entry = activity.resolveChannelEntry(channels)
            return activityPickupMemory(
                watchSources = watchSources,
                merchantId = activity.merchantId,
                channelTexts = entry?.let { listOf(it.label, it.rawTarget) }.orEmpty(),
                summary = activity.summary,
            )
        }

        fun rememberedPickupPointId(merchantId: String?): String? =
            watchSources.filter { it.merchantId == merchantId }.singleOrNull()?.lastPickupPointId
                ?: groupBuyActivities.asSequence()
                    .filter { it.merchantId == merchantId && it.actualPickupPointId != null }
                    .maxByOrNull { it.updatedAtEpochMillis }?.actualPickupPointId

        suspend fun addPickupFavorite(name: String): PickupPoint? =
            runCatching {
                container.pickupPointRepository.addFavoritePoint(name.trim(), emptyList())
            }.getOrNull()
        var quickImportText by rememberSaveable { mutableStateOf<String?>(null) }
        var showQuickImportDialog by rememberSaveable { mutableStateOf(false) }
        // 粘贴弹窗的先验：今日 Tab 快捷入库默认「店铺收藏」，顶栏全局「+」粘贴为无先验。
        var quickImportHint by rememberSaveable { mutableStateOf(ContextHint.FAVORITES) }
        var mealMerchantPickerVisible by rememberSaveable { mutableStateOf(false) }
        var batteryOptimizationIgnored by remember {
            mutableStateOf(container.batteryOptimizationPort.isIgnoringBatteryOptimizations())
        }
        val refreshBatteryState = {
            batteryOptimizationIgnored = container.batteryOptimizationPort.isIgnoringBatteryOptimizations()
        }
        val keepAlivePending = !batteryOptimizationIgnored
        val sharedCandidates = remember(sharedText, quickImportText) {
            (quickImportText ?: sharedText)?.let { ShareTextParser.parse(it) } ?: emptyList()
        }
        val chainLauncher = remember {
            PriceCheckChainLauncher(container.channelLauncher)
        }

        var eatFilters by remember { mutableStateOf(RecommendationFilters()) }
        val recommendations by remember(eatFilters) {
            container.recommendationService.observeRecommendations(eatFilters)
        }.collectAsState(initial = emptyList())

        val dailyHost = rememberDailyRecommendationHost(container)

        var showPoolRules by rememberSaveable { mutableStateOf(false) }

        fun updatePoolPolicy(policy: com.campuseats.storage.RecommendationPoolPolicy) {
            scope.launch {
                container.preferencesRepository.updatePoolPolicy(policy)
                // 规则变更后立即失效缓存并重算推荐候选。
                dailyHost.markDirty()
                dailyHost.coordinator.load(forceRefresh = true)
            }
        }

        val guide = rememberChannelGuideCoordinator(
            launcher = container.channelLauncher,
            preferences = container.preferencesRepository,
            scope = scope,
            onMessage = { showMessage(it) },
        )

        val purchaseHost = rememberPurchaseAdviceHost(
            container = container,
            onOpenByokSettings = { navController.navigate(AppRoutes.BYOK_SETTINGS) },
            onNavigateToMerchant = { id -> navController.navigate(AppRoutes.merchantDetail(id)) },
            onLaunchPreferred = { profile -> guide.launchPreferred(profile, skipGuide = preferences.copyGuideDirectJump) },
        )
        LaunchedEffect(openPurchaseAdvice) {
            if (openPurchaseAdvice) purchaseHost.open()
        }

        val watchSourceBinding = rememberWatchSourceBindingCoordinator(
            repository = container.watchSourceRepository,
            scope = scope,
            onMessage = { showMessage(it) },
        )

        val provincePicker = rememberProvincePickerController(
            locator = container.provinceLocatorPort,
            preferences = container.preferencesRepository,
            scope = scope,
            onMessage = { showMessage(it) },
        )

        val pantryTracked = rememberPantryTrackedHost(
            container = container,
            merchants = activeMerchants,
            guide = guide,
            copyGuideDirectJump = preferences.copyGuideDirectJump,
            onMessage = { showMessage(it) },
            onPrefillMeal = { mealPrefillState.value = it },
            onNavigateToMealRecord = { navController.navigate(AppRoutes.newMealRecord(it)) },
            onNavigateToMerchantDetail = { navController.navigate(AppRoutes.merchantDetail(it)) },
        )

        val provincePermissionLauncher = rememberLauncherForActivityResult(
            ActivityResultContracts.RequestPermission()
        ) { granted ->
            if (granted) {
                provincePicker.locate()
            } else {
                provincePicker.onPermissionDenied()
            }
        }

        fun launchPlanChain(plan: PriceCheckPlan, merchants: List<MerchantProfile>) {
            val targets = merchants.filter { plan.includes(it) }
            if (targets.isEmpty()) {
                showMessage("这个计划还没有可查价的商家")
                return
            }
            scope.launch {
                val outcomes = chainLauncher.launchChain(
                    targets,
                    skipGuide = preferences.copyGuideDirectJump,
                )
                outcomes.firstOrNull { it.status == ChannelLaunchStatus.AWAITING_CONFIRMATION }
                    ?.let { guide.presentOutcome(it) }
                showMessage("已按顺序拉起 ${targets.size} 家商家")
            }
        }

        // 历史回看用名称索引：包含已归档商家，避免历史活动 / 订单 / 用餐记录显示「商家已删除」。
        val merchantNames by remember {
            container.merchantRepository.observeMerchantNameIndex()
        }.collectAsState(initial = emptyMap())

        // 首页「现在可订」：按当前可订状态汇总校园团餐，支持当天晚餐与次日午餐同时出现。
        val stageTime = rememberActivityStageTime(groupBuyActivities, container.clock)
        val homeBookableActivities = remember(groupBuyActivities, stageTime) {
            val zoneId = container.clock.zoneId()
            groupBuyActivities.filter { activity ->
                HomeGroupSummary.isHomeBookable(activity, stageTime, zoneId)
            }
        }

        // 首页「待核实开团」兜底：近 24 小时新落库的待核实活动；超过 24 小时或已关闭自动退出。
        val homePendingVerificationActivities = remember(groupBuyActivities) {
            val now = container.clock.nowEpochMillis()
            groupBuyActivities.filter { HomeGroupSummary.isHomePendingVerification(it, now) }
        }

        // 首页「待取餐」：校园团餐已跟团未结束直接展示，历史 / 线上团购订单按活动去重兼容回显。
        val pendingPickupEntries = remember(groupBuyActivities, groupBuyOrders, merchantNames, pickupPoints) {
            HomeGroupSummary.pendingPickupEntries(
                activities = groupBuyActivities,
                orders = groupBuyOrders,
                merchantNames = merchantNames,
                pickupPoints = pickupPoints,
            )
        }

        // 统一「面板内极简新建商家」：创建成功返回新 id，供选择器自动选中回填。
        // 误建的撤回不阻塞表单流程：只挂一条带「撤回」动作的 Snackbar，点动作即归档该商家。
        val quickCreateMerchant: suspend (String, SupplyMode) -> String? = { name, mode ->
            runCatching { container.merchantRepository.createQuickMerchant(name, mode) }
                .onSuccess { created ->
                    scope.launch {
                        snackbarHostState.showQuickCreateRetraction(created) { merchantId ->
                            scope.launch {
                                runCatching { container.merchantRepository.setArchived(merchantId, true) }
                                    .onSuccess {
                                        dailyHost.markDirty()
                                        showMessage("已撤回新建商家")
                                    }
                                    .onFailure { showMessage(it.message ?: "撤回新建商家失败") }
                            }
                        }
                    }
                }
                .onFailure { showMessage(it.message ?: "新建商家失败") }
                .getOrNull()?.merchant?.id
        }
        // 归档 / 恢复只改可见性标记：历史开团活动、跟团订单、用餐记录与囤货条目保持原商家归属。
        val archiveMerchant: (String, Boolean) -> Unit = { merchantId, archived ->
            scope.launch {
                runCatching { container.merchantRepository.setArchived(merchantId, archived) }
                    .onSuccess {
                        dailyHost.markDirty()
                        showMessage(if (archived) "已归档该商家" else "已恢复该商家")
                    }
                    .onFailure { showMessage(it.message ?: "更新商家归档状态失败") }
            }
        }
        val restoreArchivedMerchant: (String) -> Unit = { merchantId -> archiveMerchant(merchantId, false) }
        val recentMerchantIds = remember(groupBuyActivities) {
            groupBuyActivities
                .sortedByDescending { it.updatedAtEpochMillis }
                .map { it.merchantId }
                .distinct()
        }
        val existingActivityTags = remember(groupBuyActivities) {
            groupBuyActivities.flatMap { it.tags }.distinct()
        }

        // 系统分享文本：无先验，直接交智能捕获路由判别意图。
        LaunchedEffect(sharedText) {
            if (!sharedText.isNullOrBlank()) {
                captureHost.runCaptureText(sharedText, ContextHint.NONE)
            }
        }
        val incomingSharedUris = remember(sharedImageUris) {
            sharedImageUris.filter { it.isNotBlank() }.distinct()
        }
        // 系统分享图片：无先验，直接交智能捕获路由判别意图；不再弹 4 选 1 前置弹窗。
        LaunchedEffect(incomingSharedUris) {
            if (incomingSharedUris.isNotEmpty()) {
                captureHost.runCaptureImages(incomingSharedUris, ContextHint.NONE)
            }
        }

        AppUpdateLaunchEffect(container.appUpdateService)

        val imagePicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
            if (uri != null) {
                // 今日 Tab 快捷识图：先验「用餐记录」，底层统一走智能捕获路由。
                captureHost.runCaptureImage(uri.toString(), ContextHint.MEAL)
            }
        }

        val groupImagePicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
            if (uri != null) {
                // 开团 Tab 快捷识图：先验「开团活动」，底层统一走智能捕获路由。
                captureHost.runCaptureImage(uri.toString(), ContextHint.GROUP_BUY)
            }
        }

        val groupListImportPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
            if (uri != null) {
                navController.navigate(AppRoutes.groupListImport(uri.toString()))
            }
        }

        // 冷启动导群向导：候选合并 / 勾选归属 / 批量建源确认状态由宿主持有。
        val wizardHost = rememberNotificationSourceWizardHost(
            container = container,
            scope = scope,
            activeMerchants = activeMerchants,
            auditLogs = auditLogs,
            watchSources = watchSources,
            preferences = preferences,
            onQuickCreateMerchant = quickCreateMerchant,
            onOpenScreenshotImport = {
                groupListImportPicker.launch(
                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
                )
            },
            onShowMessage = ::showMessage,
        )

        var favoritesImportUris by remember { mutableStateOf<List<String>>(emptyList()) }
        val favoritesImportPicker = rememberLauncherForActivityResult(
            ActivityResultContracts.PickMultipleVisualMedia(9)
        ) { uris ->
            if (uris.isNotEmpty()) {
                favoritesImportUris = uris.map { it.toString() }
                // 商家 Tab 收藏清单导入：先验「店铺收藏」，底层统一走智能捕获路由。
                captureHost.runCaptureImages(favoritesImportUris, ContextHint.FAVORITES)
            }
        }


        // L2 手动辅助解析状态：未触发时零外网请求；草稿只回填确认表单，不静默写库。
        val mealAssistState = remember { mutableStateOf<MealL2AssistUi>(MealL2AssistUi.Idle) }
        var leadL2Outcomes by remember { mutableStateOf<Map<String, L2AssistOutcome>>(emptyMap()) }
        var leadL2Errors by remember { mutableStateOf<Map<String, String>>(emptyMap()) }
        var leadL2NeedsConfig by remember { mutableStateOf<Set<String>>(emptySet()) }

        fun requestLeadL2(lead: CaptureLead) {
            val rawText = lead.rawText
            if (rawText.isNullOrBlank()) return
            scope.launch {
                val config = container.l2AssistedParseService.currentConfig()
                if (!config.isConfigured) {
                    leadL2NeedsConfig = leadL2NeedsConfig + lead.id
                    showMessage("尚未配置 AI 辅助解析端点，请先前往设置")
                    return@launch
                }
                val result = container.l2AssistedParseService.assist(rawText)
                result.onSuccess { outcome ->
                    leadL2Outcomes = leadL2Outcomes + (lead.id to outcome)
                    leadL2Errors = leadL2Errors - lead.id
                    leadL2NeedsConfig = leadL2NeedsConfig - lead.id
                }.onFailure {
                    leadL2Errors = leadL2Errors + (lead.id to (it.message ?: "AI 辅助解析失败"))
                }
            }
        }


        // 捕获日志的 leadId → 来源名（群 / 客服 / 小程序），供线索卡片一键屏蔽来源。
        val leadSourceNames = remember(auditLogs) {
            auditLogs
                .sortedBy { it.createdAtEpochMillis }
                .mapNotNull { log ->
                    val source = log.title?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
                    log.leadId?.let { it to source }
                }
                .toMap()
        }

        val keepAliveHintSlot: (@Composable () -> Unit)? = if (!keepAlivePending) {
            null
        } else {
            {
                KeepAliveHintBar(
                    onOpenSettings = {
                        refreshBatteryState()
                        navController.navigate(AppRoutes.SETTINGS_NOTIFY)
                    },
                )
            }
        }

        // 紧急截单条只在真有临期开团活动时占位，避免首页首屏留出空白条目。
        val urgentBannerSlot: (@Composable () -> Unit)? = if (urgentActivities.isEmpty()) {
            null
        } else {
            {
                UrgentGroupMealBanner(
                    activities = urgentActivities,
                    merchantNames = merchantNames,
                    zoneId = container.clock.zoneId(),
                    nowEpochMillis = container.clock.nowEpochMillis(),
                    onClick = { activity ->
                        val profile = activeMerchants.firstOrNull { it.merchant.id == activity.merchantId }
                        if (profile != null) {
                            guide.launchPreferred(profile, skipGuide = preferences.copyGuideDirectJump)
                        } else {
                            showMessage("该商家已不存在")
                        }
                    },
                )
            }
        }

        val defaultSlots = HomeScreenSlots(
            keepAliveHint = keepAliveHintSlot,
            updateBanner = {
                HomeUpdateBanner(
                    service = container.appUpdateService,
                    onOpenUpdate = { navController.navigate(AppRoutes.UPDATE) },
                )
            },
            profileUpdateEntry = {
                ProfileUpdateEntry(
                    service = container.appUpdateService,
                    onOpenUpdate = { navController.navigate(AppRoutes.UPDATE) },
                )
            },
            tasteProfileEntry = {
                TasteProfileEntryCard(
                    repository = container.tasteProfileRepository,
                    service = container.tasteProfileService,
                    onClick = { navController.navigate(AppRoutes.TASTE_PROFILE) },
                )
            },
            eatQuickCapture = {
                EatQuickCaptureBar(
                    onPickImage = {
                        imagePicker.launch(
                            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                        )
                    },
                    onQuickImport = {
                        quickImportHint = ContextHint.FAVORITES
                        showQuickImportDialog = true
                    },
                )
            },
            urgentBanner = urgentBannerSlot,
            priceCheckSection = {
                PriceCheckSection(
                    plans = priceCheckPlans,
                    zoneId = container.clock.zoneId(),
                    nowEpochMillis = container.clock.nowEpochMillis(),
                    onLaunchPlan = { plan -> launchPlanChain(plan, activeMerchants) },
                    onOpenCoupon = { plan ->
                        val url = plan.couponUrl
                        if (url.isNullOrBlank()) {
                            showMessage("这个计划还没配置神券入口")
                        } else {
                            showMessage(container.channelLauncher.launchNoteUrl(url).message)
                        }
                    },
                )
            },
            eatDecisionContent = { merchants ->
                WhatToEatSection(
                    recommendations = recommendations,
                    groups = groups,
                    filters = eatFilters,
                    merchants = merchants,
                    onFiltersChange = { eatFilters = it },
                    onLaunch = { profile -> guide.launchPreferred(profile, skipGuide = preferences.copyGuideDirectJump) },
                    onOpenMerchant = { id -> navController.navigate(AppRoutes.merchantDetail(id)) },
                    onAddMerchant = { navController.navigate(AppRoutes.newMerchant(SupplyMode.DELIVERY)) },
                    onOpenMerchantList = { navController.navigate(AppRoutes.MERCHANTS) },
                    dailySection = {
                        DailyRecommendationSection(
                            coordinator = dailyHost.coordinator,
                            activeStatuses = dailyHost.activeStatuses,
                            onOpenProfile = { navController.navigate(AppRoutes.TASTE_PROFILE) },
                            onMerchantClick = { profile ->
                                navController.navigate(AppRoutes.merchantDetail(profile.merchant.id))
                            },
                            zoneId = container.clock.zoneId(),
                        )
                    },
                    rulesAction = {
                        TextButton(
                            onClick = { showPoolRules = true },
                            modifier = Modifier.testTag("pool_rules_entry"),
                        ) {
                            Text("规则")
                        }
                    },
                )
            },
            groupQuickCapture = {
                GroupQuickCaptureBar(
                    onCreateActivity = { navController.navigate(AppRoutes.newGroupActivity()) },
                    leadCount = pendingLeads.size,
                    onPickScreenshot = {
                        groupImagePicker.launch(
                            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                        )
                    },
                )
            },
            groupActivityContent = { merchants, initialSegment, initialMode ->
                GroupBuysAndLeadsSection(
                    activities = groupBuyActivities,
                    leads = pendingLeads,
                    merchants = merchants,
                    onQuickCreateMerchant = quickCreateMerchant,
                    recentMerchantIds = recentMerchantIds,
                    zoneId = container.clock.zoneId(),
                    nowEpochMillis = stageTime,
                    initialSegment = initialSegment,
                    initialMode = initialMode,
                    onConvertLead = { lead, merchantIdOverride, selections, summary, bindAsSource, rememberAlias ->
                        scope.launch {
                            runCatching {
                                val targetId = merchantIdOverride ?: lead.merchantId
                                    ?: error("请先为这条线索指定商家")
                                // 别名只在用户显式勾选后写入；绑定来源不会自动覆盖既有别名。
                                if (rememberAlias) {
                                    lead.candidateMerchantName?.let {
                                        container.groupBuyCaptureService.rememberAlias(targetId, it)
                                    }
                                }
                                // 单条转换不能丢掉 AI 识别结果：未勾选题次时，回退采用 AI 草稿场次。
                                val l2Draft = leadL2Outcomes[lead.id]?.draft
                                val effectiveSelections = selections.ifEmpty {
                                    l2Draft?.slots?.map {
                                        LeadSlotSelection(it.toLeadSlot(), timeSource = TimeSource.AI)
                                    } ?: emptyList()
                                }
                                val createdActivities = if (effectiveSelections.isEmpty()) {
                                    listOf(container.captureLeadRepository.convertSingle(lead.id, targetId))
                                } else {
                                    container.captureLeadRepository.convert(lead.id, targetId, effectiveSelections, summary)
                                }
                                // 仓储会把补全后的时间锁定为 MANUAL，按勾选场次保留补全前的来源。
                                if (bindAsSource) {
                                    val sourceName = leadSourceNames[lead.id]?.takeIf { it.isNotBlank() }
                                    if (!sourceName.isNullOrBlank()) {
                                        container.watchSourceRepository.save(
                                            merchantId = targetId,
                                            sourceName = sourceName,
                                            sourceType = WatchSourceType.GROUP_CHAT,
                                        )
                                    }
                                }
                                // 学习是旁路：放在绑定来源之后，避免慢请求拖住配置生效。
                                recordLeadConversionLearning(container, lead, createdActivities, effectiveSelections)
                            }
                                .onSuccess {
                                    container.groupBuyReminderScheduler.rescheduleAll()
                                    showMessage("已生成开团活动")
                                }
                                .onFailure { showMessage(it.message ?: "转化失败") }
                        }
                    },
                    onConfirmStopClosure = { lead, activity ->
                        scope.launch {
                            runCatching {
                                container.captureLeadRepository.confirmStopClosure(lead.id, activity.id)
                            }.onSuccess { closed ->
                                if (closed != null) {
                                    container.groupBuyReminderScheduler.onActivityDismissed(activity.id)
                                    showMessage("已停接所选场次")
                                } else {
                                    showMessage("所选场次不可停接")
                                }
                            }.onFailure { showMessage(it.message ?: "停接失败") }
                        }
                    },
                    onDiscardLead = { lead ->
                        scope.launch {
                            container.captureLeadRepository.discard(lead.id)
                            leadSourceNames[lead.id]?.takeIf { it.isNotBlank() }?.let { source ->
                                container.preferencesRepository.recordUnboundGroupDiscard(source)
                            }
                            showMessage("已丢弃该线索")
                        }
                    },
                    onOpenActivity = { activity ->
                        navController.navigate(AppRoutes.groupActivityDetail(activity.id))
                    },
                    onCreateActivity = { navController.navigate(AppRoutes.newGroupActivity()) },
                    onSetDisposition = { activity, disposition ->
                        scope.launch {
                            container.groupBuyRepository.setDisposition(activity.id, disposition)
                            container.groupBuyReminderScheduler.onActivitySaved(activity.id)
                            showMessage("已切换为「${disposition.displayName}」")
                        }
                    },
                    onConfirmReceipt = { activity ->
                        scope.launch {
                            runCatching {
                                container.groupBuyRepository.confirmReceipt(activity.id)
                            }.onSuccess {
                                container.groupBuyReminderScheduler.onActivityDismissed(activity.id)
                                showMessage("已记录收货，本场结束")
                            }.onFailure { showMessage(it.message ?: "收货记录失败") }
                        }
                    },
                    onDeleteActivity = { activity ->
                        scope.launch { deleteActivity(activity) {} }
                    },
                    onFollow = { activity, followed ->
                        scope.launch {
                            container.groupBuyRepository.setFollowed(activity.id, followed)
                            container.groupBuyReminderScheduler.onActivitySaved(activity.id)
                            showMessage(if (followed) "已关注预告" else "已取消关注")
                        }
                    },
                    onSetReminder = { activity, leadMinutes, reminderAt ->
                        scope.launch {
                            container.groupBuyRepository.setReminder(activity.id, leadMinutes, reminderAt)
                            container.groupBuyReminderScheduler.onActivitySaved(activity.id)
                        }
                    },
                    onLaunchChannel = { activity ->
                        val profile = merchants.firstOrNull { it.merchant.id == activity.merchantId }
                        val entry = activity.resolveChannelEntry(profile?.channels.orEmpty())
                        if (entry != null) {
                            guide.launchChannel(
                                entry,
                                profile?.merchant?.name,
                                skipGuide = preferences.copyGuideDirectJump,
                            )
                        } else if (profile == null) {
                            showMessage("该商家已不存在")
                        }
                    },
                    defaultLeadMinutes = preferences.defaultReminderLeadMinutes,
                    calendarSyncEnabled = preferences.calendarSyncEnabled,
                    onChangeDefaultLeadMinutes = { minutes ->
                        scope.launch {
                            container.preferencesRepository.updateDefaultReminderLeadMinutes(minutes)
                        }
                    },
                    onToggleCalendarSync = calendar::toggle,
                    onAssistLead = { lead -> requestLeadL2(lead) },
                    leadL2Outcomes = leadL2Outcomes,
                    leadL2Errors = leadL2Errors,
                    leadL2NeedsConfig = leadL2NeedsConfig,
                    onOpenByokSettings = { navController.navigate(AppRoutes.BYOK_SETTINGS) },
                    leadSourceNames = leadSourceNames,
                    sourceNamesByMerchant = watchSources.groupBy { it.merchantId }
                        .mapValues { entry -> entry.value.map { it.sourceName } },
                    onIgnoreSource = { source ->
                        scope.launch {
                            container.preferencesRepository.addIgnoredSource(source)
                            showMessage("已忽略「$source」，后续不再捕获")
                        }
                    },
                    discardCountsBySource = unboundDiscardCounts,
                    onMuteGroup = { source ->
                        scope.launch {
                            container.preferencesRepository.addMutedUnboundGroup(source)
                            pendingLeads.filter {
                                leadSourceNames[it.id]?.let { name ->
                                    com.campuseats.storage.BoundSourceMatcher.normalizeName(name)
                                } == com.campuseats.storage.BoundSourceMatcher.normalizeName(source)
                            }.forEach { container.captureLeadRepository.discard(it.id) }
                            showMessage("已屏蔽「$source」，后续不再捕获")
                        }
                    },
                    onOpenKeywordLexicon = { navController.navigate(AppRoutes.SETTINGS_KEYWORDS) },
                    ordersByActivity = ordersByActivity,
                    defaultDestinationProvince = preferences.defaultProvince,
                    orderPhotoPort = container.mealPhotoPort,
                    orderRecognition = container.orderRecognitionService,
                    orderAiConfigured = preferences.l2BaseUrl.isNotBlank() &&
                        preferences.l2ModelName.isNotBlank() &&
                        container.l2SecretStore.read() != null,
                    visionDecision = visionDecision,
                    onOpenAiSettings = { navController.navigate(AppRoutes.BYOK_SETTINGS) },
                    onSaveOrder = { draft ->
                        val activity = groupBuyActivities.firstOrNull { it.id == draft.activityId }
                        calendar.saveOrder(draft, activity?.merchantId?.let { merchantNames[it] } ?: "商家")
                    },
                    onSaveQuickOrder = { draft, merchantId ->
                        calendar.saveOrder(draft, merchantNames[merchantId] ?: "商家", merchantId)
                    },
                    onDeleteOrder = { order ->
                        scope.launch {
                            runCatching { container.groupBuyOrderFulfillmentService.delete(order) }
                                .onSuccess { showMessage("已删除跟团订单") }
                                .onFailure { showMessage(it.message ?: "删除跟团订单失败") }
                        }
                    },
                    onCheckInOrder = { activity, order, name, price ->
                        mealPrefillState.value = MealRecordDraft(
                            merchantId = activity.merchantId,
                            itemNames = listOf(name),
                            paidPriceCents = price,
                        )
                        navController.navigate(AppRoutes.newMealRecord(activity.merchantId))
                    },
                    todayEpochDay = todayEpochDay,
                    importedOrderIds = pantryTracked.importedOrderIds,
                    onImportOrder = { _, order, drafts ->
                        scope.launch {
                            runCatching { container.pantryRepository.importOrderItems(order.id, drafts) }
                                .onSuccess { showMessage("已入库 ${it.size} 条囤货条目") }
                                .onFailure { showMessage(it.message ?: "入库失败") }
                        }
                    },
                    pickupPointsForMerchant = { pickupPoints },
                    rememberedPickupPointIdForMerchant = { mid -> rememberedPickupPointId(mid) },
                    rememberedPickupPointIdForActivity = { act -> pickupMemory(act)?.lastPickupPointId },
                    onJoinCampus = { activity, merchantId, point, note ->
                        scope.launch {
                            runCatching {
                                if (activity == null) {
                                    container.groupBuyRepository.quickJoinCampusActivity(merchantId, point, note)
                                } else {
                                    container.groupBuyRepository.joinCampusActivity(
                                        activity.id, point, note, pickupMemory(activity)?.sourceId,
                                    )
                                }
                            }.onSuccess { showMessage("已跟团") }
                                .onFailure { showMessage(it.message ?: "跟团失败") }
                        }
                    },
                    pickupPointName = { id -> pickupPoints.find { it.id == id }?.name },
                    upgradeHintForActivity = { activity ->
                        IrregularSourceUpgradeEvaluator.hintForMerchant(upgrades.hints, activity.merchantId)
                    },
                    onUpgradeSourceToAiHosted = upgrades.upgrade,
                    onDismissUpgradeHint = upgrades.dismiss,
                )
            },
            pantryBody = { bodyModifier, contentPadding ->
                PantryTabContent(
                    onOpenActivity = { id -> navController.navigate(AppRoutes.groupActivityDetail(id)) },
                    stock = pantryTracked.stock,
                    depleted = pantryTracked.depleted,
                    merchants = activeMerchants,
                    replenishment = pantryTracked.replenishment,
                    todayEpochDay = todayEpochDay,
                    contentPadding = contentPadding,
                    modifier = bodyModifier,
                    onConsume = pantryTracked::consumePantry,
                    onUndo = pantryTracked::undoPantry,
                    onSaveDraft = pantryTracked::savePantryDraft,
                    onOpenMerchant = { id -> navController.navigate(AppRoutes.merchantDetail(id)) },
                    onLogMeal = pantryTracked::logPantryMeal,
                    onLaunchReplenishment = pantryTracked::launchReplenishment,
                    onStapleFromPantry = pantryTracked::staplePantryAsStaple,
                    spaceSnapshot = pantryTracked.spaceSnapshot,
                    onSetSpaceStatus = pantryTracked::setSpaceStatus,
                    onSetSpaceCap = pantryTracked::setSpaceCap,
                    onSetSpaceNote = pantryTracked::setSpaceNote,
                    onQuickCreateMerchant = quickCreateMerchant,
                    recognition = container.orderRecognitionService,
                    photoPort = container.mealPhotoPort,
                    visionDecision = visionDecision,
                    onOpenAiSettings = { navController.navigate(AppRoutes.BYOK_SETTINGS) },
                    onImportPantryItems = { drafts ->
                        scope.launch {
                            runCatching { container.pantryRepository.importPantryItems(drafts) }
                                .onSuccess { showMessage("已入库 ${it.size} 条囤货条目") }
                                .onFailure { showMessage(it.message ?: "入库失败") }
                        }
                    },
                )
            },
            pantryPurchaseEntry = {
                PurchaseAdviceEntryCard(onClick = { purchaseHost.open() })
            },
            groupPurchaseGuide = {
                if (purchaseHost.pendingOnlineActivities.isNotEmpty()) {
                    PurchaseAdviceGuideBar(onClick = { purchaseHost.open() })
                }
            },
            merchantManagementBody = {
                MerchantManagementTab(
                    container = container,
                    groups = groups,
                    onOpenDetail = { id -> navController.navigate(AppRoutes.merchantDetail(id)) },
                    onLaunchPreferred = { profile -> guide.launchPreferred(profile, skipGuide = preferences.copyGuideDirectJump) },
                    onEditMerchant = { id -> navController.navigate(AppRoutes.merchantEdit(id)) },
                    onCreateMerchant = { navController.navigate(AppRoutes.newMerchant(SupplyMode.DELIVERY)) },
                    onCreateGroup = { groupName ->
                        scope.launch {
                            runCatching { container.merchantRepository.createGroup(groupName) }
                                .onFailure { showMessage(it.message ?: "创建分组失败") }
                        }
                    },
                    onDeleteGroup = { groupId ->
                        scope.launch { container.merchantRepository.deleteGroup(groupId) }
                    },
                    onRestoreMerchant = restoreArchivedMerchant,
                    onImportFavorites = {
                        favoritesImportPicker.launch(
                            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                        )
                    },
                    onImportGroupList = {
                        groupListImportPicker.launch(
                            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                        )
                    },
                )
            },
        )

        if (showQuickImportDialog) {
            QuickImportDialog(
                onDismiss = { showQuickImportDialog = false },
                onParse = { text ->
                    showQuickImportDialog = false
                    // 粘贴文本先验由入口决定（今日快捷入库 = 店铺收藏；全局 + = 无先验）。
                    captureHost.runCaptureText(text, quickImportHint)
                },
                onCreateManually = {
                    showQuickImportDialog = false
                    navController.navigate(AppRoutes.newMerchant(SupplyMode.DELIVERY))
                },
            )
        }

        // 顶栏全局「+」面板：选图 / 拍照 / 粘贴群文本。
        if (captureHost.smartCaptureSheetOpen) {
            SmartCaptureSheet(
                onPickImage = {
                    captureHost.closeSheet()
                    imagePicker.launch(
                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                    )
                },
                onCaptureCamera = {
                    captureHost.closeSheet()
                    captureHost.launchCameraCapture()
                },
                onPasteText = {
                    captureHost.closeSheet()
                    quickImportHint = ContextHint.NONE
                    showQuickImportDialog = true
                },
                onDismiss = captureHost::closeSheet,
            )
        }

        if (provincePicker.dialogOpen) {
            ProvinceDialog(
                selected = provincePicker.draft,
                locating = provincePicker.locating,
                locateMessage = provincePicker.message,
                onSelectedChange = provincePicker::select,
                onLocate = {
                    if (ContextCompat.checkSelfPermission(
                            context,
                            Manifest.permission.ACCESS_COARSE_LOCATION,
                        ) == PackageManager.PERMISSION_GRANTED
                    ) {
                        provincePicker.locate()
                    } else {
                        provincePermissionLauncher.launch(Manifest.permission.ACCESS_COARSE_LOCATION)
                    }
                },
                onDismiss = provincePicker::dismiss,
                onSave = { provincePicker.save() },
            )
        }

        guide.Dialog()

        if (purchaseHost.dialogOpen) {
            PurchaseAdviceSheet(
                host = purchaseHost,
                onOpenActivity = { id ->
                    purchaseHost.dismiss()
                    navController.navigate(AppRoutes.groupActivityDetail(id))
                },
                onDismiss = { purchaseHost.dismiss() },
            )
        }

        NotificationSourceWizardHost(wizardHost)

        if (showPoolRules) {
            RecommendationPoolRulesSheet(
                policy = preferences.poolPolicy,
                onUpdate = ::updatePoolPolicy,
                onDismiss = { showPoolRules = false },
            )
        }

        fun openMealPicker() {
            mealMerchantPickerVisible = true
        }

        fun acknowledgeSeedHint() {
            seedHintAcknowledged = true
        }

        fun NavGraphBuilder.registerDestinations() {
            composable(AppRoutes.HOME) {
                HomeScreen(
                    merchants = activeMerchants,
                    slots = homeSlots ?: defaultSlots,
                    onOpenMerchants = { navController.navigate(AppRoutes.MERCHANTS) },
                    onCreateMerchant = { mode -> navController.navigate(AppRoutes.newMerchant(mode)) },
                    onOpenMerchantDetail = { id -> navController.navigate(AppRoutes.merchantDetail(id)) },
                    onLaunchPreferred = { profile -> guide.launchPreferred(profile, skipGuide = preferences.copyGuideDirectJump) },
                    onEditMerchant = { id -> navController.navigate(AppRoutes.merchantEdit(id)) },
                    onOpenBackup = { navController.navigate(AppRoutes.BACKUP) },
                    onOpenByokSettings = { navController.navigate(AppRoutes.BYOK_SETTINGS) },
                    onOpenNotifySettings = { navController.navigate(AppRoutes.SETTINGS_NOTIFY) },
                    onOpenPickupPoints = { navController.navigate(AppRoutes.SETTINGS_PICKUP_POINTS) },
                    onOpenScheduleReminder = { navController.navigate(AppRoutes.SETTINGS_SCHEDULE) },
                    keepAlivePending = keepAlivePending,
                    defaultProvince = preferences.defaultProvince,
                    copyGuideDirectJump = preferences.copyGuideDirectJump,
                    onToggleCopyGuideDirectJump = { enabled ->
                        scope.launch { container.preferencesRepository.setCopyGuideDirectJump(enabled) }
                    },
                    onResetCopyGuideDirectJump = {
                        scope.launch { container.preferencesRepository.setCopyGuideDirectJump(false) }
                    },
                    onOpenProvince = {
                        provincePicker.open(preferences.defaultProvince)
                    },
                    onOpenMealLedger = { navController.navigate(AppRoutes.MEAL_LEDGER) },
                    onOpenSmartCapture = captureHost::openSheet,
                    onOpenPoolRules = { showPoolRules = true },
                    pantryUrgent = pantryTracked.urgent,
                    pantryStock = pantryTracked.stock,
                    pantryMerchantNames = activeMerchants.associate { it.merchant.id to it.merchant.name },
                    todayEpochDay = todayEpochDay,
                    zoneId = container.clock.zoneId(),
                    bookableActivities = homeBookableActivities,
                    pendingVerificationActivities = homePendingVerificationActivities,
                    pendingPickupEntries = pendingPickupEntries,
                    homeMerchantNames = merchantNames,
                    onOpenGroupActivity = { activity ->
                        navController.navigate(AppRoutes.groupActivityDetail(activity.id))
                    },
                    onCompleteCampusActivity = { activityId ->
                        scope.launch {
                            runCatching { container.groupBuyRepository.completeCampusActivity(activityId) }
                                .onSuccess {
                                    container.groupBuyReminderScheduler.onActivityDismissed(activityId)
                                    showMessage("已取餐，本场结束")
                                }
                                .onFailure { showMessage(it.message ?: "结束失败") }
                        }
                    },
                    pickupPointName = { id -> pickupPoints.find { it.id == id }?.name },
                )
            }

            // Keep these segments interleaved: static paths must precede ID routes.
            // Providers defer snapshot reads until the destination is composed.
            merchantDestinations(
                container = container,
                navController = navController,
                scope = scope,
                showMessage = ::showMessage,
                snackbarHostState = snackbarHostState,
                captureHost = captureHost,
                currentActiveMerchants = { activeMerchants },
                currentGroups = { groups },
                currentPreferences = { preferences },
                guide = guide,
                currentGroupBuyActivities = { groupBuyActivities },
                ordersByActivity = ordersByActivity,
                currentPickupPoints = { pickupPoints },
                addPickupFavorite = ::addPickupFavorite,
                quickCreateMerchant = quickCreateMerchant,
                pantryTracked = pantryTracked,
                dailyHost = dailyHost,
                watchSourceBinding = watchSourceBinding,
                currentWatchSources = { watchSources },
                upgrades = upgrades,
                aiCredentialsConfigured = aiCredentialsConfigured,
                todayEpochDay = todayEpochDay,
                archiveMerchant = archiveMerchant,
                restoreArchivedMerchant = restoreArchivedMerchant,
                merchantRecordsSlot = merchantRecordsSlot,
                onPickFavorites = { favoritesImportPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
                onPickGroupList = { groupListImportPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
                currentFavoritesImportUris = { favoritesImportUris },
            )

            mealDestinations(
                container = container,
                navController = navController,
                scope = scope,
                showMessage = ::showMessage,
                currentActiveMerchants = { activeMerchants },
                currentVisionDecision = { visionDecision },
                quickCreateMerchant = quickCreateMerchant,
                currentMealRecords = { mealRecords },
                currentMerchantNames = { merchantNames },
                prefill = mealPrefillState,
                assist = mealAssistState,
                dailyHost = dailyHost,
                captureHost = captureHost,
                onCreateRecord = ::openMealPicker,
            )

            groupCaptureDestination(
                container = container,
                navController = navController,
                captureHost = captureHost,
            )

            shareImportDestination(
                container = container,
                navController = navController,
                scope = scope,
                showMessage = ::showMessage,
                currentActiveMerchants = { activeMerchants },
                sharedText = (quickImportText ?: sharedText).orEmpty(),
                sharedCandidates = sharedCandidates,
            )

            shareOrderDestination(
                container = container,
                navController = navController,
                captureHost = captureHost,
                currentPreferences = { preferences },
                currentVisionDecision = { visionDecision },
                calendar = calendar,
                currentGroupBuyActivities = { groupBuyActivities },
                currentMerchantNames = { merchantNames },
            )

            pantryImportDestination(
                container = container,
                navController = navController,
                scope = scope,
                showMessage = ::showMessage,
                currentActiveMerchants = { activeMerchants },
                currentVisionDecision = { visionDecision },
                quickCreateMerchant = quickCreateMerchant,
                todayEpochDay = todayEpochDay,
            )

            groupListImportDestination(
                container = container,
                navController = navController,
                scope = scope,
                showMessage = ::showMessage,
                currentActiveMerchants = { activeMerchants },
                currentPreferences = { preferences },
                currentVisionDecision = { visionDecision },
                quickCreateMerchant = quickCreateMerchant,
            )

            settingsDestinations(
                container = container,
                navController = navController,
                scope = scope,
                showMessage = ::showMessage,
                dailyHost = dailyHost,
                currentPreferences = { preferences },
                currentAiAuditLogs = { aiAuditLogs },
                currentTodayUsage = { todayUsage },
                currentMonthUsage = { monthUsage },
            )

            notificationSettingsDestination(
                container = container,
                navController = navController,
                scope = scope,
                showMessage = ::showMessage,
                watchSourceBinding = watchSourceBinding,
                currentPreferences = { preferences },
                currentActiveMerchants = { activeMerchants },
                currentPickupPoints = { pickupPoints },
                currentWatchSources = { watchSources },
                currentAuditLogs = { auditLogs },
                currentInboxEntries = { inboxEntries },
                currentNotificationHealth = { notificationHealth },
                batteryOptimizationIgnored = { batteryOptimizationIgnored },
                refreshBatteryState = refreshBatteryState,
                onOpenSourceWizard = wizardHost::open,
                onOpenScreenshotImport = {
                    groupListImportPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                },
            )

            scheduleAndPreferenceDestinations(
                container = container,
                navController = navController,
                scope = scope,
                showMessage = ::showMessage,
                purchaseHost = purchaseHost,
                currentPreferences = { preferences },
                currentActiveMerchants = { activeMerchants },
                currentGroups = { groups },
                currentPickupPoints = { pickupPoints },
                currentPriceCheckPlans = { priceCheckPlans },
                showNewSeedHint = { showNewSeedHint },
                acknowledgeSeedHint = ::acknowledgeSeedHint,
            )

            groupActivityDestinations(
                container = container,
                navController = navController,
                scope = scope,
                showMessage = ::showMessage,
                currentActiveMerchants = { activeMerchants },
                currentPreferences = { preferences },
                currentVisionDecision = { visionDecision },
                guide = guide,
                calendar = calendar,
                ordersByActivity = ordersByActivity,
                currentMerchantNames = { merchantNames },
                currentPickupPoints = { pickupPoints },
                addPickupFavorite = ::addPickupFavorite,
                quickCreateMerchant = quickCreateMerchant,
                pantryTracked = pantryTracked,
                supportedPickupPoints = ::supportedPickupPoints,
                rememberedPickupPointId = ::rememberedPickupPointId,
                pickupMemory = ::pickupMemory,
                recentMerchantIds = recentMerchantIds,
                existingActivityTags = existingActivityTags,
                deleteActivity = deleteActivity,
                onLogMeal = { draft ->
                    mealPrefillState.value = draft
                    draft.merchantId?.let { navController.navigate(AppRoutes.newMealRecord(it)) }
                },
            )

            graphObserver?.invoke(this, navController)
        }

        Scaffold(
            contentWindowInsets = WindowInsets(0.dp),
            snackbarHost = {
                SnackbarHost(
                    hostState = snackbarHostState,
                    modifier = Modifier.navigationBarsPadding(),
                )
            },
        ) { outerPadding ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(outerPadding),
            ) {
                Column(modifier = Modifier.fillMaxSize()) {
                    captureHost.captureRedirect?.let { redirect ->
                        CaptureRedirectBanner(
                            redirect = redirect,
                            onSwitchBack = { captureHost.recaptureAs(redirect.target) },
                            onDismiss = captureHost::dismissRedirect,
                        )
                    }
                    if (captureHost.captureKindPickerOpen) {
                        KindPickerRow(onPick = { captureHost.recaptureAs(it) })
                    }
                    NavHost(
                        navController = navController,
                        startDestination = AppRoutes.HOME,
                        modifier = Modifier.weight(1f),
                    ) {
                        registerDestinations()
                    }
                }

                if (mealMerchantPickerVisible) {
                    MerchantPickerSheet(
                        merchants = activeMerchants,
                        selectedMerchantId = null,
                        onSelect = { merchantId ->
                            mealMerchantPickerVisible = false
                            navController.navigate(AppRoutes.newMealRecord(merchantId))
                        },
                        onDismiss = { mealMerchantPickerVisible = false },
                        quickCreate = quickCreateMerchant,
                        tagPrefix = "meal_merchant_picker",
                        title = "这餐吃的是哪家？",
                        onSkip = {
                            mealMerchantPickerVisible = false
                            navController.navigate(AppRoutes.newUnboundMealRecord())
                        },
                    )
                }

            }
        }
    }
}

/** 入口禁用原因对应的用户可见文案；离线 OCR 仍可通过切回自动 / 离线档使用，不锁死整条链路。 */
internal fun visionDisabledMessage(reason: VisionEntryDisabledReason): String = reason.disabledMessage
