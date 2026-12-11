package com.campuseats.ui.pantry

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.campuseats.core.Money
import com.campuseats.storage.MerchantProfile
import com.campuseats.storage.PantryItem
import com.campuseats.storage.PantryItemDraft
import com.campuseats.storage.PantryStorageType
import com.campuseats.storage.SupplyMode
import com.campuseats.storage.expiryFromProducedOn
import com.campuseats.ui.components.MerchantSelectorField

/**
 * 批次入库 / 再次入库表单：生产日期与到期日解耦，可只记生产日期，
 * 也可由「生产日期 + 保质期（天 / 月）」自动推算到期日。
 *
 * [existing] 是现货批次的就地编辑：保存时沿用同一批次 ID。
 * [restockSource] 是历史耗尽批次的补货：只沿用商家 / 品名 / 单位 / 温区，
 * 生产 / 到期日期、参考价、备注与跟团订单来源引用一律不复制，保存后生成独立新批次。
 */
@Composable
fun PantryEditorDialog(
    existing: PantryItem?,
    merchants: List<MerchantProfile>,
    todayEpochDay: Int,
    onDismiss: () -> Unit,
    onSave: (PantryItemDraft) -> Unit,
    initialMerchantId: String? = null,
    onQuickCreateMerchant: (suspend (String, SupplyMode) -> String?)? = null,
    restockSource: PantryItem? = null,
) {
    val preset = existing ?: restockSource
    val isRestock = restockSource != null && existing == null
    var merchantId by remember { mutableStateOf(preset?.merchantId ?: initialMerchantId) }
    var sourceLabel by remember { mutableStateOf(if (isRestock) "" else existing?.sourceLabel.orEmpty()) }
    var itemName by remember { mutableStateOf(preset?.itemName.orEmpty()) }
    var quantityText by remember { mutableStateOf(existing?.quantity?.toString() ?: "1") }
    var unit by remember { mutableStateOf(existing?.unit ?: restockSource?.unit ?: "份") }
    var storageType by remember { mutableStateOf(existing?.storageType ?: restockSource?.storageType ?: PantryStorageType.FRIDGE) }
    var producedOn by remember { mutableStateOf(existing?.producedOnEpochDay) }
    var expiresOn by remember { mutableStateOf(existing?.expiresOnEpochDay) }
    var shelfLifeText by remember { mutableStateOf("") }
    var shelfLifeUnit by remember { mutableStateOf(ShelfLifeUnit.DAY) }
    var priceText by remember {
        mutableStateOf(
            existing?.referencePriceCents?.let { Money.formatYuanPlain(it) }.orEmpty(),
        )
    }
    var reminderDaysText by remember {
        mutableStateOf(
            existing?.reminderDaysBefore?.toString()
                ?: PantryItem.DEFAULT_REMINDER_DAYS_BEFORE.toString(),
        )
    }
    var note by remember { mutableStateOf(existing?.note.orEmpty()) }
    var datePickerTarget by remember { mutableStateOf<PantryDateTarget?>(null) }
    var error by remember { mutableStateOf<String?>(null) }

    val shelfLifeAmount = shelfLifeText.trim().toIntOrNull()

    fun resolveExpiry(): Int? {
        val produced = producedOn ?: return expiresOn
        if (shelfLifeAmount != null && shelfLifeAmount > 0) {
            return expiryFromProducedOn(produced, shelfLifeAmount, shelfLifeUnit == ShelfLifeUnit.MONTH)
        }
        return expiresOn
    }

    fun submit() {
        val cleanedName = itemName.trim()
        val qty = quantityText.trim().toIntOrNull() ?: 0
        val reminderDays = reminderDaysText.trim().toIntOrNull()
            ?: PantryItem.DEFAULT_REMINDER_DAYS_BEFORE
        val boundMerchantId = merchantId?.trim()?.takeIf { it.isNotEmpty() }
        when {
            cleanedName.isEmpty() -> error = "请填写品名"
            qty <= 0 -> error = "数量需大于 0"
            reminderDays !in 1..30 -> error = "提前提醒天数需在 1 到 30 之间"
            else -> onSave(
                PantryItemDraft(
                    id = existing?.id,
                    merchantId = boundMerchantId,
                    itemName = cleanedName,
                    quantity = qty,
                    unit = unit.trim().ifEmpty { "份" },
                    storageType = storageType,
                    producedOnEpochDay = producedOn,
                    expiresOnEpochDay = resolveExpiry(),
                    reminderDaysBefore = reminderDays,
                    referencePriceCents = Money.parseYuanToCents(priceText),
                    note = note.trim().ifEmpty { null },
                    sourceLabel = if (boundMerchantId == null) {
                        sourceLabel.trim().ifEmpty { null }
                    } else {
                        null
                    },
                )
            )
        }
    }

    datePickerTarget?.let { target ->
        PantryDatePickerDialog(
            target = target,
            current = when (target) {
                PantryDateTarget.PRODUCED -> producedOn
                PantryDateTarget.EXPIRES -> expiresOn
            },
            todayEpochDay = todayEpochDay,
            confirmTag = "pantry_date_picker_confirm",
            onSelect = { selectedTarget, day ->
                when (selectedTarget) {
                    PantryDateTarget.PRODUCED -> producedOn = day
                    PantryDateTarget.EXPIRES -> expiresOn = day
                }
            },
            onDismiss = { datePickerTarget = null },
        )
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = when {
                    existing != null -> "再次入库"
                    isRestock -> "补货入库"
                    else -> "囤货入库"
                },
                modifier = Modifier.testTag("pantry_editor_title"),
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 520.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                MerchantSelectorField(
                    merchants = merchants,
                    selectedMerchantId = merchantId,
                    label = "归属商家（可选）",
                    onSelect = { merchantId = it },
                    quickCreate = onQuickCreateMerchant,
                    tagPrefix = "pantry_merchant",
                )
                PantryPrivateSourceSection(
                    merchantId = merchantId,
                    sourceLabel = sourceLabel,
                    onMerchantClear = { merchantId = null },
                    onSourceLabelChange = { sourceLabel = it },
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedTextField(
                        value = itemName,
                        onValueChange = { itemName = it; error = null },
                        label = { Text("品名") },
                        singleLine = true,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("pantry_name_input"),
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = quantityText,
                        onValueChange = { quantityText = it },
                        label = { Text("数量") },
                        singleLine = true,
                        modifier = Modifier.width(110.dp).testTag("pantry_quantity_input"),
                    )
                    OutlinedTextField(
                        value = unit,
                        onValueChange = { unit = it },
                        label = { Text("单位") },
                        singleLine = true,
                        modifier = Modifier.width(110.dp).testTag("pantry_unit_input"),
                    )
                }
                Text("存放方式", style = MaterialTheme.typography.labelMedium)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    PantryStorageType.entries.forEach { option ->
                        FilterChip(
                            selected = storageType == option,
                            onClick = { storageType = option },
                            label = { Text(option.displayName) },
                            modifier = Modifier.testTag("pantry_storage_${option.name}"),
                        )
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    PantryDateButton(
                        label = "生产日期",
                        epochDay = producedOn,
                        onClick = { datePickerTarget = PantryDateTarget.PRODUCED },
                        onClear = { producedOn = null },
                        tag = "pantry_produced_button",
                        modifier = Modifier.weight(1f),
                    )
                    PantryDateButton(
                        label = "到期日",
                        epochDay = expiresOn,
                        onClick = { datePickerTarget = PantryDateTarget.EXPIRES },
                        onClear = { expiresOn = null },
                        tag = "pantry_expires_button",
                        modifier = Modifier.weight(1f),
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedTextField(
                        value = shelfLifeText,
                        onValueChange = { shelfLifeText = it },
                        label = { Text("保质期（选填，按生产日期推算）") },
                        singleLine = true,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("pantry_shelf_life_input"),
                    )
                    ShelfLifeUnit.entries.forEach { unit ->
                        FilterChip(
                            selected = shelfLifeUnit == unit,
                            onClick = { shelfLifeUnit = unit },
                            label = { Text(unit.displayName) },
                            modifier = Modifier.testTag("pantry_shelf_unit_${unit.name}"),
                        )
                    }
                }
                OutlinedTextField(
                    value = reminderDaysText,
                    onValueChange = { reminderDaysText = it; error = null },
                    label = { Text("提前提醒天数（默认 7 天）") },
                    singleLine = true,
                    modifier = Modifier
                        .width(180.dp)
                        .testTag("pantry_reminder_days_input"),
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedTextField(
                        value = priceText,
                        onValueChange = { priceText = it },
                        label = { Text("参考单价（选填，元）") },
                        singleLine = true,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("pantry_price_input"),
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedTextField(
                        value = note,
                        onValueChange = { note = it },
                        label = { Text("备注（选填）") },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("pantry_note_input"),
                    )
                }
                error?.let {
                    Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                }
            }
        },
        confirmButton = {
            TextButton(onClick = ::submit, modifier = Modifier.testTag("pantry_save_button")) {
                Text("保存")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        },
    )
}

/**
 * 无商家私人来源选择区块：仅当条目未绑定商家时展示可选的来源说明输入项；
 * 绑定商家时隐藏来源说明，表单保存时一并置空。
 */
@Composable
internal fun PantryPrivateSourceSection(
    merchantId: String?,
    sourceLabel: String,
    onMerchantClear: () -> Unit,
    onSourceLabelChange: (String) -> Unit,
) {
    FilterChip(
        selected = merchantId == null,
        onClick = onMerchantClear,
        label = { Text("无商家 / 私人来源") },
        modifier = Modifier.testTag("pantry_private_source_chip"),
    )
    if (merchantId == null) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            OutlinedTextField(
                value = sourceLabel,
                onValueChange = onSourceLabelChange,
                label = { Text("来源说明（选填，如「老妈寄的」）") },
                singleLine = true,
                modifier = Modifier
                    .weight(1f)
                    .testTag("pantry_source_label_input"),
            )
        }
    }
}

private enum class ShelfLifeUnit(val displayName: String) { DAY("天"), MONTH("月") }
