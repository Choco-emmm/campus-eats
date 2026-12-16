package com.campuseats.ui.merchant

import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.composable
import androidx.navigation.navArgument
import com.campuseats.capture.FavoritesImportAnalysis
import com.campuseats.capture.SharedChannelCandidate
import com.campuseats.core.AppContainer
import com.campuseats.core.VisionDecision
import com.campuseats.core.VisionEntryDisabledException
import com.campuseats.storage.CustomGroup
import com.campuseats.storage.GroupBuyActivity
import com.campuseats.storage.GroupBuyOrder
import com.campuseats.storage.MealInsights
import com.campuseats.storage.MealRecord
import com.campuseats.storage.MerchantProfile
import com.campuseats.storage.PickupPoint
import com.campuseats.storage.StanceSuggestion
import com.campuseats.storage.SupplyMode
import com.campuseats.storage.UserPreferences
import com.campuseats.storage.WatchSource
import com.campuseats.ui.AppRoutes
import com.campuseats.ui.capture.SmartCaptureHostState
import com.campuseats.ui.components.ChannelGuideCoordinator
import com.campuseats.ui.eat.DailyRecommendationHost
import com.campuseats.ui.groupbuy.SourceUpgrades
import com.campuseats.ui.meal.MerchantRecordsSection
import com.campuseats.ui.pantry.PantryMerchantSectionHost
import com.campuseats.ui.pantry.PantryTrackedHost
import com.campuseats.ui.pantry.TrackedItemsEditorController
import com.campuseats.ui.pantry.TrackedItemsEditorDialogHost
import com.campuseats.ui.pantry.TrackedItemsSectionHost
import com.campuseats.ui.share.ShareImportScreen
import com.campuseats.ui.visionDisabledMessage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal fun NavGraphBuilder.merchantDestinations(
    container: AppContainer,
    navController: NavHostController,
    scope: CoroutineScope,
    showMessage: (String) -> Unit,
    snackbarHostState: SnackbarHostState,
    captureHost: SmartCaptureHostState,
    currentActiveMerchants: () -> List<MerchantProfile>,
    currentGroups: () -> List<CustomGroup>,
    currentPreferences: () -> UserPreferences,
    guide: ChannelGuideCoordinator,
    currentGroupBuyActivities: () -> List<GroupBuyActivity>,
    ordersByActivity: Map<String, List<GroupBuyOrder>>,
    currentPickupPoints: () -> List<PickupPoint>,
    addPickupFavorite: suspend (String) -> PickupPoint?,
    quickCreateMerchant: suspend (String, SupplyMode) -> String?,
    pantryTracked: PantryTrackedHost,
    dailyHost: DailyRecommendationHost,
    watchSourceBinding: WatchSourceBindingCoordinator,
    currentWatchSources: () -> List<WatchSource>,
    upgrades: SourceUpgrades,
    aiCredentialsConfigured: Boolean,
    todayEpochDay: Int,
    archiveMerchant: (String, Boolean) -> Unit,
    restoreArchivedMerchant: (String) -> Unit,
    merchantRecordsSlot: (@Composable (String) -> Unit)?,
    onPickFavorites: () -> Unit,
    onPickGroupList: () -> Unit,
    currentFavoritesImportUris: () -> List<String>,
) {
    composable(AppRoutes.MERCHANTS) {
        val preferences = currentPreferences()
        val groups = currentGroups()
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
            onImportFavorites = onPickFavorites,
            onImportGroupList = onPickGroupList,
            onBack = { navController.popBackStack() },
        )
    }

    composable(AppRoutes.FAVORITES_IMPORT) {
        val favoritesImportUris = currentFavoritesImportUris()
        var retryToken by remember { mutableStateOf(0) }
        val imageUris = favoritesImportUris
        val prefilled = captureHost.prefilledFavorites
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
        LaunchedEffect(baseState) { captureHost.clearPrefillFavorites() }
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
        val groups = currentGroups()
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
        val watchSources = currentWatchSources()
        val pickupPoints = currentPickupPoints()
        val groupBuyActivities = currentGroupBuyActivities()
        val preferences = currentPreferences()
        val activeMerchants = currentActiveMerchants()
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
            onUpdateRuleNote = { ruleNote ->
                scope.launch {
                    container.merchantRepository.updateRuleNote(merchantId, ruleNote)
                    showMessage(if (ruleNote.isNullOrBlank()) "已清空发团规律说明" else "已保存发团规律说明")
                }
            },
            onUpdateDefaultPickupPoints = { pointIds ->
                scope.launch {
                    runCatching {
                        container.merchantRepository.replaceDefaultPickupPointIds(merchantId, pointIds)
                    }.onFailure { showMessage(it.message ?: "更新默认取餐点失败") }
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
            smartConfig = { detail, sources ->
                SmartConfigSection(
                    container, detail.merchant, sources, aiCredentialsConfigured,
                    onIgnore = {
                        scope.launch {
                            runCatching { container.preferencesRepository.dismissSmartConfig(merchantId) }
                                .onFailure { showMessage("忽略引导失败，请重试") }
                        }
                    },
                    showMessage = showMessage,
                )
            },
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
            onEditAndPromoteSuspectedRule = { ruleId, editedText, pickupPointId ->
                scope.launch {
                    runCatching {
                        container.merchantOperatingProfileService.editAndPromoteRule(
                            merchantId = merchantId,
                            ruleId = ruleId,
                            editedText = editedText,
                            pickupPointId = pickupPointId,
                        )
                    }.onFailure { showMessage(it.message ?: "保存锁定规则失败") }
                        .onSuccess { showMessage("已修改并锁定为规则") }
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
            onClearActiveSuspectedRules = {
                runCatching {
                    container.merchantOperatingProfileService.clearActiveRules(merchantId)
                }.onFailure { showMessage(it.message ?: "清空推测规律失败") }
                    .onSuccess { showMessage("已清空全部推测规律") }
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
            irregularSourceHints = upgrades.hints,
            onUpgradeSourceToAiHosted = upgrades.upgrade,
            onDismissUpgradeHint = upgrades.dismiss,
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
            activitiesSlot = { mid ->
                MerchantActiveActivitiesSection(
                    importedOrderIds = pantryTracked.importedOrderIds,
                    merchantId = mid,
                    activities = groupBuyActivities,
                    ordersByActivity = ordersByActivity,
                    nowEpochMillis = container.clock.nowEpochMillis(),
                    onOpenActivity = { activity ->
                        navController.navigate(AppRoutes.groupActivityDetail(activity.id))
                    },
                )
            },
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
        val groups = currentGroups()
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
}

internal fun NavGraphBuilder.shareImportDestination(
    container: AppContainer,
    navController: NavHostController,
    scope: CoroutineScope,
    showMessage: (String) -> Unit,
    currentActiveMerchants: () -> List<MerchantProfile>,
    sharedText: String,
    sharedCandidates: List<SharedChannelCandidate>,
) {
    composable(AppRoutes.SHARE_IMPORT) {
        val activeMerchants = currentActiveMerchants()
        ShareImportScreen(
            sharedText = sharedText,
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
}

internal fun NavGraphBuilder.groupListImportDestination(
    container: AppContainer,
    navController: NavHostController,
    scope: CoroutineScope,
    showMessage: (String) -> Unit,
    currentActiveMerchants: () -> List<MerchantProfile>,
    currentPreferences: () -> UserPreferences,
    currentVisionDecision: () -> VisionDecision?,
    quickCreateMerchant: suspend (String, SupplyMode) -> String?,
) {
    composable(
        route = AppRoutes.GROUP_LIST_IMPORT,
        arguments = listOf(navArgument("uri") {
            type = NavType.StringType
            defaultValue = ""
        }),
    ) { backStackEntry ->
        val visionDecision = currentVisionDecision()
        val preferences = currentPreferences()
        val activeMerchants = currentActiveMerchants()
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
}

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
