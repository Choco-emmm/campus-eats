package com.campuseats.ui.home

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.campuseats.storage.MealSlot
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

@Composable
internal fun HomeMealTargetSelector(
    todayEpochDay: Long,
    selectedEpochDay: Long,
    selectedSlot: MealSlot,
    availableSlots: List<MealSlot>,
    onSelectDate: (Long) -> Unit,
    onSelectSlot: (MealSlot) -> Unit,
    modifier: Modifier = Modifier,
) {
    Card(
        modifier = modifier.fillMaxWidth().testTag("meal_target_selector"),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text("这顿什么时候吃？", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                (0L..6L).forEach { offset ->
                    val epochDay = todayEpochDay + offset
                    val date = LocalDate.ofEpochDay(epochDay)
                    val label = when (offset) {
                        0L -> "今天"
                        1L -> "明天"
                        else -> date.dayOfWeek.chineseName()
                    }
                    val dateText = if (offset < 2L) label else "$label ${date.format(DATE_FORMAT)}"
                    FilterChip(
                        selected = selectedEpochDay == epochDay,
                        onClick = { onSelectDate(epochDay) },
                        label = { Text(dateText) },
                        modifier = Modifier.testTag("meal_target_date_$offset"),
                    )
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                availableSlots.forEach { slot ->
                    val label = if (slot == MealSlot.LATE_NIGHT) "${slot.displayName} · 临时" else slot.displayName
                    FilterChip(
                        selected = selectedSlot == slot,
                        onClick = { onSelectSlot(slot) },
                        label = { Text(label) },
                        modifier = Modifier.testTag("meal_target_slot_${slot.name.lowercase()}"),
                    )
                }
            }
        }
    }
}

private val DATE_FORMAT = DateTimeFormatter.ofPattern("M/d", Locale.CHINA)

private fun DayOfWeek.chineseName(): String = when (this) {
    DayOfWeek.MONDAY -> "周一"
    DayOfWeek.TUESDAY -> "周二"
    DayOfWeek.WEDNESDAY -> "周三"
    DayOfWeek.THURSDAY -> "周四"
    DayOfWeek.FRIDAY -> "周五"
    DayOfWeek.SATURDAY -> "周六"
    DayOfWeek.SUNDAY -> "周日"
}
