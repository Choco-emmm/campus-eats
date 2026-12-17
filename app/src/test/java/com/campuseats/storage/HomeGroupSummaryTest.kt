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

    private fun millis(date: LocalDate, hour: Int, minute: Int): Long =
        date.atTime(hour, minute).atZone(zone).toInstant().toEpochMilli()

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

        assertThat(HomeGroupSummary.isHomeBookable(dinner, nowMillis, zone)).isTrue()
        assertThat(HomeGroupSummary.isHomeBookable(tomorrowLunch, nowMillis, zone)).isTrue()
    }

    @Test
    fun bookable_unknownBookingStateWithMissingCutoffStillShows() {
        // 统一 BOOKABLE 口径：开订与截单均缺失时属于待核实（不形成僵尸可订）；
        // 已有开订时刻但缺截单、未超用餐日时，仍属于可订中并展示。
        val missingOpenAndCutoff = activity(
            "missing-open-cutoff",
            bookingState = BookingState.UNKNOWN,
            openAt = null,
            cutoffAt = null,
            pickupAt = nowMillis + 3_600_000L,
        )
        val openWithoutCutoff = activity(
            "open-only",
            bookingState = BookingState.UNKNOWN,
            openAt = nowMillis - 60_000L,
            cutoffAt = null,
            pickupAt = nowMillis + 3_600_000L,
        )

        assertThat(HomeGroupSummary.isHomeBookable(missingOpenAndCutoff, nowMillis, zone)).isFalse()
        assertThat(HomeGroupSummary.isHomeBookable(openWithoutCutoff, nowMillis, zone)).isTrue()
    }

    @Test
    fun bookable_futureOpenAtNotYetOpenIsHidden() {
        val future = activity(
            "future",
            openAt = nowMillis + 3_600_000L,
            mealDate = today.plusDays(2),
        )

        assertThat(HomeGroupSummary.isHomeBookable(future, nowMillis, zone)).isFalse()
    }

    @Test
    fun bookable_closedBookingStateIsHidden() {
        val closed = activity("closed", bookingState = BookingState.CLOSED)

        assertThat(HomeGroupSummary.isHomeBookable(closed, nowMillis, zone)).isFalse()
    }

    @Test
    fun bookable_closedActivityIsHidden() {
        val closed = activity("closed-flag", isClosed = true)

        assertThat(HomeGroupSummary.isHomeBookable(closed, nowMillis, zone)).isFalse()
    }

    @Test
    fun bookable_onlineGroupBuyIsHidden() {
        val online = activity("online", mode = GroupBuyActivityMode.ONLINE_GROUP_BUY)

        assertThat(HomeGroupSummary.isHomeBookable(online, nowMillis, zone)).isFalse()
    }

    @Test
    fun bookable_skippedDispositionIsHidden() {
        val skipped = activity(
            "skipped",
            disposition = GroupBuyDisposition.SKIPPED,
            cutoffAt = nowMillis + 3_600_000L,
        )

        assertThat(HomeGroupSummary.isHomeBookable(skipped, nowMillis, zone)).isFalse()
    }

    @Test
    fun bookable_pastMealDayIsHidden() {
        val yesterday = activity("past", mealDate = today.minusDays(1))

        assertThat(HomeGroupSummary.isHomeBookable(yesterday, nowMillis, zone)).isFalse()
    }

    @Test
    fun bookable_ambiguousMealDayIsHidden() {
        val ambiguous = activity("ambiguous", mealDate = null, mealSlot = null)

        assertThat(HomeGroupSummary.isHomeBookable(ambiguous, nowMillis, zone)).isFalse()
    }

    @Test
    fun bookable_crossMidnightWindowVisibleAndExitsAfterCutoff() {
        // 周日 19:00 开订 -> 周一 08:00 截单（即使 mealDateEpochDay 落在周日），周一 03:08 仍可订，08:00 立刻退出。
        val sun = LocalDate.of(2026, 12, 13)
        val mon = LocalDate.of(2026, 12, 14)
        val crossMidnight = activity(
            "cross-midnight",
            mealDate = sun,
            mealSlot = CampusMealSlot.LUNCH,
            openAt = millis(sun, 19, 0),
            cutoffAt = millis(mon, 8, 0),
        )

        val mon0308 = millis(mon, 3, 8)
        val mon0800 = millis(mon, 8, 0)
        assertThat(HomeGroupSummary.isHomeBookable(crossMidnight, mon0308, zone)).isTrue()
        assertThat(HomeGroupSummary.displayMealDate(crossMidnight, zone)).isEqualTo(mon)
        assertThat(HomeGroupSummary.isHomeBookable(crossMidnight, mon0800, zone)).isFalse()
    }

    @Test
    fun displayMealDate_prefersPickupThenCutoffThenStoredMealDate() {
        val sun = LocalDate.of(2026, 12, 13)
        val mon = LocalDate.of(2026, 12, 14)
        val withPickup = activity("p", mealDate = sun, cutoffAt = millis(sun, 22, 0), pickupAt = millis(mon, 12, 0))
        val withCutoffOnly = activity("c", mealDate = sun, cutoffAt = millis(mon, 8, 0), pickupAt = null)
        val previousNight = activity("night", mealDate = mon, cutoffAt = millis(sun, 22, 0), pickupAt = null)
        assertThat(HomeGroupSummary.displayMealDate(previousNight, zone)).isEqualTo(mon)
        val storedOnly = activity("s", mealDate = sun, cutoffAt = null, pickupAt = null)

        assertThat(HomeGroupSummary.displayMealDate(withPickup, zone)).isEqualTo(mon)
        assertThat(HomeGroupSummary.displayMealDate(withCutoffOnly, zone)).isEqualTo(mon)
        assertThat(HomeGroupSummary.displayMealDate(storedOnly, zone)).isEqualTo(sun)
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
    fun pendingPickup_explicitlyCompletedCampusActivityStaysOutEvenWithLegacyOrder() {
        val closedJoined = activity(
            "closed-joined",
            disposition = GroupBuyDisposition.JOINED,
            isClosed = true,
            bookingState = BookingState.CLOSED,
        )
        val order = order("o-1", closedJoined.id)

        assertThat(HomeGroupSummary.pendingPickupEntries(listOf(closedJoined), listOf(order), emptyMap())).isEmpty()
    }

    @Test
    fun pendingPickup_missingActivityIsHidden() {
        assertThat(HomeGroupSummary.isPendingPickup(order("o-1", "missing"), null)).isFalse()
    }

    @Test
    fun pendingPickupEntries_campusJoinedWithoutOrderAppearsAndExitsOnClose() {
        val campusOpen = activity(
            "c-open",
            mode = GroupBuyActivityMode.CAMPUS_GROUP_MEAL,
            disposition = GroupBuyDisposition.JOINED,
            isClosed = false,
        ).copy(actualPickupPointId = "pp-1", pickupNote = "12点半取")
        val campusClosed = activity(
            "c-closed",
            mode = GroupBuyActivityMode.CAMPUS_GROUP_MEAL,
            disposition = GroupBuyDisposition.JOINED,
            isClosed = true,
        )
        val point = PickupPoint(
            id = "pp-1",
            name = "三饭",
            aliases = emptyList(),
            sortOrder = 0,
            createdAtEpochMillis = nowMillis,
            updatedAtEpochMillis = nowMillis,
        )

        val entries = HomeGroupSummary.pendingPickupEntries(
            activities = listOf(campusOpen, campusClosed),
            orders = emptyList(),
            merchantNames = mapOf("m-c-open" to "食堂一", "m-c-closed" to "食堂二"),
            pickupPoints = listOf(point),
        )

        assertThat(entries).hasSize(1)
        val entry = entries.single() as PendingPickupEntry.CampusActivityEntry
        assertThat(entry.activity.id).isEqualTo("c-open")
        assertThat(entry.actualPickupPoint?.name).isEqualTo("三饭")
        assertThat(entry.merchantName).isEqualTo("食堂一")
    }

    @Test
    fun pendingPickupEntries_deduplicatesOpenCampusWithLegacyOrderAndKeepsClosedLegacyOrder() {
        val campusOpenWithOrder = activity(
            "c-open-order",
            mode = GroupBuyActivityMode.CAMPUS_GROUP_MEAL,
            disposition = GroupBuyDisposition.JOINED,
            isClosed = false,
        )
        val campusClosedWithOrder = activity(
            "c-closed-order",
            mode = GroupBuyActivityMode.CAMPUS_GROUP_MEAL,
            disposition = GroupBuyDisposition.JOINED,
            isClosed = true,
        )
        val onlineJoinedWithOrder = activity(
            "online-order",
            mode = GroupBuyActivityMode.ONLINE_GROUP_BUY,
            disposition = GroupBuyDisposition.JOINED,
            isClosed = false,
        )
        val openOrder = order("o-open", campusOpenWithOrder.id)
        val closedOrder = order("o-closed", campusClosedWithOrder.id)
        val onlineOrder = order("o-online", onlineJoinedWithOrder.id)

        val entries = HomeGroupSummary.pendingPickupEntries(
            activities = listOf(campusOpenWithOrder, campusClosedWithOrder, onlineJoinedWithOrder),
            orders = listOf(openOrder, closedOrder, onlineOrder),
            merchantNames = mapOf(
                "m-c-open-order" to "开着团餐",
                "m-c-closed-order" to "历史团餐",
                "m-online-order" to "线上团购",
            ),
        )

        assertThat(entries).hasSize(3)
        val campusEntries = entries.filterIsInstance<PendingPickupEntry.CampusActivityEntry>()
        assertThat(campusEntries.map { it.activity.id }).containsExactly("c-open-order")
        assertThat(campusEntries.single().legacyOrders.map { it.id }).containsExactly("o-open")

        val legacyEntries = entries.filterIsInstance<PendingPickupEntry.LegacyOrderEntry>()
        assertThat(legacyEntries.map { it.order.id }).containsExactly("o-closed", "o-online")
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
