package com.campuseats.ui.merchant

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.campuseats.storage.ActivityStageRules
import com.campuseats.storage.GroupBuyActivity
import com.campuseats.storage.GroupBuyOrder
import com.campuseats.storage.MerchantActiveActivitySummary
import com.campuseats.ui.components.StatusPill

/**
 * 商家详情「正在开的团」区块：展示该商家可订中 / 临近截单 / 待开订 / 待核实的活动；
 * 无在开活动时整区隐藏。点击条目进入活动编辑 / 详情。
 */
@Composable
fun MerchantActiveActivitiesSection(
    merchantId: String,
    activities: List<GroupBuyActivity>,
    ordersByActivity: Map<String, List<GroupBuyOrder>>,
    nowEpochMillis: Long,
    onOpenActivity: (GroupBuyActivity) -> Unit,
) {
    val visible = activities.filter { activity ->
        activity.merchantId == merchantId &&
            MerchantActiveActivitySummary.isVisible(
                activity = activity,
                orders = ordersByActivity[activity.id].orEmpty(),
                importedOrderIds = emptySet(),
                nowMillis = nowEpochMillis,
            )
    }
    if (visible.isEmpty()) return

    Card(
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("merchant_active_activities_section"),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "正在开的团",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.testTag("merchant_active_activities_header"),
                )
                Text(
                    text = "${visible.size} 场",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            visible.forEachIndexed { index, activity ->
                val stage = ActivityStageRules.derive(activity, nowEpochMillis)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onOpenActivity(activity) }
                        .testTag("merchant_active_activity_$index"),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            text = activity.summary.ifBlank { activity.title(ordersByActivity[activity.id].orEmpty()) },
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Text(
                            text = activity.title(ordersByActivity[activity.id].orEmpty()),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    StatusPill(
                        text = stage.displayName,
                        containerColor = MaterialTheme.colorScheme.secondaryContainer,
                        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                    )
                }
            }
        }
    }
}
