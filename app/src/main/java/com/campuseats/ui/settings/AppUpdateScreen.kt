package com.campuseats.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.campuseats.update.AppUpdateState

/**
 * 「版本与更新」二级页：当前 / 最新版本、手动检查、更新说明与离线可看的历史更新日志。
 * 只负责渲染 [AppUpdateState]，所有网络与持久化都留在更新服务里。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppUpdateScreen(
    state: AppUpdateState,
    onBack: () -> Unit,
    onCheck: () -> Unit,
    onOpenBrowserDownload: () -> Unit,
) {
    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = { Text("版本与更新") },
                navigationIcon = {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.testTag("update_back"),
                    ) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                    }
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
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            VersionCard(state = state)

            Button(
                onClick = onCheck,
                enabled = !state.checking && state.configured,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("update_check_button"),
            ) {
                Text(if (state.checking) "检查中…" else "检查更新")
            }

            state.message?.let { message ->
                Text(
                    text = message,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.testTag("update_message"),
                )
            }

            if (state.updateAvailable && state.latest != null) {
                AvailableUpdateCard(
                    versionName = state.latest.versionName,
                    notes = state.latest.notes,
                    onOpenBrowserDownload = onOpenBrowserDownload,
                )
            }

            Text(
                text = "历史更新日志",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (state.history.isEmpty()) {
                Text(
                    text = "还没有可显示的更新日志，手动检查一次即可拉取。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                state.history.forEach { entry ->
                    HistoryCard(
                        versionName = entry.versionName,
                        publishedAt = entry.publishedAt,
                        notes = entry.notes,
                    )
                }
            }
        }
    }
}

@Composable
private fun VersionCard(state: AppUpdateState) {
    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("当前版本", style = MaterialTheme.typography.bodyMedium)
                Text(
                    text = "v${state.currentVersionName}",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.testTag("update_current_version"),
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("最新版本", style = MaterialTheme.typography.bodyMedium)
                Text(
                    text = state.latest?.let { "v${it.versionName}" } ?: "尚未获取",
                    style = MaterialTheme.typography.titleSmall,
                    modifier = Modifier.testTag("update_latest_version"),
                )
            }
            if (!state.configured) {
                Text(
                    text = "当前构建未配置更新源，端内检查已关闭，可继续离线使用。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun AvailableUpdateCard(
    versionName: String,
    notes: String,
    onOpenBrowserDownload: () -> Unit,
) {
    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                text = "新版本 v$versionName",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                text = notes,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            OutlinedButton(
                onClick = onOpenBrowserDownload,
                modifier = Modifier.testTag("update_browser_download"),
            ) {
                Text("用浏览器下载")
            }
        }
    }
}

@Composable
private fun HistoryCard(
    versionName: String,
    publishedAt: String,
    notes: String,
) {
    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("update_history_item"),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "v$versionName",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                )
                if (publishedAt.isNotBlank()) {
                    Text(
                        text = publishedAt,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            Text(
                text = notes,
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }
}
