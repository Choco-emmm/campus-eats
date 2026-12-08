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
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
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
import com.campuseats.storage.MerchantProfile

/**
 * 截屏导入用餐记录的三态：识别中 / 识别失败 / 可预填。
 */
sealed interface MealCaptureUiState {
    data object Loading : MealCaptureUiState
    data class Failed(val message: String) : MealCaptureUiState
    data class Ready(val result: MealCaptureResult) : MealCaptureUiState
}

/**
 * 截屏 OCR 预填页（Spec #15）：多单勾选 → 商家匹配 / 一键新建并记住别名 → 交给用餐记录编辑器。
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun MealCaptureScreen(
    state: MealCaptureUiState,
    merchants: List<MerchantProfile>,
    onBack: () -> Unit,
    onRetry: () -> Unit,
    onUseOrder: (order: ParsedBillOrder, merchantId: String, rememberAlias: Boolean) -> Unit,
    onCreateMerchant: (order: ParsedBillOrder, name: String, rememberAlias: Boolean) -> Unit,
) {
    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background,
                ),
                navigationIcon = {
                    IconButton(onClick = onBack) {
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

                is MealCaptureUiState.Ready -> {
                    BillCaptureContent(
                        result = state.result,
                        merchants = merchants,
                        onUseOrder = onUseOrder,
                        onCreateMerchant = onCreateMerchant,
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
    onUseOrder: (ParsedBillOrder, String, Boolean) -> Unit,
    onCreateMerchant: (ParsedBillOrder, String, Boolean) -> Unit,
) {
    val selectable = result.selectable
    var pickedKey by remember(result) {
        mutableStateOf(if (selectable.size == 1) selectable.first().order.merchantName + "|0" else null)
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
        text = if (selectable.size > 1) "识别到 ${selectable.size} 张有效订单，选一张" else "识别到 1 张订单",
        style = MaterialTheme.typography.labelMedium,
    )

    selectable.forEachIndexed { index, candidate ->
        val key = candidate.order.merchantName + "|" + index
        val selected = pickedKey == key
        Card(
            onClick = { pickedKey = key },
            colors = CardDefaults.cardColors(
                containerColor = if (selected) {
                    MaterialTheme.colorScheme.secondaryContainer
                } else {
                    MaterialTheme.colorScheme.surface
                },
            ),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("capture_order_$index"),
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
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
                    text = if (selected) "已选中" else "点击选择这一单",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
        }
    }

    val picked: MealCaptureCandidate? = pickedKey?.let { key ->
        selectable.firstOrNull { candidate ->
            key == candidate.order.merchantName + "|" + selectable.indexOf(candidate)
        }
    }

    if (picked == null) {
        Text(
            text = "先选一张订单，再决定记到哪家商家。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        return
    }

    val order = picked.order
    var rememberAlias by remember(order) { mutableStateOf(true) }
    var newName by remember(order) { mutableStateOf(order.merchantName) }

    Text("记到哪家商家？", style = MaterialTheme.typography.labelMedium)
    picked.matchedMerchant?.let { merchant ->
        Text(
            text = "匹配到已有商家「${merchant.merchant.name}」",
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.testTag("capture_matched_name"),
        )
        Button(
            onClick = { onUseOrder(order, merchant.merchant.id, rememberAlias) },
            modifier = Modifier.testTag("capture_use_matched"),
        ) {
            Text("记到这家")
        }
        if (MealCaptureNameDiffers(order.merchantName, merchant.merchant.name)) {
            AliasSwitch(order.merchantName, rememberAlias) { rememberAlias = it }
        }
    }

    if (picked.matchedMerchant == null && merchants.isNotEmpty()) {
        Text(
            text = "没匹配到已有商家，可以挂到下面某一家，或直接新建。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            merchants.forEach { profile ->
                FilledTonalButton(
                    onClick = { onUseOrder(order, profile.merchant.id, rememberAlias) },
                    modifier = Modifier.testTag("capture_bind_${profile.merchant.id}"),
                ) {
                    Text(profile.merchant.name)
                }
            }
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
            .testTag("capture_new_name"),
    )
    Button(
        onClick = { onCreateMerchant(order, newName, rememberAlias) },
        modifier = Modifier
            .fillMaxWidth()
            .testTag("capture_create_merchant"),
    ) {
        Text("新建商家并记一餐")
    }
    Spacer(Modifier.height(32.dp))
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
