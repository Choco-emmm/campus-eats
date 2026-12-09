package com.campuseats.ui.pantry

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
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
import com.campuseats.ui.components.MerchantSelectorField
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

private val DAY_FORMATTER: DateTimeFormatter = DateTimeFormatter.ofPattern("M月d日")

/**
 * 批次入库 / 再次入库表单：生产日期与到期日解耦，可只记生产日期，
 * 也可由「生产日期 + 保质期（天 / 月）」自动推算到期日。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PantryEditorDialog(
    existing: PantryItem?,
    merchants: List<MerchantProfile>,
    todayEpochDay: Int,
    onDismiss: () -> Unit,
    onSave: (PantryItemDraft) -> Unit,
    initialMerchantId: String? = null,
) {
    var merchantId by remember { mutableStateOf(existing?.merchantId ?: initialMerchantId) }
    var itemName by remember { mutableStateOf(existing?.itemName.orEmpty()) }
    var quantityText by remember { mutableStateOf(existing?.quantity?.toString() ?: "1") }
    var unit by remember { mutableStateOf(existing?.unit ?: "份") }
    var storageType by remember { mutableStateOf(existing?.storageType ?: PantryStorageType.FRIDGE) }
    var producedOn by remember { mutableStateOf(existing?.producedOnEpochDay) }
    var expiresOn by remember { mutableStateOf(existing?.expiresOnEpochDay) }
    var shelfLifeText by remember { mutableStateOf("") }
    var shelfLifeUnit by remember { mutableStateOf(ShelfLifeUnit.DAY) }
    var priceText by remember {
        mutableStateOf(existing?.referencePriceCents?.let { Money.formatYuanPlain(it) }.orEmpty())
    }
    var reminderDaysText by remember {
        mutableStateOf(
            existing?.reminderDaysBefore?.toString()
                ?: PantryItem.DEFAULT_REMINDER_DAYS_BEFORE.toString(),
        )
    }
    var note by remember { mutableStateOf(existing?.note.orEmpty()) }
    var datePickerTarget by remember { mutableStateOf<DateTarget?>(null) }
    var error by remember { mutableStateOf<String?>(null) }

    val shelfLifeAmount = shelfLifeText.trim().toIntOrNull()

    fun resolveExpiry(): Int? {
        val produced = producedOn ?: return expiresOn
        if (shelfLifeAmount != null && shelfLifeAmount > 0) {
            val days = if (shelfLifeUnit == ShelfLifeUnit.MONTH) shelfLifeAmount * 30 else shelfLifeAmount
            return produced + days
        }
        return expiresOn
    }

    fun submit() {
        val cleanedName = itemName.trim()
        val qty = quantityText.trim().toIntOrNull() ?: 0
        val reminderDays = reminderDaysText.trim().toIntOrNull()
            ?: PantryItem.DEFAULT_REMINDER_DAYS_BEFORE
        when {
            merchantId == null -> error = "请选择商家"
            cleanedName.isEmpty() -> error = "请填写品名"
            qty <= 0 -> error = "数量需大于 0"
            reminderDays !in 1..30 -> error = "提前提醒天数需在 1 到 30 之间"
            else -> onSave(
                PantryItemDraft(
                    id = existing?.id,
                    merchantId = merchantId!!,
                    itemName = cleanedName,
                    quantity = qty,
                    unit = unit.trim().ifEmpty { "份" },
                    storageType = storageType,
                    producedOnEpochDay = producedOn,
                    expiresOnEpochDay = resolveExpiry(),
                    reminderDaysBefore = reminderDays,
                    referencePriceCents = Money.parseYuanToCents(priceText),
                    note = note.trim().ifEmpty { null },
                )
            )
        }
    }

    if (datePickerTarget != null) {
        val current = when (datePickerTarget) {
            DateTarget.PRODUCED -> producedOn
            DateTarget.EXPIRES -> expiresOn
            else -> null
        }
        val initialMillis = current?.let {
            LocalDate.ofEpochDay(it.toLong()).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
        } ?: LocalDate.ofEpochDay(todayEpochDay.toLong()).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
        val dateState = rememberDatePickerState(initialSelectedDateMillis = initialMillis)
        DatePickerDialog(
            onDismissRequest = { datePickerTarget = null },
            confirmButton = {
                TextButton(
                    onClick = {
                        dateState.selectedDateMillis?.let { millis ->
                            val day = Instant.ofEpochMilli(millis).atZone(ZoneOffset.UTC).toLocalDate()
                                .toEpochDay().toInt()
                            when (datePickerTarget) {
                                DateTarget.PRODUCED -> producedOn = day
                                DateTarget.EXPIRES -> expiresOn = day
                                else -> Unit
                            }
                        }
                        datePickerTarget = null
                    },
                    modifier = Modifier.testTag("pantry_date_picker_confirm"),
                ) { Text("确定") }
            },
            dismissButton = {
                TextButton(onClick = { datePickerTarget = null }) { Text("取消") }
            },
        ) {
            DatePicker(state = dateState)
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (existing == null) "囤货入库" else "再次入库") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                MerchantSelectorField(
                    merchants = merchants,
                    selectedMerchantId = merchantId,
                    label = "归属商家",
                    onSelect = { merchantId = it },
                    tagPrefix = "pantry_merchant",
                )
                OutlinedTextField(
                    value = itemName,
                    onValueChange = { itemName = it; error = null },
                    label = { Text("品名") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("pantry_name_input"),
                )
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
                    DateButton(
                        label = "生产日期",
                        epochDay = producedOn,
                        onClick = { datePickerTarget = DateTarget.PRODUCED },
                        onClear = { producedOn = null },
                        tag = "pantry_produced_button",
                        modifier = Modifier.weight(1f),
                    )
                    DateButton(
                        label = "到期日",
                        epochDay = expiresOn,
                        onClick = { datePickerTarget = DateTarget.EXPIRES },
                        onClear = { expiresOn = null },
                        tag = "pantry_expires_button",
                        modifier = Modifier.weight(1f),
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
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
                OutlinedTextField(
                    value = priceText,
                    onValueChange = { priceText = it },
                    label = { Text("参考单价（选填，元）") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("pantry_price_input"),
                )
                OutlinedTextField(
                    value = note,
                    onValueChange = { note = it },
                    label = { Text("备注（选填）") },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("pantry_note_input"),
                )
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

private enum class DateTarget { PRODUCED, EXPIRES }

private enum class ShelfLifeUnit(val displayName: String) { DAY("天"), MONTH("月") }

@Composable
private fun DateButton(
    label: String,
    epochDay: Int?,
    onClick: () -> Unit,
    onClear: () -> Unit,
    tag: String,
    modifier: Modifier = Modifier,
) {
    Row(modifier = modifier, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        OutlinedButton(onClick = onClick, modifier = Modifier.testTag(tag)) {
            Text(epochDay?.let { LocalDate.ofEpochDay(it.toLong()).format(DAY_FORMATTER) } ?: label)
        }
        if (epochDay != null) {
            TextButton(onClick = onClear) { Text("清除") }
        }
    }
}
