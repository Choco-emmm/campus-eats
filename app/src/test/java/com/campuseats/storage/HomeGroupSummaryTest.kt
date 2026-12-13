package com.campuseats.storage

import com.google.common.truth.Truth.assertThat
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

/**
 * 首页「现在可订」与「待取餐」两套判定规则：可订状态与开团处置正交。
 */
class HomeGroupSummaryTest {

    private val zone = ZoneId.of("Asia/Shanghai")
    private val today = LocalDate.of(2025, 10, 9)
    private val todayEpochDay = today.toEpochDay()
    private val nowMillis = 1_760_000_000_000L // 2025-10-09 14:13 CST

    private fun activity(
        id: String,
        mode: GroupBuyActivityMode = GroupBuyActivityMode.CAMPUS_GROUP_MEAL,
        bookingState: BookingState = BookingState.ACCEPTING,
        isClosed: Boolean = false,
        disposition: GroupBuyDisposition = GroupBuyDisposition.PENDING,
        mealDate: LocalDate? = today,
        mealSlot: CampusMealSlot? = CampusMealSlot.LUNCH,
        openAt: Long? = null,
        cutoffAt: Long? = null,
        pickupAt: Long? = null,
        createdAt: Long = nowMillis,
    ): GroupBuyActivity = GroupBuyActivity(
        id = id,
        merchantId = "m-$id",
        activityMode = mode,
        channelEntryId = null,
        openAtEpochMillis = openAt,
        cutoffAtEpochMillis = cutoffAt,
        cutoffIsEstimated = false,
        pickupAtEpochMillis = pickupAt,
        summary = "",
        isClosed = isClosed,
        disposition = disposition,
        manuallyEdited = true,
        mealDateEpochDay = mealDate?.toEpochDay(),
        mealSlot = mealSlot,
        bookingState = bookingState,
        createdAtEpochMillis = createdAt,
        updatedAtEpochMillis = nowMillis,
    )

    private fun order(id: String, activityId: String) = GroupBuyOrder(
        id = id,
        activityId = activityId,
        items = listOf(GroupBuyOrderItem(name = "饭", quantity = 1, unitPriceCents = 1300L)),
        totalPaidCents = null,
        totalManuallyOverridden = false,
        shipDateEpochDay = null,
        courier = null,
        origin = null,
        createdAtEpochMillis = nowMillis,
        updatedAtEpochMillis = nowMillis,
    )

    // ---- 可订准入 ----

    @Test
    fun bookable_todayDinnerAndTomorrowLunchBothVisible() {
        val dinner = activity(
            "dinner",
            mealDate = today,
            mealSlot = CampusMealSlot.DINNER,
            cutoffAt = nowMillis + 3_600_000L,
        )
        val tomorrowLunch = activity(
            "lunch",
            mealDate = today.plusDays(1),
            mealSlot = CampusMealSlot.LUNCH,
            cutoffAt = nowMillis + 86_400_000L,
        )

        assertThat(HomeGroupSummary.isHomeBookable(dinner, todayEpochDay, nowMillis)).isTrue()
        assertThat(HomeGroupSummary.isHomeBookable(tomorrowLunch, todayEpochDay, nowMillis)).isTrue()
    }

    @Test
    fun bookable_unknownBookingStateWithMissingCutoffStillShows() {
        val unknown = activity(
            "unknown",
            bookingState = BookingState.UNKNOWN,
            cutoffAt = null,
            pickupAt = nowMillis + 3_600_000L,
        )

        assertThat(HomeGroupSummary.isHomeBookable(unknown, todayEpochDay, nowMillis)).isTrue()
    }

    @Test
    fun bookable_futureOpenAtNotYetOpenIsHidden() {
        val future = activity(
            "future",
            openAt = nowMillis + 3_600_000L,
            mealDate = today.plusDays(2),
        )

        assertThat(HomeGroupSummary.isHomeBookable(future, todayEpochDay, nowMillis)).isFalse()
    }

    @Test
    fun bookable_closedBookingStateIsHidden() {
        val closed = activity("closed", bookingState = BookingState.CLOSED)

        assertThat(HomeGroupSummary.isHomeBookable(closed, todayEpochDay, nowMillis)).isFalse()
    }

    @Test
    fun bookable_closedActivityIsHidden() {
        val closed = activity("closed-flag", isClosed = true)

        assertThat(HomeGroupSummary.isHomeBookable(closed, todayEpochDay, nowMillis)).isFalse()
    }

    @Test
    fun bookable_onlineGroupBuyIsHidden() {
        val online = activity("online", mode = GroupBuyActivityMode.ONLINE_GROUP_BUY)

        assertThat(HomeGroupSummary.isHomeBookable(online, todayEpochDay, nowMillis)).isFalse()
    }

    @Test
    fun bookable_pastMealDayIsHidden() {
        val yesterday = activity("past", mealDate = today.minusDays(1))

        assertThat(HomeGroupSummary.isHomeBookable(yesterday, todayEpochDay, nowMillis)).isFalse()
    }

    @Test
    fun bookable_ambiguousMealDayIsHidden() {
        val ambiguous = activity("ambiguous", mealDate = null, mealSlot = null)

        assertThat(HomeGroupSummary.isHomeBookable(ambiguous, todayEpochDay, nowMillis)).isFalse()
    }

    @Test
    fun mealDayLabel_todayTomorrowAndCalendarDay() {
        assertThat(HomeGroupSummary.mealDayLabel(todayEpochDay, todayEpochDay)).isEqualTo("今天")
        assertThat(HomeGroupSummary.mealDayLabel(todayEpochDay + 1, todayEpochDay)).isEqualTo("明天")
        assertThat(HomeGroupSummary.mealDayLabel(todayEpochDay + 2, todayEpochDay)).isEqualTo("10月11日")
    }

    // ---- 待取餐 ----

    @Test
    fun pendingPickup_joinedActivityOrderIsShown() {
        val joined = activity("joined", disposition = GroupBuyDisposition.JOINED)
        val order = order("o-1", joined.id)

        assertThat(HomeGroupSummary.isPendingPickup(order, joined)).isTrue()
    }

    @Test
    fun pendingPickup_nonJoinedActivityOrderIsHidden() {
        val pending = activity("pending", disposition = GroupBuyDisposition.PENDING)
        val watching = activity("watching", disposition = GroupBuyDisposition.WATCHING)
        val skipped = activity("skipped", disposition = GroupBuyDisposition.SKIPPED)

        assertThat(HomeGroupSummary.isPendingPickup(order("o-1", pending.id), pending)).isFalse()
        assertThat(HomeGroupSummary.isPendingPickup(order("o-2", watching.id), watching)).isFalse()
        assertThat(HomeGroupSummary.isPendingPickup(order("o-3", skipped.id), skipped)).isFalse()
    }

    @Test
    fun pendingPickup_closedActivityStillKeepsJoinedOrder() {
        val closedJoined = activity(
            "closed-joined",
            disposition = GroupBuyDisposition.JOINED,
            isClosed = true,
            bookingState = BookingState.CLOSED,
        )
        val order = order("o-1", closedJoined.id)

        // 开团处置与可订状态分别判断：活动已停接/关闭，待取餐提示仍保留。
        assertThat(HomeGroupSummary.isPendingPickup(order, closedJoined)).isTrue()
    }

    @Test
    fun pendingPickup_missingActivityIsHidden() {
        assertThat(HomeGroupSummary.isPendingPickup(order("o-1", "missing"), null)).isFalse()
    }

    // ---- 首页待核实兜底 ----

    @Test
    fun pendingVerification_recentMissingTimesIsShown() {
        val recent = activity(
            "recent",
            bookingState = BookingState.UNKNOWN,
            openAt = null,
            cutoffAt = null,
            pickupAt = null,
            mealDate = null,
            mealSlot = null,
            createdAt = nowMillis - 3_600_000L,
        )
        assertThat(HomeGroupSummary.isHomePendingVerification(recent, nowMillis)).isTrue()
    }

    @Test
    fun pendingVerification_olderThan24hIsHidden() {
        val stale = activity(
            "stale",
            bookingState = BookingState.UNKNOWN,
            openAt = null,
            cutoffAt = null,
            pickupAt = null,
            mealDate = null,
            mealSlot = null,
            createdAt = nowMillis - 25 * 3_600_000L,
        )
        assertThat(HomeGroupSummary.isHomePendingVerification(stale, nowMillis)).isFalse()
    }

    @Test
    fun pendingVerification_closedActivityIsHidden() {
        val closed = activity(
            "closed",
            bookingState = BookingState.UNKNOWN,
            isClosed = true,
            openAt = null,
            cutoffAt = null,
            pickupAt = null,
            mealDate = null,
            mealSlot = null,
        )
        assertThat(HomeGroupSummary.isHomePendingVerification(closed, nowMillis)).isFalse()
    }

    @Test
    fun pendingVerification_bookableActivityIsHidden() {
        val bookable = activity(
            "bookable",
            bookingState = BookingState.ACCEPTING,
            openAt = nowMillis - 3_600_000L,
            cutoffAt = nowMillis + 3_600_000L,
        )
        assertThat(HomeGroupSummary.isHomePendingVerification(bookable, nowMillis)).isFalse()
    }
}
