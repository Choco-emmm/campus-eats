package com.campuseats.ui.settings

import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.composable
import androidx.navigation.navArgument
import com.campuseats.core.AppContainer
import com.campuseats.notify.NotificationHealthStatus
import com.campuseats.parser.AiModule
import com.campuseats.parser.TokenUsage
import com.campuseats.storage.CaptureAuditLog
import com.campuseats.storage.CustomGroup
import com.campuseats.storage.DurableInboxEntry
import com.campuseats.storage.MerchantProfile
import com.campuseats.storage.PickupPoint
import com.campuseats.storage.PriceCheckPlan
import com.campuseats.storage.UserPreferences
import com.campuseats.storage.WatchSource
import com.campuseats.storage.db.AiEgressAuditLog
import com.campuseats.ui.AppRoutes
import com.campuseats.ui.eat.DailyRecommendationHost
import com.campuseats.ui.merchant.WatchSourceBindingCoordinator
import com.campuseats.ui.pricecheck.PriceCheckPlanEditorScreen
import com.campuseats.ui.purchase.PurchaseAdviceHostState
import com.campuseats.ui.taste.TasteProfileScreen
import com.campuseats.ui.update.AppUpdateRoute
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal fun NavGraphBuilder.settingsDestinations(
    container: AppContainer,
    navController: NavHostController,
    scope: CoroutineScope,
    showMessage: (String) -> Unit,
    dailyHost: DailyRecommendationHost,
    currentPreferences: () -> UserPreferences,
    currentAiAuditLogs: () -> List<AiEgressAuditLog>,
    currentTodayUsage: () -> Map<AiModule, TokenUsage>,
    currentMonthUsage: () -> Map<AiModule, TokenUsage>,
) {
    composable(AppRoutes.MEAL_PLANNING_PREFERENCES) {
        MealPlanningPreferencesScreen(
            initial = currentPreferences().mealPlanning,
            onUpdate = { value ->
                scope.launch {
                    runCatching { container.preferencesRepository.updateMealPlanningPreferences(value) }
                        .onFailure { showMessage(it.message ?: "保存选餐习惯失败") }
                }
            },
            onBack = { navController.popBackStack() },
        )
    }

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
        ModelSettingsHost(
            container = container,
            scope = scope,
            preferences = currentPreferences(),
            aiAuditLogs = currentAiAuditLogs(),
            todayUsage = currentTodayUsage(),
            monthUsage = currentMonthUsage(),
            onBack = { navController.popBackStack() },
            showMessage = showMessage,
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
}

internal fun NavGraphBuilder.notificationSettingsDestination(
    container: AppContainer,
    navController: NavHostController,
    scope: CoroutineScope,
    showMessage: (String) -> Unit,
    watchSourceBinding: WatchSourceBindingCoordinator,
    currentPreferences: () -> UserPreferences,
    currentActiveMerchants: () -> List<MerchantProfile>,
    currentPickupPoints: () -> List<PickupPoint>,
    currentWatchSources: () -> List<WatchSource>,
    currentAuditLogs: () -> List<CaptureAuditLog>,
    currentInboxEntries: () -> List<DurableInboxEntry>,
    currentNotificationHealth: () -> NotificationHealthStatus,
    batteryOptimizationIgnored: () -> Boolean,
    refreshBatteryState: () -> Unit,
    onOpenSourceWizard: () -> Unit,
    onOpenScreenshotImport: () -> Unit,
) {
    composable(AppRoutes.SETTINGS_NOTIFY) {
        val preferences = currentPreferences()
        NotifyCaptureSettingsScreen(
            permissionGranted = container.notificationGateway.isPermissionGranted(),
            listenerConnected = container.notificationListenerConnectionController.isConnected,
            batteryOptimizationIgnored = batteryOptimizationIgnored(),
            ignoredSources = preferences.ignoredSources,
            watchSources = currentWatchSources(),
            merchants = currentActiveMerchants(),
            pickupPoints = currentPickupPoints(),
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
            notificationHealth = currentNotificationHealth(),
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
            auditLogs = currentAuditLogs(),
            inboxEntries = currentInboxEntries(),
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
            onOpenSourceWizard = onOpenSourceWizard,
            onOpenScreenshotImport = onOpenScreenshotImport,
        )
    }
}

internal fun NavGraphBuilder.scheduleAndPreferenceDestinations(
    container: AppContainer,
    navController: NavHostController,
    scope: CoroutineScope,
    showMessage: (String) -> Unit,
    purchaseHost: PurchaseAdviceHostState,
    currentPreferences: () -> UserPreferences,
    currentActiveMerchants: () -> List<MerchantProfile>,
    currentGroups: () -> List<CustomGroup>,
    currentPickupPoints: () -> List<PickupPoint>,
    currentPriceCheckPlans: () -> List<PriceCheckPlan>,
    showNewSeedHint: () -> Boolean,
    acknowledgeSeedHint: () -> Unit,
) {
    composable(AppRoutes.SETTINGS_SCHEDULE) {
        val preferences = currentPreferences()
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
            plans = currentPriceCheckPlans(),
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
            points = currentPickupPoints(),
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
        val preferences = currentPreferences()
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
            newSeedHintVisible = showNewSeedHint(),
            onNewSeedHintAcknowledged = {
                scope.launch {
                    container.preferencesRepository.markNewDefaultKeywordHintShown()
                    acknowledgeSeedHint()
                }
            },
        )
    }

    composable(AppRoutes.PRICE_CHECK_NEW) {
        PriceCheckPlanEditorScreen(
            plan = null,
            groups = currentGroups(),
            merchants = currentActiveMerchants(),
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
                groups = currentGroups(),
                merchants = currentActiveMerchants(),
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
}
