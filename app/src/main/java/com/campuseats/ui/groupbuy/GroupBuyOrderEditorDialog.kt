package com.campuseats.ui.groupbuy

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.campuseats.core.Money
import com.campuseats.delivery.DeliveryEtaEstimator
import com.campuseats.delivery.DistanceTier
import com.campuseats.storage.CourierType
import com.campuseats.storage.GroupBuyOrder
import com.campuseats.storage.GroupBuyOrderDraft
import com.campuseats.storage.GroupBuyOrderItem
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

private data class ItemRow(
    val name: String = "",
    val quantity: String = "1",
    val price: String = "",
) {
    fun toItem(): GroupBuyOrderItem = GroupBuyOrderItem(
        name = name.trim(),
        quantity = quantity.trim().toIntOrNull()?.coerceAtLeast(1) ?: 1,
        unitPriceCents = Money.parseYuanToCents(price) ?: 0L,
    )
}

/**
 * 新建 / 编辑一笔「跟团订单」：商品明细、实付总价、发货日期、快递类型与发货地。
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun GroupBuyOrderEditorDialog(
    activityId: String,
    existing: GroupBuyOrder?,
    zoneId: ZoneId,
    nowEpochMillis: Long,
    defaultDestinationProvince: String? = null,
    onDismiss: () -> Unit,
    onSave: (GroupBuyOrderDraft) -> Unit,
    onDelete: ((GroupBuyOrder) -> Unit)? = null,
) {
    val today = Instant.ofEpochMilli(nowEpochMillis).atZone(zoneId).toLocalDate()

    var rows by remember(existing?.id) {
        mutableStateOf(
            existing?.items?.map { ItemRow(it.name, it.quantity.toString(), Money.formatYuanPlain(it.unitPriceCents)) }
                ?.ifEmpty { listOf(ItemRow()) }
                ?: listOf(ItemRow())
        )
    }
    var totalText by remember(existing?.id) {
        mutableStateOf(existing?.totalPaidCents?.let { Money.formatYuanPlain(it) }.orEmpty())
    }
    var shipDateEpochDay by remember(existing?.id) { mutableStateOf(existing?.shipDateEpochDay) }
    var courier by remember(existing?.id) { mutableStateOf(existing?.courier) }
    var origin by remember(existing?.id) { mutableStateOf(existing?.origin.orEmpty()) }
    var destinationProvince by remember(existing?.id) {
        mutableStateOf(existing?.destinationProvince ?: defaultDestinationProvince.orEmpty())
    }
    var distanceTierOverride by remember(existing?.id) { mutableStateOf(existing?.distanceTierOverride) }
    var etaStartEpochDay by remember(existing?.id) { mutableStateOf(existing?.etaStartEpochDay) }
    var etaEndEpochDay by remember(existing?.id) { mutableStateOf(existing?.etaEndEpochDay) }
    var etaManual by remember(existing?.id) { mutableStateOf(existing?.etaManuallyOverridden ?: false) }
    var calendarSyncEnabled by remember(existing?.id) { mutableStateOf(existing?.calendarSyncEnabled ?: true) }
    var showEtaPicker by remember { mutableStateOf(false) }
    var notes by remember(existing?.id) { mutableStateOf(existing?.notes.orEmpty()) }
    var showDatePicker by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    val autoTier = remember(origin, destinationProvince, distanceTierOverride) {
        distanceTierOverride ?: DeliveryEtaEstimator.tierOf(origin, destinationProvince)
    }
    val autoEta = remember(shipDateEpochDay, courier, autoTier) {
        val ship = shipDateEpochDay
        val type = courier
        if (ship != null && type != null && autoTier != null) {
            DeliveryEtaEstimator.estimate(ship, type, autoTier)
        } else {
            null
        }
    }
    val effectiveEtaStart = if (etaManual) etaStartEpochDay else autoEta?.startEpochDay
    val effectiveEtaEnd = if (etaManual) etaEndEpochDay else autoEta?.endEpochDay

    val autoTotalCents = rows.sumOf { it.toItem().subtotalCents }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(if (existing == null) "记录跟团订单" else "编辑跟团订单", fontWeight = FontWeight.Bold)
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 520.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text("商品明细", style = MaterialTheme.typography.labelMedium)
                rows.forEachIndexed { index, row ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        OutlinedTextField(
                            value = row.name,
                            onValueChange = { value ->
                                rows = rows.toMutableList().also { it[index] = it[index].copy(name = value) }
                            },
                            label = { Text("品名", style = MaterialTheme.typography.labelSmall) },
                            singleLine = true,
                            modifier = Modifier
                                .weight(1.4f)
                                .testTag("order_item_name_$index"),
                        )
                        OutlinedTextField(
                            value = row.quantity,
                            onValueChange = { value ->
                                rows = rows.toMutableList().also { it[index] = it[index].copy(quantity = value) }
                            },
                            label = { Text("数量", style = MaterialTheme.typography.labelSmall) },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier
                                .weight(0.7f)
                                .testTag("order_item_qty_$index"),
                        )
                        OutlinedTextField(
                            value = row.price,
                            onValueChange = { value ->
                                rows = rows.toMutableList().also { it[index] = it[index].copy(price = value) }
                            },
                            label = { Text("单价", style = MaterialTheme.typography.labelSmall) },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            modifier = Modifier
                                .weight(0.9f)
                                .testTag("order_item_price_$index"),
                        )
                        if (rows.size > 1) {
                            IconButton(
                                onClick = { rows = rows.toMutableList().also { it.removeAt(index) } },
                                modifier = Modifier.testTag("order_remove_item_$index"),
                            ) {
                                Icon(Icons.Default.Delete, contentDescription = "删除商品", modifier = Modifier.size(18.dp))
                            }
                        }
                    }
                }
                TextButton(
                    onClick = { rows = rows + ItemRow() },
                    modifier = Modifier.testTag("order_add_item"),
                ) {
                    Text("＋ 添加商品")
                }

                OutlinedTextField(
                    value = totalText,
                    onValueChange = { totalText = it },
                    label = { Text("实付总价（元）") },
                    placeholder = { Text("自动汇总 ${Money.formatYuanPlain(autoTotalCents)}") },
                    supportingText = { Text("商品清单自动汇总 ${Money.formatYuan(autoTotalCents)}，手改后以手改价为准") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("order_total_input"),
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TextButton(
                        onClick = { showDatePicker = true },
                        modifier = Modifier.testTag("order_ship_date"),
                    ) {
                        Text(
                            shipDateEpochDay?.let {
                                "发货日 " + LocalDate.ofEpochDay(it).format(DateTimeFormatter.ofPattern("M/d"))
                            } ?: "选择发货日期（可选）"
                        )
                    }
                    if (shipDateEpochDay != null) {
                        TextButton(
                            onClick = { shipDateEpochDay = null },
                            modifier = Modifier.testTag("order_ship_date_clear"),
                        ) { Text("×") }
                    }
                }

                Text("快递类型", style = MaterialTheme.typography.labelMedium)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    CourierType.entries.forEach { type ->
                        FilterChip(
                            selected = courier == type,
                            onClick = { courier = if (courier == type) null else type },
                            label = { Text(type.displayName) },
                            modifier = Modifier.testTag("order_courier_${type.name}"),
                        )
                    }
                }

                OutlinedTextField(
                    value = origin,
                    onValueChange = { origin = it },
                    label = { Text("发货地（城市或省份）") },
                    placeholder = { Text("如：杭州 / 广州天河 / 浙江") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("order_origin"),
                )

                OutlinedTextField(
                    value = destinationProvince,
                    onValueChange = { destinationProvince = it },
                    label = { Text("收货省份（默认来自「我的」设置）") },
                    placeholder = { Text("如：广东") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("order_dest_province"),
                )

                Text("距离档位", style = MaterialTheme.typography.labelMedium)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilterChip(
                        selected = distanceTierOverride == null,
                        onClick = { distanceTierOverride = null },
                        label = { Text("自动判断") },
                        modifier = Modifier.testTag("order_distance_auto"),
                    )
                    DistanceTier.entries.forEach { tier ->
                        FilterChip(
                            selected = distanceTierOverride == tier,
                            onClick = { distanceTierOverride = tier },
                            label = { Text(tier.displayName) },
                            modifier = Modifier.testTag("order_distance_${tier.name}"),
                        )
                    }
                }

                Text(
                    text = when {
                        effectiveEtaStart == null ->
                            "预计收货：补全发货日、快递类型与距离后可自动推演"
                        etaManual ->
                            "预计收货（手动）：${etaLabel(effectiveEtaStart, effectiveEtaEnd)}"
                        else ->
                            "预计收货（${autoTier?.displayName ?: "自动"}）：${etaLabel(effectiveEtaStart, effectiveEtaEnd)}"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.testTag("order_eta_text"),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(
                        onClick = { showEtaPicker = true },
                        modifier = Modifier.testTag("order_eta_pick"),
                    ) { Text("手动设置预计收货日") }
                    if (etaManual) {
                        TextButton(
                            onClick = {
                                etaManual = false
                                etaStartEpochDay = null
                                etaEndEpochDay = null
                            },
                            modifier = Modifier.testTag("order_eta_reset"),
                        ) { Text("恢复自动推演") }
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("同步预计收货到系统日历", style = MaterialTheme.typography.bodySmall)
                    Switch(
                        checked = calendarSyncEnabled,
                        onCheckedChange = { calendarSyncEnabled = it },
                        modifier = Modifier.testTag("order_calendar_sync"),
                    )
                }

                OutlinedTextField(
                    value = notes,
                    onValueChange = { notes = it },
                    label = { Text("订单备注（可选）") },
                    placeholder = { Text("如：吐司切 6 片 / 放自提柜") },
                    minLines = 2,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("order_notes"),
                )

                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    val items = rows.map { it.toItem() }.filter { it.name.isNotEmpty() }
                    if (items.isEmpty()) {
                        error = "请至少填写一个商品品名"
                        return@TextButton
                    }
                    val typedTotal = Money.parseYuanToCents(totalText)
                    val auto = items.sumOf { it.subtotalCents }
                    onSave(
                        GroupBuyOrderDraft(
                            id = existing?.id,
                            activityId = activityId,
                            items = items,
                            totalPaidCents = typedTotal?.takeIf { it != auto },
                            shipDateEpochDay = shipDateEpochDay,
                            courier = courier,
                            origin = origin,
                            destinationProvince = destinationProvince,
                            distanceTierOverride = distanceTierOverride,
                            etaStartEpochDay = effectiveEtaStart,
                            etaEndEpochDay = effectiveEtaEnd,
                            etaManuallyOverridden = etaManual,
                            calendarSyncEnabled = calendarSyncEnabled,
                            notes = notes,
                        )
                    )
                },
                modifier = Modifier.testTag("order_save"),
            ) { Text("保存") }
        },
        dismissButton = {
            Row {
                if (existing != null && onDelete != null) {
                    TextButton(
                        onClick = { onDelete(existing) },
                        modifier = Modifier.testTag("order_delete"),
                    ) { Text("删除", color = MaterialTheme.colorScheme.error) }
                }
                TextButton(onClick = onDismiss) { Text("取消") }
            }
        },
    )

    if (showEtaPicker) {
        val initialMillis = (effectiveEtaStart?.let { LocalDate.ofEpochDay(it) } ?: today)
            .atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
        val etaState = rememberDatePickerState(initialSelectedDateMillis = initialMillis)
        DatePickerDialog(
            onDismissRequest = { showEtaPicker = false },
            confirmButton = {
                TextButton(
                    onClick = {
                        etaState.selectedDateMillis?.let { millis ->
                            val day = Instant.ofEpochMilli(millis)
                                .atZone(ZoneOffset.UTC).toLocalDate().toEpochDay()
                            etaStartEpochDay = day
                            etaEndEpochDay = day
                            etaManual = true
                        }
                        showEtaPicker = false
                    },
                    modifier = Modifier.testTag("order_eta_confirm"),
                ) { Text("确定") }
            },
            dismissButton = { TextButton(onClick = { showEtaPicker = false }) { Text("取消") } },
        ) {
            DatePicker(state = etaState)
        }
    }

    if (showDatePicker) {
        val initialMillis = (shipDateEpochDay?.let { LocalDate.ofEpochDay(it) } ?: today)
            .atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
        val dateState = rememberDatePickerState(initialSelectedDateMillis = initialMillis)
        DatePickerDialog(
            onDismissRequest = { showDatePicker = false },
            confirmButton = {
                TextButton(
                    onClick = {
                        dateState.selectedDateMillis?.let { millis ->
                            shipDateEpochDay = Instant.ofEpochMilli(millis)
                                .atZone(ZoneOffset.UTC).toLocalDate().toEpochDay()
                        }
                        showDatePicker = false
                    },
                    modifier = Modifier.testTag("order_ship_date_confirm"),
                ) { Text("确定") }
            },
            dismissButton = { TextButton(onClick = { showDatePicker = false }) { Text("取消") } },
        ) {
            DatePicker(state = dateState)
        }
    }
}

private fun etaLabel(start: Long?, end: Long?): String {
    val formatter = DateTimeFormatter.ofPattern("M/d")
    val first = start?.let { LocalDate.ofEpochDay(it).format(formatter) } ?: return "待定"
    val last = end?.let { LocalDate.ofEpochDay(it).format(formatter) } ?: first
    return if (first == last) first else "$first–$last"
}
