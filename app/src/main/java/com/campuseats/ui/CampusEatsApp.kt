package com.campuseats.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.campuseats.core.AppContainer
import com.campuseats.recommend.RecommendationFilters
import com.campuseats.storage.MealInsights
import com.campuseats.storage.MealRecord
import com.campuseats.storage.MerchantFilter
import com.campuseats.storage.MerchantProfile
import com.campuseats.storage.StanceSuggestion
import com.campuseats.storage.SupplyMode
import com.campuseats.ui.eat.EatDecisionSection
import com.campuseats.ui.groupbuy.GroupBuyActivityEditorScreen
import com.campuseats.ui.groupbuy.GroupBuysAndLeadsSection
import com.campuseats.ui.groupbuy.GroupQuickCaptureBar
import com.campuseats.ui.groupbuy.UrgentGroupMealBanner
import com.campuseats.ui.home.HomeScreen
import com.campuseats.ui.home.HomeScreenSlots
import com.campuseats.ui.meal.MealRecordEditorScreen
import com.campuseats.ui.meal.MerchantRecordsSection
import com.campuseats.ui.merchant.MerchantDetailScreen
import com.campuseats.ui.merchant.MerchantEditorScreen
import com.campuseats.ui.merchant.MerchantListScreen
import com.campuseats.ui.theme.CampusEatsTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

object AppRoutes {
    const val HOME = "home"
    const val MERCHANTS = "merchants"
    const val MERCHANT_NEW = "merchant/new?supplyMode={supplyMode}"
    const val MERCHANT_DETAIL = "merchant/{merchantId}"
    const val MERCHANT_EDIT = "merchant/{merchantId}/edit"
    const val MEAL_NEW = "meal/new?merchantId={merchantId}"
    const val MEAL_EDIT = "meal/{recordId}/edit?merchantId={merchantId}"
    const val GROUP_ACTIVITY_NEW = "groupbuy/new"
    const val GROUP_ACTIVITY_EDIT = "groupbuy/{activityId}/edit"

    fun newMerchant(supplyMode: SupplyMode = SupplyMode.DELIVERY): String =
        "merchant/new?supplyMode=${supplyMode.name}"

    fun merchantDetail(merchantId: String): String = "merchant/$merchantId"
    fun merchantEdit(merchantId: String): String = "merchant/$merchantId/edit"
    fun newMealRecord(merchantId: String): String = "meal/new?merchantId=$merchantId"
    fun editMealRecord(recordId: String, merchantId: String): String = "meal/$recordId/edit?merchantId=$merchantId"
    fun newGroupActivity(): String = "groupbuy/new"
    fun editGroupActivity(activityId: String): String = "groupbuy/$activityId/edit"
}

@Composable
fun CampusEatsApp(
    container: AppContainer,
    homeSlots: HomeScreenSlots? = null,
    merchantRecordsSlot: (@Composable (String) -> Unit)? = null,
) {
    CampusEatsTheme {
        val navController = rememberNavController()
        val snackbarHostState = remember { SnackbarHostState() }
        val scope = rememberCoroutineScope()

        val activeMerchants by container.merchantRepository.observeMerchants()
            .collectAsState(initial = emptyList())
        val groups by container.merchantRepository.observeGroups()
            .collectAsState(initial = emptyList())

        val groupBuyActivities by remember {
            container.groupBuyRepository.observeActivities()
        }.collectAsState(initial = emptyList())
        val pendingLeads by remember {
            container.captureLeadRepository.observePendingLeads()
        }.collectAsState(initial = emptyList())
        val urgentActivities by remember {
            container.groupBuyRepository.observeUrgentActivities()
        }.collectAsState(initial = emptyList())

        var eatFilters by remember { mutableStateOf(RecommendationFilters()) }
        val recommendations by remember(eatFilters) {
            container.recommendationService.observeRecommendations(eatFilters)
        }.collectAsState(initial = emptyList())

        fun showMessage(message: String) {
            scope.launch {
                snackbarHostState.showSnackbar(message = message, duration = SnackbarDuration.Short)
            }
        }

        val merchantNames = activeMerchants.associate { it.merchant.id to it.merchant.name }

        val defaultSlots = HomeScreenSlots(
            urgentBanner = {
                UrgentGroupMealBanner(
                    activities = urgentActivities,
                    merchantNames = merchantNames,
                    zoneId = container.clock.zoneId(),
                    nowEpochMillis = container.clock.nowEpochMillis(),
                    onClick = { activity ->
                        val profile = activeMerchants.firstOrNull { it.merchant.id == activity.merchantId }
                        if (profile != null) {
                            val outcome = container.channelLauncher.launchPreferred(profile)
                            showMessage(outcome.message)
                        } else {
                            showMessage("该商家已不存在")
                        }
                    },
                )
            },
            eatDecisionContent = { merchants ->
                EatDecisionSection(
                    recommendations = recommendations,
                    groups = groups,
                    filters = eatFilters,
                    merchants = merchants,
                    onFiltersChange = { eatFilters = it },
                    onLaunch = { profile ->
                        val outcome = container.channelLauncher.launchPreferred(profile)
                        showMessage(outcome.message)
                    },
                    onOpenMerchant = { id -> navController.navigate(AppRoutes.merchantDetail(id)) },
                    onAddMerchant = { navController.navigate(AppRoutes.newMerchant(SupplyMode.DELIVERY)) },
                    onOpenMerchantList = { navController.navigate(AppRoutes.MERCHANTS) },
                )
            },
            groupQuickCapture = {
                GroupQuickCaptureBar(
                    onCreateActivity = { navController.navigate(AppRoutes.newGroupActivity()) },
                    leadCount = pendingLeads.size,
                )
            },
            groupActivityContent = { merchants ->
                GroupBuysAndLeadsSection(
                    activities = groupBuyActivities,
                    leads = pendingLeads,
                    merchants = merchants,
                    zoneId = container.clock.zoneId(),
                    nowEpochMillis = container.clock.nowEpochMillis(),
                    onConvertLead = { lead, merchantIdOverride, selections, summary ->
                        scope.launch {
                            runCatching {
                                val targetId = merchantIdOverride ?: lead.merchantId
                                    ?: error("请先为这条线索指定商家")
                                if (selections.isEmpty()) {
                                    container.captureLeadRepository.convertSingle(lead.id, targetId)
                                } else {
                                    container.captureLeadRepository.convert(lead.id, targetId, selections, summary)
                                }
                            }
                                .onSuccess { showMessage("已生成开团活动") }
                                .onFailure { showMessage(it.message ?: "转化失败") }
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
                            showMessage("已切换为「${'$'}{disposition.displayName}」")
                        }
                    },
                    onDeleteActivity = { activity ->
                        scope.launch {
                            container.groupBuyRepository.delete(activity.id)
                            showMessage("已删除该开团活动")
                        }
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
                        showMessage("已更新店铺立场为「${suggestion.suggestedStance.displayName}」")
                    }
                },
            )
        }

        Scaffold(
            snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
        ) { outerPadding ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(outerPadding),
            ) {
                NavHost(
                    navController = navController,
                    startDestination = AppRoutes.HOME,
                ) {
                    composable(AppRoutes.HOME) {
                        HomeScreen(
                            merchants = activeMerchants,
                            slots = homeSlots ?: defaultSlots,
                            onOpenMerchants = { navController.navigate(AppRoutes.MERCHANTS) },
                            onCreateMerchant = { mode -> navController.navigate(AppRoutes.newMerchant(mode)) },
                            onOpenMerchantDetail = { id -> navController.navigate(AppRoutes.merchantDetail(id)) },
                            onLaunchPreferred = { profile ->
                                val outcome = container.channelLauncher.launchPreferred(profile)
                                showMessage(outcome.message)
                            },
                        )
                    }

                    composable(AppRoutes.MERCHANTS) {
                        var filter by remember { mutableStateOf(MerchantFilter()) }
                        val filteredMerchants by remember(filter) {
                            container.merchantRepository.observeMerchants(filter)
                        }.collectAsState(initial = emptyList())

                        MerchantListScreen(
                            merchants = filteredMerchants,
                            groups = groups,
                            filter = filter,
                            onFilterChange = { filter = it },
                            onBack = { navController.popBackStack() },
                            onCreateMerchant = { navController.navigate(AppRoutes.newMerchant()) },
                            onOpenDetail = { id -> navController.navigate(AppRoutes.merchantDetail(id)) },
                            onLaunchPreferred = { profile ->
                                val outcome = container.channelLauncher.launchPreferred(profile)
                                showMessage(outcome.message)
                            },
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
                        )
                    }

                    composable(
                        route = AppRoutes.MERCHANT_NEW,
                        arguments = listOf(
                            navArgument("supplyMode") {
                                type = NavType.StringType
                                defaultValue = SupplyMode.DELIVERY.name
                            }
                        ),
                    ) { backStackEntry ->
                        val initialModeName = backStackEntry.arguments?.getString("supplyMode")
                        val initialMode = SupplyMode.entries.firstOrNull { it.name == initialModeName }
                            ?: SupplyMode.DELIVERY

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

                        MerchantDetailScreen(
                            profile = profile,
                            onBack = { navController.popBackStack() },
                            onEdit = { navController.navigate(AppRoutes.merchantEdit(merchantId)) },
                            onUpdateStance = { newStance ->
                                scope.launch {
                                    container.merchantRepository.updateStance(merchantId, newStance)
                                    showMessage("已更新店铺立场为「${newStance.displayName}」")
                                }
                            },
                            onToggleArchive = { archived ->
                                scope.launch {
                                    container.merchantRepository.setArchived(merchantId, archived)
                                    showMessage(if (archived) "已归档该商家" else "已取消归档")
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
                                val outcome = container.channelLauncher.launch(entry)
                                showMessage(outcome.message)
                            },
                            onLaunchNoteUrl = { url ->
                                val outcome = container.channelLauncher.launchNoteUrl(url)
                                showMessage(outcome.message)
                            },
                            recordsSlot = merchantRecordsSlot ?: defaultRecordsSlot,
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

                    composable(
                        route = AppRoutes.MEAL_NEW,
                        arguments = listOf(navArgument("merchantId") { type = NavType.StringType }),
                    ) { backStackEntry ->
                        val merchantId = backStackEntry.arguments?.getString("merchantId").orEmpty()
                        val profile by remember(merchantId) {
                            container.merchantRepository.observeMerchant(merchantId)
                        }.collectAsState(initial = null)

                        profile?.let { merchantProfile ->
                            MealRecordEditorScreen(
                                merchant = merchantProfile,
                                existing = null,
                                nowEpochMillis = container.clock.nowEpochMillis(),
                                zoneId = container.clock.zoneId(),
                                photoPort = container.mealPhotoPort,
                                onBack = { navController.popBackStack() },
                                onSave = { draft ->
                                    scope.launch {
                                        runCatching { container.mealRecordRepository.upsert(draft) }
                                            .onSuccess {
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
                        route = AppRoutes.MEAL_EDIT,
                        arguments = listOf(
                            navArgument("recordId") { type = NavType.StringType },
                            navArgument("merchantId") { type = NavType.StringType },
                        ),
                    ) { backStackEntry ->
                        val merchantId = backStackEntry.arguments?.getString("merchantId").orEmpty()
                        val recordId = backStackEntry.arguments?.getString("recordId").orEmpty()
                        val profile by remember(merchantId) {
                            container.merchantRepository.observeMerchant(merchantId)
                        }.collectAsState(initial = null)
                        val record by remember(recordId) {
                            container.mealRecordRepository.observeRecord(recordId)
                        }.collectAsState(initial = null)

                        if (profile != null && record != null) {
                            MealRecordEditorScreen(
                                merchant = profile!!,
                                existing = record,
                                nowEpochMillis = container.clock.nowEpochMillis(),
                                zoneId = container.clock.zoneId(),
                                photoPort = container.mealPhotoPort,
                                onBack = { navController.popBackStack() },
                                onSave = { draft ->
                                    scope.launch {
                                        runCatching { container.mealRecordRepository.upsert(draft) }
                                            .onSuccess {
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

                    composable(AppRoutes.GROUP_ACTIVITY_NEW) {
                        GroupBuyActivityEditorScreen(
                            merchants = activeMerchants,
                            existing = null,
                            zoneId = container.clock.zoneId(),
                            nowEpochMillis = container.clock.nowEpochMillis(),
                            onBack = { navController.popBackStack() },
                            onSave = { draft ->
                                scope.launch {
                                    runCatching { container.groupBuyRepository.upsert(draft) }
                                        .onSuccess {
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

                        if (activity != null) {
                            GroupBuyActivityEditorScreen(
                                merchants = activeMerchants,
                                existing = activity,
                                zoneId = container.clock.zoneId(),
                                nowEpochMillis = container.clock.nowEpochMillis(),
                                onBack = { navController.popBackStack() },
                                onSave = { draft ->
                                    scope.launch {
                                        runCatching { container.groupBuyRepository.upsert(draft) }
                                            .onSuccess {
                                                withContext(Dispatchers.Main.immediate) {
                                                    navController.popBackStack()
                                                }
                                                showMessage("已更新开团活动")
                                            }
                                            .onFailure { showMessage(it.message ?: "保存失败") }
                                    }
                                },
                                onDelete = { id ->
                                    scope.launch {
                                        container.groupBuyRepository.delete(id)
                                        withContext(Dispatchers.Main.immediate) {
                                            navController.popBackStack()
                                        }
                                        showMessage("已删除该开团活动")
                                    }
                                },
                            )
                        }
                    }
                }
            }
        }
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
