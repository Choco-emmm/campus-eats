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
import androidx.compose.material3.SnackbarResult
import android.Manifest
import android.content.pm.PackageManager
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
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
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.campuseats.capture.ShareTextParser
import com.campuseats.capture.toLearningSnapshot
import com.campuseats.capture.FavoritesImportAnalysis
import com.campuseats.capture.ParsedBillOrder
import com.campuseats.capture.CaptureKind
import com.campuseats.capture.ContextHint
import com.campuseats.capture.SmartCaptureResult
import com.campuseats.capture.PendingCaptureInput
import com.campuseats.capture.CaptureRedirect
import com.campuseats.capture.asHint
import com.campuseats.capture.GroupBuyActiveOutcome
import com.campuseats.capture.MealCaptureResult
import com.campuseats.order.OrderRecognition
import com.campuseats.ui.capture.SmartCaptureSheet
import com.campuseats.ui.capture.CaptureRedirectBanner
import com.campuseats.ui.capture.KindPickerRow
import androidx.core.content.FileProvider
import java.io.File
import java.util.UUID
import com.campuseats.core.AppContainer
import com.campuseats.core.ChannelLaunchStatus
import com.campuseats.parser.L2AssistOutcome
import com.campuseats.parser.TokenUsage
import com.campuseats.parser.L2Draft
import com.campuseats.parser.WatchSourceType
import com.campuseats.recommend.RecommendationFilters
import com.campuseats.reminder.PriceCheckChainLauncher
import com.campuseats.storage.CaptureLead
import com.campuseats.storage.GroupBuyActivity
import com.campuseats.storage.GroupBuyActivityEntry
import com.campuseats.storage.groupBuyActivityEntry
import com.campuseats.storage.resolveChannelEntry
import com.campuseats.storage.HomeGroupSummary
import com.campuseats.storage.LeadSlotSelection
import com.campuseats.storage.TimeSource
import com.campuseats.storage.toLeadSlot
import com.campuseats.storage.MealInsights
import com.campuseats.storage.MealRecord
import com.campuseats.storage.MealRecordDraft
import com.campuseats.storage.MerchantProfile
import com.campuseats.storage.backup.BackupMode
import com.campuseats.storage.backup.ExportSummary
import com.campuseats.storage.backup.FullImportMode
import com.campuseats.storage.backup.ImportSummary
import com.campuseats.storage.PickupPoint
import com.campuseats.storage.PriceCheckPlan
import com.campuseats.storage.StanceSuggestion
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
import com.campuseats.ui.groupbuy.activityChanged
import com.campuseats.ui.groupbuy.activityDiffSummary
import com.campuseats.ui.groupbuy.GroupBuyActivityEditorScreen
import com.campuseats.ui.groupbuy.GroupBuyCaptureScreen
import com.campuseats.ui.groupbuy.GroupBuyCaptureUiState
import com.campuseats.ui.groupbuy.GroupBuyOrderEditorDialog
import com.campuseats.ui.groupbuy.GroupBuysAndLeadsSection
import com.campuseats.ui.groupbuy.GroupQuickCaptureBar
import com.campuseats.ui.groupbuy.UrgentGroupMealBanner
import com.campuseats.ui.groupbuy.activityPickupMemory
import com.campuseats.ui.groupbuy.offeredPickupPointsFor
import com.campuseats.ui.groupbuy.supportedPickupPointsFor
import com.campuseats.ui.home.HomeScreen
import com.campuseats.ui.home.HomeScreenSlots
import com.campuseats.ui.home.PendingPickupEntry
import com.campuseats.ui.meal.MealLedgerScreen
import com.campuseats.ui.meal.MealRecordEditorScreen
import com.campuseats.ui.meal.MealSuggestions
import com.campuseats.ui.meal.MerchantRecordsSection
import com.campuseats.ui.pantry.PantryMerchantSectionHost
import com.campuseats.ui.pantry.PantryScreenshotImportDialog
import com.campuseats.ui.pantry.PantryTabContent
import com.campuseats.ui.pantry.TrackedItemsEditorController
import com.campuseats.ui.pantry.TrackedItemsEditorDialogHost
import com.campuseats.ui.pantry.TrackedItemsSectionHost
import com.campuseats.ui.pantry.rememberPantryTrackedHost
import com.campuseats.ui.purchase.PurchaseAdviceEntryCard
import com.campuseats.ui.purchase.PurchaseAdviceGuideBar
import com.campuseats.ui.purchase.PurchaseAdviceSheet
import com.campuseats.ui.purchase.rememberPurchaseAdviceHost
import com.campuseats.ui.merchant.MerchantDetailScreen
import com.campuseats.ui.merchant.MerchantEditorScreen
import com.campuseats.ui.merchant.rememberWatchSourceBindingCoordinator
import com.campuseats.ui.merchant.MerchantManagementTab
import com.campuseats.ui.merchant.showQuickCreateRetraction
import com.campuseats.ui.merchant.FavoritesAiUi
import com.campuseats.ui.merchant.FavoritesImportScreen
import com.campuseats.ui.merchant.FavoritesImportUiState
import com.campuseats.ui.merchant.GroupListImportDialog
import com.campuseats.ui.merchant.NotificationSourceWizardDialog
import com.campuseats.ui.pricecheck.PriceCheckPlanEditorScreen
import com.campuseats.ui.pricecheck.PriceCheckPlanListScreen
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
import com.campuseats.ui.settings.DataBackupScreen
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
import com.campuseats.notify.ActiveNotificationSourceItem
import com.campuseats.notify.ActiveNotificationSourceMerger
import com.campuseats.notify.NotifySource
import com.campuseats.notify.NotificationHealthStatus
import com.campuseats.ui.share.ShareImportScreen
import com.campuseats.ui.share.ShareOrderPickScreen
import com.campuseats.ui.theme.CampusEatsTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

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
    const val GROUP_ACTIVITY_EDIT = "groupbuy/{activityId}/edit"
    const val SHARE_IMPORT = "share/import"
    const val SHARE_ORDER = "share/order"
    const val FAVORITES_IMPORT = "favorites/import"
    const val PANTRY_IMPORT = "pantry/import?uri={uri}"
    const val GROUP_LIST_IMPORT = "group-list/import?uri={uri}"
    const val PRICE_CHECK_PLANS = "pricecheck/plans"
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
    fun editGroupActivity(activityId: String): String = "groupbuy/$activityId/edit"
    fun priceCheckEdit(planId: String): String = "pricecheck/$planId/edit"
    fun mealCapture(uri: String): String = "capture/meal?uri=${Uri.encode(uri)}"

    fun groupCapture(uri: String): String = "capture/groupbuy?uri=${Uri.encode(uri)}"

    fun pantryImport(uri: String): String = "pantry/import?uri=${Uri.encode(uri)}"

    fun groupListImport(uri: String): String = "group-list/import?uri=${Uri.encode(uri)}"
}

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
    CampusEatsTheme {
        val navController = rememberNavController()
        val snackbarHostState = remember { SnackbarHostState() }
        val scope = rememberCoroutineScope()
        val context = LocalContext.current

        var consumedAlertActivityId by rememberSaveable { mutableStateOf<String?>(null) }
        LaunchedEffect(openGroupActivityId) {
            val target = openGroupActivityId
            if (target != null && target != consumedAlertActivityId) {
                consumedAlertActivityId = target
                navController.navigate(AppRoutes.editGroupActivity(target))
            }
        }

        var mealPrefill by remember { mutableStateOf<MealRecordDraft?>(null) }

        fun showMessage(message: String) {
            scope.launch {
                snackbarHostState.showSnackbar(message = message, duration = SnackbarDuration.Short)
            }
        }

        // 智能捕获路由结果：按目标类型分桶的预填草稿 / 落库结果，供对应编辑页直接消费。
        var prefilledGroupBuy by remember { mutableStateOf<GroupBuyActiveOutcome?>(null) }
        var prefilledMeal by remember { mutableStateOf<MealCaptureResult?>(null) }
        var prefilledOrder by remember { mutableStateOf<OrderRecognition?>(null) }
        var prefilledFavorites by remember { mutableStateOf<FavoritesImportAnalysis?>(null) }
        var captureRedirect by remember { mutableStateOf<CaptureRedirect?>(null) }
        var pendingCaptureInput by remember { mutableStateOf<PendingCaptureInput?>(null) }
        var captureKindPickerOpen by remember { mutableStateOf(false) }
        var smartCaptureSheetOpen by remember { mutableStateOf(false) }

        fun presentCapture(result: SmartCaptureResult, input: PendingCaptureInput) {
            when (result) {
                is SmartCaptureResult.NeedsKindSelection -> {
                    pendingCaptureInput = input
                    captureKindPickerOpen = true
                }
                is SmartCaptureResult.Routed -> {
                    pendingCaptureInput = input
                    captureRedirect = if (result.redirected) {
                        CaptureRedirect(result.kind, result.originalHint)
                    } else {
                        null
                    }
                    when (result.kind) {
                        CaptureKind.GROUP_BUY -> {
                            prefilledGroupBuy = result.payload?.groupBuy
                            navController.navigate(AppRoutes.groupCapture(input.imageUri.orEmpty()))
                        }
                        CaptureKind.MEAL -> {
                            prefilledMeal = result.payload?.meal
                            navController.navigate(AppRoutes.mealCapture(input.imageUri.orEmpty()))
                        }
                        CaptureKind.ORDER -> {
                            prefilledOrder = result.payload?.order
                            navController.navigate(AppRoutes.SHARE_ORDER)
                        }
                        CaptureKind.FAVORITES -> {
                            prefilledFavorites = result.payload?.favorites
                            navController.navigate(AppRoutes.FAVORITES_IMPORT)
                        }
                    }
                }
            }
        }

        fun runCaptureImage(uri: String, hint: ContextHint) {
            scope.launch {
                val result = runCatching { container.smartCaptureRouter.routeImage(uri, hint) }
                withContext(Dispatchers.Main.immediate) {
                    result.onSuccess { presentCapture(it, PendingCaptureInput(imageUri = uri)) }
                        .onFailure { showMessage(it.message ?: "识别失败") }
                }
            }
        }

        fun runCaptureImages(uris: List<String>, hint: ContextHint) {
            scope.launch {
                val result = runCatching { container.smartCaptureRouter.routeImages(uris, hint) }
                withContext(Dispatchers.Main.immediate) {
                    result.onSuccess {
                        presentCapture(
                            it,
                            PendingCaptureInput(imageUri = uris.firstOrNull(), imageUris = uris),
                        )
                    }
                        .onFailure { showMessage(it.message ?: "识别失败") }
                }
            }
        }

        fun runCaptureText(text: String, hint: ContextHint) {
            scope.launch {
                val result = runCatching { container.smartCaptureRouter.routeText(text, hint) }
                withContext(Dispatchers.Main.immediate) {
                    result.onSuccess { presentCapture(it, PendingCaptureInput(text = text)) }
                        .onFailure { showMessage(it.message ?: "识别失败") }
                }
            }
        }

        var cameraUri by remember { mutableStateOf<Uri?>(null) }
        val cameraLauncher = rememberLauncherForActivityResult(
            ActivityResultContracts.TakePicture()
        ) { success ->
            if (success) {
                cameraUri?.let { runCaptureImage(it.toString(), ContextHint.NONE) }
            }
        }

        fun launchCameraCapture() {
            runCatching {
                val dir = File(context.filesDir, "camera").apply { mkdirs() }
                val file = File(dir, "capture-${UUID.randomUUID()}.jpg")
                val uri = FileProvider.getUriForFile(context, "${context.packageName}.camera", file)
                cameraUri = uri
                cameraLauncher.launch(uri)
            }.onFailure { showMessage("相机不可用，请改用相册选择") }
        }

        /** 纠偏提示条「切回」：按先验类型重跑同一份输入。 */
        fun recaptureAs(kind: CaptureKind) {
            val input = pendingCaptureInput ?: return
            captureRedirect = null
            captureKindPickerOpen = false
            scope.launch {
                val result = runCatching {
                    when {
                        input.imageUris.size > 1 ->
                            container.smartCaptureRouter.routeImages(input.imageUris, kind.asHint())
                        input.isImage ->
                            container.smartCaptureRouter.routeImage(input.imageUri!!, kind.asHint())
                        else ->
                            container.smartCaptureRouter.routeText(input.text!!, kind.asHint())
                    }
                }
                withContext(Dispatchers.Main.immediate) {
                    result.onSuccess { presentCapture(it, input) }
                        .onFailure { showMessage(it.message ?: "识别失败") }
                }
            }
        }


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
        val pickupPoints by remember {
            container.pickupPointRepository.observeAll()
        }.collectAsState(initial = emptyList())

        fun supportedPickupPoints(merchantId: String?): List<PickupPoint> =
            supportedPickupPointsFor(watchSources, pickupPoints, merchantId)

        fun offeredPickupPoints(activity: GroupBuyActivity): List<PickupPoint> =
            offeredPickupPointsFor(activity, supportedPickupPoints(activity.merchantId))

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

        fun sourceIdForMerchant(merchantId: String?): String? =
            watchSources.filter { it.merchantId == merchantId }.singleOrNull()?.id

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

        var sourceWizardOpen by remember { mutableStateOf(false) }
        var sourceWizardCandidates by remember { mutableStateOf<List<ActiveNotificationSourceItem>>(emptyList()) }
        LaunchedEffect(sourceWizardOpen, auditLogs, watchSources) {
            if (!sourceWizardOpen) return@LaunchedEffect
            val systemSessions = runCatching { container.activeNotificationSource.activeSessions() }
                .getOrDefault(emptyList())
            sourceWizardCandidates = ActiveNotificationSourceMerger.merge(
                systemSessions = systemSessions,
                localLogs = auditLogs,
                boundNames = watchSources.map { it.sourceName }.toSet(),
                ignoredSources = preferences.ignoredSources.toSet(),
                clock = container.clock,
            )
        }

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
        val homeBookableActivities = remember(groupBuyActivities, todayEpochDay) {
            val now = container.clock.nowEpochMillis()
            groupBuyActivities.filter { activity ->
                HomeGroupSummary.isHomeBookable(activity, todayEpochDay.toLong(), now)
            }
        }

        // 首页「待取餐」：已跟团且未取餐的订单；活动停接 / 关闭与可订状态分别判断。
        val pendingPickupEntries = remember(groupBuyActivities, groupBuyOrders) {
            val byActivity = groupBuyActivities.associateBy { it.id }
            groupBuyOrders.mapNotNull { order ->
                val activity = byActivity[order.activityId]
                if (HomeGroupSummary.isPendingPickup(order, activity) && activity != null) {
                    PendingPickupEntry(
                        activity = activity,
                        order = order,
                        merchantName = merchantNames[activity.merchantId] ?: "商家已删除",
                    )
                } else {
                    null
                }
            }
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

        // 活动编辑页内嵌的商家编辑表单：覆盖层返回后活动草稿保持不变。
        val activityMerchantEditorSlot: @Composable (MerchantProfile, () -> Unit) -> Unit = { profile, onBack ->
            MerchantEditorScreen(
                existingProfile = profile,
                initialSupplyMode = profile.merchant.supplyMode,
                groups = groups,
                onBack = onBack,
                onCreateGroupInline = { groupName, onCreated ->
                    scope.launch {
                        runCatching { container.merchantRepository.createGroup(groupName) }
                            .onSuccess(onCreated)
                            .onFailure { showMessage(it.message ?: "创建分组失败") }
                    }
                },
                onSave = { draft ->
                    scope.launch {
                        runCatching { container.merchantRepository.updateMerchant(draft) }
                            .onSuccess {
                                watchSourceBinding.bindFlagged(it.merchant.id, draft)
                                onBack()
                                showMessage("已更新商家「${it.merchant.name}」")
                            }
                            .onFailure { showMessage(it.message ?: "更新失败") }
                    }
                },
            )
        }

        // 系统分享文本：无先验，直接交智能捕获路由判别意图。
        LaunchedEffect(sharedText) {
            if (!sharedText.isNullOrBlank()) {
                runCaptureText(sharedText, ContextHint.NONE)
            }
        }
        val incomingSharedUris = remember(sharedImageUris) {
            sharedImageUris.filter { it.isNotBlank() }.distinct()
        }
        // 系统分享图片：无先验，直接交智能捕获路由判别意图；不再弹 4 选 1 前置弹窗。
        LaunchedEffect(incomingSharedUris) {
            if (incomingSharedUris.isNotEmpty()) {
                runCaptureImages(incomingSharedUris, ContextHint.NONE)
            }
        }

        AppUpdateLaunchEffect(container.appUpdateService)

        val imagePicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
            if (uri != null) {
                // 今日 Tab 快捷识图：先验「用餐记录」，底层统一走智能捕获路由。
                runCaptureImage(uri.toString(), ContextHint.MEAL)
            }
        }

        val groupImagePicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
            if (uri != null) {
                // 开团 Tab 快捷识图：先验「开团活动」，底层统一走智能捕获路由。
                runCaptureImage(uri.toString(), ContextHint.GROUP_BUY)
            }
        }

        val groupListImportPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
            if (uri != null) {
                navController.navigate(AppRoutes.groupListImport(uri.toString()))
            }
        }

        var favoritesImportUris by remember { mutableStateOf<List<String>>(emptyList()) }
        val favoritesImportPicker = rememberLauncherForActivityResult(
            ActivityResultContracts.PickMultipleVisualMedia(9)
        ) { uris ->
            if (uris.isNotEmpty()) {
                favoritesImportUris = uris.map { it.toString() }
                // 商家 Tab 收藏清单导入：先验「店铺收藏」，底层统一走智能捕获路由。
                runCaptureImages(favoritesImportUris, ContextHint.FAVORITES)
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

        // 双模式 JSON 导入导出：文档选择走 SAF 启动器，读写经薄端口，核心逻辑在 BackupService。
        var pendingExport by remember { mutableStateOf<BackupMode?>(null) }
        var pendingImport by remember { mutableStateOf<PendingImport?>(null) }
        var exportSummary by remember { mutableStateOf<ExportSummary?>(null) }
        var lastImportSummary by remember { mutableStateOf<ImportSummary?>(null) }
        var snapshots by remember { mutableStateOf<List<String>>(emptyList()) }

        val createDocumentLauncher = rememberLauncherForActivityResult(
            ActivityResultContracts.CreateDocument("application/json")
        ) { uri ->
            val kind = pendingExport
            pendingExport = null
            if (uri == null || kind == null) return@rememberLauncherForActivityResult
            scope.launch {
                runCatching {
                    val file = when (kind) {
                        BackupMode.TEMPLATE -> container.backupService.exportTemplate()
                        BackupMode.FULL -> container.backupService.exportFull()
                    }
                    val text = container.backupService.encode(file)
                    val store = container.backupDocumentStore ?: error("文档存储未初始化")
                    store.writeText(uri.toString(), text)
                    ExportSummary.from(file)
                }.onSuccess { summary ->
                    exportSummary = summary
                    showMessage(exportResultMessage(kind, summary))
                }.onFailure { showMessage(it.message ?: "导出失败") }
            }
        }

        val openDocumentLauncher = rememberLauncherForActivityResult(
            ActivityResultContracts.OpenDocument()
        ) { uri ->
            val pending = pendingImport
            pendingImport = null
            if (uri == null || pending == null) return@rememberLauncherForActivityResult
            scope.launch {
                runCatching {
                    val store = container.backupDocumentStore ?: error("文档存储未初始化")
                    val text = store.readText(uri.toString())
                    val file = container.backupService.decode(text)
                    when (pending) {
                        PendingImport.Template -> container.backupService.importTemplate(file)
                        is PendingImport.Full -> container.backupService.importFull(
                            file, pending.mode, container.backupFileStore,
                        )
                    }
                }.onSuccess { summary ->
                    lastImportSummary = summary
                    snapshots = container.backupService.listSnapshots(container.backupFileStore)
                    showMessage(importResultMessage(pending, summary))
                }.onFailure { showMessage(it.message ?: "导入失败") }
            }
        }

        fun exportTemplate() {
            pendingExport = BackupMode.TEMPLATE
            createDocumentLauncher.launch("campus-eats-template.json")
        }

        fun exportFull() {
            pendingExport = BackupMode.FULL
            createDocumentLauncher.launch("campus-eats-backup.json")
        }

        fun importTemplate() {
            pendingImport = PendingImport.Template
            openDocumentLauncher.launch(arrayOf("application/json", "text/plain"))
        }

        fun importFull(mode: FullImportMode) {
            pendingImport = PendingImport.Full(mode)
            openDocumentLauncher.launch(arrayOf("application/json", "text/plain"))
        }

        fun rollbackToSnapshot(name: String) {
            scope.launch {
                runCatching {
                    container.backupService.restoreSnapshot(name, container.backupFileStore)
                }.onSuccess { summary ->
                    lastImportSummary = summary
                    snapshots = container.backupService.listSnapshots(container.backupFileStore)
                    showMessage("已回滚到快照：$name；退路快照：${summary.snapshotName ?: "未知"}")
                }.onFailure { showMessage(it.message ?: "回滚失败") }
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
            groupActivityContent = { merchants ->
                GroupBuysAndLeadsSection(
                    activities = groupBuyActivities,
                    leads = pendingLeads,
                    merchants = merchants,
                    onQuickCreateMerchant = quickCreateMerchant,
                    recentMerchantIds = recentMerchantIds,
                    zoneId = container.clock.zoneId(),
                    nowEpochMillis = container.clock.nowEpochMillis(),
                    onConvertLead = { lead, merchantIdOverride, selections, summary, bindAsSource, rememberAlias ->
                        scope.launch {
                            var manuallyCompleted = false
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
                                // 学习反馈样本：人工补全了时间 / 场次记核实补全（高权重）；未改动直接确认记正向样本。
                                manuallyCompleted = effectiveSelections.any { it.manualTimes.isNotEmpty() }
                                createdActivities.forEach { activity ->
                                    runCatching {
                                        if (manuallyCompleted) {
                                            container.merchantLearningService.recordVerifyCompleted(
                                                activity.merchantId,
                                                activity.toLearningSnapshot(),
                                                activity.summary,
                                            )
                                        } else {
                                            container.merchantLearningService.recordVerifyConfirmed(
                                                activity.merchantId,
                                                activity.toLearningSnapshot(),
                                                activity.summary,
                                            )
                                        }
                                    }
                                }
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
                            }
                                .onSuccess {
                                    container.groupBuyReminderScheduler.rescheduleAll()
                                    showMessage(
                                        if (manuallyCompleted) "已记住本次核实，下次落团自动参考"
                                        else "已生成开团活动",
                                    )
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
                            showMessage("已丢弃该线索")
                        }
                    },
                    onOpenActivity = { activity ->
                        navController.navigate(AppRoutes.editGroupActivity(activity.id))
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
                        scope.launch {
                            // 误判删除负样本：仅记录 AI / 本地规则自动落库的活动；人工改过的活动删除不进样本。
                            runCatching {
                                if (!activity.manuallyEdited) {
                                    container.merchantLearningService.recordFalsePositiveDelete(
                                        activity.merchantId,
                                        activity.toLearningSnapshot(),
                                        activity.summary,
                                    )
                                }
                            }
                            container.groupBuyReminderScheduler.onActivityDeleted(activity)
                            container.groupBuyRepository.delete(activity.id)
                            showMessage("已记录误判，后续同类消息会跳过")
                        }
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
                    onToggleCalendarSync = { enabled ->
                        scope.launch {
                            container.preferencesRepository.setCalendarSyncEnabled(enabled)
                            container.groupBuyReminderScheduler.onCalendarSyncToggled(enabled)
                        }
                    },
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
                        scope.launch {
                            val activity = groupBuyActivities.firstOrNull { it.id == draft.activityId }
                            val merchantName = activity?.merchantId?.let { merchantNames[it] } ?: "商家"
                            runCatching {
                                container.groupBuyOrderFulfillmentService.save(draft, merchantName)
                            }
                                .onSuccess {
                                    activity?.let { pickupMemory(it) }?.sourceId?.let { sid ->
                                        container.watchSourceRepository.setLastPickupPointId(
                                            sid,
                                            draft.pickupPointId,
                                        )
                                    }
                                    showMessage("已保存跟团订单")
                                }
                                .onFailure { showMessage(it.message ?: "保存跟团订单失败") }
                        }
                    },
                    onSaveQuickOrder = { draft, merchantId ->
                        scope.launch {
                            val merchantName = merchantNames[merchantId] ?: "商家"
                            runCatching {
                                container.groupBuyOrderFulfillmentService.save(draft, merchantName, merchantId)
                            }
                                .onSuccess { showMessage("已保存跟团订单") }
                                .onFailure { showMessage(it.message ?: "保存跟团订单失败") }
                        }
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
                    pickupPointsForMerchant = { mid -> supportedPickupPoints(mid) },
                    rememberedPickupPointIdForMerchant = { mid -> rememberedPickupPointId(mid) },
                    rememberedPickupPointIdForActivity = { act -> pickupMemory(act)?.lastPickupPointId },
                    onAddPickupFavorite = { name -> addPickupFavorite(name) },
                    pickupPointName = { id -> pickupPoints.find { it.id == id }?.name },
                )
            },
            pantryBody = { bodyModifier, contentPadding ->
                PantryTabContent(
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

        val defaultRecordsSlot: @Composable (String) -> Unit = { merchantId ->
            MerchantRecordsHost(
                container = container,
                merchantId = merchantId,
                onAddRecord = { navController.navigate(AppRoutes.newMealRecord(merchantId)) },
                onEditRecord = { record ->
                    navController.navigate(AppRoutes.editMealRecord(record.id, merchantId))
                },
                onAcceptSuggestion = { suggestion ->
                    scope.launch {
                        container.merchantRepository.updateStance(suggestion.merchantId, suggestion.suggestedStance)
                        dailyHost.markDirty()
                        showMessage("已更新商家印象为「${suggestion.suggestedStance.displayName}」")
                    }
                },
            )
        }

        if (showQuickImportDialog) {
            QuickImportDialog(
                onDismiss = { showQuickImportDialog = false },
                onParse = { text ->
                    showQuickImportDialog = false
                    // 粘贴文本先验由入口决定（今日快捷入库 = 店铺收藏；全局 + = 无先验）。
                    runCaptureText(text, quickImportHint)
                },
                onCreateManually = {
                    showQuickImportDialog = false
                    navController.navigate(AppRoutes.newMerchant(SupplyMode.DELIVERY))
                },
            )
        }

        // 顶栏全局「+」面板：选图 / 拍照 / 粘贴群文本。
        if (smartCaptureSheetOpen) {
            SmartCaptureSheet(
                onPickImage = {
                    smartCaptureSheetOpen = false
                    imagePicker.launch(
                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                    )
                },
                onCaptureCamera = {
                    smartCaptureSheetOpen = false
                    launchCameraCapture()
                },
                onPasteText = {
                    smartCaptureSheetOpen = false
                    quickImportHint = ContextHint.NONE
                    showQuickImportDialog = true
                },
                onDismiss = { smartCaptureSheetOpen = false },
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
                onDismiss = { purchaseHost.dismiss() },
            )
        }

        if (sourceWizardOpen) {
            NotificationSourceWizardDialog(
                candidates = sourceWizardCandidates,
                merchants = activeMerchants,
                zoneId = container.clock.zoneId(),
                onQuickCreateMerchant = quickCreateMerchant,
                onConfirm = { drafts ->
                    scope.launch {
                        runCatching {
                            container.watchSourceRepository.bindGroupListSources(drafts, preferences.globalKeywords)
                        }.onSuccess { saved ->
                            sourceWizardOpen = false
                            showMessage("已绑定 ${saved.size} 个发团来源")
                        }.onFailure { showMessage(it.message ?: "批量建源失败") }
                    }
                },
                onDismiss = { sourceWizardOpen = false },
                onOpenScreenshotImport = {
                    sourceWizardOpen = false
                    groupListImportPicker.launch(
                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
                    )
                },
            )
        }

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
                    captureRedirect?.let { redirect ->
                        CaptureRedirectBanner(
                            redirect = redirect,
                            onSwitchBack = { recaptureAs(redirect.target) },
                            onDismiss = { captureRedirect = null },
                        )
                    }
                    if (captureKindPickerOpen) {
                        KindPickerRow(onPick = { recaptureAs(it) })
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
                            onOpenSmartCapture = { smartCaptureSheetOpen = true },
                            onOpenPoolRules = { showPoolRules = true },
                            pantryUrgent = pantryTracked.urgent,
                            pantryStock = pantryTracked.stock,
                            pantryMerchantNames = activeMerchants.associate { it.merchant.id to it.merchant.name },
                            todayEpochDay = todayEpochDay,
                            zoneId = container.clock.zoneId(),
                            bookableActivities = homeBookableActivities,
                            pendingPickupEntries = pendingPickupEntries,
                            homeMerchantNames = merchantNames,
                            onOpenGroupActivity = { activity ->
                                navController.navigate(AppRoutes.editGroupActivity(activity.id))
                            },
                            pickupPointName = { id -> pickupPoints.find { it.id == id }?.name },
                        )
                    }

                    composable(AppRoutes.MERCHANTS) {
                        MerchantManagementTab(
                            container = container,
                            groups = groups,
                            onOpenDetail = { id -> navController.navigate(AppRoutes.merchantDetail(id)) },
                            onLaunchPreferred = { profile -> guide.launchPreferred(profile, skipGuide = preferences.copyGuideDirectJump) },
                            onEditMerchant = { id -> navController.navigate(AppRoutes.merchantEdit(id)) },
                            onCreateMerchant = { navController.navigate(AppRoutes.newMerchant()) },
                            onCreateGroup = { groupName ->
                                scope.launch {
                                    runCatching { container.merchantRepository.createGroup(groupName) }
                                        .onFailure { showMessage(it.message ?: "创建分组失败") }
                                }
                            },
                            onDeleteGroup = { groupId ->
                                scope.launch {
                                    container.merchantRepository.deleteGroup(groupId)
                                }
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
                            onBack = { navController.popBackStack() },
                        )
                    }

                    composable(AppRoutes.FAVORITES_IMPORT) {
                        var retryToken by remember { mutableStateOf(0) }
                        val imageUris = favoritesImportUris
                        val prefilled = prefilledFavorites
                        val baseState by produceState<FavoritesImportUiState>(
                            initialValue = FavoritesImportUiState.Loading,
                            imageUris,
                            retryToken,
                        ) {
                            value = FavoritesImportUiState.Loading
                            value = when {
                                prefilled != null -> FavoritesImportUiState.Ready(
                                    items = container.favoritesImportService.buildPreview(prefilled),
                                    warnings = prefilled.warnings,
                                    rawText = prefilled.rawText,
                                    fallbackHint = prefilled.fallbackHint,
                                )
                                else -> container.favoritesImportService.analyze(imageUris).fold(
                                    onSuccess = { analysis ->
                                        FavoritesImportUiState.Ready(
                                            items = container.favoritesImportService.buildPreview(analysis),
                                            warnings = analysis.warnings,
                                            rawText = analysis.rawText,
                                            fallbackHint = analysis.fallbackHint,
                                        )
                                    },
                                    onFailure = { error ->
                                        when (error) {
                                            is VisionEntryDisabledException ->
                                                FavoritesImportUiState.Disabled(visionDisabledMessage(error.reason))
                                            else -> FavoritesImportUiState.Failed(error.message ?: "识别失败")
                                        }
                                    },
                                )
                            }
                        }
                        LaunchedEffect(baseState) { prefilledFavorites = null }
                        var aiItems by remember(imageUris) {
                            mutableStateOf<List<com.campuseats.capture.FavoritesImportPreviewItem>>(emptyList())
                        }
                        var aiState by remember(imageUris) { mutableStateOf<FavoritesAiUi>(FavoritesAiUi.Idle) }
                        val displayState = when (val current = baseState) {
                            is FavoritesImportUiState.Ready ->
                                current.copy(items = current.items + aiItems)
                            else -> current
                        }

                        FavoritesImportScreen(
                            state = displayState,
                            aiState = aiState,
                            onBack = { navController.popBackStack() },
                            onRetry = { retryToken += 1 },
                            onAssistAi = {
                                val current = baseState
                                if (current is FavoritesImportUiState.Ready) {
                                    scope.launch {
                                        aiState = FavoritesAiUi.Running
                                        container.favoritesImportService
                                            .assistWithAi(current.rawText, platformHint = null)
                                            .onSuccess { candidates ->
                                                val known = (current.items + aiItems)
                                                    .map { com.campuseats.capture.FavoritesImportParser.normalizeName(it.name) }
                                                    .toSet()
                                                val extras = container.favoritesImportService.buildPreview(
                                                    FavoritesImportAnalysis(
                                                        candidates = candidates,
                                                        warnings = emptyList(),
                                                        rawText = "",
                                                    )
                                                ).filter {
                                                    com.campuseats.capture.FavoritesImportParser.normalizeName(it.name) !in known
                                                }
                                                aiItems = aiItems + extras
                                                aiState = FavoritesAiUi.Loaded(extras.size)
                                            }
                                            .onFailure {
                                                aiState = FavoritesAiUi.Failed(it.message ?: "AI 辅助解析失败")
                                            }
                                    }
                                }
                            },
                            onOpenAiSettings = { navController.navigate(AppRoutes.BYOK_SETTINGS) },
                            onSave = { decisions ->
                                scope.launch {
                                    runCatching { container.favoritesImportService.save(decisions) }
                                        .onSuccess { summary ->
                                            withContext(Dispatchers.Main.immediate) {
                                                navController.popBackStack()
                                            }
                                            showMessage(
                                                "已导入 ${summary.total} 家（新建 ${summary.created}，合并 ${summary.merged}）"
                                            )
                                        }
                                        .onFailure { showMessage(it.message ?: "导入失败") }
                                }
                            },
                        )
                    }

                    composable(
                        route = AppRoutes.MERCHANT_NEW,
                        arguments = listOf(
                            navArgument("supplyMode") {
                                type = NavType.StringType
                                defaultValue = SupplyMode.DELIVERY.code
                            }
                        ),
                    ) { backStackEntry ->
                        val initialModeName = backStackEntry.arguments?.getString("supplyMode")
                        val initialMode = SupplyMode.fromCode(initialModeName ?: SupplyMode.DELIVERY.code)

                        MerchantEditorScreen(
                            existingProfile = null,
                            initialSupplyMode = initialMode,
                            groups = groups,
                            onBack = { navController.popBackStack() },
                            onCreateGroupInline = { groupName, onCreated ->
                                scope.launch {
                                    runCatching { container.merchantRepository.createGroup(groupName) }
                                        .onSuccess(onCreated)
                                        .onFailure { showMessage(it.message ?: "创建分组失败") }
                                }
                            },
                            onSave = { draft ->
                                scope.launch {
                                    runCatching { container.merchantRepository.createMerchant(draft) }
                                        .onSuccess {
                                            watchSourceBinding.bindFlagged(it.merchant.id, draft)
                                            withContext(Dispatchers.Main.immediate) {
                                                navController.popBackStack()
                                            }
                                            showMessage("已保存商家「${it.merchant.name}」")
                                        }
                                        .onFailure { showMessage(it.message ?: "保存失败") }
                                }
                            },
                        )
                    }

                    composable(
                        route = AppRoutes.MERCHANT_DETAIL,
                        arguments = listOf(navArgument("merchantId") { type = NavType.StringType }),
                    ) { backStackEntry ->
                        val merchantId = backStackEntry.arguments?.getString("merchantId").orEmpty()
                        val profile by remember(merchantId) {
                            container.merchantRepository.observeMerchant(merchantId)
                        }.collectAsState(initial = null)
                        val pantryForMerchant by remember(merchantId) {
                            container.pantryRepository.observeForMerchant(merchantId)
                        }.collectAsState(initial = emptyList())
                        val trackedForMerchant by remember(merchantId) {
                            container.trackedItemRepository.observeForMerchant(merchantId)
                        }.collectAsState(initial = emptyList())
                        val suspectedForMerchant by remember(merchantId) {
                            container.merchantSuspectedRuleRepository.observeActive(merchantId)
                        }.collectAsState(initial = emptyList())
                        val trackedEditor = remember(merchantId) { TrackedItemsEditorController() }

                        MerchantDetailScreen(
                            profile = profile,
                            onBack = { navController.popBackStack() },
                            onEdit = { navController.navigate(AppRoutes.merchantEdit(merchantId)) },
                            onUpdateStance = { newStance ->
                                scope.launch {
                                    container.merchantRepository.updateStance(merchantId, newStance)
                                    dailyHost.markDirty()
                                    showMessage("已更新商家印象为「${newStance.displayName}」")
                                }
                            },
                            onMarkOpenToday = {
                                scope.launch {
                                    container.merchantRepository.markOpenToday(merchantId)
                                    dailyHost.markDirty()
                                    showMessage("已标记该商家今日出摊")
                                }
                            },
                            todayEpochDay = todayEpochDay,
                            onToggleArchive = { archived -> archiveMerchant(merchantId, archived) },
                            onUpdateBookingWindowRules = { rules ->
                                scope.launch {
                                    container.merchantRepository.updateBookingWindowRules(merchantId, rules)
                                    dailyHost.markDirty()
                                    showMessage("已更新常用预订窗口（${rules.size} 条规则）")
                                }
                            },
                            onSoftDelete = {
                                scope.launch {
                                    container.merchantRepository.softDeleteMerchant(merchantId)
                                    withContext(Dispatchers.Main.immediate) {
                                        navController.popBackStack()
                                    }
                                    val result = snackbarHostState.showSnackbar(
                                        message = "已删除商家",
                                        actionLabel = "撤销",
                                        duration = SnackbarDuration.Short,
                                    )
                                    if (result == SnackbarResult.ActionPerformed) {
                                        container.merchantRepository.restoreMerchant(merchantId)
                                    }
                                }
                            },
                            onLaunchChannel = { entry ->
                                guide.launchChannel(
                                    entry,
                                    profile?.merchant?.name,
                                    skipGuide = preferences.copyGuideDirectJump,
                                )
                            },
                            onLaunchNoteUrl = { url ->
                                val outcome = container.channelLauncher.launchNoteUrl(url)
                                showMessage(outcome.message)
                            },
                            watchSources = watchSources.filter { it.merchantId == merchantId },
                            pickupPoints = pickupPoints,
                            suspectedRules = suspectedForMerchant,
                            onPromoteSuspectedRule = { ruleId ->
                                scope.launch {
                                    runCatching {
                                        container.merchantOperatingProfileService.promoteRule(merchantId, ruleId)
                                    }.onFailure { showMessage(it.message ?: "锁定规则失败") }
                                        .onSuccess { showMessage("已锁定为规则") }
                                }
                            },
                            onIgnoreSuspectedRule = { ruleId ->
                                scope.launch {
                                    runCatching {
                                        container.merchantOperatingProfileService.ignoreRule(merchantId, ruleId)
                                    }.onFailure { showMessage(it.message ?: "屏蔽失败") }
                                        .onSuccess { showMessage("已划掉屏蔽") }
                                }
                            },
                            globalKeywords = preferences.globalKeywords,
                            onAddWatchSource = { mid, name, type, keywordList, pointIds ->
                                watchSourceBinding.addSource(mid, name, type, keywordList, pointIds)
                            },
                            onUpdateWatchSource = { id, name, keywordList, pointIds ->
                                scope.launch {
                                    runCatching {
                                        container.watchSourceRepository.updateSource(id, name, keywordList, pointIds)
                                    }.onFailure { showMessage(it.message ?: "更新发团来源失败") }
                                }
                            },
                            onToggleWatchSource = { id, enabled ->
                                scope.launch {
                                    runCatching {
                                        container.watchSourceRepository.setEnabled(id, enabled)
                                    }.onFailure { showMessage(it.message ?: "更新发团来源失败") }
                                }
                            },
                            onToggleSignalCreatesActivity = { id, enabled ->
                                scope.launch {
                                    runCatching {
                                        container.watchSourceRepository.setSignalCreatesActivity(id, enabled)
                                    }.onFailure { showMessage(it.message ?: "更新信号即开团失败") }
                                }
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
                            onDeleteWatchSource = { id ->
                                scope.launch {
                                    runCatching { container.watchSourceRepository.delete(id) }
                                        .onFailure { showMessage(it.message ?: "解绑发团来源失败") }
                                }
                            },
                            onAddPickupPoint = { name -> addPickupFavorite(name) },
                            recordsSlot = merchantRecordsSlot ?: defaultRecordsSlot,
                            pantrySlot = { mid ->
                                PantryMerchantSectionHost(
                                    merchantId = mid,
                                    merchants = activeMerchants,
                                    items = pantryForMerchant,
                                    todayEpochDay = todayEpochDay,
                                    onConsume = pantryTracked::consumePantry,
                                    onLogMeal = pantryTracked::logPantryMeal,
                                    onSaveDraft = pantryTracked::savePantryDraft,
                                    onQuickCreateMerchant = quickCreateMerchant,
                                )
                            },
                            trackedSlot = { mid ->
                                TrackedItemsSectionHost(
                                    merchantId = mid,
                                    items = trackedForMerchant,
                                    controller = trackedEditor,
                                    onSaveDraft = pantryTracked::saveTrackedDraft,
                                    onSetTag = pantryTracked::setTrackedTag,
                                    onDelete = pantryTracked::deleteTracked,
                                )
                            },
                        )

                        // 编辑器弹窗在路由级、滚动容器之外发射，避免弹窗挂载在 verticalScroll 子树内触发重组循环。
                        TrackedItemsEditorDialogHost(
                            merchantId = merchantId,
                            controller = trackedEditor,
                            onSaveDraft = pantryTracked::saveTrackedDraft,
                        )
                    }

                    composable(
                        route = AppRoutes.MERCHANT_EDIT,
                        arguments = listOf(navArgument("merchantId") { type = NavType.StringType }),
                    ) { backStackEntry ->
                        val merchantId = backStackEntry.arguments?.getString("merchantId").orEmpty()
                        val profile by remember(merchantId) {
                            container.merchantRepository.observeMerchant(merchantId)
                        }.collectAsState(initial = null)

                        if (profile != null) {
                            MerchantEditorScreen(
                                existingProfile = profile,
                                initialSupplyMode = profile!!.merchant.supplyMode,
                                groups = groups,
                                onBack = { navController.popBackStack() },
                                onCreateGroupInline = { groupName, onCreated ->
                                    scope.launch {
                                        runCatching { container.merchantRepository.createGroup(groupName) }
                                            .onSuccess(onCreated)
                                            .onFailure { showMessage(it.message ?: "创建分组失败") }
                                    }
                                },
                                onSave = { draft ->
                                    scope.launch {
                                        runCatching { container.merchantRepository.updateMerchant(draft) }
                                            .onSuccess {
                                                watchSourceBinding.bindFlagged(it.merchant.id, draft)
                                                withContext(Dispatchers.Main.immediate) {
                                                    navController.popBackStack()
                                                }
                                                showMessage("已更新商家「${it.merchant.name}」")
                                            }
                                            .onFailure { showMessage(it.message ?: "更新失败") }
                                    }
                                },
                            )
                        }
                    }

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
                                onBack = { navController.popBackStack() },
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
                            onBack = { navController.popBackStack() },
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
                        val prefilled = prefilledMeal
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
                        LaunchedEffect(state) { prefilledMeal = null }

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

                    composable(
                        route = AppRoutes.GROUP_CAPTURE,
                        arguments = listOf(navArgument("uri") { type = NavType.StringType }),
                    ) { backStackEntry ->
                        val imageUri = backStackEntry.arguments?.getString("uri").orEmpty()
                        var retryToken by remember { mutableStateOf(0) }
                        val activeImportScope = rememberCoroutineScope()
                        val prefilled = prefilledGroupBuy
                        val groupState by produceState<GroupBuyCaptureUiState>(
                            initialValue = GroupBuyCaptureUiState.Loading,
                            imageUri,
                            retryToken,
                        ) {
                            value = GroupBuyCaptureUiState.Loading
                            value = when {
                                prefilled != null -> GroupBuyCaptureUiState.ActiveImport(prefilled)
                                else -> runCatching { container.groupBuyActiveImportService.analyzeImage(imageUri) }
                                    .fold(
                                        onSuccess = { result ->
                                            result.fold(
                                                onSuccess = { outcome -> GroupBuyCaptureUiState.ActiveImport(outcome) },
                                                onFailure = { error ->
                                                    when (error) {
                                                        is VisionEntryDisabledException ->
                                                            GroupBuyCaptureUiState.Disabled(visionDisabledMessage(error.reason))
                                                        else -> GroupBuyCaptureUiState.Failed(error.message ?: "识别失败")
                                                    }
                                                },
                                            )
                                        },
                                        onFailure = { error ->
                                            when (error) {
                                                is VisionEntryDisabledException ->
                                                    GroupBuyCaptureUiState.Disabled(visionDisabledMessage(error.reason))
                                                else -> GroupBuyCaptureUiState.Failed(error.message ?: "识别失败")
                                            }
                                        },
                                    )
                            }
                        }
                        LaunchedEffect(groupState) { prefilledGroupBuy = null }

                        GroupBuyCaptureScreen(
                            state = groupState,
                            onBack = { navController.popBackStack() },
                            onRetry = { retryToken += 1 },
                            onOpenAiSettings = { navController.navigate(AppRoutes.BYOK_SETTINGS) },
                            onConfirmPending = { pending, merchantId ->
                                activeImportScope.launch {
                                    runCatching {
                                        container.groupBuyActiveImportService.confirmPending(pending, merchantId)
                                    }
                                    retryToken += 1
                                }
                            },
                        )
                    }

                    composable(AppRoutes.SHARE_IMPORT) {
                        ShareImportScreen(
                            sharedText = (quickImportText ?: sharedText).orEmpty(),
                            candidates = sharedCandidates,
                            merchants = activeMerchants,
                            onBack = { navController.popBackStack() },
                            onAttachToMerchant = { candidate, merchantId ->
                                scope.launch {
                                    runCatching {
                                        container.merchantShareImporter.attachToExisting(candidate, merchantId)
                                    }
                                        .onSuccess {
                                            withContext(Dispatchers.Main.immediate) {
                                                navController.popBackStack()
                                            }
                                            showMessage("已把${candidate.platform.displayName}入口挂到该商家")
                                        }
                                        .onFailure { showMessage(it.message ?: "挂载失败") }
                                }
                            },
                            onCreateMerchant = { candidate, name ->
                                scope.launch {
                                    runCatching {
                                        container.merchantShareImporter.createMerchant(candidate, name)
                                    }
                                        .onSuccess {
                                            withContext(Dispatchers.Main.immediate) {
                                                navController.popBackStack()
                                            }
                                            showMessage("已新建商家并保存入口")
                                        }
                                        .onFailure { showMessage(it.message ?: "新建失败") }
                                }
                            },
                        )
                    }

                    composable(AppRoutes.SHARE_ORDER) {
                        var pickedActivity by remember { mutableStateOf<com.campuseats.storage.GroupBuyActivity?>(null) }
                        ShareOrderPickScreen(
                            activities = groupBuyActivities
                                .filter { !it.isClosed }
                                .sortedByDescending { it.createdAtEpochMillis },
                            merchantNames = merchantNames,
                            onBack = { navController.popBackStack() },
                            onPick = { activity -> pickedActivity = activity },
                        )
                        pickedActivity?.let { activity ->
                            GroupBuyOrderEditorDialog(
                                activityId = activity.id,
                                existing = null,
                                zoneId = container.clock.zoneId(),
                                nowEpochMillis = container.clock.nowEpochMillis(),
                                defaultDestinationProvince = preferences.defaultProvince,
                                photoPort = container.mealPhotoPort,
                                recognition = container.orderRecognitionService,
                                initialPrefill = prefilledOrder?.aiPrefill ?: prefilledOrder?.offline,
                                aiConfigured = preferences.l2BaseUrl.isNotBlank() &&
                                    preferences.l2ModelName.isNotBlank() &&
                                    container.l2SecretStore.read() != null,
                                visionDecision = visionDecision,
                                onOpenAiSettings = { navController.navigate(AppRoutes.BYOK_SETTINGS) },
                                onDismiss = {
                                    pickedActivity = null
                                    prefilledOrder = null
                                },
                                pickupSupportedPoints = offeredPickupPoints(activity),
                                rememberedPickupPointId = pickupMemory(activity)?.lastPickupPointId,
                                onAddPickupFavorite = { name -> addPickupFavorite(name) },
                                onSave = { draft ->
                                    scope.launch {
                                        val merchantName = merchantNames[activity.merchantId] ?: "商家"
                                        runCatching {
                                            container.groupBuyOrderFulfillmentService.save(draft, merchantName)
                                        }
                                            .onSuccess {
                                                pickupMemory(activity)?.sourceId?.let { sid ->
                                                    container.watchSourceRepository.setLastPickupPointId(
                                                        sid,
                                                        draft.pickupPointId,
                                                    )
                                                }
                                                pickedActivity = null
                                                withContext(Dispatchers.Main.immediate) {
                                                    navController.popBackStack()
                                                }
                                                showMessage("已保存跟团订单")
                                            }
                                            .onFailure { showMessage(it.message ?: "保存跟团订单失败") }
                                    }
                                },
                            )
                        }
                    }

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

                    composable(
                        route = AppRoutes.GROUP_LIST_IMPORT,
                        arguments = listOf(navArgument("uri") {
                            type = NavType.StringType
                            defaultValue = ""
                        }),
                    ) { backStackEntry ->
                        val imageUri = backStackEntry.arguments?.getString("uri").orEmpty()
                        GroupListImportDialog(
                            merchants = activeMerchants,
                            recognition = container.groupListImportService,
                            photoPort = container.mealPhotoPort,
                            visionDecision = visionDecision,
                            onOpenAiSettings = { navController.navigate(AppRoutes.BYOK_SETTINGS) },
                            onDismiss = { navController.popBackStack() },
                            onConfirm = { decisions ->
                                scope.launch {
                                    runCatching {
                                        container.groupListImportService.save(decisions, preferences.globalKeywords)
                                    }.onSuccess { summary ->
                                        withContext(Dispatchers.Main.immediate) {
                                            navController.popBackStack()
                                        }
                                        showMessage("已绑定 ${summary.bound} 个发团来源")
                                    }.onFailure {
                                        showMessage(it.message ?: "导入失败")
                                    }
                                }
                            },
                            onQuickCreateMerchant = quickCreateMerchant,
                            initialImageUri = imageUri,
                        )
                    }

                    composable(AppRoutes.BACKUP) {
                        LaunchedEffect(Unit) {
                            snapshots = container.backupService.listSnapshots(container.backupFileStore)
                        }
                        DataBackupScreen(
                            onBack = { navController.popBackStack() },
                            onExportTemplate = { exportTemplate() },
                            onImportTemplate = { importTemplate() },
                            onExportFull = { exportFull() },
                            onImportFull = { mode -> importFull(mode) },
                            exportSummary = exportSummary,
                            snapshots = snapshots,
                            lastImportSummary = lastImportSummary,
                            onRollback = { name -> rollbackToSnapshot(name) },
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
                            onSave = { url, model, key ->
                                scope.launch {
                                    runCatching {
                                        container.preferencesRepository.updateL2Config(url, model)
                                        if (key.isNotBlank()) container.l2SecretStore.write(key)
                                    }.onSuccess {
                                        keyConfigured = true
                                        showMessage("AI 模型设置已保存")
                                    }.onFailure { showMessage(it.message ?: "保存失败") }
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
                            onOpenKeywordLexicon = {
                                navController.navigate(AppRoutes.SETTINGS_KEYWORDS)
                            },
                            onClearAuditLogs = {
                                scope.launch { container.captureAuditLogRepository.clearAll() }
                            },
                            onOpenSourceWizard = { sourceWizardOpen = true },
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

                    composable(AppRoutes.PRICE_CHECK_PLANS) {
                        PriceCheckPlanListScreen(
                            plans = priceCheckPlans,
                            onBack = { navController.popBackStack() },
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

                    composable(AppRoutes.GROUP_ACTIVITY_NEW) {
                        GroupBuyActivityEditorScreen(
                            merchants = activeMerchants,
                            existing = null,
                            zoneId = container.clock.zoneId(),
                            nowEpochMillis = container.clock.nowEpochMillis(),
                            defaultLeadMinutes = preferences.defaultReminderLeadMinutes,
                            recentMerchantIds = recentMerchantIds,
                            existingTags = existingActivityTags,
                            onQuickCreateMerchant = quickCreateMerchant,
                            merchantEditorSlot = activityMerchantEditorSlot,
                            pickupPointsForMerchant = { mid -> supportedPickupPoints(mid) },
                            rememberedPickupPointIdForMerchant = { mid -> rememberedPickupPointId(mid) },
                            onAddPickupFavorite = { name -> addPickupFavorite(name) },
                            onConfigurePickupPoints = { mid ->
                                navController.navigate(
                                    mid?.let { AppRoutes.merchantDetail(it) }
                                        ?: AppRoutes.SETTINGS_PICKUP_POINTS,
                                )
                            },
                            onBack = { navController.popBackStack() },
                            onSave = { draft ->
                                scope.launch {
                                    // 手动开团入口：新建前判供给形态（既有活动编辑不受限）。
                                    val gate = draft.id?.takeIf { it.isNotBlank() }?.let {
                                        GroupBuyActivityEntry.Allowed
                                    } ?: activeMerchants
                                        .firstOrNull { it.merchant.id == draft.merchantId }
                                        ?.merchant?.supplyMode?.groupBuyActivityEntry()
                                        ?: GroupBuyActivityEntry.Allowed
                                    if (gate is GroupBuyActivityEntry.Rejected) {
                                        showMessage(gate.reason)
                                        return@launch
                                    }
                                    runCatching { container.groupBuyRepository.upsert(draft) }
                                        .onSuccess { saved ->
                                            sourceIdForMerchant(draft.merchantId)?.let { sid ->
                                                container.watchSourceRepository.setLastPickupPointId(
                                                    sid,
                                                    draft.pickupPointId,
                                                )
                                            }
                                            container.groupBuyReminderScheduler.onActivitySaved(saved.id)
                                            withContext(Dispatchers.Main.immediate) {
                                                navController.popBackStack()
                                            }
                                            showMessage("已保存开团活动")
                                        }
                                        .onFailure { showMessage(it.message ?: "保存失败") }
                                }
                            },
                        )
                    }

                    composable(
                        route = AppRoutes.GROUP_ACTIVITY_EDIT,
                        arguments = listOf(navArgument("activityId") { type = NavType.StringType }),
                    ) { backStackEntry ->
                        val activityId = backStackEntry.arguments?.getString("activityId").orEmpty()
                        val activity by remember(activityId) {
                            container.groupBuyRepository.observeActivity(activityId)
                        }.collectAsState(initial = null)

                        val currentActivity = activity
                        if (currentActivity != null) {
                            GroupBuyActivityEditorScreen(
                                merchants = activeMerchants,
                                existing = currentActivity,
                                zoneId = container.clock.zoneId(),
                                nowEpochMillis = container.clock.nowEpochMillis(),
                                defaultLeadMinutes = preferences.defaultReminderLeadMinutes,
                                recentMerchantIds = recentMerchantIds,
                                existingTags = existingActivityTags,
                                onQuickCreateMerchant = quickCreateMerchant,
                                merchantEditorSlot = activityMerchantEditorSlot,
                                pickupPointsForMerchant = { mid -> supportedPickupPoints(mid) },
                                rememberedPickupPointIdForMerchant = { mid -> rememberedPickupPointId(mid) },
                                onAddPickupFavorite = { name -> addPickupFavorite(name) },
                                onConfigurePickupPoints = { mid ->
                                    navController.navigate(
                                        mid?.let { AppRoutes.merchantDetail(it) }
                                            ?: AppRoutes.SETTINGS_PICKUP_POINTS,
                                    )
                                },
                                onBack = { navController.popBackStack() },
                                onSave = { draft ->
                                    scope.launch {
                                        val original = currentActivity!!
                                        val changed = activityChanged(original, draft)
                                        runCatching { container.groupBuyRepository.upsert(draft) }
                                            .onSuccess { saved ->
                                                // 学习反馈样本：被用户改动记编辑修正（高权重）；未改动直接确认记正向样本。
                                                runCatching {
                                                    if (changed) {
                                                        container.merchantLearningService.recordEditCorrection(
                                                            merchantId = draft.merchantId,
                                                            original = original.toLearningSnapshot(),
                                                            finalSummary = draft.summary,
                                                            diffSummary = activityDiffSummary(original, draft),
                                                        )
                                                    } else {
                                                        container.merchantLearningService.recordVerifyConfirmed(
                                                            merchantId = draft.merchantId,
                                                            snapshot = original.toLearningSnapshot(),
                                                            finalSummary = draft.summary,
                                                        )
                                                    }
                                                }
                                                sourceIdForMerchant(draft.merchantId)?.let { sid ->
                                                    container.watchSourceRepository.setLastPickupPointId(
                                                        sid,
                                                        draft.pickupPointId,
                                                    )
                                                }
                                                container.groupBuyReminderScheduler.onActivitySaved(saved.id)
                                                withContext(Dispatchers.Main.immediate) {
                                                    navController.popBackStack()
                                                }
                                                showMessage(
                                                    if (changed) "已记住本次修正，下次落团自动参考"
                                                    else "已更新开团活动",
                                                )
                                            }
                                            .onFailure { showMessage(it.message ?: "保存失败") }
                                    }
                                },
                                onDelete = { id ->
                                    scope.launch {
                                        val current = currentActivity!!
                                        // 误判删除负样本：仅记录 AI / 本地规则自动落库的活动。
                                        runCatching {
                                            if (!current.manuallyEdited) {
                                                container.merchantLearningService.recordFalsePositiveDelete(
                                                    current.merchantId,
                                                    current.toLearningSnapshot(),
                                                    current.summary,
                                                )
                                            }
                                        }
                                        container.groupBuyReminderScheduler.onActivityDeleted(current)
                                        container.groupBuyRepository.delete(id)
                                        withContext(Dispatchers.Main.immediate) {
                                            navController.popBackStack()
                                        }
                                        showMessage("已记录误判，后续同类消息会跳过")
                                    }
                                },
                            )
                        }
                    }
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

private sealed interface PendingImport {
    data object Template : PendingImport
    data class Full(val mode: FullImportMode) : PendingImport
}

private fun exportResultMessage(kind: BackupMode, summary: ExportSummary): String {
    val base = if (kind == BackupMode.TEMPLATE) "同校清单模板已导出" else "个人全量备份已导出"
    return "$base：商家 ${summary.merchants}、渠道 ${summary.channels}、分组 ${summary.groups}、" +
        "记录 ${summary.meals}、计划 ${summary.plans}、活动 ${summary.activities}、订单 ${summary.orders}、" +
        "取餐点 ${summary.pickupPoints}、来源 ${summary.watchSources}"
}

private fun importResultMessage(pending: PendingImport, summary: ImportSummary): String = when (pending) {
    PendingImport.Template -> "清单已合并：新增商家 ${summary.merchantsAdded}、入口 ${summary.channelsAdded}、" +
        "分组 ${summary.groupsAdded}；跳过 ${summary.skipped} 条"
    is PendingImport.Full -> if (pending.mode == FullImportMode.RESTORE) {
        "已清空恢复，回滚快照：${summary.snapshotName ?: "未知"}"
    } else {
        "已增量合并：商家 +${summary.merchantsAdded}，记录 +${summary.mealsAdded}，" +
            "计划 +${summary.plansAdded}，活动 +${summary.activitiesAdded}；" +
            "跳过 ${summary.skipped} 条，冲突 ${summary.conflicts} 条"
    }
}

/** 入口禁用原因对应的用户可见文案；离线 OCR 仍可通过切回自动 / 离线档使用，不锁死整条链路。 */
private fun visionDisabledMessage(reason: VisionEntryDisabledReason): String = reason.disabledMessage

@Composable
private fun MerchantRecordsHost(
    container: AppContainer,
    merchantId: String,
    onAddRecord: () -> Unit,
    onEditRecord: (MealRecord) -> Unit,
    onAcceptSuggestion: (StanceSuggestion) -> Unit,
) {
    val profile by remember(merchantId) {
        container.merchantRepository.observeMerchant(merchantId)
    }.collectAsState(initial = null)
    val records by remember(merchantId) {
        container.mealRecordRepository.observeRecords(merchantId)
    }.collectAsState(initial = emptyList())
    val insights by remember(merchantId) {
        container.mealRecordRepository.observeInsights(merchantId)
    }.collectAsState(initial = MealInsights.from(merchantId, emptyList()))
    val suggestion by remember(merchantId) {
        container.mealRecordRepository.observeStanceSuggestion(merchantId)
    }.collectAsState(initial = null)

    val currentProfile: MerchantProfile? = profile
    if (currentProfile != null) {
        MerchantRecordsSection(
            profile = currentProfile,
            records = records,
            insights = insights,
            suggestion = suggestion,
            zoneId = container.clock.zoneId(),
            onAddRecord = onAddRecord,
            onEditRecord = onEditRecord,
            onAcceptSuggestion = onAcceptSuggestion,
        )
    }
}
