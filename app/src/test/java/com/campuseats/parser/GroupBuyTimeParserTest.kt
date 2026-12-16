package com.campuseats.parser

import com.campuseats.testutil.FakeClock
import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

class GroupBuyTimeParserTest {

    private val clock = FakeClock(1_760_000_000_000L) // 2025-10-09 周四 14:13 CST
    private val today = LocalDate.of(2025, 10, 9)

    @Test
    fun explicitOpeningKeywordsWorkForBothSingleTimeAndRange() {
        assertThat(GroupBuyTimeParser.parse("10:30开始接龙", clock).single().openMinuteOfDay).isEqualTo(630)
        assertThat(GroupBuyTimeParser.parse("下单10:30-11:30截单", clock).single().openMinuteOfDay).isEqualTo(630)
    }

    @Test
    fun deliveryAndCutoffRangesDoNotAnnounceOpening() {
        val delivery = GroupBuyTimeParser.parse("同学们～12.16午餐接龙开始啦～\n广工配送时间：11:10-11:50", clock).last()
        assertThat(delivery.openMinuteOfDay).isNull()
        assertThat(delivery.pickupMinuteOfDay).isEqualTo(710)
        val cutoff = GroupBuyTimeParser.parse("截单时间 10:00-10:30", clock).single()
        assertThat(cutoff.openMinuteOfDay).isNull()
        assertThat(cutoff.cutoffMinuteOfDay).isEqualTo(630)
    }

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
        // #259：「下午团」归晚餐/下午档（EVENING），避免错过晚餐预订窗口。
        assertThat(slots.first().bucket).isEqualTo(TimeBucket.EVENING)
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

    @Test
    fun parsesChineseHourWithAfternoonPeriod() {
        val slots = GroupBuyTimeParser.parse("下午三点半截单", clock)

        assertThat(slots).hasSize(1)
        assertThat(slots.first().cutoffMinuteOfDay).isEqualTo(15 * 60 + 30)
        assertThat(slots.first().bucket).isEqualTo(TimeBucket.EVENING)
    }

    @Test
    fun parsesChineseHourWithEveningPeriod() {
        val slots = GroupBuyTimeParser.parse("明天晚上八点校门口取餐", clock)

        assertThat(slots).hasSize(1)
        assertThat(slots.first().dateEpochDay).isEqualTo(today.plusDays(1).toEpochDay())
        assertThat(slots.first().pickupMinuteOfDay).isEqualTo(20 * 60)
        assertThat(slots.first().bucket).isEqualTo(TimeBucket.EVENING)
    }

    @Test
    fun parsesChineseTensMinute() {
        val slots = GroupBuyTimeParser.parse("十一点四十自提", clock)

        assertThat(slots).hasSize(1)
        assertThat(slots.first().pickupMinuteOfDay).isEqualTo(11 * 60 + 40)
    }

    @Test
    fun parsesChineseRange() {
        val slots = GroupBuyTimeParser.parse("十二点到十二点半派送到寝", clock)

        assertThat(slots).hasSize(1)
        assertThat(slots.first().openMinuteOfDay).isNull()
        assertThat(slots.first().pickupMinuteOfDay).isEqualTo(12 * 60 + 30)
    }

    @Test
    fun extractsAllTimeCandidatesWithinOneLine() {
        val slots = GroupBuyTimeParser.parse(
            "今晚 21:00 截单，明天中午 12:00 取餐，13:30 送达",
            clock,
        )

        assertThat(slots).hasSize(3)
        assertThat(slots[0].dateEpochDay).isEqualTo(today.toEpochDay())
        assertThat(slots[0].cutoffMinuteOfDay).isEqualTo(21 * 60)
        assertThat(slots[1].dateEpochDay).isEqualTo(today.plusDays(1).toEpochDay())
        assertThat(slots[1].pickupMinuteOfDay).isEqualTo(12 * 60)
        assertThat(slots[2].pickupMinuteOfDay).isEqualTo(13 * 60 + 30)
    }

    @Test
    fun dotDayCrossDay_keepsDecemberElevenNotHyphenInRange() {
        // AC1：跨日通知里的「12.11」保持 12 月 11 日；时段区间连字符不得被当成月日。
        val slots = GroupBuyTimeParser.parse(
            "12.11 周五午餐接龙开始啦～广工二饭、三饭配送 11:10-11:50，10:30 截单，20 份起送",
            clock,
        )

        val mealDay = LocalDate.of(2025, 12, 11).toEpochDay()
        assertThat(slots.any { it.dateEpochDay == mealDay }).isTrue()
        // 区间「11:10-11:50」里的连字符不得误判成 10 月 11 日。
        assertThat(slots.map { it.dateEpochDay })
            .doesNotContain(LocalDate.of(2026, 10, 11).toEpochDay())
    }

    @Test
    fun cutoffSlotAnchorsToExplicitMealDate_notNotificationDay() {
        // AC2：「10:30 截单」落在正文明确写出的用餐日，不再落到通知当天。
        val slots = GroupBuyTimeParser.parse(
            "明日午餐开订啦，11:10-11:50广工二饭取餐，18元，10:30截单",
            clock,
        )

        val cutoff = slots.first { it.cutoffMinuteOfDay == 10 * 60 + 30 }
        assertThat(cutoff.dateEpochDay).isEqualTo(LocalDate.of(2025, 10, 10).toEpochDay())
        assertThat(cutoff.dateEpochDay).isNotEqualTo(today.toEpochDay())
    }

    @Test
    fun nonDateNumbers_doNotCreateMonthDayCandidates() {
        // AC3：份数、金额、人数、倒计时等不构成日期的数字不得产生月 / 日候选。
        val cases = listOf(
            "双拼13.8元",
            "20 份起送",
            "3 人成团",
            "还有10分钟截单",
            "18元，两份任选",
            "拼手气 12.5 元一份",
        )
        cases.forEach { body ->
            val slots = GroupBuyTimeParser.parse(body, clock)
            slots.forEach { slot ->
                assertWithMessage("正文「$body」不应从非日期数字推出明确日期")
                    .that(slot.hasExplicitDate).isFalse()
            }
        }
    }

    @Test
    fun slotKeepsRawFragmentAlongsideNormalizedDateBucketMinute() {
        // AC4：候选同时保留原文片段与归一化后的日期 / 餐段 / 时刻。
        val slots = GroupBuyTimeParser.parse("12.11 周五午餐，10:30 截单", clock)

        val cutoff = slots.first { it.cutoffMinuteOfDay == 10 * 60 + 30 }
        assertThat(cutoff.rawText).isEqualTo("10:30 截单")
        assertThat(cutoff.bucket).isEqualTo(TimeBucket.NOON)
        assertThat(cutoff.dateEpochDay).isEqualTo(LocalDate.of(2025, 12, 11).toEpochDay())

        val dateSlot = slots.first { it.openMinuteOfDay == null && it.cutoffMinuteOfDay == null }
        assertThat(dateSlot.rawText).isEqualTo("12.11 周五午餐")
    }

    @Test
    fun unresolvableAmbiguousSessions_keepMultipleCandidatesWithoutPickingFirst() {
        // AC5：多场并存且无法唯一定位时，全部候选保留，不静默取第一个。
        val slots = GroupBuyTimeParser.parse(
            "12.11 午餐 11:10-11:50 取餐，10:30 截单；12.12 午餐 11:10-11:50 取餐",
            clock,
        )

        assertThat(slots.size).isGreaterThan(2)
        assertThat(slots.map { it.dateEpochDay }.distinct())
            .containsExactly(
                LocalDate.of(2025, 12, 11).toEpochDay(),
                LocalDate.of(2025, 12, 12).toEpochDay(),
            )
    }

    @Test
    fun afternoonMealCutoff_keepsMorningCutoffHourAndEveningBucket() {
        val slots = GroupBuyTimeParser.parse("下午餐截团时间 10:30 分", clock)

        assertThat(slots).hasSize(1)
        val slot = slots.single()
        assertThat(slot.cutoffMinuteOfDay).isEqualTo(10 * 60 + 30)
        assertThat(slot.bucket).isEqualTo(TimeBucket.EVENING)
    }

    @Test
    fun afternoonTeaAndCutoffGuard_handlesAdjacentAndNonAdjacentPmMarkers() {
        // 「下午茶」餐段名词屏蔽：不把 10:30 偏移成 22:30。
        val teaSlots = GroupBuyTimeParser.parse("下午茶截团时间 10:30", clock)
        assertThat(teaSlots).hasSize(1)
        assertThat(teaSlots.single().cutoffMinuteOfDay).isEqualTo(10 * 60 + 30)
        assertThat(teaSlots.single().bucket).isEqualTo(TimeBucket.EVENING)

        // 截团词先于 1..11 点且无紧邻 PM 标记：保持上午。
        val afternoonGroupCutoff = GroupBuyTimeParser.parse("下午团截团时间 10:30 分", clock)
        assertThat(afternoonGroupCutoff).hasSize(1)
        assertThat(afternoonGroupCutoff.single().cutoffMinuteOfDay).isEqualTo(10 * 60 + 30)

        // 紧邻「下午」PM 标记：仍正确识别为 15:00。
        val adjacentPmAfterCutoff = GroupBuyTimeParser.parse("截单时间下午3点", clock)
        assertThat(adjacentPmAfterCutoff).hasSize(1)
        assertThat(adjacentPmAfterCutoff.single().cutoffMinuteOfDay).isEqualTo(15 * 60)

        val afternoonBeforeCutoff = GroupBuyTimeParser.parse("下午3点截单", clock)
        assertThat(afternoonBeforeCutoff).hasSize(1)
        assertThat(afternoonBeforeCutoff.single().cutoffMinuteOfDay).isEqualTo(15 * 60)
    }

    @Test
    fun afternoonGroupWithTrailingCutoff_keepsMorningTime() {
        for (text in listOf("下午团上午 10:30 截单", "下午团 10:30 截团")) {
            val slot = GroupBuyTimeParser.parse(text, clock).single()
            assertThat(slot.cutoffMinuteOfDay).isEqualTo(10 * 60 + 30)
            assertThat(slot.bucket).isEqualTo(TimeBucket.EVENING)
        }
    }

    @Test
    fun afternoonMealMultiClauseCutoff_inheritsEveningBucketWithoutLunchSplit() {
        val slots = GroupBuyTimeParser.parse("明天下午餐，截团时间 10:30 分", clock)

        assertThat(slots.map { it.bucket }.distinct()).containsExactly(TimeBucket.EVENING)
        val cutoff = slots.first { it.cutoffMinuteOfDay != null }
        assertThat(cutoff.cutoffMinuteOfDay).isEqualTo(10 * 60 + 30)
    }

    @Test
    fun parseNumericHandlesArabicChineseAndTens() {
        assertThat(GroupBuyTimeParser.parseNumeric("7")).isEqualTo(7)
        assertThat(GroupBuyTimeParser.parseNumeric("九")).isEqualTo(9)
        assertThat(GroupBuyTimeParser.parseNumeric("十")).isEqualTo(10)
        assertThat(GroupBuyTimeParser.parseNumeric("十五")).isEqualTo(15)
        assertThat(GroupBuyTimeParser.parseNumeric("二十一")).isEqualTo(21)
        assertThat(GroupBuyTimeParser.parseNumeric("半")).isNull()
    }

    @Test
    fun parsesMidnightNoonAndLateNightBoundaries() {
        val late = GroupBuyTimeParser.parse("23:00 截单", clock).single()
        assertThat(late.cutoffMinuteOfDay).isEqualTo(23 * 60)
        assertThat(late.bucket).isEqualTo(TimeBucket.EVENING)

        val noon = GroupBuyTimeParser.parse("12:00 取餐", clock).single()
        assertThat(noon.pickupMinuteOfDay).isEqualTo(12 * 60)
        assertThat(noon.bucket).isEqualTo(TimeBucket.NOON)

        val afterMidnight = GroupBuyTimeParser.parse("00:30 截单", clock).single()
        assertThat(afterMidnight.cutoffMinuteOfDay).isEqualTo(30)
        assertThat(afterMidnight.bucket).isEqualTo(TimeBucket.MORNING)
    }

    @Test
    fun afternoonMealWithMorningPrefixCutoff_doesNotMisclassifyShangwuAsNoon() {
        val slots = GroupBuyTimeParser.parse("明天下午餐，上午 10:30 截单", clock)

        assertThat(slots.map { it.bucket }.distinct()).containsExactly(TimeBucket.EVENING)
        val cutoff = slots.first { it.cutoffMinuteOfDay != null }
        assertThat(cutoff.cutoffMinuteOfDay).isEqualTo(10 * 60 + 30)
    }

    @Test
    fun parsesColloquialChineseNumeralTimesWithPeriodAndSendTime() {
        // 「下午」语境 + 「前下单」截单语义：四点五十前下单 → 截单 16:50。
        val afternoon = GroupBuyTimeParser.parse("下午菜已出锅，四点五十前下单可出餐", clock)
        assertThat(afternoon.first { it.cutoffMinuteOfDay != null }.cutoffMinuteOfDay)
            .isEqualTo(16 * 60 + 50)

        // 消息午后送达、无时段词：五点二十 → 17:20，不落 05:20 幽灵时刻。
        val arrival = GroupBuyTimeParser.parse("五点二十左右到", clock)
        assertThat(arrival.first { it.pickupMinuteOfDay != null }.pickupMinuteOfDay)
            .isEqualTo(17 * 60 + 20)

        // 十点五十不在凌晨防呆区间，保持上午 10:50。
        val morning = GroupBuyTimeParser.parse("十点五十截单", clock)
        assertThat(morning.first { it.cutoffMinuteOfDay != null }.cutoffMinuteOfDay)
            .isEqualTo(10 * 60 + 50)

        val noon = GroupBuyTimeParser.parse("十二点开团", clock)
        assertThat(noon.first { it.openMinuteOfDay != null }.openMinuteOfDay).isEqualTo(12 * 60)
    }

    @Test
    fun dawnGuard_dropsEarlyHourWithoutExplicitDawnContext() {
        val zone = ZoneId.of("Asia/Shanghai")
        val morningClock = FakeClock(
            LocalDate.of(2025, 10, 9).atTime(9, 0).atZone(zone).toInstant().toEpochMilli(),
            zone,
        )
        // 上午送达且无午后语境：四点五十属于异常凌晨时刻，丢弃而非落 04:50。
        val dropped = GroupBuyTimeParser.parse("四点五十自提", morningClock)
        assertThat(dropped.any { it.pickupMinuteOfDay != null }).isFalse()

        // 明示「凌晨」语境时保留早段时刻。
        val explicit = GroupBuyTimeParser.parse("凌晨四点五十开团", morningClock)
        assertThat(explicit).hasSize(1)
        assertThat(explicit.single().openMinuteOfDay).isEqualTo(4 * 60 + 50)
    }

    @Test
    fun crossSlotInvertedPickup_isDroppedWithoutEstimatingCutoff() {
        // 午餐取餐晚于 15:00：倒挂时刻丢弃取餐字段，截单 / 开团字段保留。
        val lunchLate = GroupBuyTimeParser.parse("午餐 16:20 取餐", clock)
        assertThat(lunchLate).hasSize(1)
        assertThat(lunchLate.single().pickupMinuteOfDay).isNull()

        // 正常边界内的取餐时刻保留：午餐 12:20、晚餐 17:30。
        val lunchOk = GroupBuyTimeParser.parse("午餐 12:20 取餐", clock).single()
        assertThat(lunchOk.pickupMinuteOfDay).isEqualTo(12 * 60 + 20)
        val dinnerOk = GroupBuyTimeParser.parse("晚餐 17:30 取餐", clock).single()
        assertThat(dinnerOk.pickupMinuteOfDay).isEqualTo(17 * 60 + 30)
    }

    @Test
    fun dawnGuard_afternoonContextShiftsEarlyHourToPm() {
        val zone = ZoneId.of("Asia/Shanghai")
        val morningClock = FakeClock(
            LocalDate.of(2025, 10, 9).atTime(9, 0).atZone(zone).toInstant().toEpochMilli(),
            zone,
        )
        val shifted = GroupBuyTimeParser.parse("下午五点二十截单", morningClock)
        assertThat(shifted).hasSize(1)
        assertThat(shifted.single().cutoffMinuteOfDay).isEqualTo(17 * 60 + 20)
    }

    @Test
    fun negatedOpenKeywords_areIgnoredUnlessAnotherPositiveOccurrenceExists() {
        val keywords = resolveKeywords(StoredKeywordList.seed(), null)
        assertThat(keywords.hitOpen("同学们，这周二三店里有学校的团餐单，所以不开团。")).isNull()
        assertThat(keywords.hitOpen("今天暂停开团，明天恢复")).isNull()
        assertThat(keywords.hitOpen("暂不接龙，别下单")).isNull()
        assertThat(GroupBuyKeywords.hasOpenAction("这周二三不开团")).isFalse()

        // 同一条消息里先否定再正向开团时，仍正常识别正向开团动作。
        assertThat(keywords.hitOpen("今天不开团，明天正常开团")?.keyword).isEqualTo("开团")
        assertThat(GroupBuyKeywords.hasOpenAction("不限量开团啦")).isTrue()
    }
}
