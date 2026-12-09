package com.campuseats.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Backup
import androidx.compose.material.icons.filled.Share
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
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.campuseats.storage.backup.FullImportMode

/**
 * 双模式 JSON 导入导出入口（ADR-0002）。
 * 文件选择与读写由上层 `CampusEatsApp` 经薄端口封装，本页只负责动作分发与提示。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DataBackupScreen(
    onBack: () -> Unit,
    onExportTemplate: () -> Unit,
    onImportTemplate: () -> Unit,
    onExportFull: () -> Unit,
    onImportFull: (FullImportMode) -> Unit,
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
                description = "导出全部结构化业务记录（商家、渠道、分组、用餐记录、查价计划、开团活动、囤货条目、三温区空间配置与自动生成偏好），连同本地识别词表定制一并备份；本机回看配图不落盘。",
                exportLabel = "导出全量备份",
                importLabel = null,
                onExport = onExportFull,
                onImport = null,
                exportTag = "export_full_button",
                importTag = null,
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
        }
    }
}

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
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = onExport, modifier = Modifier.testTag(exportTag)) {
                    Text(exportLabel)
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
