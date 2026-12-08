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
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.campuseats.update.AppUpdateState
import com.campuseats.update.UpdateDownloadPhase
import com.campuseats.update.UpdateDownloadState

/**
 * 「版本与更新」二级页：当前 / 最新版本、手动检查、更新说明、应用内下载进度与安装引导，
 * 以及离线可看的历史更新日志。只负责渲染状态，网络、校验与安装都留在服务与端口里。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppUpdateScreen(
    state: AppUpdateState,
    onBack: () -> Unit,
    onCheck: () -> Unit,
    onDownload: () -> Unit = {},
    onCancelDownload: () -> Unit = {},
    onInstallNow: () -> Unit = {},
    onOpenPermissionSettings: () -> Unit = {},
    permissionRequired: Boolean = false,
    installError: String? = null,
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
                    download = state.download,
                    permissionRequired = permissionRequired,
                    installError = installError,
                    onDownload = onDownload,
                    onCancelDownload = onCancelDownload,
                    onInstallNow = onInstallNow,
                    onOpenPermissionSettings = onOpenPermissionSettings,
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
    download: UpdateDownloadState,
    permissionRequired: Boolean,
    installError: String?,
    onDownload: () -> Unit,
    onCancelDownload: () -> Unit,
    onInstallNow: () -> Unit,
    onOpenPermissionSettings: () -> Unit,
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

            DownloadSection(
                download = download,
                permissionRequired = permissionRequired,
                installError = installError,
                onDownload = onDownload,
                onCancelDownload = onCancelDownload,
                onInstallNow = onInstallNow,
                onOpenPermissionSettings = onOpenPermissionSettings,
            )

            Text(
                text = "国产 ROM 安装器异常时，可用浏览器下载同一安装包。",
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
private fun DownloadSection(
    download: UpdateDownloadState,
    permissionRequired: Boolean,
    installError: String?,
    onDownload: () -> Unit,
    onCancelDownload: () -> Unit,
    onInstallNow: () -> Unit,
    onOpenPermissionSettings: () -> Unit,
) {
    when {
        download.phase == UpdateDownloadPhase.VERIFIED && permissionRequired -> {
            Text(
                text = "已下载并校验通过。首次安装需要允许「安装未知应用」，授权后会自动继续安装。",
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.testTag("update_permission_guide"),
            )
            Button(
                onClick = onOpenPermissionSettings,
                modifier = Modifier.testTag("update_permission_button"),
            ) {
                Text("去授权")
            }
        }
        download.phase == UpdateDownloadPhase.VERIFIED -> {
            Text(
                text = "安装包已校验通过，可直接安装。",
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.testTag("update_verified_note"),
            )
            installError?.let { error ->
                Text(
                    text = error,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.testTag("update_install_error"),
                )
            }
            Button(
                onClick = onInstallNow,
                modifier = Modifier.testTag("update_install_button"),
            ) {
                Text(if (installError != null) "再次尝试" else "重新安装")
            }
        }
        download.isActive -> {
            val fraction = download.progressFraction
            Text(
                text = downloadProgressLabel(download),
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.testTag("update_download_progress"),
            )
            if (fraction != null) {
                LinearProgressIndicator(
                    progress = { fraction },
                    modifier = Modifier.fillMaxWidth(),
                )
            } else {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            }
            TextButton(
                onClick = onCancelDownload,
                modifier = Modifier.testTag("update_cancel_button"),
            ) {
                Text("取消下载")
            }
        }
        else -> {
            download.errorMessage?.let { error ->
                Text(
                    text = error,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.testTag("update_download_error"),
                )
            }
            Button(
                onClick = onDownload,
                modifier = Modifier.testTag("update_download_button"),
            ) {
                Text(
                    when (download.phase) {
                        UpdateDownloadPhase.FAILED, UpdateDownloadPhase.CANCELLED -> "重试下载"
                        else -> "立即下载更新"
                    },
                )
            }
        }
    }
}

private fun downloadProgressLabel(download: UpdateDownloadState): String {
    if (download.phase == UpdateDownloadPhase.PREPARING) return "正在准备下载…"
    if (download.phase == UpdateDownloadPhase.VERIFYING) return "正在校验安装包…"
    val percent = download.progressFraction?.let { "${(it * 100).toInt()}%" } ?: "0%"
    val downloadedMb = "%.1f".format(download.downloadedBytes / (1024.0 * 1024.0))
    val totalMb = "%.1f".format(download.totalBytes / (1024.0 * 1024.0))
    return if (download.totalBytes > 0) {
        "已下载 $percent（$downloadedMb MB / $totalMb MB）"
    } else {
        "已下载 $percent（$downloadedMb MB）"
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
