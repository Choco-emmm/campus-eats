package com.campuseats.ui

import android.net.Uri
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
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.campuseats.capture.CaptureKind
import com.campuseats.capture.ContextHint
import com.campuseats.capture.ShareTextParser
import com.campuseats.core.AppContainer
import com.campuseats.core.VisionDecision
import com.campuseats.core.VisionEntryDisabledReason
import com.campuseats.core.VisionRecognitionPolicy
import com.campuseats.notify.NotificationHealthStatus
import com.campuseats.storage.GroupBuyActivity
import com.campuseats.storage.HomeGroupSummary
import com.campuseats.storage.MealRecordDraft
import com.campuseats.storage.MealSlot
import com.campuseats.storage.PickupPoint
import com.campuseats.storage.SupplyMode
import com.campuseats.storage.UserPreferences
import com.campuseats.storage.resolveChannelEntry
import com.campuseats.ui.capture.CaptureRedirectBanner
import com.campuseats.ui.capture.KindPickerRow
import com.campuseats.ui.capture.MealL2AssistUi
import com.campuseats.ui.capture.SmartCaptureDialogs
import com.campuseats.ui.capture.rememberImportPickers
import com.campuseats.ui.capture.rememberSmartCaptureHost
import com.campuseats.ui.components.MerchantPickerSheet
import com.campuseats.ui.components.rememberChannelGuideCoordinator
import com.campuseats.ui.eat.PoolRulesHost
import com.campuseats.ui.eat.rememberDailyRecommendationHost
import com.campuseats.ui.groupbuy.ActivityPickupMemory
import com.campuseats.ui.groupbuy.LocalCalendarPermission
import com.campuseats.ui.groupbuy.activityDeletionHandler
import com.campuseats.ui.groupbuy.activityPickupMemory
import com.campuseats.ui.groupbuy.groupActivityDestinations
import com.campuseats.ui.groupbuy.groupCaptureDestination
import com.campuseats.ui.groupbuy.rememberCalendarCoordinator
import com.campuseats.ui.groupbuy.rememberGroupBuyHomeSlots
import com.campuseats.ui.groupbuy.rememberSourceUpgrades
import com.campuseats.ui.groupbuy.shareOrderDestination
import com.campuseats.ui.groupbuy.supportedPickupPointsFor
import com.campuseats.ui.home.HomeScreen
import com.campuseats.ui.home.HomeScreenSlots
import com.campuseats.ui.home.rememberActivityStageTime
import com.campuseats.ui.home.rememberDefaultHomeSlots
import com.campuseats.ui.meal.mealDestinations
import com.campuseats.ui.meal.pantryImportDestination
import com.campuseats.ui.merchant.MerchantActions
import com.campuseats.ui.merchant.NotificationSourceWizardHost
import com.campuseats.ui.merchant.groupListImportDestination
import com.campuseats.ui.merchant.merchantDestinations
import com.campuseats.ui.merchant.rememberNotificationSourceWizardHost
import com.campuseats.ui.merchant.rememberWatchSourceBindingCoordinator
import com.campuseats.ui.merchant.shareImportDestination
import com.campuseats.ui.pantry.rememberPantryTrackedHost
import com.campuseats.ui.purchase.PurchaseAdviceSheet
import com.campuseats.ui.purchase.rememberPurchaseAdviceHost
import com.campuseats.ui.settings.ProvincePickerDialogHost
import com.campuseats.ui.settings.notificationSettingsDestination
import com.campuseats.ui.settings.rememberProvincePickerController
import com.campuseats.ui.settings.scheduleAndPreferenceDestinations
import com.campuseats.ui.settings.settingsDestinations
import com.campuseats.ui.theme.CampusEatsTheme
import com.campuseats.ui.update.AppUpdateLaunchEffect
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
    const val MEAL_PLANNING_PREFERENCES = "settings/meal-planning"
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
        val priceCheckPlans by remember {
            container.priceCheckPlanRepository.observePlans()
        }.collectAsState(initial = emptyList())
        val preferences by remember {
            container.preferencesRepository.observePreferences()
        }.collectAsState(initial = UserPreferences())
        // 等到真实数据返回再显示引导，避免把 Room 首帧的空列表当成新安装。
        val onboardingCompleted = preferences.mealPlanning.onboardingCompleted
        val showMealOnboarding by produceState(false, container, onboardingCompleted) {
            value = false
            if (!onboardingCompleted) {
                val hasHistory = container.merchantRepository.observeAllMerchants().first().isNotEmpty() ||
                    container.groupBuyRepository.getAllActivities().isNotEmpty()
                if (hasHistory) {
                    container.preferencesRepository.completeMealPlanningOnboarding()
                } else {
                    value = true
                }
            }
        }
        var mealTargetDayOffset by rememberSaveable { mutableStateOf(0) }
        var mealTargetSlot by rememberSaveable { mutableStateOf(MealSlot.LUNCH) }
        val availableMealSlots = remember(preferences.mealPlanning.usualMealSlots) {
            (preferences.mealPlanning.usualMealSlots + MealSlot.LATE_NIGHT).sortedBy { it.ordinal }
        }
        LaunchedEffect(availableMealSlots) {
            if (mealTargetSlot !in availableMealSlots) {
                mealTargetSlot = availableMealSlots.firstOrNull() ?: MealSlot.LATE_NIGHT
            }
        }
        val mealTargetEpochDay = todayEpochDay.toLong() + mealTargetDayOffset.coerceIn(0, 6)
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
        var quickImportHint by rememberSaveable { mutableStateOf<ContextHint?>(null) }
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

        val dailyHost = rememberDailyRecommendationHost(
            container = container,
            slot = mealTargetSlot,
            targetEpochDay = mealTargetEpochDay,
        )

        var showPoolRules by rememberSaveable { mutableStateOf(false) }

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
        val homePendingVerificationActivities = remember(groupBuyActivities, stageTime) {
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

        val merchantActions = MerchantActions(container, scope, snackbarHostState, dailyHost, ::showMessage)
        val quickCreateMerchant = merchantActions.quickCreateMerchant
        val archiveMerchant = merchantActions.archiveMerchant
        val restoreArchivedMerchant = merchantActions.restoreArchivedMerchant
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

        val pickers = rememberImportPickers(captureHost, navController)

        // 冷启动导群向导：候选合并 / 勾选归属 / 批量建源确认状态由宿主持有。
        val wizardHost = rememberNotificationSourceWizardHost(
            container = container,
            scope = scope,
            activeMerchants = activeMerchants,
            auditLogs = auditLogs,
            watchSources = watchSources,
            preferences = preferences,
            onQuickCreateMerchant = quickCreateMerchant,
            onOpenScreenshotImport = pickers.pickGroupList,
            onShowMessage = ::showMessage,
        )

        // L2 手动辅助解析状态：未触发时零外网请求；草稿只回填确认表单，不静默写库。
        val mealAssistState = remember { mutableStateOf<MealL2AssistUi>(MealL2AssistUi.Idle) }

        val groupSlots = rememberGroupBuyHomeSlots(
            container = container,
            navController = navController,
            scope = scope,
            showMessage = ::showMessage,
            guide = guide,
            preferences = preferences,
            visionDecision = visionDecision,
            merchantNames = merchantNames,
            todayEpochDay = todayEpochDay,
            pantryTracked = pantryTracked,
            quickCreateMerchant = quickCreateMerchant,
            calendar = calendar,
            groupBuyActivities = groupBuyActivities,
            ordersByActivity = ordersByActivity,
            recentMerchantIds = recentMerchantIds,
            stageTime = stageTime,
            auditLogs = auditLogs,
            watchSources = watchSources,
            upgrades = upgrades,
            pickupPoints = pickupPoints,
            pickupMemory = ::pickupMemory,
            rememberedPickupPointId = ::rememberedPickupPointId,
            deleteActivity = deleteActivity,
            mealPrefillState = mealPrefillState,
            captureHost = captureHost,
        )
        val defaultSlots = rememberDefaultHomeSlots(
            container = container,
            navController = navController,
            scope = scope,
            showMessage = ::showMessage,
            guide = guide,
            preferences = preferences,
            visionDecision = visionDecision,
            merchantNames = merchantNames,
            todayEpochDay = todayEpochDay,
            mealTargetEpochDay = mealTargetEpochDay,
            mealTargetSlot = mealTargetSlot,
            pantryTracked = pantryTracked,
            quickCreateMerchant = quickCreateMerchant,
            groupSlots = groupSlots,
            dailyHost = dailyHost,
            purchaseHost = purchaseHost,
            activeMerchants = activeMerchants,
            groups = groups,
            priceCheckPlans = priceCheckPlans,
            keepAlivePending = keepAlivePending,
            refreshBatteryState = refreshBatteryState,
            onPickImage = pickers.pickImage,
            onQuickImport = { quickImportHint = ContextHint.FAVORITES },
            onOpenPoolRules = { showPoolRules = true },
            restoreArchivedMerchant = restoreArchivedMerchant,
            onPickFavorites = pickers.pickFavorites,
            onPickGroupList = pickers.pickGroupList,
        )
        val currentHomeSlots by rememberUpdatedState(homeSlots ?: defaultSlots)

        SmartCaptureDialogs(
            captureHost = captureHost,
            quickImportHint = quickImportHint,
            onHintChange = { quickImportHint = it },
            onCreateManually = { navController.navigate(AppRoutes.newMerchant(SupplyMode.DELIVERY)) },
            onPickImage = pickers.pickImage,
        )
        ProvincePickerDialogHost(provincePicker)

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
            PoolRulesHost(container, scope, dailyHost, preferences) { showPoolRules = false }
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
                    slots = currentHomeSlots,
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
                    mealPlanningPreferences = preferences.mealPlanning,
                    mealTargetEpochDay = mealTargetEpochDay,
                    mealTargetSlot = mealTargetSlot,
                    onMealTargetDateChange = { selected ->
                        mealTargetDayOffset = (selected - todayEpochDay.toLong()).toInt().coerceIn(0, 6)
                    },
                    onMealTargetSlotChange = { mealTargetSlot = it },
                    mealPlanningOnboardingPending = showMealOnboarding && !onboardingCompleted,
                    onOpenMealPlanningPreferences = {
                        scope.launch {
                            container.preferencesRepository.completeMealPlanningOnboarding()
                        }
                        navController.navigate(AppRoutes.MEAL_PLANNING_PREFERENCES)
                    },
                    onSkipMealPlanningOnboarding = {
                        scope.launch {
                            container.preferencesRepository.completeMealPlanningOnboarding()
                        }
                    },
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
                onPickFavorites = pickers.pickFavorites,
                onPickGroupList = pickers.pickGroupList,
                currentFavoritesImportUris = pickers.currentFavoritesImportUris,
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
                onOpenScreenshotImport = pickers.pickGroupList,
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
