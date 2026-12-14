package com.campuseats.ui.home

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.campuseats.core.Money
import com.campuseats.storage.GroupBuyActivity
import com.campuseats.storage.GroupBuyActivityMode
import com.campuseats.storage.GroupBuyTimes
import com.campuseats.storage.HomeGroupSummary
import com.campuseats.storage.PendingPickupEntry
import java.time.ZoneId

/**
 * 首页独立「待取餐」提示：与「现在可订」区块分开判断。
 * - 校园团餐已跟团且未结束时直接展示，支持一键「已取餐 / 结束」；
 * - 历史跟团订单与线上团购订单保持兼容回显，点击进入活动详情 / 编辑。
 */
@Composable
fun HomePendingPickupSection(
    entries: List<PendingPickupEntry>,
    todayEpochDay: Long,
    zoneId: ZoneId,
    pickupPointName: (String?) -> String? = { null },
    onOpenActivity: (GroupBuyActivity) -> Unit,
    onCompleteCampusActivity: (String) -> Unit = {},
) {
    if (entries.isEmpty()) return

    val visible = entries.sortedBy { it.activity?.mealDateEpochDay ?: Long.MAX_VALUE }

    Card(
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("home_pending_pickup"),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Default.CheckCircle,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSecondaryContainer,
                    )
                    Text(
                        text = "待取餐",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
                Text(
                    text = "${entries.size} 笔",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                )
            }
            visible.forEach { entry ->
                when (entry) {
                    is PendingPickupEntry.CampusActivityEntry -> CampusPendingPickupRow(
                        entry = entry,
                        todayEpochDay = todayEpochDay,
                        zoneId = zoneId,
                        pickupPointName = pickupPointName,
                        onOpen = { onOpenActivity(entry.activity) },
                        onComplete = { onCompleteCampusActivity(entry.activity.id) },
                    )
                    is PendingPickupEntry.LegacyOrderEntry -> LegacyPendingPickupRow(
                        entry = entry,
                        todayEpochDay = todayEpochDay,
                        pickupPointName = pickupPointName,
                        onClick = { entry.activity?.let(onOpenActivity) },
                    )
                }
            }
        }
    }
}

@Composable
private fun CampusPendingPickupRow(
    entry: PendingPickupEntry.CampusActivityEntry,
    todayEpochDay: Long,
    zoneId: ZoneId,
    pickupPointName: (String?) -> String?,
    onOpen: () -> Unit,
    onComplete: () -> Unit,
) {
    val activity = entry.activity
    val dayLabel = HomeGroupSummary.displayMealDate(activity, zoneId)?.let {
        HomeGroupSummary.mealDayLabel(it.toEpochDay(), todayEpochDay)
    }
    val slotLabel = activity.mealSlot
        ?.takeIf { activity.activityMode == GroupBuyActivityMode.CAMPUS_GROUP_MEAL }
        ?.displayName
    val pickupLabel = entry.actualPickupPoint?.name
        ?: pickupPointName(activity.actualPickupPointId)
    val pickupTimeLabel = activity.pickupAtEpochMillis?.let {
        "取餐 ${GroupBuyTimes.instantText(it, zoneId)}"
    }
    val legacySummary = if (entry.legacyOrders.isNotEmpty()) {
        val itemsText = entry.legacyOrders
            .flatMap { it.items }
            .joinToString("、") { "${it.name}×${it.quantity}" }
        val totalCents = entry.legacyOrders.sumOf { it.effectiveTotalCents }
        buildString {
            if (itemsText.isNotBlank()) {
                append(itemsText)
                append(" · ")
            }
            append("实付 ${Money.formatYuan(totalCents)}")
        }
    } else {
        null
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onOpen)
            .padding(vertical = 6.dp)
            .testTag("home_pending_pickup_${activity.id}"),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            if (dayLabel != null || slotLabel != null) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    dayLabel?.let {
                        Text(
                            text = it,
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                        )
                    }
                    slotLabel?.let {
                        Text(
                            text = it,
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                        )
                    }
                }
            }
            pickupTimeLabel?.let {
                Text(
                    text = it,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Text(
                text = entry.merchantName,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
            )
            pickupLabel?.let {
                Text(
                    text = "取餐点：$it",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            activity.pickupNote?.takeIf { it.isNotBlank() }?.let { note ->
                Text(
                    text = "取餐速记：$note",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            legacySummary?.let { summary ->
                Text(
                    text = summary,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        FilledTonalButton(
            onClick = onComplete,
            modifier = Modifier.testTag("home_pending_complete_${activity.id}"),
        ) {
            Text("已取餐 / 结束")
        }
    }
}

@Composable
private fun LegacyPendingPickupRow(
    entry: PendingPickupEntry.LegacyOrderEntry,
    todayEpochDay: Long,
    pickupPointName: (String?) -> String?,
    onClick: () -> Unit,
) {
    val activity = entry.activity
    val order = entry.order
    val dayLabel = activity?.mealDateEpochDay?.let {
        HomeGroupSummary.mealDayLabel(it, todayEpochDay)
    }
    val slotLabel = activity
        ?.takeIf { it.activityMode == GroupBuyActivityMode.CAMPUS_GROUP_MEAL }
        ?.mealSlot?.displayName
    val itemSummary = order.items.joinToString("、") { "${it.name}×${it.quantity}" }
    val pickupLabel = entry.pickupPoint?.name
        ?: pickupPointName(order.pickupPointId)
        ?: order.pickupPointRaw?.takeIf { it.isNotBlank() }
        ?: activity?.pickupPointRaw?.takeIf { it.isNotBlank() }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = activity != null, onClick = onClick)
            .padding(vertical = 6.dp)
            .testTag("home_pending_pickup_${order.id}"),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                dayLabel?.let {
                    Text(
                        text = it,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                    )
                }
                slotLabel?.let {
                    Text(
                        text = it,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                    )
                }
            }
            Text(
                text = entry.merchantName,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                text = buildString {
                    if (itemSummary.isNotBlank()) {
                        append(itemSummary)
                        append(" · ")
                    }
                    append("实付 ${Money.formatYuan(order.effectiveTotalCents)}")
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            pickupLabel?.let {
                Text(
                    text = "取餐点：$it",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}
