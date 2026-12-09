package com.campuseats.storage

import com.campuseats.testutil.FakeClock
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import java.time.ZoneId

/**
 * 商家预订窗口 → 场次归属推断：跨午夜、提前数天、双窗口歧义、未配置窗口。
 */
class BookingWindowResolverTest {

    private val zone: ZoneId = ZoneId.of("Asia/Shanghai")

    private fun millis(y: Int, m: Int, d: Int, h: Int, minute: Int): Long =
        java.time.LocalDate.of(y, m, d).atTime(h, minute).atZone(zone).toInstant().toEpochMilli()

    @Test
    fun crossMidnightLunch_openPreviousNight_belongsToNextDayLunch() {
        val lunch = MealBookingWindow(openMinuteOfDay = 19 * 60, cutoffMinuteOfDay = 10 * 60 + 30, openDayOffset = 1)

        // 前晚 19:00 开订
        val match = BookingWindowResolver.resolve(
            millis(2025, 10, 9, 19, 0), zone, lunch, null,
        )

        assertThat(match?.slot).isEqualTo(CampusMealSlot.LUNCH)
        assertThat(match?.mealDateEpochDay).isEqualTo(
            java.time.LocalDate.of(2025, 10, 10).toEpochDay(),
        )
    }

    @Test
    fun crossMidnightLunch_nextMorningStillMatchesSameLunch() {
        val lunch = MealBookingWindow(openMinuteOfDay = 19 * 60, cutoffMinuteOfDay = 10 * 60 + 30, openDayOffset = 1)

        val match = BookingWindowResolver.resolve(
            millis(2025, 10, 10, 10, 25), zone, lunch, null,
        )

        assertThat(match?.slot).isEqualTo(CampusMealSlot.LUNCH)
        assertThat(match?.mealDateEpochDay).isEqualTo(
            java.time.LocalDate.of(2025, 10, 10).toEpochDay(),
        )
    }

    @Test
    fun sameDayDinnerWindow_matchesTodayDinner() {
        val dinner = MealBookingWindow(openMinuteOfDay = 12 * 60 + 30, cutoffMinuteOfDay = 14 * 60 + 30)

        val match = BookingWindowResolver.resolve(
            millis(2025, 10, 10, 13, 0), zone, null, dinner,
        )

        assertThat(match?.slot).isEqualTo(CampusMealSlot.DINNER)
        assertThat(match?.mealDateEpochDay).isEqualTo(
            java.time.LocalDate.of(2025, 10, 10).toEpochDay(),
        )
    }

    @Test
    fun advanceSeveralDays_openOffsetPositionsFutureMealDate() {
        // 提前 2 天的周订团餐：开订 2 天前 20:00，用餐日当天 11:00 截单。
        val lunch = MealBookingWindow(openMinuteOfDay = 20 * 60, cutoffMinuteOfDay = 11 * 60, openDayOffset = 2)

        val match = BookingWindowResolver.resolve(
            millis(2025, 10, 8, 20, 0), zone, lunch, null,
        )

        assertThat(match?.slot).isEqualTo(CampusMealSlot.LUNCH)
        assertThat(match?.mealDateEpochDay).isEqualTo(
            java.time.LocalDate.of(2025, 10, 10).toEpochDay(),
        )
    }

    @Test
    fun bothWindowsCoveringNow_isAmbiguousAndReturnsNull() {
        val lunch = MealBookingWindow(openMinuteOfDay = 12 * 60, cutoffMinuteOfDay = 15 * 60)
        val dinner = MealBookingWindow(openMinuteOfDay = 12 * 60, cutoffMinuteOfDay = 15 * 60)

        val match = BookingWindowResolver.resolve(
            millis(2025, 10, 10, 13, 0), zone, lunch, dinner,
        )

        assertThat(match).isNull()
    }

    @Test
    fun noConfiguredWindow_returnsNull() {
        val match = BookingWindowResolver.resolve(
            millis(2025, 10, 10, 13, 0), zone, MealBookingWindow(), MealBookingWindow(),
        )

        assertThat(match).isNull()
    }

    @Test
    fun emptyWindowFieldsAreCleared() {
        val empty = MealBookingWindow()
        assertThat(empty.isConfigured).isFalse()
        val configured = MealBookingWindow(openMinuteOfDay = 19 * 60, cutoffMinuteOfDay = 10 * 60 + 30)
        assertThat(configured.isConfigured).isTrue()
    }

    @Test
    fun minuteParsingAndFormattingRoundTrip() {
        assertThat(MealBookingWindow.parseMinute("09:30")).isEqualTo(9 * 60 + 30)
        assertThat(MealBookingWindow.parseMinute("25:00")).isNull()
        assertThat(MealBookingWindow.parseMinute("abc")).isNull()
        assertThat(MealBookingWindow.formatMinute(9 * 60 + 30)).isEqualTo("09:30")
        assertThat(MealBookingWindow.formatMinute(null)).isEmpty()
    }

    @Test
    fun fakeClockZoneIsConsistent() {
        val clock = FakeClock(millis(2025, 10, 9, 19, 0))
        assertThat(clock.zoneId()).isEqualTo(zone)
    }
}
