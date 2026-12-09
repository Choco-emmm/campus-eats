package com.campuseats.ui.groupbuy

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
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
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.campuseats.capture.GroupBuyCaptureOutcome

/**
 * 开团截屏 OCR 导入三态：识别中 / 失败 / 已出结果（活动已生成或线索已入收件箱）。
 */
sealed interface GroupBuyCaptureUiState {
    data object Loading : GroupBuyCaptureUiState
    data class Failed(val message: String) : GroupBuyCaptureUiState
    data class Disabled(val message: String) : GroupBuyCaptureUiState
    data class Ready(
        val outcome: GroupBuyCaptureOutcome,
        val fallbackHint: String? = null,
    ) : GroupBuyCaptureUiState
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GroupBuyCaptureScreen(
    state: GroupBuyCaptureUiState,
    onBack: () -> Unit,
    onRetry: () -> Unit,
    onOpenAiSettings: () -> Unit = {},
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
            }
        }
    }
}

private fun GroupBuyCaptureOutcome.summary(): String = when (this) {
    is GroupBuyCaptureOutcome.AutoPromoted -> "已生成 ${activities.size} 场开团活动"
    is GroupBuyCaptureOutcome.LeadCreated -> "未达自动开团条件，已加入捕获线索待核实"
    is GroupBuyCaptureOutcome.ClosedExisting -> "已把当日 ${activities.size} 场活动标记为停接"
    is GroupBuyCaptureOutcome.CutoffUpdated -> "已更新截单时间，场次仍在接单"
    GroupBuyCaptureOutcome.Ignored -> "未识别到开团或停接信息"
}
