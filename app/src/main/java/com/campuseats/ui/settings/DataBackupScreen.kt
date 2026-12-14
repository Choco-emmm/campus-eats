package com.campuseats.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Backup
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.campuseats.storage.backup.BackupMode
import com.campuseats.storage.backup.ExportSummary
import com.campuseats.storage.backup.FullImportMode
import com.campuseats.storage.backup.ImportSummary

/**
 * 双模式备份与清单导入导出入口（ADR-0002 / ADR-0019）。
 * 文件选择与读写由上层 `DataBackupHost` 经薄端口封装，本页只负责动作分发与提示。
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun DataBackupScreen(
    onBack: () -> Unit,
    onExportTemplate: () -> Unit,
    onImportTemplate: () -> Unit,
    onExportFull: () -> Unit,
    onImportFull: (FullImportMode) -> Unit,
    onExportFullJson: () -> Unit = {},
    exportSummary: ExportSummary? = null,
    snapshots: List<String> = emptyList(),
    lastImportSummary: ImportSummary? = null,
    onRollback: (String) -> Unit = {},
) {
    var pendingRollback by remember { mutableStateOf<String?>(null) }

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
                        "数据备份与清单",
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
                .verticalScroll(rememberScrollState())
                .padding(innerPadding)
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            BackupCard(
                icon = Icons.Default.Share,
                title = "同校清单模板",
                description = "仅导出商家、渠道入口与自定义分组；自动剥离用餐记录、商家印象与私人备注，不含本机配图与任何密钥，可分享给同校同学。",
                exportLabel = "导出同校清单",
                importLabel = "导入同校清单",
                onExport = onExportTemplate,
                onImport = onImportTemplate,
                exportTag = "export_template_button",
                importTag = "import_template_button",
            )

            BackupCard(
                icon = Icons.Default.Backup,
                title = "个人全量备份",
                description = "导出全部结构化业务记录（商家、渠道、分组、用餐记录、查价计划、开团活动、囤货条目、三温区空间配置、自动生成偏好与 AI 推测规律），连同本地识别词表定制一并打包为 .zip（含回看配图）；也可仅导出纯文本 JSON。",
                exportLabel = "导出全量备份",
                importLabel = null,
                onExport = onExportFull,
                onImport = null,
                exportTag = "export_full_button",
                importTag = null,
                secondaryExportLabel = "仅导纯文本 JSON",
                onSecondaryExport = onExportFullJson,
                secondaryExportTag = "export_full_json_button",
            )

            Card(
                shape = androidx.compose.foundation.shape.RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        "导入全量备份",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        "增量合并只补缺、不覆盖本地编辑；清空恢复会先在本地留存可回滚快照，再清库写回。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilledTonalButton(
                            onClick = { onImportFull(FullImportMode.MERGE) },
                            modifier = Modifier.testTag("import_full_merge_button"),
                        ) {
                            Text("增量合并")
                        }
                        OutlinedButton(
                            onClick = { onImportFull(FullImportMode.RESTORE) },
                            modifier = Modifier.testTag("import_full_restore_button"),
                        ) {
                            Text("清空恢复")
                        }
                    }
                }
            }

            exportSummary?.let { summary ->
                ExportSummaryCard(summary)
            }

            lastImportSummary?.let { summary ->
                ImportSummaryCard(summary)
            }

            SnapshotCard(
                snapshots = snapshots,
                onRollback = { name -> pendingRollback = name },
            )
        }
    }

    pendingRollback?.let { snapshotName ->
        AlertDialog(
            onDismissRequest = { pendingRollback = null },
            modifier = Modifier.testTag("snapshot_rollback_confirm_dialog"),
            title = { Text("回滚到该快照？") },
            text = {
                Text(
                    "将用快照「$snapshotName」替换当前数据；回滚前会自动再留存一份当前数据，之后仍可退回。",
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        onRollback(snapshotName)
                        pendingRollback = null
                    },
                    modifier = Modifier.testTag("snapshot_rollback_confirm_button"),
                ) {
                    Text("回滚")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { pendingRollback = null },
                    modifier = Modifier.testTag("snapshot_rollback_cancel_button"),
                ) {
                    Text("取消")
                }
            },
        )
    }
}

@Composable
private fun ExportSummaryCard(summary: ExportSummary) {
    val baseLine = "商家 ${summary.merchants} · 渠道 ${summary.channels} · 分组 ${summary.groups} · " +
        "用餐记录 ${summary.meals} · 计划 ${summary.plans} · 活动 ${summary.activities} · " +
        "订单 ${summary.orders} · 取餐点 ${summary.pickupPoints} · 来源 ${summary.watchSources}"
    val summaryText = if (summary.mode == BackupMode.FULL) {
        "$baseLine · 含 ${summary.images} 张回看图"
    } else {
        baseLine
    }
    Card(
        shape = androidx.compose.foundation.shape.RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                "本次导出概览",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                summaryText,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun ImportSummaryCard(summary: ImportSummary) {
    Card(
        shape = androidx.compose.foundation.shape.RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                "上次导入结果",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                "新增：商家 ${summary.merchantsAdded}、入口 ${summary.channelsAdded}、分组 ${summary.groupsAdded}、" +
                    "记录 ${summary.mealsAdded}、计划 ${summary.plansAdded}、活动 ${summary.activitiesAdded}、" +
                    "订单 ${summary.ordersAdded}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                "跳过 ${summary.skipped} 条；冲突 ${summary.conflicts} 条",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun SnapshotCard(
    snapshots: List<String>,
    onRollback: (String) -> Unit,
) {
    val latest = snapshots.lastOrNull()
    Card(
        shape = androidx.compose.foundation.shape.RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                "本地回滚快照",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                "快照保存在应用本地备份目录，仅本机可读，不会上传；回滚前会自动再留存一份当前数据。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (latest != null) {
                Text(
                    "最新快照：$latest",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.testTag("snapshot_latest_name"),
                )
                OutlinedButton(
                    onClick = { onRollback(latest) },
                    modifier = Modifier.testTag("snapshot_rollback_button"),
                ) {
                    Text("回滚到最新快照")
                }
            } else {
                Text(
                    "暂无本地快照；执行一次清空恢复或增量合并后会自动留存。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun BackupCard(
    icon: ImageVector,
    title: String,
    description: String,
    exportLabel: String,
    importLabel: String?,
    onExport: () -> Unit,
    onImport: (() -> Unit)?,
    exportTag: String,
    importTag: String?,
    secondaryExportLabel: String? = null,
    onSecondaryExport: (() -> Unit)? = null,
    secondaryExportTag: String? = null,
) {
    Card(
        shape = androidx.compose.foundation.shape.RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    modifier = Modifier.width(20.dp),
                    tint = MaterialTheme.colorScheme.primary,
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                )
            }
            Text(
                description,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Button(onClick = onExport, modifier = Modifier.testTag(exportTag)) {
                    Text(exportLabel)
                }
                if (secondaryExportLabel != null && onSecondaryExport != null && secondaryExportTag != null) {
                    OutlinedButton(
                        onClick = onSecondaryExport,
                        modifier = Modifier.testTag(secondaryExportTag),
                    ) {
                        Text(secondaryExportLabel)
                    }
                }
                if (importLabel != null && onImport != null && importTag != null) {
                    OutlinedButton(onClick = onImport, modifier = Modifier.testTag(importTag)) {
                        Text(importLabel)
                    }
                }
            }
        }
    }
}
