package com.campuseats.ui.groupbuy

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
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
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.campuseats.core.Money
import com.campuseats.storage.GroupBuyOrder
import com.campuseats.storage.PantryItemDraft
import com.campuseats.storage.PantryStorageType
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

private val DAY_FORMATTER: DateTimeFormatter = DateTimeFormatter.ofPattern("M月d日")

/** 批量入库确认框中可微调的单行商品草稿。 */
private data class ImportRow(
    val name: String,
    val quantityText: String,
    val unit: String,
    val priceText: String,
)

/**
 * 跟团订单一键入库确认框：预填商家与每条商品的品名 / 数量 / 单价，
 * 统一选择存放方式与可选生产日期 / 到期日，单品可微调；确认后一次性写入多条
 * 带来源订单 ID 的囤货条目。仅单向写入囤货表，不回写原订单。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OrderPantryImportDialog(
    order: GroupBuyOrder,
    merchantId: String,
    merchantName: String,
    todayEpochDay: Int,
    alreadyImported: Boolean,
    onDismiss: () -> Unit,
    onConfirm: (List<PantryItemDraft>) -> Unit,
) {
    val rows = remember(order.id) {
        mutableStateListOf<ImportRow>().apply {
            if (order.items.isEmpty()) {
                add(ImportRow("", "1", "份", ""))
            } else {
                order.items.forEach { item ->
                    add(
                        ImportRow(
                            name = item.name,
                            quantityText = item.quantity.coerceAtLeast(1).toString(),
                            unit = "份",
                            priceText = Money.formatYuanPlain(item.unitPriceCents),
                        )
                    )
                }
            }
        }
    }
    var storageType by remember { mutableStateOf(PantryStorageType.FREEZER) }
    var producedOn by remember { mutableStateOf<Int?>(null) }
    var expiresOn by remember { mutableStateOf<Int?>(null) }
    var datePickerTarget by remember { mutableStateOf<DateTarget?>(null) }
    var error by remember { mutableStateOf<String?>(null) }

    fun replaceRow(index: Int, row: ImportRow) {
        rows[index] = row
    }

    fun submit() {
        val drafts = rows.mapIndexed { index, row ->
            val cleanedName = row.name.trim()
            val qty = row.quantityText.trim().toIntOrNull() ?: 0
            when {
                cleanedName.isEmpty() -> error = "第 ${index + 1} 条品名不能为空"
                qty <= 0 -> error = "第 ${index + 1} 条数量需大于 0"
            }
            PantryItemDraft(
                merchantId = merchantId,
                itemName = cleanedName,
                quantity = qty,
                unit = row.unit.trim().ifEmpty { "份" },
                storageType = storageType,
                producedOnEpochDay = producedOn,
                expiresOnEpochDay = expiresOn,
                referencePriceCents = Money.parseYuanToCents(row.priceText),
                sourceOrderId = order.id,
            )
        }
        if (error != null) return
        onConfirm(drafts)
    }

    if (datePickerTarget != null) {
        val current = when (datePickerTarget) {
            DateTarget.PRODUCED -> producedOn
            DateTarget.EXPIRES -> expiresOn
            else -> null
        }
        val initialMillis = current?.let {
            LocalDate.ofEpochDay(it.toLong()).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
        } ?: LocalDate.ofEpochDay(todayEpochDay.toLong()).atStartOfDay(ZoneOffset.UTC)
            .toInstant().toEpochMilli()
        val dateState = rememberDatePickerState(initialSelectedDateMillis = initialMillis)
        DatePickerDialog(
            onDismissRequest = { datePickerTarget = null },
            confirmButton = {
                TextButton(
                    onClick = {
                        dateState.selectedDateMillis?.let { millis ->
                            val day = Instant.ofEpochMilli(millis).atZone(ZoneOffset.UTC)
                                .toLocalDate().toEpochDay().toInt()
                            when (datePickerTarget) {
                                DateTarget.PRODUCED -> producedOn = day
                                DateTarget.EXPIRES -> expiresOn = day
                                else -> Unit
                            }
                        }
                        datePickerTarget = null
                    },
                    modifier = Modifier.testTag("import_date_picker_confirm"),
                ) { Text("确定") }
            },
            dismissButton = { TextButton(onClick = { datePickerTarget = null }) { Text("取消") } },
        ) {
            DatePicker(state = dateState)
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("一键入库为囤货条目") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    text = "商家：$merchantName",
                    style = MaterialTheme.typography.bodyMedium,
                )
                Text(
                    text = "商品清单将作为独立批次写入囤货；入库只记录来源订单，不会改动原跟团订单。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (alreadyImported) {
                    Text(
                        text = "该订单已有入库记录，本次为补录，不会覆盖既有囤货条目。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.secondary,
                    )
                }
                rows.forEachIndexed { index, row ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("import_row_$index"),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        OutlinedTextField(
                            value = row.name,
                            onValueChange = { replaceRow(index, row.copy(name = it)); error = null },
                            label = { Text("品名") },
                            singleLine = true,
                            modifier = Modifier
                                .weight(1.4f)
                                .testTag("import_item_name_$index"),
                        )
                        OutlinedTextField(
                            value = row.quantityText,
                            onValueChange = {
                                replaceRow(index, row.copy(quantityText = it)); error = null
                            },
                            label = { Text("数量") },
                            singleLine = true,
                            modifier = Modifier
                                .weight(0.7f)
                                .testTag("import_item_qty_$index"),
                        )
                        OutlinedTextField(
                            value = row.unit,
                            onValueChange = { replaceRow(index, row.copy(unit = it)) },
                            label = { Text("单位") },
                            singleLine = true,
                            modifier = Modifier
                                .weight(0.7f)
                                .testTag("import_item_unit_$index"),
                        )
                        OutlinedTextField(
                            value = row.priceText,
                            onValueChange = { replaceRow(index, row.copy(priceText = it)) },
                            label = { Text("单价(元)") },
                            singleLine = true,
                            modifier = Modifier
                                .weight(0.9f)
                                .testTag("import_item_price_$index"),
                        )
                    }
                }
                Text("存放方式", style = MaterialTheme.typography.labelMedium)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    PantryStorageType.entries.forEach { option ->
                        FilterChip(
                            selected = storageType == option,
                            onClick = { storageType = option },
                            label = { Text(option.displayName) },
                            modifier = Modifier.testTag("import_storage_${option.name}"),
                        )
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    DateButton(
                        label = "生产日期",
                        epochDay = producedOn,
                        onClick = { datePickerTarget = DateTarget.PRODUCED },
                        onClear = { producedOn = null },
                        tag = "import_produced_button",
                        modifier = Modifier.weight(1f),
                    )
                    DateButton(
                        label = "到期日",
                        epochDay = expiresOn,
                        onClick = { datePickerTarget = DateTarget.EXPIRES },
                        onClear = { expiresOn = null },
                        tag = "import_expires_button",
                        modifier = Modifier.weight(1f),
                    )
                }
                error?.let {
                    Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = ::submit,
                modifier = Modifier.testTag("import_order_confirm"),
            ) { Text("确认入库") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        },
    )
}

private enum class DateTarget { PRODUCED, EXPIRES }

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
