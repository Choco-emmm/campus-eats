package com.campuseats.ui.settings

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import com.campuseats.core.AppContainer
import com.campuseats.storage.backup.BackupArchiveCodec
import com.campuseats.storage.backup.BackupMode
import com.campuseats.storage.backup.ExportSummary
import com.campuseats.storage.backup.FullImportMode
import com.campuseats.storage.backup.ImportSummary
import kotlinx.coroutines.launch

private enum class JsonExportKind {
    TEMPLATE,
    FULL_JSON,
}

private sealed interface PendingImport {
    data object Template : PendingImport
    data class Full(val mode: FullImportMode) : PendingImport
}

/**
 * 数据备份与清单页面协调器：承载 SAF 文档选择器（`.zip` 与 `.json` 独立启动器）、
 * 格式自动识别、回滚快照刷新与结果提示。
 */
@Composable
fun DataBackupHost(
    container: AppContainer,
    onBack: () -> Unit,
    onMessage: (String) -> Unit,
) {
    val scope = rememberCoroutineScope()
    var pendingJsonExport by remember { mutableStateOf<JsonExportKind?>(null) }
    var pendingImport by remember { mutableStateOf<PendingImport?>(null) }
    var exportSummary by remember { mutableStateOf<ExportSummary?>(null) }
    var lastImportSummary by remember { mutableStateOf<ImportSummary?>(null) }
    var snapshots by remember { mutableStateOf<List<String>>(emptyList()) }

    LaunchedEffect(Unit) {
        snapshots = container.backupService.listSnapshots(container.backupFileStore)
    }

    val createZipLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/zip")
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            runCatching {
                val result = container.backupService.exportFullArchive()
                val store = container.backupDocumentStore ?: error("文档存储未初始化")
                store.writeBytes(uri.toString(), result.bytes)
                result.summary
            }.onSuccess { summary ->
                exportSummary = summary
                onMessage(exportResultMessage(BackupMode.FULL, summary))
            }.onFailure { onMessage(it.message ?: "导出失败") }
        }
    }

    val createJsonLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        val kind = pendingJsonExport
        pendingJsonExport = null
        if (uri == null || kind == null) return@rememberLauncherForActivityResult
        scope.launch {
            runCatching {
                val file = when (kind) {
                    JsonExportKind.TEMPLATE -> container.backupService.exportTemplate()
                    JsonExportKind.FULL_JSON -> container.backupService.exportFull()
                }
                val text = container.backupService.encode(file)
                val store = container.backupDocumentStore ?: error("文档存储未初始化")
                store.writeText(uri.toString(), text)
                ExportSummary.from(file)
            }.onSuccess { summary ->
                exportSummary = summary
                onMessage(exportResultMessage(summary.mode, summary))
            }.onFailure { onMessage(it.message ?: "导出失败") }
        }
    }

    val openDocumentLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        val pending = pendingImport
        pendingImport = null
        if (uri == null || pending == null) return@rememberLauncherForActivityResult
        scope.launch {
            runCatching {
                val store = container.backupDocumentStore ?: error("文档存储未初始化")
                val bytes = store.readBytes(uri.toString())
                when (pending) {
                    PendingImport.Template -> {
                        val archive = BackupArchiveCodec.decodeAuto(bytes, container.backupService::decode)
                        container.backupService.importTemplate(archive.file)
                    }
                    is PendingImport.Full -> container.backupService.importFullArchive(
                        bytes = bytes,
                        mode = pending.mode,
                        store = container.backupFileStore,
                    )
                }
            }.onSuccess { summary ->
                lastImportSummary = summary
                snapshots = container.backupService.listSnapshots(container.backupFileStore)
                onMessage(importResultMessage(pending, summary))
            }.onFailure { onMessage(it.message ?: "导入失败") }
        }
    }

    DataBackupScreen(
        onBack = onBack,
        onExportTemplate = {
            pendingJsonExport = JsonExportKind.TEMPLATE
            createJsonLauncher.launch("campus-eats-template.json")
        },
        onImportTemplate = {
            pendingImport = PendingImport.Template
            openDocumentLauncher.launch(IMPORT_MIME_TYPES)
        },
        onExportFull = {
            createZipLauncher.launch("campus-eats-backup.zip")
        },
        onExportFullJson = {
            pendingJsonExport = JsonExportKind.FULL_JSON
            createJsonLauncher.launch("campus-eats-backup.json")
        },
        onImportFull = { mode ->
            pendingImport = PendingImport.Full(mode)
            openDocumentLauncher.launch(IMPORT_MIME_TYPES)
        },
        exportSummary = exportSummary,
        snapshots = snapshots,
        lastImportSummary = lastImportSummary,
        onRollback = { name ->
            scope.launch {
                runCatching {
                    container.backupService.restoreSnapshot(name, container.backupFileStore)
                }.onSuccess { summary ->
                    lastImportSummary = summary
                    snapshots = container.backupService.listSnapshots(container.backupFileStore)
                    onMessage("已回滚到快照：$name；退路快照：${summary.snapshotName ?: "未知"}")
                }.onFailure { onMessage(it.message ?: "回滚失败") }
            }
        },
    )
}

private val IMPORT_MIME_TYPES = arrayOf(
    "application/zip",
    "application/octet-stream",
    "application/json",
    "text/plain",
    "*/*",
)

private fun exportResultMessage(kind: BackupMode, summary: ExportSummary): String {
    val base = if (kind == BackupMode.TEMPLATE) "同校清单模板已导出" else "个人全量备份已导出"
    val imageSuffix = if (kind == BackupMode.FULL) "、含 ${summary.images} 张回看图" else ""
    return "$base：商家 ${summary.merchants}、渠道 ${summary.channels}、分组 ${summary.groups}、" +
        "记录 ${summary.meals}、计划 ${summary.plans}、活动 ${summary.activities}、订单 ${summary.orders}、" +
        "取餐点 ${summary.pickupPoints}、来源 ${summary.watchSources}$imageSuffix"
}

private fun importResultMessage(pending: PendingImport, summary: ImportSummary): String = when (pending) {
    PendingImport.Template -> "清单已合并：新增商家 ${summary.merchantsAdded}、入口 ${summary.channelsAdded}、" +
        "分组 ${summary.groupsAdded}；跳过 ${summary.skipped} 条"
    is PendingImport.Full -> if (pending.mode == FullImportMode.RESTORE) {
        "已清空恢复，回滚快照：${summary.snapshotName ?: "未知"}"
    } else {
        "已增量合并：商家 +${summary.merchantsAdded}，记录 +${summary.mealsAdded}，" +
            "计划 +${summary.plansAdded}，活动 +${summary.activitiesAdded}；" +
            "跳过 ${summary.skipped} 条，冲突 ${summary.conflicts} 条"
    }
}
