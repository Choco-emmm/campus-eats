package com.campuseats.ui.meal

import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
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
import com.campuseats.capture.ParsedBillOrder
import com.campuseats.core.AppContainer
import com.campuseats.core.VisionDecision
import com.campuseats.core.VisionEntryDisabledException
import com.campuseats.parser.L2Draft
import com.campuseats.storage.MealRecord
import com.campuseats.storage.MealRecordDraft
import com.campuseats.storage.MerchantProfile
import com.campuseats.storage.SupplyMode
import com.campuseats.ui.AppRoutes
import com.campuseats.ui.capture.MealCaptureScreen
import com.campuseats.ui.capture.MealCaptureUiState
import com.campuseats.ui.capture.MealL2AssistUi
import com.campuseats.ui.capture.SmartCaptureHostState
import com.campuseats.ui.eat.DailyRecommendationHost
import com.campuseats.ui.pantry.PantryScreenshotImportDialog
import com.campuseats.ui.visionDisabledMessage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal fun NavGraphBuilder.mealDestinations(
    container: AppContainer,
    navController: NavHostController,
    scope: CoroutineScope,
    showMessage: (String) -> Unit,
    currentActiveMerchants: () -> List<MerchantProfile>,
    currentVisionDecision: () -> VisionDecision?,
    currentMealRecords: () -> List<MealRecord>,
    currentMerchantNames: () -> Map<String, String>,
    prefill: MutableState<MealRecordDraft?>,
    assist: MutableState<MealL2AssistUi>,
    dailyHost: DailyRecommendationHost,
    captureHost: SmartCaptureHostState,
    onCreateRecord: () -> Unit,
    quickCreateMerchant: suspend (String, SupplyMode) -> String?,
) {
    var mealPrefill by prefill
    var mealL2State by assist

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
        order: ParsedBillOrder,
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
        val order = ParsedBillOrder(
            merchantName = draft.merchantName ?: "",
            paidPriceCents = draft.paidPriceCents,
            couponNote = draft.couponNote,
            itemNames = draft.itemNames,
            cancelled = false,
            nonFood = false,
        )
        val matched = container.mealCaptureService.matchMerchant(order.merchantName, currentActiveMerchants())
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

    composable(AppRoutes.MEAL_LEDGER) {
        MealLedgerScreen(
            records = currentMealRecords(),
            merchantNames = currentMerchantNames(),
            zoneId = container.clock.zoneId(),
            onEditRecord = { record ->
                navController.navigate(AppRoutes.editMealRecord(record.id, record.merchantId))
            },
            onCreateRecord = onCreateRecord,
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
                availableMerchants = currentActiveMerchants(),
                mealCaptureService = container.mealCaptureService,
                visionDecision = currentVisionDecision(),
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
            availableMerchants = currentActiveMerchants(),
            mealCaptureService = container.mealCaptureService,
            visionDecision = currentVisionDecision(),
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
                availableMerchants = currentActiveMerchants(),
                mealCaptureService = container.mealCaptureService,
                visionDecision = currentVisionDecision(),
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
            merchants = currentActiveMerchants(),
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
}

internal fun NavGraphBuilder.pantryImportDestination(
    container: AppContainer,
    navController: NavHostController,
    scope: CoroutineScope,
    showMessage: (String) -> Unit,
    currentActiveMerchants: () -> List<MerchantProfile>,
    currentVisionDecision: () -> VisionDecision?,
    quickCreateMerchant: suspend (String, SupplyMode) -> String?,
    todayEpochDay: Int,
) {
    composable(
        route = AppRoutes.PANTRY_IMPORT,
        arguments = listOf(navArgument("uri") { type = NavType.StringType }),
    ) { backStackEntry ->
        val imageUri = backStackEntry.arguments?.getString("uri").orEmpty()
        PantryScreenshotImportDialog(
            merchants = currentActiveMerchants(),
            todayEpochDay = todayEpochDay,
            recognition = container.orderRecognitionService,
            photoPort = container.mealPhotoPort,
            visionDecision = currentVisionDecision(),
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
}
