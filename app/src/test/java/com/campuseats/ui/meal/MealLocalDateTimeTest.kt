package com.campuseats.ui.meal

import com.google.common.truth.Truth.assertThat
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset

/**
 * 本地日期时间与 epoch 互转：选择器回传的日期按 UTC 当日零点解释，
 * 再与时分在目标时区组合，避免负 UTC 偏移下日期回退一天。
 */
class MealLocalDateTimeTest {

    private val shanghai = ZoneId.of("Asia/Shanghai")
    private val minusFive = ZoneId.of("UTC-05:00")

    @Test
    fun roundTrip_localDateTimeInPositiveZone_keepsDateAndTime() {
        val date = LocalDate.of(2025, 10, 9)
        val epoch = MealLocalDateTime.combine(date, 14, 30, shanghai)

        val back = MealLocalDateTime.localDateTime(epoch, shanghai)
        assertThat(back).isEqualTo(LocalDateTime.of(2025, 10, 9, 14, 30))
    }

    @Test
    fun roundTrip_crossDayBoundary_keepsSelectedLocalDay() {
        val lateNight = MealLocalDateTime.combine(LocalDate.of(2025, 10, 9), 23, 59, shanghai)
        assertThat(MealLocalDateTime.localDateTime(lateNight, shanghai))
            .isEqualTo(LocalDateTime.of(2025, 10, 9, 23, 59))

        val midnight = MealLocalDateTime.combine(LocalDate.of(2025, 10, 10), 0, 0, shanghai)
        assertThat(MealLocalDateTime.localDateTime(midnight, shanghai))
            .isEqualTo(LocalDateTime.of(2025, 10, 10, 0, 0))
    }

    @Test
    fun roundTrip_monthEndDoesNotRollOverDay() {
        val febEnd = MealLocalDateTime.combine(LocalDate.of(2025, 2, 28), 23, 59, shanghai)
        assertThat(MealLocalDateTime.localDateTime(febEnd, shanghai))
            .isEqualTo(LocalDateTime.of(2025, 2, 28, 23, 59))

        val marFirst = MealLocalDateTime.combine(LocalDate.of(2025, 3, 1), 0, 0, shanghai)
        assertThat(MealLocalDateTime.localDateTime(marFirst, shanghai))
            .isEqualTo(LocalDateTime.of(2025, 3, 1, 0, 0))
    }

    @Test
    fun roundTrip_yearEndRollover_keepsSelectedLocalDay() {
        val lastDay = MealLocalDateTime.combine(LocalDate.of(2025, 12, 31), 23, 30, shanghai)
        assertThat(MealLocalDateTime.localDateTime(lastDay, shanghai))
            .isEqualTo(LocalDateTime.of(2025, 12, 31, 23, 30))

        val firstDay = MealLocalDateTime.combine(LocalDate.of(2026, 1, 1), 0, 5, shanghai)
        assertThat(MealLocalDateTime.localDateTime(firstDay, shanghai))
            .isEqualTo(LocalDateTime.of(2026, 1, 1, 0, 5))
    }

    @Test
    fun dateFromPicker_utcMidnight_doesNotRollBackInNegativeOffset() {
        val picked = LocalDate.of(2025, 10, 9)
        val pickerMillis = picked.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()

        // 旧实现按目标时区解释选择器毫秒，负偏移会落到前一天；这里必须按 UTC 取日期。
        val date = MealLocalDateTime.dateFromPicker(pickerMillis)
        assertThat(date).isEqualTo(picked)

        val epoch = MealLocalDateTime.combine(date, 8, 30, minusFive)
        assertThat(MealLocalDateTime.localDateTime(epoch, minusFive))
            .isEqualTo(LocalDateTime.of(2025, 10, 9, 8, 30))
    }

    @Test
    fun combineNearUtcBoundary_negativeOffset_pickedDateStaysAtLocalEvening() {
        // 本地 23:30 的负偏移时区：选择器回传 UTC 零点毫秒，组合后本地日期仍是所选日期。
        val picked = LocalDate.of(2025, 10, 9)
        val pickerMillis = picked.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
        val date = MealLocalDateTime.dateFromPicker(pickerMillis)

        val epoch = MealLocalDateTime.combine(date, 23, 30, minusFive)
        assertThat(MealLocalDateTime.localDateTime(epoch, minusFive))
            .isEqualTo(LocalDateTime.of(2025, 10, 9, 23, 30))
    }

}
