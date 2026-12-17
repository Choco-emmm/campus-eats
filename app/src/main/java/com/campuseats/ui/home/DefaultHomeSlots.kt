package com.campuseats.ui.home

import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.navigation.NavHostController
import com.campuseats.core.AppContainer
import com.campuseats.core.ChannelLaunchStatus
import com.campuseats.core.VisionDecision
import com.campuseats.recommend.RecommendationFilters
import com.campuseats.reminder.PriceCheckChainLauncher
import com.campuseats.storage.CustomGroup
import com.campuseats.storage.MerchantProfile
import com.campuseats.storage.MealSlot
import com.campuseats.storage.PriceCheckPlan
import com.campuseats.storage.SupplyMode
import com.campuseats.storage.UserPreferences
import com.campuseats.ui.AppRoutes
import com.campuseats.ui.capture.EatQuickCaptureBar
import com.campuseats.ui.components.ChannelGuideCoordinator
import com.campuseats.ui.eat.DailyRecommendationHost
import com.campuseats.ui.eat.DailyRecommendationSection
import com.campuseats.ui.eat.WhatToEatSection
import com.campuseats.ui.groupbuy.GroupBuyHomeSlots
import com.campuseats.ui.groupbuy.UrgentGroupMealBanner
import com.campuseats.ui.merchant.MerchantManagementTab
import com.campuseats.ui.pantry.PantryTabContent
import com.campuseats.ui.pantry.PantryTrackedHost
import com.campuseats.ui.pricecheck.PriceCheckSection
import com.campuseats.ui.purchase.PurchaseAdviceEntryCard
import com.campuseats.ui.purchase.PurchaseAdviceGuideBar
import com.campuseats.ui.purchase.PurchaseAdviceHostState
import com.campuseats.ui.settings.KeepAliveHintBar
import com.campuseats.ui.taste.TasteProfileEntryCard
import com.campuseats.ui.update.HomeUpdateBanner
import com.campuseats.ui.update.ProfileUpdateEntry
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

@Composable
internal fun rememberDefaultHomeSlots(
    container: AppContainer,
    navController: NavHostController,
    scope: CoroutineScope,
    showMessage: (String) -> Unit,
    guide: ChannelGuideCoordinator,
    preferences: UserPreferences,
    visionDecision: VisionDecision?,
    merchantNames: Map<String, String>,
    todayEpochDay: Int,
    mealTargetEpochDay: Long,
    mealTargetSlot: MealSlot,
    pantryTracked: PantryTrackedHost,
    quickCreateMerchant: suspend (String, SupplyMode) -> String?,
    groupSlots: GroupBuyHomeSlots,
    dailyHost: DailyRecommendationHost,
    purchaseHost: PurchaseAdviceHostState,
    activeMerchants: List<MerchantProfile>,
    groups: List<CustomGroup>,
    priceCheckPlans: List<PriceCheckPlan>,
    keepAlivePending: Boolean,
    refreshBatteryState: () -> Unit,
    onPickImage: () -> Unit,
    onQuickImport: () -> Unit,
    onOpenPoolRules: () -> Unit,
    restoreArchivedMerchant: (String) -> Unit,
    onPickFavorites: () -> Unit,
    onPickGroupList: () -> Unit,
): HomeScreenSlots {
    val urgentActivities by remember {
        container.groupBuyRepository.observeUrgentActivities()
    }.collectAsStateWithLifecycle(initialValue = emptyList())

    val chainLauncher = remember {
        PriceCheckChainLauncher(container.channelLauncher)
    }

    var eatFilters by remember { mutableStateOf(RecommendationFilters()) }
    val recommendations by remember(eatFilters, mealTargetEpochDay, mealTargetSlot) {
        container.recommendationService.observeRecommendations(eatFilters, mealTargetEpochDay, mealTargetSlot)
    }.collectAsStateWithLifecycle(initialValue = emptyList())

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

    return HomeScreenSlots(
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
                onPickImage = onPickImage,
                onQuickImport = onQuickImport,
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
        eatDecisionContent = { merchants, targetEpochDay, targetSlot ->
            WhatToEatSection(
                targetLabel = "${java.time.LocalDate.ofEpochDay(targetEpochDay).let { it.monthValue.toString() + "月" + it.dayOfMonth + "日" }} ${targetSlot.displayName}",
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
                        onClick = onOpenPoolRules,
                        modifier = Modifier.testTag("pool_rules_entry"),
                    ) {
                        Text("规则")
                    }
                },
            )
        },
        groupQuickCapture = groupSlots.groupQuickCapture,
        groupActivityContent = groupSlots.groupActivityContent,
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
                onImportFavorites = onPickFavorites,
                onImportGroupList = onPickGroupList,
            )
        },
    )
}
