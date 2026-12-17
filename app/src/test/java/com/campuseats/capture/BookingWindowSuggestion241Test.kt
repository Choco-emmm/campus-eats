package com.campuseats.capture

import com.campuseats.storage.BookingRepeat
import com.campuseats.storage.BookingWindowResolver
import com.campuseats.storage.BookingWindowRule
import com.campuseats.storage.CampusMealSlot
import com.campuseats.storage.GroupBuyActivity
import com.campuseats.storage.GroupBuyActivityMode
import com.campuseats.storage.GroupBuyDisposition
import com.campuseats.storage.SupplyMode
import com.campuseats.testutil.TestFixtures
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

class BookingWindowSuggestion241Test {

    private val zone = ZoneId.of("Asia/Shanghai")

    private fun epoch(date: LocalDate, hour: Int, minute: Int): Long =
        date.atTime(hour, minute).atZone(zone).toInstant().toEpochMilli()

    private fun campusActivity(
        id: String,
        merchantId: String,
        mealDate: LocalDate,
        openDate: LocalDate,
        openHour: Int,
        openMinute: Int,
        cutoffHour: Int,
        cutoffMinute: Int,
        slot: CampusMealSlot = CampusMealSlot.LUNCH,
        createdAt: Long = 1000L,
    ) = GroupBuyActivity(
        id = id,
        merchantId = merchantId,
        activityMode = GroupBuyActivityMode.CAMPUS_GROUP_MEAL,
        channelEntryId = null,
        openAtEpochMillis = epoch(openDate, openHour, openMinute),
        cutoffAtEpochMillis = epoch(mealDate, cutoffHour, cutoffMinute),
        cutoffIsEstimated = false,
        pickupAtEpochMillis = null,
        summary = "团餐活动",
        isClosed = false,
        disposition = GroupBuyDisposition.PENDING,
        manuallyEdited = false,
        mealDateEpochDay = mealDate.toEpochDay(),
        mealSlot = slot,
        createdAtEpochMillis = createdAt,
        updatedAtEpochMillis = createdAt,
    )

    @Test
    fun suggestionKeepsBothPreviousDayOffsetsForBreakfast() {
        val merchant = TestFixtures.merchantProfile(
            id = "m-1", name = "豆浆铺", supplyMode = SupplyMode.CAMPUS_GROUP_MEAL,
        )
        val today = LocalDate.of(2026, 12, 13)
        val landed = campusActivity("a", "m-1", today.plusDays(1), today, 19, 0, 22, 0, CampusMealSlot.BREAKFAST)
            .copy(cutoffAtEpochMillis = epoch(today, 22, 0))
        val suggestion = BookingWindowSuggestionEvaluator.evaluate(merchant, landed, emptyList(), true, zone)!!
        assertThat(suggestion.proposedRule.openDayOffset).isEqualTo(1)
        assertThat(suggestion.proposedRule.cutoffDayOffset).isEqualTo(1)
    }

    @Test
    fun ac1_activeVision_unconfiguredMerchant_proposesNewWindowAndResolvesCleanly() {
        val merchant = TestFixtures.merchantProfile(
            id = "m-1",
            name = "幸福小院",
            supplyMode = SupplyMode.CAMPUS_GROUP_MEAL,
        )
        val today = LocalDate.of(2026, 12, 13)
        val tomorrow = today.plusDays(1)
        val landed = campusActivity(
            id = "a-1",
            merchantId = "m-1",
            mealDate = tomorrow,
            openDate = today,
            openHour = 20,
            openMinute = 0,
            cutoffHour = 11,
            cutoffMinute = 0,
        )

        val suggestion = BookingWindowSuggestionEvaluator.evaluate(
            merchant = merchant,
            landedActivity = landed,
            recentMerchantActivities = emptyList(),
            fromActiveVision = true,
            zoneId = zone,
        )

        assertThat(suggestion).isNotNull()
        assertThat(suggestion!!.kind).isEqualTo(WindowSuggestionKind.NEW_WINDOW)
        assertThat(suggestion.proposedRule.openMinuteOfDay).isEqualTo(20 * 60)
        assertThat(suggestion.proposedRule.cutoffMinuteOfDay).isEqualTo(11 * 60)
        assertThat(suggestion.proposedRule.openDayOffset).isEqualTo(1)

        val updatedRules = BookingWindowSuggestionEvaluator.applySuggestion(
            merchant.merchant.bookingWindowRules,
            suggestion,
        )
        val match = BookingWindowResolver.resolve(epoch(today, 21, 0), zone, updatedRules)
        assertThat(match).isEqualTo(BookingWindowResolver.Match(tomorrow.toEpochDay(), CampusMealSlot.LUNCH))
    }

    @Test
    fun ac2_existingWindowConsistent_returnsNull_andSignificantDeviation_proposesUpdate() {
        val base = TestFixtures.merchantProfile(
            id = "m-1",
            name = "幸福小院",
            supplyMode = SupplyMode.CAMPUS_GROUP_MEAL,
        )
        val existingRule = BookingWindowRule(
            id = "rule-1",
            slot = CampusMealSlot.LUNCH,
            repeat = BookingRepeat.DAILY,
            openMinuteOfDay = 9 * 60,
            cutoffMinuteOfDay = 11 * 60,
            openDayOffset = 0,
        )
        val merchant = base.copy(merchant = base.merchant.copy(bookingWindowRules = listOf(existingRule)))
        val today = LocalDate.of(2026, 12, 13)

        // Small jitter (10 min) -> do not disturb.
        val consistent = campusActivity("a-1", "m-1", today, today, 9, 10, 11, 5)
        assertThat(
            BookingWindowSuggestionEvaluator.evaluate(merchant, consistent, emptyList(), true, zone),
        ).isNull()

        // Significant deviation (cutoff shifted 60 min: 11:00 -> 12:00) -> propose update.
        val deviated = campusActivity("a-2", "m-1", today, today, 9, 0, 12, 0)
        val updateSuggestion = BookingWindowSuggestionEvaluator.evaluate(merchant, deviated, emptyList(), true, zone)
        assertThat(updateSuggestion).isNotNull()
        assertThat(updateSuggestion!!.kind).isEqualTo(WindowSuggestionKind.UPDATE_WINDOW)
        assertThat(updateSuggestion.proposedRule.cutoffMinuteOfDay).isEqualTo(12 * 60)
    }

    @Test
    fun ac3_twoConsistentConsecutiveSessions_withoutConfiguredWindow_triggersSuggestion() {
        val merchant = TestFixtures.merchantProfile(
            id = "m-1",
            name = "大麦三明治",
            supplyMode = SupplyMode.CAMPUS_GROUP_MEAL,
        )
        val day1 = LocalDate.of(2026, 12, 12)
        val day2 = LocalDate.of(2026, 12, 13)
        val first = campusActivity("a-1", "m-1", day1, day1, 9, 0, 11, 30, createdAt = 1000L)
        val second = campusActivity("a-2", "m-1", day2, day2, 9, 10, 11, 35, createdAt = 2000L)

        // Only 1 session -> not enough yet.
        assertThat(
            BookingWindowSuggestionEvaluator.evaluate(merchant, first, emptyList(), false, zone),
        ).isNull()

        // 2 consistent sessions -> triggers NEW_WINDOW suggestion!
        val suggestion = BookingWindowSuggestionEvaluator.evaluate(
            merchant = merchant,
            landedActivity = second,
            recentMerchantActivities = listOf(first),
            fromActiveVision = false,
            zoneId = zone,
        )
        assertThat(suggestion).isNotNull()
        assertThat(suggestion!!.kind).isEqualTo(WindowSuggestionKind.NEW_WINDOW)
        assertThat(suggestion.proposedRule.slot).isEqualTo(CampusMealSlot.LUNCH)
    }
}
