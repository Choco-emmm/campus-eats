package com.campuseats.ui.pantry

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.unit.dp
import com.campuseats.storage.PantryItem
import com.campuseats.ui.components.CollapsibleSectionHeader

/** 商家详情页内嵌的当前库存区块：列出该商家现货批次并提供快捷入库入口。 */
@Composable
fun PantryMerchantSection(
    items: List<PantryItem>,
    todayEpochDay: Int,
    onConsume: (PantryItem) -> Unit,
    onAdd: () -> Unit,
    onLogMeal: (PantryItem) -> Unit,
) {
    // 空库存区块默认收起；已有在库批次时默认展开。
    var expanded by remember(items.size) { mutableStateOf(items.isNotEmpty()) }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        CollapsibleSectionHeader(
            title = "当前库存（${items.size}）",
            expanded = expanded,
            onToggle = { expanded = !expanded },
            expandTag = "detail_pantry_expand",
            modifier = Modifier.testTag("detail_pantry_section"),
        ) {
            FilledTonalButton(
                onClick = onAdd,
                modifier = Modifier.testTag("detail_pantry_add"),
            ) {
                Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text("入库")
            }
        }

        if (expanded) {
            if (items.isEmpty()) {
                Text(
                    text = "这家商家还没有在库批次，到货后可按批次录入。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            items.forEach { item ->
                Card(
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("detail_pantry_card_${item.id}"),
                ) {
                    Row(
                        modifier = Modifier.padding(14.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(
                                    text = item.itemName,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                )
                                PantryFreshnessPill(
                                    freshness = item.freshness(todayEpochDay),
                                    semantic = com.campuseats.ui.theme.LocalSemanticColors.current,
                                )
                            }
                            Text(
                                text = "${item.storageType.displayName} · ${item.quantity} ${item.unit}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        IconButton(
                            onClick = { onConsume(item) },
                            enabled = item.quantity > 0,
                            modifier = Modifier.testTag("detail_pantry_consume_${item.id}"),
                        ) {
                            Icon(Icons.Default.Remove, contentDescription = "消耗一份")
                        }
                        TextButton(
                            onClick = { onLogMeal(item) },
                            modifier = Modifier.testTag("detail_pantry_log_${item.id}"),
                        ) {
                            Text("记一笔")
                        }
                    }
                }
            }
        }
    }
}
