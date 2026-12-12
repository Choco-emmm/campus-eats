package com.campuseats.ui.pantry

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.campuseats.capture.MealPhotoPort
import com.campuseats.core.VisionDecision
import com.campuseats.core.VisionEntryDisabledException
import com.campuseats.core.VisionEntryDisabledReason
import com.campuseats.order.OrderPrefill
import com.campuseats.order.OrderRecognitionService
import com.campuseats.storage.MerchantProfile
import com.campuseats.storage.PantryImportRow
import com.campuseats.storage.PantryItemDraft
import com.campuseats.storage.PantryStorageType
import com.campuseats.storage.SupplyMode
import com.campuseats.storage.buildPantryImportDrafts
import com.campuseats.storage.pantryImportRowsFromPrefill
import com.campuseats.ui.components.MerchantSelectorField
import kotlinx.coroutines.launch

/** 日期选择目标：[rowIndex] 为空表示批量作用于勾选行，否则定位到单行。 */
private data class RowDateTarget(val rowIndex: Int?, val target: PantryDateTarget)

/**
 * 囤货页「跟团订单截图识别」批量入库：复用订单识图与全局识图设置，选图后按商品逐行预填，
 * 可修正、可取消勾选；选择 / 快建商家后保留商品草稿，温区、生产日期与到期日支持批量与逐件修改。
 * 确认后一次性写入商家名下囤货条目；不关联、不新建开团活动与跟团订单。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PantryScreenshotImportDialog(
    merchants: List<MerchantProfile>,
    todayEpochDay: Int,
    recognition: OrderRecognitionService?,
    photoPort: MealPhotoPort?,
    visionDecision: VisionDecision?,
    onOpenAiSettings: () -> Unit,
    onDismiss: () -> Unit,
    onConfirm: (List<PantryItemDraft>) -> Unit,
    onQuickCreateMerchant: (suspend (String, SupplyMode) -> String?)? = null,
    /** 外部直接带入的识别结果；测试或已完成识图的入口使用。 */
    initialPrefill: OrderPrefill? = null,
    /** 系统分享带入的已选图片 URI；进入表单后直接识别，不要求再次选图。 */
    initialImageUri: String? = null,
) {
    var rows by remember {
        mutableStateOf<List<PantryImportRow>>(
            initialPrefill?.let { pantryImportRowsFromPrefill(it) } ?: emptyList(),
        )
    }
    var merchantId by remember { mutableStateOf<String?>(null) }
    var scanBusy by remember { mutableStateOf(false) }
    var imageHint by remember { mutableStateOf<String?>(null) }
    var datePicker by remember { mutableStateOf<RowDateTarget?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()

    fun applyPrefill(prefill: OrderPrefill) {
        val seeded = pantryImportRowsFromPrefill(prefill)
        rows = if (seeded.isEmpty()) {
            listOf(
                PantryImportRow(
                    name = "",
                    quantityText = "1",
                    unit = "份",
                    priceText = "",
                    storageType = PantryStorageType.FRIDGE,
                ),
            )
        } else {
            seeded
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
        val result = recognition.recognize(saved).getOrElse {
            imageHint = when (it) {
                is VisionEntryDisabledException ->
                    "当前档位下 AI 识图不可用，可去配置或切换离线识别"
                else -> it.message ?: "识别失败"
            }
            return
        }
        result.fallbackHint?.let { imageHint = it }
        applyPrefill(result.aiPrefill ?: result.offline)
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

    fun updateRow(index: Int, row: PantryImportRow) {
        rows = rows.toMutableList().also { it[index] = row }
    }

    fun batchRows(): List<PantryImportRow> = rows.filter { it.selected }

    fun applyBatchStorage(storage: PantryStorageType) {
        rows = rows.map { if (it.selected) it.copy(storageType = storage) else it }
    }

    fun submit() {
        val merchant = merchantId?.trim()?.takeIf { it.isNotEmpty() }
        if (merchant == null) {
            error = "请选择归属商家"
            return
        }
        val (drafts, errors) = buildPantryImportDrafts(merchant, rows)
        when {
            errors.isNotEmpty() -> error = errors.first()
            drafts.isEmpty() -> error = "请至少勾选一个入库商品"
            else -> onConfirm(drafts)
        }
    }

    datePicker?.let { target ->
        val current = when {
            target.rowIndex != null -> when (target.target) {
                PantryDateTarget.PRODUCED -> rows.getOrNull(target.rowIndex)?.producedOn
                PantryDateTarget.EXPIRES -> rows.getOrNull(target.rowIndex)?.expiresOn
            }
            else -> when (target.target) {
                PantryDateTarget.PRODUCED -> batchRows().firstOrNull()?.producedOn
                PantryDateTarget.EXPIRES -> batchRows().firstOrNull()?.expiresOn
            }
        }
        PantryDatePickerDialog(
            target = target.target,
            current = current,
            todayEpochDay = todayEpochDay,
            confirmTag = "pantry_import_date_confirm",
            onSelect = { selectedTarget, day ->
                rows = rows.map { row ->
                    val applies = target.rowIndex == null && row.selected ||
                        target.rowIndex != null && rows[target.rowIndex] === row
                    if (!applies) return@map row
                    when (selectedTarget) {
                        PantryDateTarget.PRODUCED -> row.copy(producedOn = day)
                        PantryDateTarget.EXPIRES -> row.copy(expiresOn = day)
                    }
                }
            },
            onDismiss = { datePicker = null },
        )
    }

    val entryDisabled = visionDecision is VisionDecision.EntryDisabled
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("跟团订单截图识别入库") },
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
                            .testTag("pantry_import_scan"),
                    ) {
                        Text(if (scanBusy) "识别中…" else "从截图识别订单")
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
                                modifier = Modifier.testTag("pantry_import_open_ai_settings"),
                            ) { Text("去「AI 模型设置」配置") }
                        }
                        null, VisionDecision.OfflineOcr, is VisionDecision.DirectUpload -> Unit
                    }
                    imageHint?.let {
                        Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                    }
                }

                MerchantSelectorField(
                    merchants = merchants,
                    selectedMerchantId = merchantId,
                    label = "归属商家",
                    onSelect = { merchantId = it },
                    quickCreate = onQuickCreateMerchant,
                    tagPrefix = "pantry_import_merchant",
                )

                if (rows.isEmpty()) {
                    Text(
                        "选图后商品会逐行列在这里；也可以点下方「＋ 添加商品」手填。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                rows.forEachIndexed { index, row ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("pantry_import_row_$index"),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        OutlinedTextField(
                            value = row.name,
                            onValueChange = { updateRow(index, row.copy(name = it)); error = null },
                            label = { Text("品名") },
                            singleLine = true,
                            modifier = Modifier
                                .weight(1.4f)
                                .testTag("pantry_import_name_$index"),
                        )
                        OutlinedTextField(
                            value = row.quantityText,
                            onValueChange = {
                                updateRow(index, row.copy(quantityText = it)); error = null
                            },
                            label = { Text("数量") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier
                                .weight(0.7f)
                                .testTag("pantry_import_qty_$index"),
                        )
                        OutlinedTextField(
                            value = row.unit,
                            onValueChange = { updateRow(index, row.copy(unit = it)) },
                            label = { Text("单位") },
                            singleLine = true,
                            modifier = Modifier
                                .weight(0.55f)
                                .testTag("pantry_import_unit_$index"),
                        )
                        OutlinedTextField(
                            value = row.priceText,
                            onValueChange = { updateRow(index, row.copy(priceText = it)) },
                            label = { Text("单价(元)") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            modifier = Modifier
                                .weight(0.8f)
                                .testTag("pantry_import_price_$index"),
                        )
                    }
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        FilterChip(
                            selected = row.selected,
                            onClick = { updateRow(index, row.copy(selected = !row.selected)) },
                            label = { Text("入库") },
                            modifier = Modifier.testTag("pantry_import_check_$index"),
                        )
                        PantryStorageType.entries.forEach { option ->
                            FilterChip(
                                selected = row.storageType == option,
                                onClick = { updateRow(index, row.copy(storageType = option)) },
                                label = { Text(option.displayName) },
                                modifier = Modifier.testTag("pantry_import_storage_${index}_${option.name}"),
                            )
                        }
                        PantryDateButton(
                            label = "生产日期",
                            epochDay = row.producedOn,
                            onClick = { datePicker = RowDateTarget(index, PantryDateTarget.PRODUCED) },
                            onClear = { updateRow(index, row.copy(producedOn = null)) },
                            tag = "pantry_import_produced_$index",
                            clearTag = "pantry_import_produced_clear_$index",
                            modifier = Modifier.padding(start = 4.dp),
                        )
                        PantryDateButton(
                            label = "到期日",
                            epochDay = row.expiresOn,
                            onClick = { datePicker = RowDateTarget(index, PantryDateTarget.EXPIRES) },
                            onClear = { updateRow(index, row.copy(expiresOn = null)) },
                            tag = "pantry_import_expires_$index",
                            clearTag = "pantry_import_expires_clear_$index",
                            modifier = Modifier.padding(start = 4.dp),
                        )
                    }
                }

                TextButton(
                    onClick = {
                        rows = rows + PantryImportRow(
                            name = "",
                            quantityText = "1",
                            unit = "份",
                            priceText = "",
                            storageType = PantryStorageType.FRIDGE,
                        )
                    },
                    modifier = Modifier.testTag("pantry_import_add_row"),
                ) { Text("＋ 添加商品") }

                Text("批量设置（作用于勾选商品）", style = MaterialTheme.typography.labelMedium)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    PantryStorageType.entries.forEach { option ->
                        FilterChip(
                            selected = batchRows().all { it.storageType == option },
                            onClick = { applyBatchStorage(option) },
                            label = { Text(option.displayName) },
                            modifier = Modifier.testTag("pantry_import_batch_storage_${option.name}"),
                        )
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    PantryDateButton(
                        label = "生产日期",
                        epochDay = batchRows().firstOrNull()?.producedOn,
                        onClick = { datePicker = RowDateTarget(null, PantryDateTarget.PRODUCED) },
                        onClear = { rows = rows.map { if (it.selected) it.copy(producedOn = null) else it } },
                        tag = "pantry_import_batch_produced",
                        clearTag = "pantry_import_batch_produced_clear",
                        modifier = Modifier.weight(1f),
                    )
                    PantryDateButton(
                        label = "到期日",
                        epochDay = batchRows().firstOrNull()?.expiresOn,
                        onClick = { datePicker = RowDateTarget(null, PantryDateTarget.EXPIRES) },
                        onClear = { rows = rows.map { if (it.selected) it.copy(expiresOn = null) else it } },
                        tag = "pantry_import_batch_expires",
                        clearTag = "pantry_import_batch_expires_clear",
                        modifier = Modifier.weight(1f),
                    )
                }

                error?.let {
                    Text(
                        it,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.testTag("pantry_import_error"),
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = ::submit,
                modifier = Modifier.testTag("pantry_import_confirm"),
            ) { Text("确认入库") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, modifier = Modifier.testTag("pantry_import_cancel")) {
                Text("取消")
            }
        },
    )
}
