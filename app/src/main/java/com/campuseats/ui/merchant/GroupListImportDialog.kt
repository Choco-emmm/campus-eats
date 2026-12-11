package com.campuseats.ui.merchant

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.campuseats.capture.GroupListDecision
import com.campuseats.capture.GroupListImportService
import com.campuseats.capture.GroupListPreviewItem
import com.campuseats.capture.MealPhotoPort
import com.campuseats.core.VisionDecision
import com.campuseats.core.VisionEntryDisabledException
import com.campuseats.core.VisionEntryDisabledReason
import com.campuseats.storage.MerchantProfile
import com.campuseats.storage.SupplyMode
import com.campuseats.ui.components.MerchantSelectorField
import kotlinx.coroutines.launch

/** 预览页单行草稿：勾选、修正会话名、归属商家、是否绑定为发团来源，逐行独立确认。 */
private data class GroupListRowState(
    val selected: Boolean = true,
    val name: String,
    val merchantId: String? = null,
    val bindAsSource: Boolean = true,
)

/**
 * 商家页「从微信群列表截图导入」：复用全局识图策略选图识别，按会话逐行预填候选名，
 * 可勾选 / 改名，逐项选已有商家或快建新商家，并独立确认是否绑定为发团来源。
 * 确认后一次性写入；未勾选、取消或校验失败都不产生商家或来源记录。
 */
@Composable
fun GroupListImportDialog(
    merchants: List<MerchantProfile>,
    recognition: GroupListImportService?,
    photoPort: MealPhotoPort?,
    visionDecision: VisionDecision?,
    onOpenAiSettings: () -> Unit,
    onDismiss: () -> Unit,
    onConfirm: (List<GroupListDecision>) -> Unit,
    onQuickCreateMerchant: (suspend (String, SupplyMode) -> String?)? = null,
    /** 系统分享 / 路由带入的已选图片 URI；进入表单后直接识别，不要求再次选图。 */
    initialImageUri: String? = null,
) {
    var previewItems by remember { mutableStateOf<List<GroupListPreviewItem>>(emptyList()) }
    var rows by remember { mutableStateOf<List<GroupListRowState>>(emptyList()) }
    var scanBusy by remember { mutableStateOf(false) }
    var imageHint by remember { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()

    fun applyPreview(preview: List<GroupListPreviewItem>) {
        previewItems = preview
        rows = preview.map { item ->
            GroupListRowState(name = item.name, merchantId = item.existingMerchantId)
        }
        error = null
    }

    suspend fun recognizeUri(uri: String) {
        if (photoPort == null || recognition == null) return
        scanBusy = true
        val saved = runCatching { photoPort.importCompressed(uri) }.getOrNull()
        scanBusy = false
        if (saved == null) {
            imageHint = "这张截图读取失败，换一张试试"
            return
        }
        val analysis = recognition.analyze(listOf(saved)).getOrElse {
            imageHint = when (it) {
                is VisionEntryDisabledException ->
                    "当前档位下 AI 识图不可用，可去配置或切换离线识别"
                else -> it.message ?: "识别失败"
            }
            return
        }
        analysis.fallbackHint?.let { imageHint = it }
        val preview = recognition.buildPreview(analysis)
        applyPreview(preview)
    }

    val pickScreenshot = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri == null || photoPort == null || recognition == null) return@rememberLauncherForActivityResult
        scope.launch { recognizeUri(uri.toString()) }
    }

    LaunchedEffect(initialImageUri) {
        val uri = initialImageUri ?: return@LaunchedEffect
        if (uri.isBlank()) return@LaunchedEffect
        recognizeUri(uri)
    }

    fun updateRow(index: Int, transform: (GroupListRowState) -> GroupListRowState) {
        rows = rows.toMutableList().also { it[index] = transform(it[index]) }
    }

    fun manualRow(): GroupListRowState = GroupListRowState(name = "")

    fun submit() {
        val decisions = rows.mapIndexed { index, row ->
            GroupListDecision(
                item = previewItems.getOrElse(index) {
                    GroupListPreviewItem(key = "manual|$index", name = row.name)
                },
                selected = row.selected,
                name = row.name.trim(),
                merchantId = row.merchantId,
                bindAsSource = row.bindAsSource,
            )
        }
        val incomplete = decisions.filter { it.selected && (it.name.isEmpty() || it.merchantId == null) }
        when {
            decisions.none { it.selected } -> error = "请至少勾选一个会话"
            incomplete.isNotEmpty() -> error = "请为勾选的会话填写名称并选择归属商家"
            else -> onConfirm(decisions)
        }
    }

    val entryDisabled = visionDecision is VisionDecision.EntryDisabled
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("从微信群列表截图导入") },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 520.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (recognition != null && photoPort != null) {
                    OutlinedButton(
                        onClick = { pickScreenshot.launch("image/*") },
                        enabled = !scanBusy && !entryDisabled,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("group_list_scan"),
                    ) {
                        Text(if (scanBusy) "识别中…" else "从截图识别群列表")
                    }
                    when (visionDecision) {
                        is VisionDecision.EntryDisabled -> {
                            Text(
                                if (visionDecision.reason == VisionEntryDisabledReason.NOT_CONFIGURED) {
                                    "尚未配置 AI 模型：当前档位不能直传，可去配置或切回离线识别。"
                                } else {
                                    "当前模型不支持图片输入：可去配置或切回离线识别。"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            TextButton(
                                onClick = onOpenAiSettings,
                                modifier = Modifier.testTag("group_list_open_ai_settings"),
                            ) { Text("去「AI 模型设置」配置") }
                        }
                        null, VisionDecision.OfflineOcr, is VisionDecision.DirectUpload -> Unit
                    }
                    imageHint?.let {
                        Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                    }
                }

                if (rows.isEmpty()) {
                    Text(
                        "选图后会话名会逐行列在这里；也可以点下方「＋ 添加会话」手填。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                rows.forEachIndexed { index, row ->
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("group_list_row_$index"),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            FilterChip(
                                selected = row.selected,
                                onClick = { updateRow(index) { it.copy(selected = !it.selected) } },
                                label = { Text("纳入") },
                                modifier = Modifier.testTag("group_list_check_$index"),
                            )
                            OutlinedTextField(
                                value = row.name,
                                onValueChange = {
                                    updateRow(index) { r -> r.copy(name = it) }
                                    error = null
                                },
                                label = { Text("会话 / 群名") },
                                singleLine = true,
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("group_list_name_$index"),
                            )
                        }
                        MerchantSelectorField(
                            merchants = merchants,
                            selectedMerchantId = row.merchantId,
                            label = "归属商家",
                            onSelect = { id -> updateRow(index) { r -> r.copy(merchantId = id) } },
                            quickCreate = onQuickCreateMerchant,
                            tagPrefix = "group_list_merchant_$index",
                        )
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Switch(
                                checked = row.bindAsSource,
                                onCheckedChange = { checked -> updateRow(index) { r -> r.copy(bindAsSource = checked) } },
                                modifier = Modifier.testTag("group_list_bind_$index"),
                            )
                            Text(
                                "绑定为发团来源",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }

                TextButton(
                    onClick = { rows = rows + manualRow() },
                    modifier = Modifier.testTag("group_list_add_row"),
                ) { Text("＋ 添加会话") }

                error?.let {
                    Text(
                        it,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.testTag("group_list_error"),
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = ::submit,
                modifier = Modifier.testTag("group_list_confirm"),
            ) { Text("确认导入") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, modifier = Modifier.testTag("group_list_cancel")) {
                Text("取消")
            }
        },
    )
}
