package com.campuseats.storage

import com.google.common.truth.Truth.assertThat
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

/**
 * #195 多条常用预订窗口规则的归属推断：
 * 日 / 周 / 月重复、提前开订、跨午夜；唯一命中归位、多规则歧义保留候选、未命中不猜。
 */
class BookingWindowRuleResolverTest {

    private val zone: ZoneId = ZoneId.of("Asia/Shanghai")

    private fun millis(y: Int, m: Int, d: Int, h: Int, minute: Int): Long =
        LocalDate.of(y, m, d).atTime(h, minute).atZone(zone).toInstant().toEpochMilli()

    @Test
    fun previousEveningBreakfastUsesMealWeekdayAndStopsAtPreviousCutoff() {
        val rule = BookingWindowRule(
            id = "breakfast", slot = CampusMealSlot.BREAKFAST,
            repeat = BookingRepeat.WEEKLY, weekDays = listOf(5),
            openMinuteOfDay = 19 * 60, cutoffMinuteOfDay = 22 * 60, pickupMinuteOfDay = 450,
            openDayOffset = 1, cutoffDayOffset = 1,
        )
        fun match(hour: Int) = BookingWindowResolver.resolve(millis(2026, 12, 10, hour, 0), zone, listOf(rule))
        assertThat(rule.validatePickupAfterCutoff()).isNull()
        assertThat(match(19)).isEqualTo(
            BookingWindowResolver.Match(LocalDate.of(2026, 12, 11).toEpochDay(), CampusMealSlot.BREAKFAST),
        )
        assertThat(match(22)).isNull()
        assertThat(rule.copy(openDayOffset = 0).validatePickupAfterCutoff()).isNotNull()
        assertThat(rule.copy(cutoffDayOffset = 0).validatePickupAfterCutoff()).isNotNull()
        assertThat(rule.copy(cutoffMinuteOfDay = null, openDayOffset = 0).validatePickupAfterCutoff()).isNotNull()
    }

    private fun rule(
        slot: CampusMealSlot,
        repeat: BookingRepeat = BookingRepeat.DAILY,
        weekDays: List<Int> = emptyList(),
        monthDays: List<Int> = emptyList(),
        openMinuteOfDay: Int?,
        cutoffMinuteOfDay: Int?,
        openDayOffset: Int = 0,
    ) = BookingWindowRule(
        id = slot.name + repeat.name,
        slot = slot,
        repeat = repeat,
        weekDays = weekDays,
        monthDays = monthDays,
        openMinuteOfDay = openMinuteOfDay,
        cutoffMinuteOfDay = cutoffMinuteOfDay,
        openDayOffset = openDayOffset,
    )

    @Test
    fun dailyRule_withinLunchWindow_resolvesTodayLunch() {
        val rules = listOf(
            rule(CampusMealSlot.LUNCH, openMinuteOfDay = 11 * 60, cutoffMinuteOfDay = 12 * 60 + 30),
        )

        val match = BookingWindowResolver.resolve(
            millis(2026, 12, 11, 11, 30), zone, rules,
        )

        assertThat(match?.slot).isEqualTo(CampusMealSlot.LUNCH)
        assertThat(match?.mealDateEpochDay).isEqualTo(LocalDate.of(2026, 12, 11).toEpochDay())
    }

    @Test
    fun weeklyRule_onlyMatchesSelectedWeekday() {
        // 2026-12-11 是周五（ISO 5）。
        val friday = LocalDate.of(2026, 12, 11).dayOfWeek.value

        val matchSelected = BookingWindowResolver.resolve(
            millis(2026, 12, 11, 11, 30),
            zone,
            listOf(
                rule(
                    CampusMealSlot.LUNCH,
                    repeat = BookingRepeat.WEEKLY,
                    weekDays = listOf(friday),
                    openMinuteOfDay = 11 * 60,
                    cutoffMinuteOfDay = 12 * 60 + 30,
                ),
            ),
        )
        assertThat(matchSelected?.mealDateEpochDay).isEqualTo(LocalDate.of(2026, 12, 11).toEpochDay())

        val matchOther = BookingWindowResolver.resolve(
            millis(2026, 12, 11, 11, 30),
            zone,
            listOf(
                rule(
                    CampusMealSlot.LUNCH,
                    repeat = BookingRepeat.WEEKLY,
                    weekDays = listOf(1),
                    openMinuteOfDay = 11 * 60,
                    cutoffMinuteOfDay = 12 * 60 + 30,
                ),
            ),
        )
        assertThat(matchOther).isNull()
    }

    @Test
    fun monthlyRule_onlyMatchesSelectedMonthDay() {
        val matchSelected = BookingWindowResolver.resolve(
            millis(2026, 12, 11, 11, 30),
            zone,
            listOf(
                rule(
                    CampusMealSlot.LUNCH,
                    repeat = BookingRepeat.MONTHLY,
                    monthDays = listOf(11),
                    openMinuteOfDay = 11 * 60,
                    cutoffMinuteOfDay = 12 * 60 + 30,
                ),
            ),
        )
        assertThat(matchSelected?.mealDateEpochDay).isEqualTo(LocalDate.of(2026, 12, 11).toEpochDay())

        val matchOther = BookingWindowResolver.resolve(
            millis(2026, 12, 11, 11, 30),
            zone,
            listOf(
                rule(
                    CampusMealSlot.LUNCH,
                    repeat = BookingRepeat.MONTHLY,
                    monthDays = listOf(15),
                    openMinuteOfDay = 11 * 60,
                    cutoffMinuteOfDay = 12 * 60 + 30,
                ),
            ),
        )
        assertThat(matchOther).isNull()
    }

    @Test
    fun advanceOffset_openPreviousDayEvening_belongsToNextDayDinner() {
        val rules = listOf(
            rule(
                CampusMealSlot.DINNER,
                openMinuteOfDay = 18 * 60,
                cutoffMinuteOfDay = 20 * 60,
                openDayOffset = 1,
            ),
        )

        // 前一日 18:00 开订，次日晚餐 20:00 截单；前一日 19:00 命中。
        val match = BookingWindowResolver.resolve(
            millis(2026, 12, 10, 19, 0), zone, rules,
        )

        assertThat(match?.slot).isEqualTo(CampusMealSlot.DINNER)
        assertThat(match?.mealDateEpochDay).isEqualTo(LocalDate.of(2026, 12, 11).toEpochDay())
    }

    @Test
    fun crossMidnight_openAfterCutoff_implicitNextDayOffset() {
        val rules = listOf(
            rule(
                CampusMealSlot.LUNCH,
                openMinuteOfDay = 19 * 60,
                cutoffMinuteOfDay = 10 * 60 + 30,
            ),
        )

        // 开订 19:00 晚于截单 10:30，按跨午夜处理：前一晚 20:00 命中次日午餐。
        val match = BookingWindowResolver.resolve(
            millis(2026, 12, 10, 20, 0), zone, rules,
        )

        assertThat(match?.slot).isEqualTo(CampusMealSlot.LUNCH)
        assertThat(match?.mealDateEpochDay).isEqualTo(LocalDate.of(2026, 12, 11).toEpochDay())
    }

    @Test
    fun ambiguousTwoSlots_bothMatch_keepsCandidatesAndDoesNotGuess() {
        val rules = listOf(
            rule(CampusMealSlot.LUNCH, openMinuteOfDay = 11 * 60, cutoffMinuteOfDay = 12 * 60 + 30),
            rule(CampusMealSlot.DINNER, openMinuteOfDay = 11 * 60 + 30, cutoffMinuteOfDay = 13 * 60),
        )

        val resolution = BookingWindowResolver.resolveDetailed(
            millis(2026, 12, 11, 11, 30), zone, rules,
        )

        assertThat(resolution).isInstanceOf(BookingWindowResolver.WindowResolution.Ambiguous::class.java)
        val ambiguous = resolution as BookingWindowResolver.WindowResolution.Ambiguous
        assertThat(ambiguous.candidates.map { it.slot })
            .containsExactly(CampusMealSlot.LUNCH, CampusMealSlot.DINNER)
        // 旧口径：歧义时不静默猜测成单一餐段。
        assertThat(BookingWindowResolver.resolve(millis(2026, 12, 11, 11, 30), zone, rules)).isNull()
    }

    @Test
    fun noMatch_resolutionIsNoMatch() {
        val rules = listOf(
            rule(CampusMealSlot.LUNCH, openMinuteOfDay = 11 * 60, cutoffMinuteOfDay = 12 * 60 + 30),
        )

        val resolution = BookingWindowResolver.resolveDetailed(
            millis(2026, 12, 11, 18, 0), zone, rules,
        )

        assertThat(resolution).isInstanceOf(BookingWindowResolver.WindowResolution.NoMatch::class.java)
        assertThat(BookingWindowResolver.resolve(millis(2026, 12, 11, 18, 0), zone, rules)).isNull()
    }
}
