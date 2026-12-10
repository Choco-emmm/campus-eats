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
import com.campuseats.storage.GroupBuyOrder
import com.campuseats.storage.HomeGroupSummary
import java.time.ZoneId

/** 首页「待取餐」提示条目：一笔已跟团、尚未取餐的跟团订单。 */
data class PendingPickupEntry(
    val activity: GroupBuyActivity,
    val order: GroupBuyOrder,
    val merchantName: String,
)

/**
 * 首页独立「待取餐」提示：与「现在可订」区块分开判断。活动已停接 / 关闭不影响提示；
 * 点击进入活动 / 订单与取餐信息（截单后仍可进入）。
 */
@Composable
fun HomePendingPickupSection(
    entries: List<PendingPickupEntry>,
    todayEpochDay: Long,
    zoneId: ZoneId,
    pickupPointName: (String?) -> String? = { null },
    onOpenActivity: (GroupBuyActivity) -> Unit,
) {
    if (entries.isEmpty()) return

    val visible = entries.sortedBy { it.activity.mealDateEpochDay ?: Long.MAX_VALUE }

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
                PendingPickupRow(
                    entry = entry,
                    todayEpochDay = todayEpochDay,
                    pickupPointName = pickupPointName,
                    onClick = { onOpenActivity(entry.activity) },
                )
            }
        }
    }
}

@Composable
private fun PendingPickupRow(
    entry: PendingPickupEntry,
    todayEpochDay: Long,
    pickupPointName: (String?) -> String?,
    onClick: () -> Unit,
) {
    val activity = entry.activity
    val order = entry.order
    val dayLabel = activity.mealDateEpochDay?.let {
        HomeGroupSummary.mealDayLabel(it, todayEpochDay)
    }
    val slotLabel = activity.mealSlot?.displayName
    val itemSummary = order.items.joinToString("、") { "${it.name}×${it.quantity}" }
    val pickupLabel = pickupPointName(order.pickupPointId)
        ?: order.pickupPointRaw?.takeIf { it.isNotBlank() }
        ?: activity.pickupPointRaw?.takeIf { it.isNotBlank() }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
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
