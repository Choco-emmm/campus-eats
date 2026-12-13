package com.campuseats.ui.merchant

import com.campuseats.storage.BookingRepeat
import com.campuseats.storage.BookingWindowResolver
import com.campuseats.storage.BookingWindowRule
import com.campuseats.storage.CampusMealSlot
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

class BookingRuleEditorModelTest {

    @Test
    fun inferOpenDayOffset_switchesSameDayToPreviousDayWhenOpenAfterCutoff() {
        val inferred = inferOpenDayOffset(
            openMinuteOfDay = 20 * 60,
            cutoffMinuteOfDay = 11 * 60,
            currentOffset = 0,
        )
        assertThat(inferred).isEqualTo(1)
    }

    @Test
    fun inferOpenDayOffset_keepsSameDayWhenOpenBeforeOrEqualCutoff() {
        assertThat(inferOpenDayOffset(9 * 60, 11 * 60, 0)).isEqualTo(0)
        assertThat(inferOpenDayOffset(11 * 60, 11 * 60, 0)).isEqualTo(0)
    }

    @Test
    fun inferOpenDayOffset_preservesExplicitPreviousOrCustomOffset() {
        assertThat(inferOpenDayOffset(9 * 60, 11 * 60, 1)).isEqualTo(1)
        assertThat(inferOpenDayOffset(20 * 60, 11 * 60, 3)).isEqualTo(3)
    }

    @Test
    fun formatBookingRulePreview_rendersDailyWeeklyMonthlyAndOffsets() {
        assertThat(
            formatBookingRulePreview(
                repeat = BookingRepeat.DAILY,
                weekDays = emptyList(),
                monthDays = emptyList(),
                openMinuteOfDay = 9 * 60,
                cutoffMinuteOfDay = 11 * 60,
                openDayOffset = 0,
            ),
        ).isEqualTo("每天：当天 09:00 开订 → 当天 11:00 截单")

        assertThat(
            formatBookingRulePreview(
                repeat = BookingRepeat.WEEKLY,
                weekDays = listOf(5, 1, 3),
                monthDays = emptyList(),
                openMinuteOfDay = 20 * 60,
                cutoffMinuteOfDay = 11 * 60,
                openDayOffset = 1,
            ),
        ).isEqualTo("每周一、三、五：前一天 20:00 开订 → 当天 11:00 截单")

        assertThat(
            formatBookingRulePreview(
                repeat = BookingRepeat.MONTHLY,
                weekDays = emptyList(),
                monthDays = listOf(15, 1),
                openMinuteOfDay = 18 * 60,
                cutoffMinuteOfDay = 12 * 60,
                openDayOffset = 3,
            ),
        ).isEqualTo("每月1日、15日：提前 3 天 18:00 开订 → 当天 12:00 截单")
    }

    @Test
    fun savedPresetRule_is100PercentCompatibleWithBookingWindowResolver() {
        val zone = ZoneId.of("Asia/Shanghai")
        val preset = BOOKING_WINDOW_PRESETS.first { it.id == "lunch_prev_evening" }
        val rule = BookingWindowRule(
            id = "preset-1",
            slot = preset.slot,
            repeat = BookingRepeat.DAILY,
            openMinuteOfDay = preset.openMinuteOfDay,
            cutoffMinuteOfDay = preset.cutoffMinuteOfDay,
            openDayOffset = preset.openDayOffset,
        )
        // 2026-12-13 21:00 should resolve to 2026-12-14 LUNCH
        val nowMillis = LocalDate.of(2026, 12, 13)
            .atTime(21, 0)
            .atZone(zone)
            .toInstant()
            .toEpochMilli()
        val match = BookingWindowResolver.resolve(nowMillis, zone, listOf(rule))
        assertThat(match).isEqualTo(
            BookingWindowResolver.Match(
                mealDateEpochDay = LocalDate.of(2026, 12, 14).toEpochDay(),
                slot = CampusMealSlot.LUNCH,
            ),
        )
    }
}
