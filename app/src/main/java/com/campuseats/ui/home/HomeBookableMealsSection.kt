package com.campuseats.ui.home

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.campuseats.storage.GroupBuyActivity
import com.campuseats.storage.GroupBuyTimes
import com.campuseats.storage.HomeGroupSummary
import java.time.ZoneId

/** 首页「现在可订」最多直接预览的场次；超出后由「查看全部」进入开团囤货页。 */
private const val PREVIEW_LIMIT = 2

/**
 * 首页「现在可订」汇总：只读展示当前可预订的校园团餐，按用餐日 + 餐段排序；
 * 卡片标明用餐日（今天 / 明天 / 日期）与午 / 晚餐、商家名与截单状态文案。
 */
@Composable
fun HomeBookableMealsSection(
    activities: List<GroupBuyActivity>,
    merchantNames: Map<String, String>,
    todayEpochDay: Long,
    zoneId: ZoneId,
    onOpenActivity: (GroupBuyActivity) -> Unit,
    onOpenAll: () -> Unit,
) {
    if (activities.isEmpty()) return
    val visible = activities.sortedWith(
        compareBy(
            { HomeGroupSummary.displayMealDate(it, zoneId)?.toEpochDay() ?: Long.MAX_VALUE },
            { it.mealSlot?.ordinal ?: Int.MAX_VALUE },
        ),
    )
    val hasMore = visible.size > PREVIEW_LIMIT

    Card(
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("home_bookable_meals"),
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
                Text(
                    text = "现在可订",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                )
                if (hasMore) {
                    TextButton(
                        onClick = onOpenAll,
                        modifier = Modifier.testTag("home_bookable_view_all"),
                    ) {
                        Text("查看全部")
                    }
                } else {
                    Text(
                        text = "${visible.size} 场",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            visible.take(PREVIEW_LIMIT).forEach { activity ->
                BookableMealRow(
                    activity = activity,
                    merchantName = merchantNames[activity.merchantId] ?: "商家已删除",
                    todayEpochDay = todayEpochDay,
                    zoneId = zoneId,
                    onClick = { onOpenActivity(activity) },
                )
            }
        }
    }
}

@Composable
private fun BookableMealRow(
    activity: GroupBuyActivity,
    merchantName: String,
    todayEpochDay: Long,
    zoneId: ZoneId,
    onClick: () -> Unit,
) {
    val dayLabel = HomeGroupSummary.displayMealDate(activity, zoneId)?.let {
        HomeGroupSummary.mealDayLabel(it.toEpochDay(), todayEpochDay)
    }
    val slotLabel = activity.mealSlot?.displayName
    val cutoffLabel = activity.cutoffAtEpochMillis
        ?.let { "截单 ${GroupBuyTimes.instantText(it, zoneId)}" }
        ?: GroupBuyTimes.cutoffMissingLabel(activity.bookingState)

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = 6.dp)
            .testTag("home_bookable_meal_${activity.id}"),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                dayLabel?.let {
                    Text(
                        text = it,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
                slotLabel?.let {
                    Text(
                        text = it,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            }
            Text(
                text = merchantName,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
            )
            if (activity.summary.isNotBlank()) {
                Text(
                    text = activity.summary,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Spacer(Modifier.width(8.dp))
        Text(
            text = cutoffLabel,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
