package com.campuseats.reminder

import com.campuseats.storage.GroupBuyActivity
import com.campuseats.storage.GroupBuyDisposition
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import java.time.ZoneId

class GroupBuyReminderPlannerTest {

    private val zone: ZoneId = ZoneId.of("Asia/Shanghai")

    private fun activity(
        id: String,
        openAt: Long? = null,
        cutoffAt: Long? = null,
        cutoffIsEstimated: Boolean = false,
        disposition: GroupBuyDisposition = GroupBuyDisposition.PENDING,
        isClosed: Boolean = false,
        openLeadOverride: Int? = null,
        cutoffLeadOverride: Int? = null,
    ) = GroupBuyActivity(
        id = id,
        merchantId = "m-1",
        channelEntryId = null,
        openAtEpochMillis = openAt,
        cutoffAtEpochMillis = cutoffAt,
        cutoffIsEstimated = cutoffIsEstimated,
        pickupAtEpochMillis = null,
        summary = "测试团",
        isClosed = isClosed,
        disposition = disposition,
        manuallyEdited = true,
        openLeadMinutesOverride = openLeadOverride,
        cutoffLeadMinutesOverride = cutoffLeadOverride,
        calendarEventId = null,
        createdAtEpochMillis = 0,
        updatedAtEpochMillis = 0,
    )

    @Test
    fun alarmGraceNeverRevivesWatchedSessionAtCutoff() {
        val watched = activity("watched", cutoffAt = 100_000L, disposition = GroupBuyDisposition.WATCHING)
        assertThat(GroupBuyReminderPlanner.triggers(watched, 0, 100_000L, pastGraceMillis = 1_000L)).isEmpty()
    }

    @Test
    fun bucketKey_floorsToFiveMinuteWindow() {
        // 基准本身对齐到 5 分钟桶起点。
        val base = 1_760_000_100_000L
        assertThat(GroupBuyReminderPlanner.bucketKey(base)).isEqualTo(base)
        assertThat(GroupBuyReminderPlanner.bucketKey(base + 299_999L)).isEqualTo(base)
        assertThat(GroupBuyReminderPlanner.bucketKey(base + 300_000L)).isEqualTo(base + 300_000L)
    }

    @Test
    fun leadMinutes_fallbackToDefaultUnlessOverridden() {
        val a = activity("a", openLeadOverride = 5, cutoffLeadOverride = 15)
        assertThat(GroupBuyReminderPlanner.openLeadMinutes(a, 10)).isEqualTo(5)
        assertThat(GroupBuyReminderPlanner.cutoffLeadMinutes(a, 10)).isEqualTo(15)

        val b = activity("b")
        assertThat(GroupBuyReminderPlanner.openLeadMinutes(b, 10)).isEqualTo(10)
        assertThat(GroupBuyReminderPlanner.cutoffLeadMinutes(b, 10)).isEqualTo(10)
    }

    @Test
    fun triggers_computeOpenAndCutoffMomentsAndDropPast() {
        val now = 1_760_000_000_000L
        val openAt = now + 60 * 60_000L
        val cutoffAt = now + 90 * 60_000L
        val a = activity("a", openAt = openAt, cutoffAt = cutoffAt)

        val triggers = GroupBuyReminderPlanner.triggers(a, 10, now)

        assertThat(triggers).hasSize(2)
        val open = triggers.single { it.slot == GroupBuyReminderSlot.OPEN }
        val cutoff = triggers.single { it.slot == GroupBuyReminderSlot.CUTOFF }
        assertThat(open.triggerAtEpochMillis).isEqualTo(openAt - 10 * 60_000L)
        assertThat(cutoff.triggerAtEpochMillis).isEqualTo(cutoffAt - 10 * 60_000L)

        // 触发时刻已过则不再排。
        val past = activity("past", openAt = now - 60_000L, cutoffAt = now - 30_000L)
        assertThat(GroupBuyReminderPlanner.triggers(past, 10, now)).isEmpty()
    }

    @Test
    fun triggers_keepJustPassedMomentsWithinGraceWindow() {
        val now = 1_760_000_000_000L
        // 闹钟到点：triggerAt = now - 5 秒（截单 10 分钟后到点），仍在宽限窗口内。
        val justFired = activity("just", openAt = null, cutoffAt = now - 5_000L + 10 * 60_000L)

        assertThat(GroupBuyReminderPlanner.triggers(justFired, 10, now)).isEmpty()
        val withGrace = GroupBuyReminderPlanner.triggers(
            justFired,
            10,
            now,
            pastGraceMillis = GroupBuyReminderPlanner.SUMMARY_BUCKET_MILLIS,
        )
        assertThat(withGrace).hasSize(1)
        assertThat(withGrace.single().slot).isEqualTo(GroupBuyReminderSlot.CUTOFF)
    }

    @Test
    fun qualifiesForCalendarSync_requiresWatchingAndExplicitTime() {
        assertThat(
            GroupBuyReminderPlanner.qualifiesForCalendarSync(
                activity("w", openAt = 1, disposition = GroupBuyDisposition.WATCHING)
            )
        ).isTrue()
        assertThat(
            GroupBuyReminderPlanner.qualifiesForCalendarSync(
                activity("p", openAt = 1, disposition = GroupBuyDisposition.PENDING)
            )
        ).isFalse()
        assertThat(
            GroupBuyReminderPlanner.qualifiesForCalendarSync(
                activity("e", cutoffAt = 1, cutoffIsEstimated = true,
                    disposition = GroupBuyDisposition.WATCHING)
            )
        ).isFalse()
        assertThat(
            GroupBuyReminderPlanner.qualifiesForCalendarSync(
                activity("n", disposition = GroupBuyDisposition.WATCHING)
            )
        ).isFalse()
    }
}
