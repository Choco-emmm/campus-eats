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
import com.campuseats.storage.MerchantFilter
import com.campuseats.storage.SupplyMode
import com.campuseats.ui.home.HomeScreen
import com.campuseats.ui.home.HomeScreenSlots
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

    fun newMerchant(supplyMode: SupplyMode = SupplyMode.DELIVERY): String =
        "merchant/new?supplyMode=${supplyMode.name}"

    fun merchantDetail(merchantId: String): String = "merchant/$merchantId"
    fun merchantEdit(merchantId: String): String = "merchant/$merchantId/edit"
}

@Composable
fun CampusEatsApp(
    container: AppContainer,
    homeSlots: HomeScreenSlots = HomeScreenSlots(),
    merchantRecordsSlot: @Composable (String) -> Unit = {},
) {
    CampusEatsTheme {
        val navController = rememberNavController()
        val snackbarHostState = remember { SnackbarHostState() }
        val scope = rememberCoroutineScope()

        val activeMerchants by container.merchantRepository.observeMerchants()
            .collectAsState(initial = emptyList())
        val groups by container.merchantRepository.observeGroups()
            .collectAsState(initial = emptyList())

        fun showMessage(message: String) {
            scope.launch {
                snackbarHostState.showSnackbar(message = message, duration = SnackbarDuration.Short)
            }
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
                            slots = homeSlots,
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
                            recordsSlot = merchantRecordsSlot,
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
                }
            }
        }
    }
}
