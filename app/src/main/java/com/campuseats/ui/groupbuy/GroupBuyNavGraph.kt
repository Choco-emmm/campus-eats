package com.campuseats.ui.groupbuy

import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.composable
import androidx.navigation.navArgument
import com.campuseats.capture.toLearningSnapshot
import com.campuseats.core.AppContainer
import com.campuseats.core.VisionDecision
import com.campuseats.core.VisionEntryDisabledException
import com.campuseats.storage.GroupBuyActivity
import com.campuseats.storage.GroupBuyActivityEntry
import com.campuseats.storage.GroupBuyActivityMode
import com.campuseats.storage.GroupBuyOrder
import com.campuseats.storage.MealRecordDraft
import com.campuseats.storage.MerchantProfile
import com.campuseats.storage.PickupPoint
import com.campuseats.storage.SupplyMode
import com.campuseats.storage.UserPreferences
import com.campuseats.storage.groupBuyActivityEntry
import com.campuseats.ui.AppRoutes
import com.campuseats.ui.capture.SmartCaptureHostState
import com.campuseats.ui.components.ChannelGuideCoordinator
import com.campuseats.ui.pantry.PantryTrackedHost
import com.campuseats.ui.share.ShareOrderPickScreen
import com.campuseats.ui.visionDisabledMessage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal fun NavGraphBuilder.groupCaptureDestination(
    container: AppContainer,
    navController: NavHostController,
    captureHost: SmartCaptureHostState,
) {
    composable(
        route = AppRoutes.GROUP_CAPTURE,
        arguments = listOf(navArgument("uri") { type = NavType.StringType }),
    ) { backStackEntry ->
        val imageUri = backStackEntry.arguments?.getString("uri").orEmpty()
        var retryToken by remember { mutableStateOf(0) }
        val activeImportScope = rememberCoroutineScope()
        val prefilled = captureHost.prefilledGroupBuy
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
        LaunchedEffect(groupState) { captureHost.clearPrefillGroupBuy() }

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
}

internal fun NavGraphBuilder.shareOrderDestination(
    container: AppContainer,
    navController: NavHostController,
    captureHost: SmartCaptureHostState,
    currentPreferences: () -> UserPreferences,
    currentVisionDecision: () -> VisionDecision?,
    calendar: CalendarCoordinator,
    currentGroupBuyActivities: () -> List<GroupBuyActivity>,
    currentMerchantNames: () -> Map<String, String>,
) {
    composable(AppRoutes.SHARE_ORDER) {
        val merchantNames = currentMerchantNames()
        val groupBuyActivities = currentGroupBuyActivities()
        val visionDecision = currentVisionDecision()
        val preferences = currentPreferences()
        var pickedActivity by remember { mutableStateOf<com.campuseats.storage.GroupBuyActivity?>(null) }
        ShareOrderPickScreen(
            activities = groupBuyActivities
                .filter { !it.isClosed && it.activityMode == GroupBuyActivityMode.ONLINE_GROUP_BUY }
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
                initialPrefill = captureHost.prefilledOrder?.aiPrefill
                    ?: captureHost.prefilledOrder?.offline,
                aiConfigured = preferences.l2BaseUrl.isNotBlank() &&
                    preferences.l2ModelName.isNotBlank() &&
                    container.l2SecretStore.read() != null,
                visionDecision = visionDecision,
                onOpenAiSettings = { navController.navigate(AppRoutes.BYOK_SETTINGS) },
                onDismiss = {
                    pickedActivity = null
                    captureHost.clearPrefillOrder()
                },
                onSave = { draft ->
                    calendar.saveOrder(draft, merchantNames[activity.merchantId] ?: "商家") {
                        pickedActivity = null
                        navController.popBackStack()
                    }
                },
            )
        }
    }
}

internal fun NavGraphBuilder.groupActivityDestinations(
    container: AppContainer,
    navController: NavHostController,
    scope: CoroutineScope,
    showMessage: (String) -> Unit,
    currentActiveMerchants: () -> List<MerchantProfile>,
    currentPreferences: () -> UserPreferences,
    currentVisionDecision: () -> VisionDecision?,
    guide: ChannelGuideCoordinator,
    calendar: CalendarCoordinator,
    ordersByActivity: Map<String, List<GroupBuyOrder>>,
    currentMerchantNames: () -> Map<String, String>,
    currentPickupPoints: () -> List<PickupPoint>,
    addPickupFavorite: suspend (String) -> PickupPoint?,
    quickCreateMerchant: suspend (String, SupplyMode) -> String?,
    pantryTracked: PantryTrackedHost,
    supportedPickupPoints: (String?) -> List<PickupPoint>,
    rememberedPickupPointId: (String?) -> String?,
    pickupMemory: (GroupBuyActivity) -> ActivityPickupMemory?,
    recentMerchantIds: List<String>,
    existingActivityTags: List<String>,
    deleteActivity: suspend (GroupBuyActivity, () -> Unit) -> Unit,
    onLogMeal: (MealRecordDraft) -> Unit,
) {
    composable(AppRoutes.GROUP_ACTIVITY_NEW) {
        val preferences = currentPreferences()
        val activeMerchants = currentActiveMerchants()
        GroupBuyActivityEditorScreen(
            merchants = activeMerchants,
            existing = null,
            zoneId = container.clock.zoneId(),
            nowEpochMillis = container.clock.nowEpochMillis(),
            defaultLeadMinutes = preferences.defaultReminderLeadMinutes,
            recentMerchantIds = recentMerchantIds,
            existingTags = existingActivityTags,
            onQuickCreateMerchant = quickCreateMerchant,
            onOpenMerchantDetail = { id -> navController.navigate(AppRoutes.merchantDetail(id)) },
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
                // 手动开团入口：新建前判供给形态（既有活动编辑不受限）。
                val gate = draft.id?.takeIf { it.isNotBlank() }?.let {
                    GroupBuyActivityEntry.Allowed
                } ?: activeMerchants
                    .firstOrNull { it.merchant.id == draft.merchantId }
                    ?.merchant?.supplyMode?.groupBuyActivityEntry()
                    ?: GroupBuyActivityEntry.Allowed
                if (gate is GroupBuyActivityEntry.Rejected) {
                    showMessage(gate.reason)
                } else {
                    runCatching { container.groupBuyRepository.upsert(draft) }
                        .onSuccess { saved ->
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
        route = AppRoutes.GROUP_ACTIVITY_DETAIL,
        arguments = listOf(navArgument("activityId") { type = NavType.StringType }),
    ) { backStackEntry ->
        val pickupPoints = currentPickupPoints()
        val merchantNames = currentMerchantNames()
        val visionDecision = currentVisionDecision()
        val preferences = currentPreferences()
        val activeMerchants = currentActiveMerchants()
        GroupBuyActivityDetailHost(
            activityId = backStackEntry.arguments?.getString("activityId").orEmpty(),
            container = container, merchants = activeMerchants, merchantNames = merchantNames,
            ordersByActivity = ordersByActivity, pickupPoints = pickupPoints,
            importedOrderIds = pantryTracked.importedOrderIds, preferences = preferences,
            visionDecision = visionDecision, guide = guide, pickupMemory = pickupMemory,
            onBack = { navController.popBackStack() },
            onEdit = { id -> navController.navigate(AppRoutes.editGroupActivity(id)) },
            onLogMeal = onLogMeal,
            onSavePantryDraft = pantryTracked::savePantryDraft,
            onOpenAiSettings = { navController.navigate(AppRoutes.BYOK_SETTINGS) },
            onSaveOrder = { draft, name -> calendar.saveOrder(draft, name) },
            onQuickCreateMerchant = quickCreateMerchant, onShowMessage = showMessage,
        )
    }

    composable(
        route = AppRoutes.GROUP_ACTIVITY_EDIT,
        arguments = listOf(navArgument("activityId") { type = NavType.StringType }),
    ) { backStackEntry ->
        val preferences = currentPreferences()
        val activeMerchants = currentActiveMerchants()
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
                onOpenMerchantDetail = { id -> navController.navigate(AppRoutes.merchantDetail(id)) },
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
                    val original = currentActivity!!
                    val changed = activityChanged(original, draft)
                    runCatching { container.groupBuyRepository.upsert(draft) }
                        .onSuccess { saved ->
                            if (changed && original.merchantId == draft.merchantId) {
                                runCatching {
                                    container.merchantLearningService.recordEditCorrection(
                                        merchantId = draft.merchantId,
                                        original = original.toLearningSnapshot(),
                                        finalSummary = draft.summary,
                                        diffSummary = activityDiffSummary(original, draft, container.clock.zoneId()),
                                        activityId = original.id,
                                    )
                                }
                            }
                            container.groupBuyReminderScheduler.onActivitySaved(saved.id)
                            withContext(Dispatchers.Main.immediate) {
                                navController.popBackStack()
                            }
                            showMessage("已更新开团活动")
                        }
                        .onFailure { showMessage(it.message ?: "保存失败") }
                },
                onDelete = {
                    scope.launch { deleteActivity(currentActivity) { navController.popBackStack() } }
                },
            )
        }
    }
}
