package com.campuseats.ui.groupbuy

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import com.campuseats.storage.GroupBuyOrder

/**
 * 跟团订单「去打卡」：选单品（可多商品或手填其他品名）+ 份数折算单次参考价。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun OrderCheckInDialog(
    order: GroupBuyOrder,
    onDismiss: () -> Unit,
    onConfirm: (itemName: String, unitPriceCents: Long, portions: Int) -> Unit,
) {
    var selectedIndex by remember(order.id) { mutableStateOf(0) }
    var manualMode by remember(order.id) { mutableStateOf(order.items.isEmpty()) }
    var manualName by remember(order.id) { mutableStateOf("") }
    var portionsInput by remember(order.id) { mutableStateOf("1") }
    var error by remember { mutableStateOf<String?>(null) }

    val selectedItem = order.items.getOrNull(selectedIndex)
    val basePrice = selectedItem?.unitPriceCents ?: 0L
    val portions = portionsInput.trim().toIntOrNull()?.takeIf { it >= 1 }
    val perPortion = portions?.let { (basePrice / it).coerceAtLeast(if (basePrice > 0) 1 else 0) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("去打卡", fontWeight = FontWeight.Bold) },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 480.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text("选择单品", style = MaterialTheme.typography.labelMedium)
                order.items.forEachIndexed { index, item ->
                    FilterChip(
                        selected = !manualMode && selectedIndex == index,
                        onClick = {
                            manualMode = false
                            selectedIndex = index
                        },
                        label = {
                            Text("${item.name} · ${Money.formatYuan(item.unitPriceCents)}")
                        },
                        modifier = Modifier.testTag("checkin_item_$index"),
                    )
                }
                FilterChip(
                    selected = manualMode,
                    onClick = { manualMode = true },
                    label = { Text("手动输入其他品名") },
                    modifier = Modifier.testTag("checkin_manual_item"),
                )
                if (manualMode) {
                    OutlinedTextField(
                        value = manualName,
                        onValueChange = { manualName = it },
                        label = { Text("品名") },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("checkin_manual_name"),
                    )
                }

                Text("份数折算（整份 / 1⁄2 / 1⁄3 / 1⁄4 / 自定义）", style = MaterialTheme.typography.labelMedium)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(1, 2, 3, 4).forEach { value ->
                        FilterChip(
                            selected = portionsInput == value.toString(),
                            onClick = { portionsInput = value.toString() },
                            label = { Text(if (value == 1) "整份" else "1/$value") },
                            modifier = Modifier.testTag("checkin_portion_$value"),
                        )
                    }
                }
                OutlinedTextField(
                    value = portionsInput,
                    onValueChange = { portionsInput = it },
                    label = { Text("自定义份数（如 6）") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("checkin_portion_custom"),
                )
                Text(
                    text = "单次参考价：${
                        perPortion?.let { Money.formatYuan(it) } ?: "—"
                    }（保存后仍可在用餐记录里手改）",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.testTag("checkin_price"),
                )
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    val name = if (manualMode) manualName.trim() else selectedItem?.name.orEmpty()
                    if (name.isEmpty()) {
                        error = "请选择单品或填写品名"
                        return@TextButton
                    }
                    val count = portions ?: run {
                        error = "份数需为正整数"
                        return@TextButton
                    }
                    onConfirm(name, perPortion ?: 0L, count)
                },
                modifier = Modifier.testTag("checkin_confirm"),
            ) { Text("去打卡") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}
