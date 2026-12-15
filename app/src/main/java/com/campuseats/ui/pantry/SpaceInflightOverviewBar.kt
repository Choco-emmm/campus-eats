package com.campuseats.ui.pantry

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.campuseats.storage.InflightOrderEntry
import com.campuseats.storage.PantrySpaceSnapshot
import com.campuseats.storage.PantrySpaceStatus
import com.campuseats.storage.PantryStorageType
import com.campuseats.storage.ZoneSpaceSummary

/**
 * 囤货视图顶部的紧凑可折叠「空间与在途排单」概览条：
 * 折叠时只给现货 / 在途件数概览；展开后可切换三温区状态、填写件数上限与容积备注，
 * 并查看待收货线上团购排单。聚合结果由上层服务注入，界面层不做统计计算。
 */
@Composable
fun SpaceInflightOverviewBar(
    snapshot: PantrySpaceSnapshot,
    onOpenActivity: (String) -> Unit,
    onSetStatus: (PantryStorageType, PantrySpaceStatus) -> Unit,
    onSetCap: (PantryStorageType, Int?) -> Unit,
    onSetNote: (PantryStorageType, String?) -> Unit,
    modifier: Modifier = Modifier,
    testTag: String = "space_overview_bar",
) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    val totalStock = snapshot.zones.sumOf { it.currentItemCount }

    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
        modifier = modifier
            .fillMaxWidth()
            .testTag(testTag),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { expanded = !expanded },
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "空间与在途排单",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        text = "现货 $totalStock 件 · 在途 ${snapshot.inflightItemCount} 件",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                IconButton(
                    onClick = { expanded = !expanded },
                    modifier = Modifier.testTag("space_overview_toggle"),
                ) {
                    Icon(
                        imageVector = if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                        contentDescription = if (expanded) "收起" else "展开",
                    )
                }
            }

            if (expanded) {
                snapshot.zones.forEach { zone ->
                    ZoneSpaceRow(
                        zone = zone,
                        onSetStatus = onSetStatus,
                        onSetCap = onSetCap,
                        onSetNote = onSetNote,
                    )
                }

                if (snapshot.inflightOrders.isNotEmpty()) {
                    Text(
                        text = "待收货线上团购（${snapshot.inflightOrders.size}）",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                    snapshot.inflightOrders.forEach { entry ->
                        InflightOrderCard(entry) { onOpenActivity(entry.activityId) }
                    }
                }
            }
        }
    }
}

@Composable
private fun ZoneSpaceRow(
    zone: ZoneSpaceSummary,
    onSetStatus: (PantryStorageType, PantrySpaceStatus) -> Unit,
    onSetCap: (PantryStorageType, Int?) -> Unit,
    onSetNote: (PantryStorageType, String?) -> Unit,
) {
    var capText by remember(zone.softItemCap) {
        mutableStateOf(zone.softItemCap?.toString().orEmpty())
    }
    var noteText by remember(zone.capacityNote) {
        mutableStateOf(zone.capacityNote.orEmpty())
    }
    var editorExpanded by rememberSaveable { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("space_zone_${zone.storageType.name}"),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = zone.storageType.displayName,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                text = "${zone.currentItemCount} 件",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            PantrySpaceStatus.entries.forEach { status ->
                FilterChip(
                    selected = zone.manualStatus == status,
                    onClick = { onSetStatus(zone.storageType, status) },
                    label = { Text(status.displayName) },
                    modifier = Modifier.testTag("space_status_${zone.storageType.name}_${status.name}"),
                )
            }
        }

        TextButton(
            onClick = { editorExpanded = !editorExpanded },
            modifier = Modifier.testTag("space_editor_toggle_${zone.storageType.name}"),
        ) {
            Text("件数上限 / 容积备注")
        }

        if (editorExpanded) {
            OutlinedTextField(
                value = capText,
                onValueChange = { capText = it },
                label = { Text("建议件数上限（选填）") },
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("space_cap_input_${zone.storageType.name}"),
            )
            TextButton(
                onClick = {
                    // 正整数下限校验留在仓储层；界面只做文本解析，空白 / 非数字按清除处理。
                    val cap = capText.trim().toIntOrNull()
                    onSetCap(zone.storageType, cap)
                },
                modifier = Modifier.testTag("space_cap_save_${zone.storageType.name}"),
            ) {
                Text("保存上限")
            }
            OutlinedTextField(
                value = noteText,
                onValueChange = { noteText = it },
                label = { Text("容积备注（选填）") },
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("space_note_input_${zone.storageType.name}"),
            )
            TextButton(
                onClick = { onSetNote(zone.storageType, noteText) },
                modifier = Modifier.testTag("space_note_save_${zone.storageType.name}"),
            ) {
                Text("保存备注")
            }
        }
    }
}

@Composable
private fun InflightOrderCard(entry: InflightOrderEntry, onClick: () -> Unit) {
    Card(
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .testTag("space_inflight_card_${entry.orderId}"),
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = entry.merchantName ?: "未知商家",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    text = "${entry.totalItemCount} 件",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                )
            }
            Text(
                text = entry.itemNames.joinToString("、"),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            entry.shipLabel?.let { label ->
                Text(
                    text = label,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}
