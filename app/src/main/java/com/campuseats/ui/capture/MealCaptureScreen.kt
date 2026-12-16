package com.campuseats.ui.capture

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.TextButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.campuseats.capture.MealCaptureCandidate
import com.campuseats.capture.MealCaptureResult
import com.campuseats.capture.ParsedBillOrder
import com.campuseats.core.Money
import com.campuseats.parser.L2AssistOutcome
import com.campuseats.parser.L2Draft
import com.campuseats.storage.MerchantProfile
import com.campuseats.storage.SupplyMode
import com.campuseats.ui.components.MerchantSelectorField

/**
 * 截屏导入用餐记录的三态：识别中 / 识别失败 / 可预填。
 */
sealed interface MealCaptureUiState {
    data object Loading : MealCaptureUiState
    data class Failed(val message: String) : MealCaptureUiState
    data class Disabled(val message: String) : MealCaptureUiState
    data class Ready(val result: MealCaptureResult) : MealCaptureUiState
}

/**
 * L2 手动辅助解析的界面状态：未触发 / 未配置 / 进行中 / 失败 / 已出草稿。
 */
sealed interface MealL2AssistUi {
    data object Idle : MealL2AssistUi
    data object NotConfigured : MealL2AssistUi
    data object Running : MealL2AssistUi
    data class Failed(val message: String) : MealL2AssistUi
    data class Ready(val outcome: L2AssistOutcome) : MealL2AssistUi
}

/**
 * 截屏 OCR 预填页：多单勾选 → 商家匹配 / 一键新建并记住别名 → 交给用餐记录编辑器。
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun MealCaptureScreen(
    state: MealCaptureUiState,
    merchants: List<MerchantProfile>,
    l2State: MealL2AssistUi = MealL2AssistUi.Idle,
    onBack: () -> Unit,
    onRetry: () -> Unit,
    onUseOrder: (order: ParsedBillOrder, merchantId: String, rememberAlias: Boolean) -> Unit,
    onCreateMerchant: (order: ParsedBillOrder, name: String, rememberAlias: Boolean) -> Unit,
    onQuickCreateMerchant: (suspend (String, SupplyMode) -> String?)? = null,
    onRequestL2: () -> Unit = {},
    onApplyL2Draft: (draft: L2Draft) -> Unit = {},
    onOpenByokSettings: () -> Unit = {},
    onDismissL2: () -> Unit = {},
) {
    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background,
                ),
                navigationIcon = {
                    IconButton(onClick = onBack, modifier = Modifier.testTag("capture_back")) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                    }
                },
                title = {
                    Text(
                        text = "从截屏记一餐",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                    )
                },
            )
        },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            when (state) {
                MealCaptureUiState.Loading -> {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        CircularProgressIndicator(modifier = Modifier.size(20.dp))
                        Text(
                            text = "正在离线识别截屏…",
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.testTag("capture_loading"),
                        )
                    }
                }

                is MealCaptureUiState.Failed -> {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text("识别失败", style = MaterialTheme.typography.titleSmall)
                            Text(
                                text = state.message,
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.testTag("capture_error"),
                            )
                            FilledTonalButton(onClick = onRetry, modifier = Modifier.testTag("capture_retry")) {
                                Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("重试")
                            }
                        }
                    }
                }

                is MealCaptureUiState.Disabled -> {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text("当前档位下 AI 识图不可用", style = MaterialTheme.typography.titleSmall)
                            Text(
                                text = state.message,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.testTag("capture_disabled_hint"),
                            )
                            FilledTonalButton(
                                onClick = onOpenByokSettings,
                                modifier = Modifier.testTag("capture_open_ai_settings"),
                            ) { Text("去「AI 模型设置」配置") }
                        }
                    }
                }

                is MealCaptureUiState.Ready -> {
                    BillCaptureContent(
                        result = state.result,
                        merchants = merchants,
                        l2State = l2State,
                        onUseOrder = onUseOrder,
                        onCreateMerchant = onCreateMerchant,
                        onQuickCreateMerchant = onQuickCreateMerchant,
                        onRequestL2 = onRequestL2,
                        onApplyL2Draft = onApplyL2Draft,
                        onOpenByokSettings = onOpenByokSettings,
                        onDismissL2 = onDismissL2,
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun BillCaptureContent(
    result: MealCaptureResult,
    merchants: List<MerchantProfile>,
    l2State: MealL2AssistUi,
    onUseOrder: (ParsedBillOrder, String, Boolean) -> Unit,
    onCreateMerchant: (ParsedBillOrder, String, Boolean) -> Unit,
    onQuickCreateMerchant: (suspend (String, SupplyMode) -> String?)? = null,
    onRequestL2: () -> Unit,
    onApplyL2Draft: (L2Draft) -> Unit,
    onOpenByokSettings: () -> Unit,
    onDismissL2: () -> Unit,
) {
    val selectable = result.selectable

    var selectedKeys by remember(result) {
        mutableStateOf<Set<String>>(
            if (selectable.size == 1) setOf(orderKey(selectable.first(), 0)) else emptySet()
        )
    }

    Text(
        text = "建议截取订单列表卡片，或先展开「费用明细」再截屏，品名与用券金额才完整。",
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    result.warnings.forEach { warning ->
        Text(
            text = "· $warning",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.error,
        )
    }
    result.fallbackHint?.let { hint ->
        Text(
            text = hint,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.testTag("capture_fallback_hint"),
        )
    }

    if (selectable.isEmpty()) {
        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(
                text = "这张截屏里没有可用的餐饮订单（可能是已取消订单或骑行 / 电影等非餐饮项）。",
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier
                    .padding(14.dp)
                    .testTag("capture_no_orders"),
            )
        }
        return
    }

    Text(
        text = if (selectable.size > 1) "识别到 ${selectable.size} 张有效订单，勾选要记入用餐记录的条目" else "识别到 1 张订单",
        style = MaterialTheme.typography.labelMedium,
    )

    selectable.forEachIndexed { index, candidate ->
        val key = orderKey(candidate, index)
        val checked = key in selectedKeys
        Card(
            onClick = {
                selectedKeys = if (checked) selectedKeys - key else selectedKeys + key
            },
            colors = CardDefaults.cardColors(
                containerColor = if (checked) {
                    MaterialTheme.colorScheme.secondaryContainer
                } else {
                    MaterialTheme.colorScheme.surface
                },
            ),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("capture_order_$index"),
        ) {
            Row(
                modifier = Modifier.padding(14.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Checkbox(
                    checked = checked,
                    onCheckedChange = {
                        selectedKeys = if (checked) selectedKeys - key else selectedKeys + key
                    },
                    modifier = Modifier.testTag("capture_check_$index"),
                )
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = candidate.order.merchantName.ifBlank { "未识别到商家名" },
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            text = candidate.order.paidPriceText ?: "未识别金额",
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                    if (candidate.order.itemNames.isNotEmpty()) {
                        Text(
                            text = candidate.order.itemNames.joinToString("、"),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    candidate.order.couponNote?.let { note ->
                        Text(
                            text = "用券：$note",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Text(
                        text = if (checked) "已勾选" else "点击勾选这一单",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            }
        }
    }

    val selected = selectable.mapIndexedNotNull { index, candidate ->
        if (orderKey(candidate, index) in selectedKeys) candidate to index else null
    }

    if (result.needsSelection) Button(
        onClick = {},
        enabled = selected.isNotEmpty(),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("capture_next"),
    ) {
        Text(if (selected.isEmpty()) "下一步" else "下一步（已选 ${selected.size} 单）")
    }

    if (selected.isEmpty()) {
        Text(
            text = "先勾选要记入用餐记录的订单，再决定记到哪家商家。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.testTag("capture_pick_hint"),
        )
        return
    }

    selected.forEach { (candidate, index) ->
        OrderBindingSection(
            candidate = candidate,
            index = index,
            merchants = merchants,
            multi = selectable.size > 1,
            onUseOrder = onUseOrder,
            onCreateMerchant = onCreateMerchant,
            onQuickCreateMerchant = onQuickCreateMerchant,
        )
    }

    Spacer(Modifier.height(16.dp))
    if (!result.fromAi) L2AssistantSection(
        state = l2State,
        onRequestL2 = onRequestL2,
        onApplyDraft = onApplyL2Draft,
        onOpenSettings = onOpenByokSettings,
        onDismiss = onDismissL2,
    )
    Spacer(Modifier.height(32.dp))
}

private fun orderKey(candidate: MealCaptureCandidate, index: Int): String =
    candidate.order.merchantName + "|" + index

@Composable
private fun OrderBindingSection(
    candidate: MealCaptureCandidate,
    index: Int,
    merchants: List<MerchantProfile>,
    multi: Boolean,
    onUseOrder: (ParsedBillOrder, String, Boolean) -> Unit,
    onCreateMerchant: (ParsedBillOrder, String, Boolean) -> Unit,
    onQuickCreateMerchant: (suspend (String, SupplyMode) -> String?)? = null,
) {
    val order = candidate.order
    val suffix = if (multi) "_$index" else ""
    var rememberAlias by remember(order) { mutableStateOf(true) }
    var newName by remember(order) { mutableStateOf(order.merchantName) }
    var selectedBindId by remember(order) { mutableStateOf<String?>(null) }

    Text("记到哪家商家？", style = MaterialTheme.typography.labelMedium)
    candidate.matchedMerchant?.let { merchant ->
        Text(
            text = "匹配到已有商家「${merchant.merchant.name}」",
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.testTag("capture_matched_name$suffix"),
        )
        Button(
            onClick = { onUseOrder(order, merchant.merchant.id, rememberAlias) },
            modifier = Modifier.testTag("capture_use_matched$suffix"),
        ) {
            Text("记到这家")
        }
        if (MealCaptureNameDiffers(order.merchantName, merchant.merchant.name)) {
            AliasSwitch(order.merchantName, rememberAlias) { rememberAlias = it }
        }
    }

    if (candidate.matchedMerchant == null) {
        Text(
            text = "没匹配到已有商家，可搜索选择一家，或直接新建。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        MerchantSelectorField(
            merchants = merchants,
            selectedMerchantId = selectedBindId,
            label = "记到哪家商家",
            onSelect = { selectedBindId = it },
            quickCreate = onQuickCreateMerchant,
            tagPrefix = "capture_bind_picker$suffix",
        )
        Button(
            onClick = { selectedBindId?.let { onUseOrder(order, it, rememberAlias) } },
            enabled = selectedBindId != null,
            modifier = Modifier.testTag("capture_bind_confirm$suffix"),
        ) {
            Text("记到这家")
        }
        AliasSwitch(order.merchantName, rememberAlias) { rememberAlias = it }
    }

    OutlinedTextField(
        value = newName,
        onValueChange = { newName = it },
        label = { Text("新建商家名") },
        singleLine = true,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("capture_new_name$suffix"),
    )
    val create = { onCreateMerchant(order, newName, rememberAlias) }
    val createModifier = Modifier.fillMaxWidth().testTag("capture_create_merchant$suffix")
    if (candidate.matchedMerchant != null || selectedBindId != null) {
        OutlinedButton(onClick = create, modifier = createModifier) { Text("新建商家并记一餐") }
    } else {
        Button(onClick = create, modifier = createModifier) { Text("新建商家并记一餐") }
    }
}

@Composable
private fun L2AssistantSection(
    state: MealL2AssistUi,
    onRequestL2: () -> Unit,
    onApplyDraft: (L2Draft) -> Unit,
    onOpenSettings: () -> Unit,
    onDismiss: () -> Unit,
) {
    when (state) {
        MealL2AssistUi.Idle -> {
            FilledTonalButton(
                onClick = onRequestL2,
                modifier = Modifier.testTag("capture_l2_assist"),
            ) {
                Icon(Icons.Default.AutoAwesome, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text("用 AI 辅助解析")
            }
            Text(
                text = "仅发送本机脱敏后的文本，发送前可展开预览；草稿需你确认后才会保存。",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        MealL2AssistUi.NotConfigured -> {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text("尚未配置 AI 辅助解析端点或 API Key", style = MaterialTheme.typography.titleSmall)
                    Text(
                        "配置后才可手动触发智能兜底解析；未配置时 App 不发起外网请求。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    OutlinedButton(
                        onClick = onOpenSettings,
                        modifier = Modifier.testTag("capture_l2_settings"),
                    ) {
                        Text("前往配置")
                    }
                }
            }
        }

        MealL2AssistUi.Running -> {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                CircularProgressIndicator(modifier = Modifier.size(20.dp))
                Text(
                    text = "正在调用 AI 辅助解析…",
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.testTag("capture_l2_running"),
                )
            }
        }

        is MealL2AssistUi.Failed -> {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text("AI 辅助解析失败", style = MaterialTheme.typography.titleSmall)
                    Text(
                        text = state.message,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.testTag("capture_l2_error"),
                    )
                    Text("可以继续使用下方离线识别结果或手动填写。", style = MaterialTheme.typography.bodySmall)
                    TextButton(
                        onClick = onDismiss,
                        modifier = Modifier.testTag("capture_l2_dismiss"),
                    ) {
                        Text("返回手填")
                    }
                }
            }
        }

        is MealL2AssistUi.Ready -> L2DraftCard(outcome = state.outcome, onApplyDraft = onApplyDraft)
    }
}

@Composable
private fun L2DraftCard(outcome: L2AssistOutcome, onApplyDraft: (L2Draft) -> Unit) {
    val draft = outcome.draft
    var previewExpanded by remember { mutableStateOf(false) }

    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = "AI 草稿 · 待确认，不会自动保存",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                text = "商家：${draft.merchantName ?: "未识别到"}",
                style = MaterialTheme.typography.bodyMedium,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    text = "实付：${Money.formatYuan(draft.paidPriceCents)}",
                    style = MaterialTheme.typography.bodyMedium,
                )
                draft.couponNote?.let { coupon ->
                    Text(text = "用券：$coupon", style = MaterialTheme.typography.bodySmall)
                }
            }
            if (draft.itemNames.isNotEmpty()) {
                Text(
                    text = "品名：${draft.itemNames.joinToString("、")}",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            TextButton(
                onClick = { previewExpanded = !previewExpanded },
                modifier = Modifier.testTag("capture_l2_preview"),
            ) {
                Text(if (previewExpanded) "收起脱敏文本" else "查看即将发送的脱敏文本")
            }
            if (previewExpanded) {
                Text(
                    text = outcome.redactedPreview,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.testTag("capture_l2_preview_text"),
                )
            }
            Button(
                onClick = { onApplyDraft(draft) },
                modifier = Modifier.testTag("capture_l2_apply"),
            ) {
                Text("采用这份草稿")
            }
        }
    }
}

@Composable
private fun AliasSwitch(alias: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text("记住「$alias」为别名", style = MaterialTheme.typography.bodyMedium)
            Text(
                text = "下次同一家店截屏就能直接匹配，不用再选",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Switch(
            checked = checked,
            onCheckedChange = onChange,
            modifier = Modifier.testTag("capture_remember_alias"),
        )
    }
}

private fun MealCaptureNameDiffers(billName: String, merchantName: String): Boolean =
    billName.isNotBlank() && billName.trim() != merchantName.trim()
