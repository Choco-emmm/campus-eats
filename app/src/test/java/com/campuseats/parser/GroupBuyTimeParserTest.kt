package com.campuseats.parser

import com.campuseats.testutil.FakeClock
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import java.time.LocalDate

class GroupBuyTimeParserTest {

    private val clock = FakeClock(1_760_000_000_000L) // 2025-10-09 周四 14:13 CST
    private val today = LocalDate.of(2025, 10, 9)

    @Test
    fun parsesMonthDayExpression() {
        val slots = GroupBuyTimeParser.parse("12月8日（周二送达）大学城多校区自提", clock)

        assertThat(slots).hasSize(1)
        assertThat(slots.first().dateEpochDay).isEqualTo(LocalDate.of(2025, 12, 8).toEpochDay())
        assertThat(slots.first().hasExplicitDate).isTrue()
        assertThat(slots.first().hasSpecificTime).isFalse()
    }

    @Test
    fun parsesDotDayExpression() {
        val slots = GroupBuyTimeParser.parse("【12.8 周二下午团】大学城、校外片区", clock)

        assertThat(slots).hasSize(1)
        assertThat(slots.first().dateEpochDay).isEqualTo(LocalDate.of(2025, 12, 8).toEpochDay())
        assertThat(slots.first().bucket).isEqualTo(TimeBucket.NOON)
    }

    @Test
    fun resolvesTomorrowRelativeDate() {
        val slots = GroupBuyTimeParser.parse("明天送，需要可跟团下单", clock)

        assertThat(slots).hasSize(1)
        assertThat(slots.first().dateEpochDay).isEqualTo(today.plusDays(1).toEpochDay())
        assertThat(slots.first().hasExplicitDate).isTrue()
    }

    @Test
    fun resolvesWeekdayToNextOccurrence() {
        // 今天周四，周二 → 下一周二 10-14。
        val slots = GroupBuyTimeParser.parse("周二下午团", clock)

        assertThat(slots).hasSize(1)
        assertThat(slots.first().dateEpochDay).isEqualTo(LocalDate.of(2025, 10, 14).toEpochDay())
    }

    @Test
    fun parsesTimeRangeAsOpenAndPickup() {
        val slots = GroupBuyTimeParser.parse("明天❗午餐11:30—11:45左右", clock)

        assertThat(slots).hasSize(1)
        val slot = slots.first()
        assertThat(slot.dateEpochDay).isEqualTo(today.plusDays(1).toEpochDay())
        assertThat(slot.openMinuteOfDay).isEqualTo(11 * 60 + 30)
        assertThat(slot.pickupMinuteOfDay).isEqualTo(11 * 60 + 45)
        assertThat(slot.bucket).isEqualTo(TimeBucket.NOON)
        assertThat(slot.hasSpecificTime).isTrue()
    }

    @Test
    fun parsesChineseHourMinuteAsPickup() {
        val slots = GroupBuyTimeParser.parse("11点40左右指定地点自取", clock)

        assertThat(slots).hasSize(1)
        assertThat(slots.first().pickupMinuteOfDay).isEqualTo(11 * 60 + 40)
        assertThat(slots.first().hasSpecificTime).isTrue()
    }

    @Test
    fun parsesHalfHour() {
        val slots = GroupBuyTimeParser.parse("今晚6点半截单", clock)

        assertThat(slots).hasSize(1)
        assertThat(slots.first().cutoffMinuteOfDay).isEqualTo(18 * 60 + 30)
        assertThat(slots.first().bucket).isEqualTo(TimeBucket.EVENING)
    }

    @Test
    fun splitsMultipleLinesIntoMultipleSlots() {
        val text = """
            明天中午菜单
            招牌菜A 15/20
            后天 18:00 取餐
        """.trimIndent()

        val slots = GroupBuyTimeParser.parse(text, clock)

        assertThat(slots).hasSize(2)
        assertThat(slots.map { it.dateEpochDay })
            .containsExactly(today.plusDays(1).toEpochDay(), today.plusDays(2).toEpochDay())
        assertThat(slots.last().pickupMinuteOfDay).isEqualTo(18 * 60)
    }

    @Test
    fun keepsPeriodOnlySlotWithoutSpecificTime() {
        val slots = GroupBuyTimeParser.parse("明天中午菜单", clock)

        assertThat(slots).hasSize(1)
        assertThat(slots.first().bucket).isEqualTo(TimeBucket.NOON)
        assertThat(slots.first().hasSpecificTime).isFalse()
    }

    @Test
    fun returnsEmptyWhenNoTimeClue() {
        val slots = GroupBuyTimeParser.parse("双拼可以参与活动吗", clock)

        assertThat(slots).isEmpty()
    }
}
