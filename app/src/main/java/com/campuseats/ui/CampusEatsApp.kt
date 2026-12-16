package com.campuseats.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import android.Manifest
import android.content.pm.PackageManager
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.produceState
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavHostController
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.campuseats.capture.ShareTextParser
import com.campuseats.capture.ParsedBillOrder
import com.campuseats.capture.CaptureKind
import com.campuseats.capture.ContextHint
import com.campuseats.capture.IrregularSourceUpgradeEvaluator
import com.campuseats.ui.capture.SmartCaptureSheet
import com.campuseats.ui.capture.CaptureRedirectBanner
import com.campuseats.ui.capture.KindPickerRow
import com.campuseats.ui.capture.rememberSmartCaptureHost
import com.campuseats.ui.merchant.NotificationSourceWizardHost
import com.campuseats.ui.merchant.rememberNotificationSourceWizardHost
import com.campuseats.core.AppContainer
import com.campuseats.core.ChannelLaunchStatus
import com.campuseats.parser.L2AssistOutcome
import com.campuseats.parser.TokenUsage
import com.campuseats.parser.L2Draft
import com.campuseats.ui.groupbuy.rememberSourceUpgrades
import com.campuseats.parser.WatchSourceType
import com.campuseats.recommend.RecommendationFilters
import com.campuseats.reminder.PriceCheckChainLauncher
import com.campuseats.storage.CaptureLead
import com.campuseats.storage.GroupBuyActivity
import com.campuseats.storage.resolveChannelEntry
import com.campuseats.storage.HomeGroupSummary
import com.campuseats.storage.LeadSlotSelection
import com.campuseats.storage.TimeSource
import com.campuseats.storage.toLeadSlot
import com.campuseats.storage.MealRecordDraft
import com.campuseats.storage.MerchantProfile
import com.campuseats.storage.PickupPoint
import com.campuseats.storage.PriceCheckPlan
import com.campuseats.storage.SupplyMode
import com.campuseats.storage.UserPreferences
import com.campuseats.ui.capture.EatQuickCaptureBar
import com.campuseats.ui.components.MerchantPickerSheet
import com.campuseats.ui.components.rememberChannelGuideCoordinator
import com.campuseats.ui.capture.QuickImportDialog
import com.campuseats.ui.capture.MealCaptureScreen
import com.campuseats.ui.capture.MealCaptureUiState
import com.campuseats.ui.capture.MealL2AssistUi
import com.campuseats.ui.eat.DailyRecommendationSection
import com.campuseats.ui.eat.RecommendationPoolRulesSheet
import com.campuseats.ui.eat.WhatToEatSection
import com.campuseats.ui.eat.rememberDailyRecommendationHost
import com.campuseats.ui.groupbuy.ActivityPickupMemory
import com.campuseats.ui.groupbuy.activityDeletionHandler
import androidx.compose.runtime.CompositionLocalProvider
import com.campuseats.ui.groupbuy.LocalCalendarPermission
import com.campuseats.ui.groupbuy.rememberCalendarCoordinator
import com.campuseats.ui.groupbuy.GroupBuysAndLeadsSection
import com.campuseats.ui.groupbuy.GroupQuickCaptureBar
import com.campuseats.ui.groupbuy.UrgentGroupMealBanner
import com.campuseats.ui.groupbuy.activityPickupMemory
import com.campuseats.ui.groupbuy.recordLeadConversionLearning
import com.campuseats.ui.groupbuy.supportedPickupPointsFor
import com.campuseats.storage.PendingPickupEntry
import com.campuseats.ui.home.HomeScreen
import com.campuseats.ui.home.HomeScreenSlots
import com.campuseats.ui.home.rememberActivityStageTime
import com.campuseats.ui.meal.MealLedgerScreen
import com.campuseats.ui.meal.MealRecordEditorScreen
import com.campuseats.ui.meal.MealSuggestions
import com.campuseats.ui.pantry.PantryScreenshotImportDialog
import com.campuseats.ui.pantry.PantryTabContent
import com.campuseats.ui.pantry.rememberPantryTrackedHost
import com.campuseats.ui.purchase.PurchaseAdviceEntryCard
import com.campuseats.ui.purchase.PurchaseAdviceGuideBar
import com.campuseats.ui.purchase.PurchaseAdviceSheet
import com.campuseats.ui.purchase.rememberPurchaseAdviceHost
import com.campuseats.ui.merchant.rememberWatchSourceBindingCoordinator
import com.campuseats.ui.merchant.MerchantManagementTab
import com.campuseats.ui.merchant.showQuickCreateRetraction
import com.campuseats.ui.pricecheck.PriceCheckPlanEditorScreen
import com.campuseats.ui.pricecheck.PriceCheckSection
import com.campuseats.core.ModelProbeForm
import com.campuseats.core.BalanceProviders
import com.campuseats.core.BalanceRefreshState
import com.campuseats.core.UsagePricing
import com.campuseats.core.UsageThresholdConfig
import com.campuseats.core.UsageThresholdType
import com.campuseats.core.VisionDecision
import com.campuseats.core.VisionEntryDisabledException
import com.campuseats.core.VisionEntryDisabledReason
import com.campuseats.core.VisionRecognitionPolicy
import com.campuseats.core.VisionSupport
import com.campuseats.ui.settings.ModelSettingsScreen
import com.campuseats.ui.settings.DataBackupHost
import com.campuseats.ui.settings.KeepAliveHintBar
import com.campuseats.ui.settings.KeywordLexiconScreen
import com.campuseats.ui.settings.PickupPointsScreen
import com.campuseats.ui.settings.ProvinceDialog
import com.campuseats.ui.settings.rememberProvincePickerController
import com.campuseats.ui.update.AppUpdateLaunchEffect
import com.campuseats.ui.update.AppUpdateRoute
import com.campuseats.ui.update.HomeUpdateBanner
import com.campuseats.ui.update.ProfileUpdateEntry
import com.campuseats.ui.taste.TasteProfileEntryCard
import com.campuseats.ui.taste.TasteProfileScreen
import com.campuseats.ui.settings.NotifyCaptureSettingsScreen
import com.campuseats.ui.settings.ScheduleReminderSettingsScreen
import com.campuseats.notify.NotifySource
import com.campuseats.notify.NotificationHealthStatus
import com.campuseats.ui.theme.CampusEatsTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.campuseats.ui.groupbuy.groupActivityDestinations
import com.campuseats.ui.groupbuy.groupCaptureDestination
import com.campuseats.ui.groupbuy.shareOrderDestination
import com.campuseats.ui.merchant.groupListImportDestination
import com.campuseats.ui.merchant.merchantDestinations
import com.campuseats.ui.merchant.shareImportDestination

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

        var mealPrefill by remember { mutableStateOf<MealRecordDraft?>(null) }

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
            onPrefillMeal = { mealPrefill = it },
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
        var mealL2State by remember { mutableStateOf<MealL2AssistUi>(MealL2AssistUi.Idle) }
        var leadL2Outcomes by remember { mutableStateOf<Map<String, L2AssistOutcome>>(emptyMap()) }
        var leadL2Errors by remember { mutableStateOf<Map<String, String>>(emptyMap()) }
        var leadL2NeedsConfig by remember { mutableStateOf<Set<String>>(emptySet()) }

        fun requestMealL2(rawText: String) {
            if (rawText.isBlank()) return
            scope.launch {
                val config = container.l2AssistedParseService.currentConfig()
                if (!config.isConfigured) {
                    mealL2State = MealL2AssistUi.NotConfigured
                    return@launch
                }
                mealL2State = MealL2AssistUi.Running
                val result = container.l2AssistedParseService.assist(rawText)
                result.onSuccess { mealL2State = MealL2AssistUi.Ready(it) }
                    .onFailure { mealL2State = MealL2AssistUi.Failed(it.message ?: "AI 辅助解析失败") }
            }
        }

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

        // 编辑器识图入口的商家新建回调：与首页快捷区同一套 service，新建后记住别名。
        val createMealMerchant: suspend (ParsedBillOrder, String) -> String? = { order, name ->
            runCatching { container.merchantRepository.createQuickMerchant(name, SupplyMode.DELIVERY) }
                .onSuccess { created ->
                    if (order.merchantName.isNotBlank()) {
                        container.mealCaptureService.rememberAlias(created.merchant.id, order.merchantName)
                    }
                }.getOrNull()?.merchant?.id
        }
        val quickCreateMealMerchant: suspend (String, SupplyMode) -> String? = { name, mode ->
            runCatching { container.merchantRepository.createQuickMerchant(name, mode) }
                .getOrNull()?.merchant?.id
        }

        fun startMealRecord(
            order: com.campuseats.capture.ParsedBillOrder,
            merchantId: String,
            sourceImageUri: String? = null,
        ) {
            mealPrefill = container.mealCaptureService.toDraft(
                order,
                merchantId,
                sourcePhotoUri = sourceImageUri,
            )
            navController.navigate(AppRoutes.newMealRecord(merchantId)) {
                popUpTo(AppRoutes.MEAL_CAPTURE) { inclusive = true }
            }
        }

        /** L2 草稿回填：仍走既有商家匹配 / 新建流程，用户在编辑器点保存才落库。 */
        fun applyMealL2Draft(draft: L2Draft) {
            val order = com.campuseats.capture.ParsedBillOrder(
                merchantName = draft.merchantName ?: "",
                paidPriceCents = draft.paidPriceCents,
                couponNote = draft.couponNote,
                itemNames = draft.itemNames,
                cancelled = false,
                nonFood = false,
            )
            val matched = container.mealCaptureService.matchMerchant(order.merchantName, activeMerchants)
            if (matched != null) {
                startMealRecord(order, matched.merchant.id)
                return
            }
            scope.launch {
                runCatching {
                    container.merchantRepository.createMerchant(
                        com.campuseats.storage.MerchantDraft(
                            name = order.merchantName.ifBlank { "未命名商家" },
                            supplyMode = SupplyMode.DELIVERY,
                            aliases = emptyList(),
                            channels = emptyList(),
                        )
                    )
                }.onSuccess { created ->
                    startMealRecord(order, created.merchant.id)
                    showMessage("已新建商家，记得补上真实渠道入口")
                }.onFailure { showMessage(it.message ?: "新建商家失败") }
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
                        mealPrefill = MealRecordDraft(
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

                    composable(AppRoutes.MEAL_LEDGER) {
                        MealLedgerScreen(
                            records = mealRecords,
                            merchantNames = merchantNames,
                            zoneId = container.clock.zoneId(),
                            onEditRecord = { record ->
                                navController.navigate(AppRoutes.editMealRecord(record.id, record.merchantId))
                            },
                            onCreateRecord = { mealMerchantPickerVisible = true },
                            onBack = { navController.popBackStack() },
                        )
                    }

                    composable(
                        route = AppRoutes.MEAL_NEW,
                        arguments = listOf(navArgument("merchantId") { type = NavType.StringType }),
                    ) { backStackEntry ->
                        DisposableEffect(Unit) {
                            onDispose { mealPrefill = null }
                        }
                        val merchantId = backStackEntry.arguments?.getString("merchantId").orEmpty()
                        val profile by remember(merchantId) {
                            container.merchantRepository.observeMerchant(merchantId)
                        }.collectAsState(initial = null)
                        val mealSuggestions by remember(merchantId) {
                            combine(
                                container.trackedItemRepository.observeForMerchant(merchantId),
                                container.mealRecordRepository.observeRecords(merchantId),
                            ) { tracked, records ->
                                MealSuggestions.from(tracked, records, container.clock.nowEpochMillis())
                            }
                        }.collectAsState(initial = emptyList())

                        profile?.let { merchantProfile ->
                            MealRecordEditorScreen(
                                merchant = merchantProfile,
                                existing = null,
                                nowEpochMillis = container.clock.nowEpochMillis(),
                                zoneId = container.clock.zoneId(),
                                photoPort = container.mealPhotoPort,
                                prefill = mealPrefill?.takeIf { it.merchantId == merchantId },
                                suggestions = mealSuggestions,
                                availableMerchants = activeMerchants,
                                mealCaptureService = container.mealCaptureService,
                                visionDecision = visionDecision,
                                onOpenByokSettings = { navController.navigate(AppRoutes.BYOK_SETTINGS) },
                                mealL2State = mealL2State,
                                onRequestMealL2 = { requestMealL2(it) },
                                onApplyMealL2Draft = { applyMealL2Draft(it) },
                                onDismissMealL2 = { mealL2State = MealL2AssistUi.Idle },
                                onCreateMealMerchant = createMealMerchant,
                                onQuickCreateMealMerchant = quickCreateMealMerchant,
                                onBack = { mealPrefill = null; navController.popBackStack() },
                                onSave = { draft ->
                                    scope.launch {
                                        runCatching { container.mealRecordRepository.upsert(draft) }
                                            .onSuccess {
                                                mealPrefill = null
                                                dailyHost.markDirty()
                                                withContext(Dispatchers.Main.immediate) {
                                                    navController.popBackStack()
                                                }
                                                showMessage("已记录这一餐")
                                            }
                                            .onFailure { showMessage(it.message ?: "保存失败") }
                                    }
                                },
                            )
                        }
                    }

                    composable(
                        route = AppRoutes.MEAL_NEW_UNBOUND,
                    ) {
                        DisposableEffect(Unit) {
                            onDispose { mealPrefill = null }
                        }
                        MealRecordEditorScreen(
                            merchant = null,
                            existing = null,
                            nowEpochMillis = container.clock.nowEpochMillis(),
                            zoneId = container.clock.zoneId(),
                            photoPort = container.mealPhotoPort,
                            prefill = mealPrefill?.takeIf { it.merchantId.isNullOrBlank() },
                            suggestions = emptyList(),
                            availableMerchants = activeMerchants,
                            mealCaptureService = container.mealCaptureService,
                            visionDecision = visionDecision,
                            onOpenByokSettings = { navController.navigate(AppRoutes.BYOK_SETTINGS) },
                            mealL2State = mealL2State,
                            onRequestMealL2 = { requestMealL2(it) },
                            onApplyMealL2Draft = { applyMealL2Draft(it) },
                            onDismissMealL2 = { mealL2State = MealL2AssistUi.Idle },
                            onCreateMealMerchant = createMealMerchant,
                            onQuickCreateMealMerchant = quickCreateMealMerchant,
                            onBack = { mealPrefill = null; navController.popBackStack() },
                            onSave = { draft ->
                                scope.launch {
                                    runCatching { container.mealRecordRepository.upsert(draft) }
                                        .onSuccess {
                                            mealPrefill = null
                                            dailyHost.markDirty()
                                            withContext(Dispatchers.Main.immediate) {
                                                navController.popBackStack()
                                            }
                                            showMessage("已记录这一餐")
                                        }
                                        .onFailure { showMessage(it.message ?: "保存失败") }
                                }
                            },
                        )
                    }

                    composable(
                        route = AppRoutes.MEAL_EDIT,
                        arguments = listOf(
                            navArgument("recordId") { type = NavType.StringType },
                            navArgument("merchantId") {
                                type = NavType.StringType
                                nullable = true
                                defaultValue = null
                            },
                        ),
                    ) { backStackEntry ->
                        val merchantIdArg = backStackEntry.arguments?.getString("merchantId")
                        val recordId = backStackEntry.arguments?.getString("recordId").orEmpty()
                        val record by remember(recordId) {
                            container.mealRecordRepository.observeRecord(recordId)
                        }.collectAsState(initial = null)
                        val boundMerchantId = record?.merchantId ?: merchantIdArg
                        val profile by remember(boundMerchantId) {
                            container.merchantRepository.observeMerchant(boundMerchantId ?: "")
                        }.collectAsState(initial = null)
                        val mealSuggestions by remember(boundMerchantId) {
                            if (boundMerchantId == null) {
                                flowOf(emptyList())
                            } else {
                                combine(
                                    container.trackedItemRepository.observeForMerchant(boundMerchantId),
                                    container.mealRecordRepository.observeRecords(boundMerchantId),
                                ) { tracked, records ->
                                    MealSuggestions.from(tracked, records, container.clock.nowEpochMillis())
                                }
                            }
                        }.collectAsState(initial = emptyList())

                        if (record != null && (boundMerchantId == null || profile != null)) {
                            MealRecordEditorScreen(
                                merchant = profile,
                                existing = record,
                                nowEpochMillis = container.clock.nowEpochMillis(),
                                zoneId = container.clock.zoneId(),
                                photoPort = container.mealPhotoPort,
                                suggestions = mealSuggestions,
                                availableMerchants = activeMerchants,
                                mealCaptureService = container.mealCaptureService,
                                visionDecision = visionDecision,
                                onOpenByokSettings = { navController.navigate(AppRoutes.BYOK_SETTINGS) },
                                mealL2State = mealL2State,
                                onRequestMealL2 = { requestMealL2(it) },
                                onApplyMealL2Draft = { applyMealL2Draft(it) },
                                onDismissMealL2 = { mealL2State = MealL2AssistUi.Idle },
                                onCreateMealMerchant = createMealMerchant,
                                onQuickCreateMealMerchant = quickCreateMealMerchant,
                                onBack = { navController.popBackStack() },
                                onSave = { draft ->
                                    scope.launch {
                                        runCatching { container.mealRecordRepository.upsert(draft) }
                                            .onSuccess {
                                                dailyHost.markDirty()
                                                withContext(Dispatchers.Main.immediate) {
                                                    navController.popBackStack()
                                                }
                                                showMessage("已更新用餐记录")
                                            }
                                            .onFailure { showMessage(it.message ?: "保存失败") }
                                    }
                                },
                                onDelete = { id ->
                                    scope.launch {
                                        container.mealRecordRepository.delete(id)
                                        withContext(Dispatchers.Main.immediate) {
                                            navController.popBackStack()
                                        }
                                        showMessage("已删除用餐记录")
                                    }
                                },
                            )
                        }
                    }

                    composable(
                        route = AppRoutes.MEAL_CAPTURE,
                        arguments = listOf(navArgument("uri") { type = NavType.StringType }),
                    ) { backStackEntry ->
                        val imageUri = backStackEntry.arguments?.getString("uri").orEmpty()
                        var retryToken by remember { mutableStateOf(0) }
                        val prefilled = captureHost.prefilledMeal
                        val state by produceState<MealCaptureUiState>(
                            initialValue = MealCaptureUiState.Loading,
                            imageUri,
                            retryToken,
                        ) {
                            value = MealCaptureUiState.Loading
                            value = when {
                                prefilled != null -> MealCaptureUiState.Ready(prefilled)
                                else -> runCatching { container.mealCaptureService.analyze(imageUri) }
                                    .fold(
                                        onSuccess = { result ->
                                            result.fold(
                                                onSuccess = { MealCaptureUiState.Ready(it) },
                                                onFailure = { error ->
                                                    when (error) {
                                                        is VisionEntryDisabledException ->
                                                            MealCaptureUiState.Disabled(visionDisabledMessage(error.reason))
                                                        else -> MealCaptureUiState.Failed(error.message ?: "识别失败")
                                                    }
                                                },
                                            )
                                        },
                                        onFailure = { error ->
                                            when (error) {
                                                is VisionEntryDisabledException ->
                                                    MealCaptureUiState.Disabled(visionDisabledMessage(error.reason))
                                                else -> MealCaptureUiState.Failed(error.message ?: "识别失败")
                                            }
                                        },
                                    )
                            }
                        }
                        LaunchedEffect(state) { captureHost.clearPrefillMeal() }

                        LaunchedEffect(imageUri, retryToken) { mealL2State = MealL2AssistUi.Idle }

                        MealCaptureScreen(
                            state = state,
                            merchants = activeMerchants,
                            l2State = mealL2State,
                            onBack = { navController.popBackStack() },
                            onRetry = { retryToken += 1 },
                            onRequestL2 = {
                                val rawText = (state as? MealCaptureUiState.Ready)?.result?.rawText.orEmpty()
                                requestMealL2(rawText)
                            },
                            onApplyL2Draft = { draft -> applyMealL2Draft(draft) },
                            onOpenByokSettings = { navController.navigate(AppRoutes.BYOK_SETTINGS) },
                            onDismissL2 = { mealL2State = MealL2AssistUi.Idle },
                            onUseOrder = { order, merchantId, rememberAlias ->
                                scope.launch {
                                    if (rememberAlias) {
                                        runCatching {
                                            container.mealCaptureService.rememberAlias(merchantId, order.merchantName)
                                        }
                                    }
                                    withContext(Dispatchers.Main.immediate) {
                                        startMealRecord(order, merchantId, sourceImageUri = imageUri)
                                    }
                                }
                            },
                            onCreateMerchant = { order, name, rememberAlias ->
                                scope.launch {
                                    runCatching {
                                        val created = container.merchantRepository.createQuickMerchant(
                                            name = name,
                                            supplyMode = SupplyMode.DELIVERY,
                                        )
                                        if (rememberAlias && order.merchantName.isNotBlank()) {
                                            container.mealCaptureService.rememberAlias(
                                                created.merchant.id,
                                                order.merchantName,
                                            )
                                        }
                                        created
                                    }
                                        .onSuccess { created ->
                                            withContext(Dispatchers.Main.immediate) {
                                                startMealRecord(order, created.merchant.id, sourceImageUri = imageUri)
                                            }
                                            showMessage("已新建商家，记得补上真实渠道入口")
                                        }
                                        .onFailure { showMessage(it.message ?: "新建商家失败") }
                                }
                            },
                            onQuickCreateMerchant = quickCreateMerchant,
                        )
                    }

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

                    composable(
                        route = AppRoutes.PANTRY_IMPORT,
                        arguments = listOf(navArgument("uri") { type = NavType.StringType }),
                    ) { backStackEntry ->
                        val imageUri = backStackEntry.arguments?.getString("uri").orEmpty()
                        PantryScreenshotImportDialog(
                            merchants = activeMerchants,
                            todayEpochDay = todayEpochDay,
                            recognition = container.orderRecognitionService,
                            photoPort = container.mealPhotoPort,
                            visionDecision = visionDecision,
                            onOpenAiSettings = { navController.navigate(AppRoutes.BYOK_SETTINGS) },
                            onDismiss = { navController.popBackStack() },
                            onConfirm = { drafts ->
                                scope.launch {
                                    runCatching { container.pantryRepository.importPantryItems(drafts) }
                                        .onSuccess { showMessage("已入库 ${it.size} 条囤货条目") }
                                        .onFailure { showMessage(it.message ?: "入库失败") }
                                }
                            },
                            onQuickCreateMerchant = quickCreateMerchant,
                            initialImageUri = imageUri,
                        )
                    }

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

                    composable(AppRoutes.BACKUP) {
                        DataBackupHost(
                            container = container,
                            onBack = { navController.popBackStack() },
                            onMessage = { showMessage(it) },
                        )
                    }

                    composable(AppRoutes.TASTE_PROFILE) {
                        TasteProfileScreen(
                            repository = container.tasteProfileRepository,
                            service = container.tasteProfileService,
                            onBack = { navController.popBackStack() },
                            onDirty = { dailyHost.markDirty() },
                        )
                    }

                    composable(AppRoutes.BYOK_SETTINGS) {
                        var keyConfigured by remember { mutableStateOf(container.l2SecretStore.read() != null) }
                        val savedKey = container.l2SecretStore.read()
                        val initialVisionSupport by produceState<VisionSupport?>(
                            initialValue = null,
                            preferences.l2BaseUrl,
                            preferences.l2ModelName,
                            savedKey,
                        ) {
                            value = container.modelSettingsProbeService.effectiveVision(
                                preferences.l2BaseUrl,
                                preferences.l2ModelName,
                                savedKey,
                            )
                        }
                        val initialVisionOverride by produceState<VisionSupport?>(
                            initialValue = null,
                            preferences.l2BaseUrl,
                            preferences.l2ModelName,
                            savedKey,
                        ) {
                            value = container.modelSettingsProbeService.currentOverride(
                                preferences.l2BaseUrl,
                                preferences.l2ModelName,
                                savedKey,
                            )
                        }
                        val balanceProvider = BalanceProviders.forBaseUrl(preferences.l2BaseUrl)
                        var balanceState by remember {
                            mutableStateOf<BalanceRefreshState>(
                                if (balanceProvider == null) BalanceRefreshState.Unsupported else BalanceRefreshState.Idle,
                            )
                        }
                        var thresholdExceeded by remember { mutableStateOf(false) }

                        LaunchedEffect(preferences.l2BaseUrl, keyConfigured) {
                            val provider = balanceProvider
                            if (provider == null) {
                                balanceState = BalanceRefreshState.Unsupported
                                return@LaunchedEffect
                            }
                            if (!keyConfigured) {
                                balanceState = BalanceRefreshState.Idle
                                return@LaunchedEffect
                            }
                            balanceState = BalanceRefreshState.Loading
                            balanceState = container.accountBalanceService.refresh(
                                provider,
                                container.l2SecretStore.read(),
                            )
                        }

                        LaunchedEffect(
                            monthUsage,
                            preferences.usageInputPricePerMillionTokens,
                            preferences.usageOutputPricePerMillionTokens,
                            preferences.usageThresholdType,
                            preferences.usageThresholdValue,
                        ) {
                            val pricing = UsagePricing(
                                preferences.usageInputPricePerMillionTokens,
                                preferences.usageOutputPricePerMillionTokens,
                            )
                            val threshold = UsageThresholdConfig(
                                preferences.usageThresholdType,
                                preferences.usageThresholdValue,
                            )
                            val aggregated = TokenUsage(
                                promptTokens = monthUsage.values.sumOf { it.promptTokens },
                                completionTokens = monthUsage.values.sumOf { it.completionTokens },
                                totalTokens = monthUsage.values.sumOf { it.totalTokens },
                            )
                            thresholdExceeded = container.usageThresholdReminder.evaluate(
                                aggregated,
                                pricing,
                                threshold,
                            )
                        }
                        ModelSettingsScreen(
                            initialBaseUrl = preferences.l2BaseUrl,
                            initialModelName = preferences.l2ModelName,
                            initialKeyConfigured = keyConfigured,
                            initialVisionSupport = initialVisionSupport,
                            initialVisionOverride = initialVisionOverride,
                            initialVisionMode = preferences.visionMode,
                            visionPrivacyAcknowledged = preferences.visionPrivacyAcknowledged,
                            onSetVisionMode = { mode ->
                                scope.launch {
                                    container.preferencesRepository.setVisionMode(mode)
                                    showMessage("已切换到「${mode.label}」识图")
                                }
                            },
                            onAcknowledgePrivacy = {
                                scope.launch {
                                    container.preferencesRepository.markVisionPrivacyAcknowledged()
                                }
                            },
                            onBack = { navController.popBackStack() },
                            onSave = { url, model, key, onResult ->
                                scope.launch {
                                    val result = runCatching {
                                        container.preferencesRepository.updateL2Config(url, model)
                                        if (key.isNotBlank()) container.l2SecretStore.write(key)
                                    }.onSuccess {
                                        keyConfigured = true
                                        showMessage("AI 模型设置已保存")
                                    }
                                    onResult(result.isSuccess)
                                }
                            },
                            onClearKey = {
                                container.l2SecretStore.clear()
                                keyConfigured = false
                                showMessage("已清除本机 API Key")
                            },
                            onTestConnection = { url, model, key, onResult ->
                                scope.launch {
                                    val resolvedKey = key ?: container.l2SecretStore.read()
                                    onResult(
                                        container.modelSettingsProbeService.testConnection(
                                            ModelProbeForm(url, model, resolvedKey),
                                        ),
                                    )
                                }
                            },
                            onTestVision = { url, model, key, onResult ->
                                scope.launch {
                                    val resolvedKey = key ?: container.l2SecretStore.read()
                                    onResult(
                                        container.modelSettingsProbeService.testVision(
                                            ModelProbeForm(url, model, resolvedKey),
                                        ),
                                    )
                                }
                            },
                            onSetVisionOverride = { url, model, key, support ->
                                scope.launch {
                                    val resolvedKey = key ?: container.l2SecretStore.read()
                                    container.modelSettingsProbeService.setVisionOverride(
                                        url,
                                        model,
                                        resolvedKey,
                                        support,
                                    )
                                }
                            },
                            initialAiRedactBeforeSend = preferences.aiRedactBeforeSend,
                            onSetAiRedactBeforeSend = { enabled ->
                                scope.launch {
                                    container.preferencesRepository.setAiRedactBeforeSend(enabled)
                                }
                            },
                            initialAiIncludeMerchantNotes = preferences.aiIncludeMerchantNotes,
                            onSetAiIncludeMerchantNotes = { enabled ->
                                scope.launch {
                                    container.preferencesRepository.setAiIncludeMerchantNotes(enabled)
                                }
                            },
                            aiAuditLogs = aiAuditLogs,
                            onClearAiAudit = {
                                scope.launch {
                                    container.aiEgressAuditRepository.clearAll()
                                    showMessage("已清空 AI 外发审计记录")
                                }
                            },
                            todayUsage = todayUsage,
                            monthUsage = monthUsage,
                            pricing = UsagePricing(
                                preferences.usageInputPricePerMillionTokens,
                                preferences.usageOutputPricePerMillionTokens,
                            ),
                            threshold = UsageThresholdConfig(
                                preferences.usageThresholdType,
                                preferences.usageThresholdValue,
                            ),
                            balanceState = balanceState,
                            thresholdExceeded = thresholdExceeded,
                            onSavePricing = { input, output ->
                                scope.launch {
                                    container.preferencesRepository.setUsagePricing(input, output)
                                }
                            },
                            onSaveThreshold = { type, value ->
                                scope.launch {
                                    container.preferencesRepository.setUsageThreshold(type, value)
                                }
                            },
                            onRefreshBalance = {
                                scope.launch {
                                    balanceState = container.accountBalanceService.refresh(
                                        balanceProvider,
                                        container.l2SecretStore.read(),
                                    )
                                }
                            },
                        )
                    }

                    composable(AppRoutes.UPDATE) {
                        AppUpdateRoute(
                            service = container.appUpdateService,
                            installer = container.apkInstallerPort,
                            onBack = { navController.popBackStack() },
                            onOpenBrowserDownload = { url ->
                                val outcome = container.externalLaunchPort.openUri(url)
                                if (outcome != com.campuseats.core.LaunchAttemptResult.LAUNCHED) {
                                    showMessage("没有可用的浏览器，请手动复制下载地址")
                                }
                            },
                        )
                    }

                    composable(AppRoutes.SETTINGS_NOTIFY) {
                        NotifyCaptureSettingsScreen(
                            permissionGranted = container.notificationGateway.isPermissionGranted(),
                            listenerConnected = container.notificationListenerConnectionController.isConnected,
                            batteryOptimizationIgnored = batteryOptimizationIgnored,
                            ignoredSources = preferences.ignoredSources,
                            watchSources = watchSources,
                            merchants = activeMerchants,
                            pickupPoints = pickupPoints,
                            captureAlertsEnabled = preferences.captureAlertsEnabled,
                            onToggleCaptureAlerts = { enabled ->
                                scope.launch { container.preferencesRepository.setCaptureAlertsEnabled(enabled) }
                            },
                            notifyGuideSeen = preferences.notifyGuideSeen,
                            onGuideDismissed = {
                                scope.launch { container.preferencesRepository.markNotifyGuideSeen() }
                            },
                            keepAliveNotificationEnabled = preferences.keepAliveNotificationEnabled,
                            onToggleKeepAlive = { enabled ->
                                scope.launch {
                                    container.preferencesRepository.setKeepAliveNotificationEnabled(enabled)
                                    container.keepAlivePort.setKeepAliveNotification(enabled)
                                }
                            },
                            notificationHealth = notificationHealth,
                            onClearNotificationHealth = {
                                scope.launch { container.preferencesRepository.clearNotificationHealth() }
                            },
                            onAddWatchSource = { merchantId, name, type, keywordList, pointIds,
                                                 triggerMode, parseMode, triggerAtAll, senders, attachments, keywords ->
                                watchSourceBinding.addSource(
                                    merchantId = merchantId,
                                    name = name,
                                    type = type,
                                    keywordList = keywordList,
                                    pickupPointIds = pointIds,
                                    triggerMode = triggerMode,
                                    parseMode = parseMode,
                                    triggerAtAll = triggerAtAll,
                                    triggerSenders = senders,
                                    triggerAttachments = attachments,
                                    triggerKeywords = keywords,
                                )
                            },
                            onRemoveWatchSource = { id ->
                                scope.launch { container.watchSourceRepository.delete(id) }
                            },
                            onUpdateWatchTriggerConfig = { id, mode, parse, atAll, senders, attachments, keywords ->
                                scope.launch {
                                    runCatching {
                                        container.watchSourceRepository.updateTriggerConfig(
                                            id, mode, parse, atAll, senders, attachments, keywords,
                                        )
                                    }.onFailure { showMessage(it.message ?: "更新触发条件失败") }
                                }
                            },
                            onToggleWatchSource = { id, enabled ->
                                scope.launch { container.watchSourceRepository.setEnabled(id, enabled) }
                            },
                            onUpdateWatchKeywords = { id, keywordList ->
                                scope.launch {
                                    container.watchSourceRepository.updateKeywordList(id, keywordList)
                                    showMessage("已保存该来源词表（${keywordList.totalCount()} 个词）")
                                }
                            },
                            onUpdateWatchSupportedPoints = { id, pointIds ->
                                scope.launch {
                                    runCatching {
                                        container.watchSourceRepository.replaceSupportedPointIds(id, pointIds)
                                    }.onFailure { showMessage(it.message ?: "更新来源取餐点失败") }
                                }
                            },
                            onOpenMerchant = { merchantId ->
                                navController.navigate(AppRoutes.merchantDetail(merchantId))
                            },
                            globalKeywords = preferences.globalKeywords,
                            auditLogs = auditLogs,
                            inboxEntries = inboxEntries,
                            onResubmitInbox = { id ->
                                scope.launch { container.durableInboxConsumerService.resubmit(id) }
                            },
                            zoneId = container.clock.zoneId(),
                            onBack = {
                                refreshBatteryState()
                                navController.popBackStack()
                            },
                            onOpenPermissionSettings = {
                                container.notificationGateway.openPermissionSettings()
                            },
                            onRequestBatteryOptimization = {
                                container.batteryOptimizationPort.requestIgnoreBatteryOptimizations()
                                refreshBatteryState()
                            },
                            onOpenAppSettings = {
                                container.batteryOptimizationPort.openAppDetailsSettings()
                            },
                            onRefreshBatteryStatus = refreshBatteryState,
                            onRemoveIgnoredSource = { source ->
                                scope.launch { container.preferencesRepository.removeIgnoredSource(source) }
                            },
                            mutedUnboundGroups = preferences.mutedUnboundGroups,
                            onUnmuteUnboundGroup = { group ->
                                scope.launch { container.preferencesRepository.removeMutedUnboundGroup(group) }
                            },
                            onOpenKeywordLexicon = {
                                navController.navigate(AppRoutes.SETTINGS_KEYWORDS)
                            },
                            onClearAuditLogs = {
                                scope.launch { container.captureAuditLogRepository.clearAll() }
                            },
                            onOpenSourceWizard = wizardHost::open,
                            onOpenScreenshotImport = {
                                groupListImportPicker.launch(
                                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
                                )
                            },
                        )
                    }

                    composable(AppRoutes.SETTINGS_SCHEDULE) {
                        ScheduleReminderSettingsScreen(
                            expirySummaryEnabled = preferences.expirySummaryEnabled,
                            expirySummaryHour = preferences.expirySummaryHour,
                            expirySummaryMinute = preferences.expirySummaryMinute,
                            onToggleExpirySummary = { enabled ->
                                scope.launch {
                                    container.preferencesRepository.setExpirySummaryEnabled(enabled)
                                    container.expiryReminderScheduler.onEnabledToggled(enabled)
                                }
                            },
                            onSetExpirySummaryTime = { hour, minute ->
                                scope.launch {
                                    container.preferencesRepository.setExpirySummaryTime(hour, minute)
                                    container.expiryReminderScheduler.onTimeChanged()
                                }
                            },
                            adviceAutoGenerateEnabled = preferences.adviceAutoGenerateEnabled,
                            adviceDailyHour = preferences.adviceDailyHour,
                            adviceDailyMinute = preferences.adviceDailyMinute,
                            adviceNotifyEnabled = preferences.adviceNotifyEnabled,
                            onToggleAdviceAutoGenerate = { enabled ->
                                purchaseHost.toggleAutoGenerate(enabled)
                            },
                            onSetAdviceTime = { hour, minute ->
                                purchaseHost.setDailyTime(hour, minute)
                            },
                            onToggleAdviceNotify = { enabled ->
                                scope.launch {
                                    container.preferencesRepository.setAdviceNotifyEnabled(enabled)
                                }
                            },
                            plans = priceCheckPlans,
                            onCreatePlan = { navController.navigate(AppRoutes.PRICE_CHECK_NEW) },
                            onOpenPlan = { plan -> navController.navigate(AppRoutes.priceCheckEdit(plan.id)) },
                            onTogglePlan = { plan, enabled ->
                                scope.launch {
                                    runCatching {
                                        container.priceCheckPlanRepository.setEnabled(plan.id, enabled)
                                        container.priceCheckScheduler.onPlanSaved(plan.id)
                                    }
                                        .onFailure { showMessage(it.message ?: "保存失败") }
                                }
                            },
                            onBack = { navController.popBackStack() },
                        )
                    }

                    composable(AppRoutes.SETTINGS_PICKUP_POINTS) {
                        PickupPointsScreen(
                            points = pickupPoints,
                            onBack = { navController.popBackStack() },
                            onSave = { draft ->
                                scope.launch {
                                    runCatching { container.pickupPointRepository.upsert(draft) }
                                        .onFailure { showMessage(it.message ?: "保存失败") }
                                }
                            },
                            onDelete = { point ->
                                scope.launch { container.pickupPointRepository.delete(point.id) }
                            },
                            onMoveUp = { point ->
                                scope.launch { container.pickupPointRepository.moveUp(point.id) }
                            },
                            onMoveDown = { point ->
                                scope.launch { container.pickupPointRepository.moveDown(point.id) }
                            },
                        )
                    }

                    composable(AppRoutes.SETTINGS_KEYWORDS) {
                        KeywordLexiconScreen(
                            globalKeywords = preferences.globalKeywords,
                            onBack = { navController.popBackStack() },
                            onAddKeyword = { category, keyword ->
                                scope.launch {
                                    container.preferencesRepository.addGlobalKeyword(category, keyword)
                                }
                            },
                            onRemoveKeyword = { category, keyword ->
                                scope.launch {
                                    container.preferencesRepository.removeGlobalKeyword(category, keyword)
                                }
                            },
                            onRestoreAllDefaults = {
                                scope.launch { container.preferencesRepository.restoreDefaultGlobalKeywords() }
                            },
                            newSeedHintVisible = showNewSeedHint,
                            onNewSeedHintAcknowledged = {
                                scope.launch {
                                    container.preferencesRepository.markNewDefaultKeywordHintShown()
                                    seedHintAcknowledged = true
                                }
                            },
                        )
                    }

                    composable(AppRoutes.PRICE_CHECK_NEW) {
                        PriceCheckPlanEditorScreen(
                            plan = null,
                            groups = groups,
                            merchants = activeMerchants,
                            onBack = { navController.popBackStack() },
                            onSave = { draft ->
                                scope.launch {
                                    runCatching {
                                        val saved = container.priceCheckPlanRepository.upsert(draft)
                                        container.priceCheckScheduler.onPlanSaved(saved.id)
                                        saved
                                    }
                                        .onSuccess {
                                            withContext(Dispatchers.Main.immediate) {
                                                navController.popBackStack()
                                            }
                                            showMessage("已保存查价计划")
                                        }
                                        .onFailure { showMessage(it.message ?: "保存失败") }
                                }
                            },
                        )
                    }

                    composable(
                        route = AppRoutes.PRICE_CHECK_EDIT,
                        arguments = listOf(navArgument("planId") { type = NavType.StringType }),
                    ) { backStackEntry ->
                        val planId = backStackEntry.arguments?.getString("planId").orEmpty()
                        val plan by remember(planId) {
                            container.priceCheckPlanRepository.observePlan(planId)
                        }.collectAsState(initial = null)

                        if (plan != null) {
                            PriceCheckPlanEditorScreen(
                                plan = plan,
                                groups = groups,
                                merchants = activeMerchants,
                                onBack = { navController.popBackStack() },
                                onSave = { draft ->
                                    scope.launch {
                                        runCatching {
                                            val saved = container.priceCheckPlanRepository.upsert(draft)
                                            container.priceCheckScheduler.onPlanSaved(saved.id)
                                            saved
                                        }
                                            .onSuccess {
                                                withContext(Dispatchers.Main.immediate) {
                                                    navController.popBackStack()
                                                }
                                                showMessage("已更新查价计划")
                                            }
                                            .onFailure { showMessage(it.message ?: "保存失败") }
                                    }
                                },
                                onDelete = { id ->
                                    scope.launch {
                                        container.priceCheckPlanRepository.delete(id)
                                        container.priceCheckScheduler.onPlanDeleted(id)
                                        withContext(Dispatchers.Main.immediate) {
                                            navController.popBackStack()
                                        }
                                        showMessage("已删除这个查价计划")
                                    }
                                },
                            )
                        }
                    }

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
                            mealPrefill = draft
                            draft.merchantId?.let { navController.navigate(AppRoutes.newMealRecord(it)) }
                        },
                    )

                    graphObserver?.invoke(this, navController)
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
