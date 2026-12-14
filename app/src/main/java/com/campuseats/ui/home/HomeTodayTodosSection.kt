package com.campuseats.ui.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.campuseats.storage.GroupBuyActivity
import com.campuseats.storage.PantryItem
import com.campuseats.storage.PendingPickupEntry
import com.campuseats.ui.pantry.PantryHomeCard
import java.time.ZoneId

/**
 * 今日页「今日待办」紧凑合区（ADR-0017 行动台第 3 区块）：
 * 今日待取餐与临期囤货合并在同一待办区；两边都没有事项时整区完全隐藏。
 */
@Composable
fun HomeTodayTodosSection(
    pending: List<PendingPickupEntry>,
    pantryUrgent: List<PantryItem>,
    pantryStock: List<PantryItem>,
    pantryMerchantNames: Map<String, String>,
    todayEpochDay: Long,
    zoneId: ZoneId,
    pickupPointName: (String?) -> String?,
    onOpenPending: (GroupBuyActivity) -> Unit,
    onOpenPantry: () -> Unit,
    onCompleteCampusActivity: (String) -> Unit = {},
) {
    if (pending.isEmpty() && pantryUrgent.isEmpty()) return

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("home_today_todos"),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (pending.isNotEmpty()) {
            HomePendingPickupSection(
                entries = pending,
                todayEpochDay = todayEpochDay,
                zoneId = zoneId,
                pickupPointName = pickupPointName,
                onOpenActivity = onOpenPending,
                onCompleteCampusActivity = onCompleteCampusActivity,
            )
        }
        if (pantryUrgent.isNotEmpty()) {
            PantryHomeCard(
                urgent = pantryUrgent,
                stock = pantryStock,
                merchantNames = pantryMerchantNames,
                todayEpochDay = todayEpochDay.toInt(),
                onClick = onOpenPantry,
            )
        }
    }
}
