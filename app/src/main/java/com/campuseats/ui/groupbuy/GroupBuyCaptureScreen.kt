package com.campuseats.ui.groupbuy

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.campuseats.capture.GroupBuyActiveOutcome
import com.campuseats.capture.GroupBuyCaptureOutcome
import com.campuseats.storage.SupplyMode

/**
 * 开团主动导入三态：识别中 / 失败 / 已出结果（活动已生成、待确认卡或本地规则结果）。
 */
sealed interface GroupBuyCaptureUiState {
    data object Loading : GroupBuyCaptureUiState
    data class Failed(val message: String) : GroupBuyCaptureUiState
    data class Disabled(val message: String) : GroupBuyCaptureUiState
    data class Ready(
        val outcome: GroupBuyCaptureOutcome,
        val fallbackHint: String? = null,
    ) : GroupBuyCaptureUiState

    /** 主动识图 / 文本导入的结构化结果：熟店直落活动，新店待确认。 */
    data class ActiveImport(
        val outcome: GroupBuyActiveOutcome,
    ) : GroupBuyCaptureUiState
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GroupBuyCaptureScreen(
    state: GroupBuyCaptureUiState,
    onBack: () -> Unit,
    onRetry: () -> Unit,
    onOpenAiSettings: () -> Unit = {},
    onConfirmPending: (GroupBuyActiveOutcome.NewMerchantPending, String?) -> Unit = { _, _ -> },
) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("截屏识别开团") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                    }
                },
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(16.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            when (state) {
                GroupBuyCaptureUiState.Loading -> CircularProgressIndicator(modifier = Modifier.testTag("group_capture_loading"))
                is GroupBuyCaptureUiState.Failed -> {
                    Text(state.message, color = MaterialTheme.colorScheme.error)
                    OutlinedButton(onClick = onRetry, modifier = Modifier.testTag("group_capture_retry")) {
                        Icon(Icons.Default.Refresh, contentDescription = null)
                        Text(" 重试")
                    }
                }
                is GroupBuyCaptureUiState.Disabled -> {
                    Text(
                        text = state.message,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.testTag("group_capture_disabled_hint"),
                    )
                    OutlinedButton(
                        onClick = onOpenAiSettings,
                        modifier = Modifier.testTag("group_capture_open_ai_settings"),
                    ) { Text("去「AI 模型设置」配置") }
                }
                is GroupBuyCaptureUiState.Ready -> {
                    Text(
                        text = state.outcome.summary(),
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.testTag("group_capture_result"),
                    )
                    state.fallbackHint?.let { hint ->
                        Text(
                            text = hint,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.testTag("group_capture_fallback_hint"),
                        )
                    }
                }

                is GroupBuyCaptureUiState.ActiveImport -> ActiveImportCard(
                    outcome = state.outcome,
                    onConfirmPending = onConfirmPending,
                )
            }
        }
    }
}

@Composable
private fun ActiveImportCard(
    outcome: GroupBuyActiveOutcome,
    onConfirmPending: (GroupBuyActiveOutcome.NewMerchantPending, String?) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(
            text = outcome.origin.label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.testTag("active_import_origin"),
        )
        when (outcome) {
            is GroupBuyActiveOutcome.ActivityLanded -> {
                Text(
                    text = landedSummary(outcome.activity),
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.testTag("active_import_landed"),
                )
                Text(
                    text = "活动已生成，可在开团列表里微调时间与选品。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            is GroupBuyActiveOutcome.NewMerchantPending -> PendingConfirmCard(
                pending = outcome,
                onConfirm = onConfirmPending,
            )

            is GroupBuyActiveOutcome.LocalRule -> {
                Text(
                    text = localSummary(outcome.draft.merchantName, outcome.draft.summary),
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.testTag("active_import_local"),
                )
            }
        }
    }
}

@Composable
private fun PendingConfirmCard(
    pending: GroupBuyActiveOutcome.NewMerchantPending,
    onConfirm: (GroupBuyActiveOutcome.NewMerchantPending, String?) -> Unit,
) {
    var selectedMerchantId: String? by remember { mutableStateOf(null) }
    val draft = pending.draft
    val supplyLabel = draft.supplyMode?.displayName ?: SupplyMode.ONLINE_BAKERY.displayName

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            text = "确认新建商家并落活动",
            style = MaterialTheme.typography.titleMedium,
        )
        Text(
            text = "商家：${draft.merchantName ?: "未识别"}",
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.testTag("active_import_merchant_name"),
        )
        Text(
            text = "推断供给形态：$supplyLabel",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.testTag("active_import_supply_mode"),
        )
        draft.summary?.let { summary ->
            Text(
                text = summary,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        Row(verticalAlignment = Alignment.CenterVertically) {
            RadioButton(
                selected = selectedMerchantId == null,
                onClick = { selectedMerchantId = null },
                modifier = Modifier.testTag("active_import_choice_new"),
            )
            Text("新建商家（含推断的供给形态：$supplyLabel）")
        }
        pending.candidates.forEach { candidate ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                RadioButton(
                    selected = selectedMerchantId == candidate.merchant.id,
                    onClick = { selectedMerchantId = candidate.merchant.id },
                )
                Text(candidate.merchant.name)
            }
        }

        OutlinedButton(
            onClick = { onConfirm(pending, selectedMerchantId) },
            modifier = Modifier.testTag("active_import_confirm"),
        ) { Text("一键建店并落活动") }
    }
}

private fun landedSummary(activity: com.campuseats.storage.GroupBuyActivity): String =
    if (activity.summary.isBlank()) "已生成开团活动" else "已生成开团活动·${activity.summary}"

private fun localSummary(merchantName: String?, summary: String?): String {
    val name = merchantName?.takeIf { it.isNotBlank() }
    val base = summary?.takeIf { it.isNotBlank() } ?: "本地规则识别结果"
    return name?.let { "$it：$base" } ?: base
}

private fun GroupBuyCaptureOutcome.summary(): String = when (this) {
    is GroupBuyCaptureOutcome.AutoPromoted -> "已生成 ${activities.size} 场开团活动"
    is GroupBuyCaptureOutcome.LeadCreated -> "未达自动开团条件，已加入捕获线索待核实"
    is GroupBuyCaptureOutcome.ClosedExisting -> "已把当日 ${activities.size} 场活动标记为停接"
    is GroupBuyCaptureOutcome.CutoffUpdated -> "已更新截单时间，场次仍在接单"
    GroupBuyCaptureOutcome.Ignored -> "未识别到开团或停接信息"
    GroupBuyCaptureOutcome.FulfillmentIgnored -> "纯履约到货 / 存柜通知，已忽略"
}
