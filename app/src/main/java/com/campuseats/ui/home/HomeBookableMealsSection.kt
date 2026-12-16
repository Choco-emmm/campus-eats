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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.campuseats.core.Clock
import com.campuseats.core.DAY_MILLIS
import com.campuseats.storage.GroupBuyActivity
import com.campuseats.storage.GroupBuyActivityMode
import com.campuseats.storage.GroupBuyTimes
import com.campuseats.storage.HomeGroupSummary
import kotlinx.coroutines.delay
import java.time.ZoneId

/** 首页「现在可订」最多直接预览的场次；超出后就地展开。 */
private const val PREVIEW_LIMIT = 3

/** 活动阶段不依赖数据库写入。回到前台立即刷新，前台仅等到下一次阶段变化或跨日。 */
@Composable
internal fun rememberActivityStageTime(activities: List<GroupBuyActivity>, clock: Clock): Long {
    var now by remember(activities, clock) { mutableLongStateOf(clock.nowEpochMillis()) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(activities, clock, lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                now = clock.nowEpochMillis()
                var next = clock.today().plusDays(1).atStartOfDay(clock.zoneId()).toInstant().toEpochMilli()
                fun consider(time: Long?) {
                    if (time != null && time > now && time < next) next = time
                }
                for (activity in activities) {
                    if (activity.isClosed) continue
                    consider(activity.openAtEpochMillis)
                    consider(activity.cutoffAtEpochMillis)
                    consider(activity.pickupAtEpochMillis)
                    if (activity.mealDateEpochDay == null && activity.cutoffAtEpochMillis == null &&
                        activity.pickupAtEpochMillis == null
                    ) {
                        consider(activity.createdAtEpochMillis + DAY_MILLIS)
                    }
                }
                delay((next - clock.nowEpochMillis()).coerceAtLeast(1L))
            }
        }
    }
    return now
}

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
    targetLabel: String = "现在",
) {
    if (activities.isEmpty()) return
    val visible = activities.sortedWith(
        compareBy(
            { HomeGroupSummary.displayMealDate(it, zoneId)?.toEpochDay() ?: Long.MAX_VALUE },
            { it.mealSlot?.ordinal ?: Int.MAX_VALUE },
        ),
    )
    var expanded by rememberSaveable { mutableStateOf(false) }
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
                    text = "$targetLabel 可订团餐",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                )
                if (hasMore) {
                    TextButton(
                        onClick = { expanded = !expanded },
                        modifier = Modifier.testTag("home_bookable_view_all"),
                    ) {
                        Text(if (expanded) "收起" else "展开全部（共 ${visible.size} 场）")
                    }
                } else {
                    Text(
                        text = "${visible.size} 场",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            visible.take(if (expanded) visible.size else PREVIEW_LIMIT).forEach { activity ->
                BookableMealRow(
                    activity = activity,
                    merchantName = merchantNames[activity.merchantId] ?: "商家已删除",
                    todayEpochDay = todayEpochDay,
                    zoneId = zoneId,
                    onClick = { onOpenActivity(activity) },
                )
            }
            if (expanded && hasMore) {
                TextButton(onClick = onOpenAll) { Text("去开团页管理 >") }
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
    val slotLabel = activity.mealSlot
        ?.takeIf { activity.activityMode == GroupBuyActivityMode.CAMPUS_GROUP_MEAL }
        ?.displayName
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
