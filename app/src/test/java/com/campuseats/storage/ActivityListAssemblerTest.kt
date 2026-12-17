package com.campuseats.storage

import com.campuseats.core.DAY_MILLIS
import com.google.common.truth.Truth.assertThat
import org.junit.Test

/**
 * 四档列表分区（可订中 / 待核实 / 全部 / 历史）汇编纯函数测试：
 * 历史优先剔除；待核实与可订中互斥；「全部」保留全部未归档活动（含待核实）。
 */
class ActivityListAssemblerTest {

    private val now = 1_760_000_000_000L

    private fun activity(
        id: String = "a-1",
        merchantId: String = "m-1",
        activityMode: GroupBuyActivityMode = GroupBuyActivityMode.CAMPUS_GROUP_MEAL,
        openAt: Long? = null,
        cutoffAt: Long? = null,
        pickupAt: Long? = null,
        isClosed: Boolean = false,
        disposition: GroupBuyDisposition = GroupBuyDisposition.PENDING,
        bookingState: BookingState = BookingState.UNKNOWN,
        summary: String = "双拼 13.8 元",
        createdAt: Long = now,
    ) = GroupBuyActivity(
        id = id,
        merchantId = merchantId,
        activityMode = activityMode,
        channelEntryId = null,
        openAtEpochMillis = openAt,
        cutoffAtEpochMillis = cutoffAt,
        cutoffIsEstimated = false,
        pickupAtEpochMillis = pickupAt,
        summary = summary,
        isClosed = isClosed,
        disposition = disposition,
        manuallyEdited = true,
        bookingState = bookingState,
        createdAtEpochMillis = createdAt,
        updatedAtEpochMillis = now,
    )

    private fun partition(activities: List<GroupBuyActivity>) = ActivityListAssembler.partition(
        activities = activities,
        ordersByActivity = emptyMap(),
        importedOrderIds = emptySet(),
        nowMillis = now,
    )

    @Test
    fun cutoffArchivesOnlyUnjoinedSessionsIncludingWatchedOnes() {
        val watched = activity("watched", cutoffAt = now, disposition = GroupBuyDisposition.WATCHING)
        val joined = watched.copy(id = "joined", disposition = GroupBuyDisposition.JOINED)
        val online = activity("online", activityMode = GroupBuyActivityMode.ONLINE_GROUP_BUY, cutoffAt = now)
        val later = activity("later", cutoffAt = now + 1)
        val bucket = partition(listOf(watched, joined, online, later))
        assertThat(bucket.history).containsExactly(watched, online)
        assertThat(bucket.all).containsExactly(joined, later)
        assertThat(bucket.bookable).containsExactly(later)
    }

    @Test
    fun pending_missingTimesWithUnknownBooking_goesToPending() {
        // a) 三时间全空 + 预订状态 UNKNOWN → 待核实档。
        val pending = activity(id = "a-pending")

        val bucket = partition(listOf(pending))

        assertThat(bucket.pending.map { it.id }).containsExactly("a-pending")
        assertThat(bucket.bookable).isEmpty()
    }

    @Test
    fun history_endedAndArchived_neverGoesToPending() {
        // b) 已结束 / 已归档活动只进历史，不进待核实。
        val ended = activity(id = "a-ended", isClosed = true, cutoffAt = now - DAY_MILLIS)
        val archived = activity(id = "a-archived", cutoffAt = now - 8 * DAY_MILLIS)

        val bucket = partition(listOf(ended, archived))

        assertThat(bucket.history.map { it.id }).containsExactly("a-ended", "a-archived")
        assertThat(bucket.pending).isEmpty()
        assertThat(bucket.all).isEmpty()
    }

    @Test
    fun pending_aiLowConfidenceSummary_goesToPending() {
        // c) 低置信度 AI 直落：摘要带「AI 推测·待核实」前缀、UNKNOWN、缺时间 → 待核实档。
        val aiPending = activity(
            id = "a-ai",
            summary = "AI 推测·待核实：贝果套餐",
            bookingState = BookingState.UNKNOWN,
        )

        val bucket = partition(listOf(aiPending))

        assertThat(bucket.pending.map { it.id }).containsExactly("a-ai")
        assertThat(bucket.bookable).isEmpty()
    }

    @Test
    fun pendingAndBookableAreDisjoint_allContainsPending() {
        // d) 待核实与可订中互斥；「全部」包含待核实（也包含可订中）。
        val bookable = activity(
            id = "a-bookable",
            openAt = now - 3_600_000L,
            cutoffAt = now + 3_600_000L,
            bookingState = BookingState.ACCEPTING,
        )
        val pending = activity(id = "a-pending")

        val bucket = partition(listOf(bookable, pending))

        assertThat(bucket.bookable.map { it.id }).containsExactly("a-bookable")
        assertThat(bucket.pending.map { it.id }).containsExactly("a-pending")
        assertThat(bucket.bookable.map { it.id }).doesNotContain("a-pending")
        assertThat(bucket.pending.map { it.id }).doesNotContain("a-bookable")
        assertThat(bucket.all.map { it.id }).containsExactly("a-bookable", "a-pending")
    }

    @Test
    fun bookable_sortedByCutoffOpenPickup() {
        // e) 可订中照旧按截单 → 开订 → 取餐时刻升序。
        val later = activity(
            id = "a-later",
            cutoffAt = now + 5 * 3_600_000L,
            openAt = now - 3_600_000L,
        )
        val sooner = activity(
            id = "a-sooner",
            cutoffAt = now + 3_600_000L,
            openAt = now - 3_600_000L,
        )
        val pending = activity(id = "a-pending")

        val bucket = partition(listOf(later, sooner, pending))

        assertThat(bucket.bookable.map { it.id }).containsExactly("a-sooner", "a-later").inOrder()
        assertThat(bucket.pending.map { it.id }).containsExactly("a-pending")
    }
}
