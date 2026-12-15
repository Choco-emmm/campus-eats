package com.campuseats.reminder

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.campuseats.storage.ChannelEntryDraft
import com.campuseats.storage.ChannelPlatform
import com.campuseats.storage.GroupBuyActivity
import com.campuseats.storage.GroupBuyActivityDraft
import com.campuseats.storage.GroupBuyDisposition
import com.campuseats.storage.MerchantDraft
import com.campuseats.storage.MerchantProfile
import com.campuseats.storage.MerchantRepository
import com.campuseats.storage.MerchantStance
import com.campuseats.storage.GroupBuyRepository
import com.campuseats.storage.SupplyMode
import com.campuseats.storage.UserPreferencesRepository
import com.campuseats.storage.db.CampusEatsDatabase
import com.campuseats.testutil.FakeCalendarPort
import com.campuseats.testutil.FakeClock
import com.campuseats.testutil.FakeGroupBuyReminderPort
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate
import java.time.ZoneId

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class GroupBuyReminderSchedulerTest {

    private lateinit var database: CampusEatsDatabase
    private lateinit var clock: FakeClock
    private lateinit var merchants: MerchantRepository
    private lateinit var activities: GroupBuyRepository
    private lateinit var preferences: UserPreferencesRepository
    private lateinit var reminderPort: FakeGroupBuyReminderPort
    private lateinit var calendarPort: FakeCalendarPort
    private lateinit var scheduler: GroupBuyReminderScheduler
    private lateinit var trigger: GroupBuyReminderTrigger

    private val zone: ZoneId = ZoneId.of("Asia/Shanghai")

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        database = Room.inMemoryDatabaseBuilder(context, CampusEatsDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        // 2025-10-09 周四 10:00 CST
        clock = FakeClock(
            LocalDate.of(2025, 10, 9).atTime(10, 0).atZone(zone).toInstant().toEpochMilli(),
            zone,
        )
        merchants = MerchantRepository(database, clock)
        activities = GroupBuyRepository(database, clock)
        preferences = UserPreferencesRepository.create(context)
        reminderPort = FakeGroupBuyReminderPort()
        calendarPort = FakeCalendarPort()
        scheduler = GroupBuyReminderScheduler(activities, reminderPort, calendarPort, preferences, clock)
        trigger = GroupBuyReminderTrigger(activities, reminderPort, preferences, clock)
    }

    @After
    fun tearDown() {
        database.close()
    }

    private fun at(hour: Int, minute: Int, dayOffset: Long = 0): Long =
        LocalDate.of(2025, 10, 9).plusDays(dayOffset).atTime(hour, minute)
            .atZone(zone).toInstant().toEpochMilli()

    private suspend fun merchant(name: String): MerchantProfile =
        merchants.createMerchant(
            MerchantDraft(
                name = name,
                supplyMode = SupplyMode.CAMPUS_GROUP_MEAL,
                stance = MerchantStance.TO_EXPLORE,
                channels = listOf(
                    ChannelEntryDraft(
                        platform = ChannelPlatform.WECHAT_GROUP,
                        label = "群接龙",
                        rawTarget = "campus-eats://group/$name",
                        isPreferred = true,
                    )
                ),
            )
        )

    private suspend fun activity(
        merchantId: String,
        openAt: Long?,
        cutoffAt: Long? = null,
        cutoffIsEstimated: Boolean = false,
        disposition: GroupBuyDisposition = GroupBuyDisposition.PENDING,
        isClosed: Boolean = false,
        openLeadOverride: Int? = null,
        cutoffLeadOverride: Int? = null,
        summary: String = "双拼 13.8 元",
    ): GroupBuyActivity = activities.upsert(
        GroupBuyActivityDraft(
            merchantId = merchantId,
            openAtEpochMillis = openAt,
            cutoffAtEpochMillis = cutoffAt,
            cutoffIsEstimated = cutoffIsEstimated,
            summary = summary,
            isClosed = isClosed,
            disposition = disposition,
            openLeadMinutesOverride = openLeadOverride,
            cutoffLeadMinutesOverride = cutoffLeadOverride,
        )
    )

    @Test
    fun calendarToggleReportsFailedWriteAndCanRetry() = runTest {
        val target = activity(merchant("团餐").merchant.id, openAt = at(12, 0), cutoffAt = at(12, 30),
            disposition = GroupBuyDisposition.WATCHING)
        calendarPort.failWrites = true
        assertThat(scheduler.onCalendarSyncToggled(true)).isFalse()
        assertThat(activities.getActivity(target.id)!!.calendarEventId).isNull()
        calendarPort.failWrites = false
        assertThat(scheduler.onCalendarSyncToggled(true)).isTrue()
        assertThat(activities.getActivity(target.id)!!.calendarEventId).isNotNull()
    }

    @Test
    fun schedule_respectsActivityOverrideAndGlobalDefaultLeadMinutes() = runTest {
        val m = merchant("甜品商家A")
        // 单活动覆写：开团前 5 分钟；截单前跟随全局默认 10 分钟。
        val overridden = activity(
            merchantId = m.merchant.id,
            openAt = at(11, 0),
            cutoffAt = at(11, 30),
            openLeadOverride = 5,
        )
        val defaulted = activity(
            merchantId = m.merchant.id,
            openAt = at(12, 0),
            cutoffAt = at(12, 30),
        )

        scheduler.rescheduleAll()

        val openAlarm = reminderPort.scheduledFor(overridden.id).single {
            it.message.payload[GroupBuyReminderPlanner.PAYLOAD_SLOT] == GroupBuyReminderSlot.OPEN.name
        }
        assertThat(openAlarm.triggerAtEpochMillis).isEqualTo(at(10, 55))
        val cutoffAlarm = reminderPort.scheduledFor(overridden.id).single {
            it.message.payload[GroupBuyReminderPlanner.PAYLOAD_SLOT] == GroupBuyReminderSlot.CUTOFF.name
        }
        assertThat(cutoffAlarm.triggerAtEpochMillis).isEqualTo(at(11, 20))

        val defaultOpen = reminderPort.scheduledFor(defaulted.id).single {
            it.message.payload[GroupBuyReminderPlanner.PAYLOAD_SLOT] == GroupBuyReminderSlot.OPEN.name
        }
        assertThat(defaultOpen.triggerAtEpochMillis).isEqualTo(at(11, 50))
        val defaultCutoff = reminderPort.scheduledFor(defaulted.id).single {
            it.message.payload[GroupBuyReminderPlanner.PAYLOAD_SLOT] == GroupBuyReminderSlot.CUTOFF.name
        }
        assertThat(defaultCutoff.triggerAtEpochMillis).isEqualTo(at(12, 20))
    }

    @Test
    fun schedule_skipsPastOpenTriggerAndKeepsEstimatedCutoffAlarm() = runTest {
        val m = merchant("甜品商家A")
        // 开团时刻已过；推算截单时刻已落库，截单提醒照常排。
        val estimated = activity(
            merchantId = m.merchant.id,
            openAt = at(9, 0),
            cutoffAt = at(11, 0),
            cutoffIsEstimated = true,
        )
        val noCutoff = activity(merchantId = m.merchant.id, openAt = at(12, 0))

        scheduler.rescheduleAll()

        val estimatedAlarms = reminderPort.scheduledFor(estimated.id)
        assertThat(estimatedAlarms).hasSize(1)
        assertThat(estimatedAlarms.single().message.payload[GroupBuyReminderPlanner.PAYLOAD_SLOT])
            .isEqualTo(GroupBuyReminderSlot.CUTOFF.name)
        assertThat(estimatedAlarms.single().triggerAtEpochMillis).isEqualTo(at(10, 50))

        val noCutoffAlarms = reminderPort.scheduledFor(noCutoff.id)
        assertThat(noCutoffAlarms).hasSize(1)
        assertThat(noCutoffAlarms.single().message.payload[GroupBuyReminderPlanner.PAYLOAD_SLOT])
            .isEqualTo(GroupBuyReminderSlot.OPEN.name)
    }

    @Test
    fun rescheduleAll_skipsJoinedSkippedAndClosedActivities() = runTest {
        val m = merchant("甜品商家A")
        val joined = activity(m.merchant.id, openAt = at(12, 0), cutoffAt = at(12, 30),
            disposition = GroupBuyDisposition.JOINED)
        val skipped = activity(m.merchant.id, openAt = at(12, 0), cutoffAt = at(12, 30),
            disposition = GroupBuyDisposition.SKIPPED)
        val closed = activity(m.merchant.id, openAt = at(12, 0), cutoffAt = at(12, 30), isClosed = true)
        val watching = activity(m.merchant.id, openAt = at(12, 0), cutoffAt = at(12, 30),
            disposition = GroupBuyDisposition.WATCHING)

        scheduler.rescheduleAll()

        assertThat(reminderPort.cancelAllCount).isEqualTo(1)
        assertThat(reminderPort.scheduledFor(joined.id)).isEmpty()
        assertThat(reminderPort.scheduledFor(skipped.id)).isEmpty()
        assertThat(reminderPort.scheduledFor(closed.id)).isEmpty()
        assertThat(reminderPort.scheduledFor(watching.id)).hasSize(2)
    }

    @Test
    fun dismissedActivity_cancelsAlarmsAndDeletesCalendarEvent() = runTest {
        preferences.setCalendarSyncEnabled(true)
        val m = merchant("甜品商家A")
        val target = activity(
            m.merchant.id,
            openAt = at(12, 0),
            cutoffAt = at(12, 30),
            disposition = GroupBuyDisposition.WATCHING,
        )
        scheduler.rescheduleAll()
        val eventId = activities.getActivity(target.id)!!.calendarEventId
        assertThat(eventId).isNotNull()

        activities.setDisposition(target.id, GroupBuyDisposition.JOINED)
        scheduler.onActivityDismissed(target.id)

        assertThat(reminderPort.cancelled)
            .contains(GroupBuyReminderPlanner.alarmId(target.id, GroupBuyReminderSlot.OPEN))
        assertThat(reminderPort.cancelled)
            .contains(GroupBuyReminderPlanner.alarmId(target.id, GroupBuyReminderSlot.CUTOFF))
        assertThat(calendarPort.deleted).contains(eventId)
        assertThat(activities.getActivity(target.id)!!.calendarEventId).isNull()
    }

    @Test
    fun calendarSync_disabled_writesNoEvents() = runTest {
        val m = merchant("甜品商家A")
        activity(m.merchant.id, openAt = at(12, 0), cutoffAt = at(12, 30),
            disposition = GroupBuyDisposition.WATCHING)

        scheduler.rescheduleAll()

        assertThat(calendarPort.written).isEmpty()
    }

    @Test
    fun calendarSync_enabled_writesOnlyWatchingWithExplicitTimeAndNoReminder() = runTest {
        preferences.setCalendarSyncEnabled(true)
        val m = merchant("甜品商家A")
        val watching = activity(
            m.merchant.id, openAt = at(12, 0), cutoffAt = at(12, 30),
            disposition = GroupBuyDisposition.WATCHING,
        )
        val pending = activity(
            m.merchant.id, openAt = at(12, 0), cutoffAt = at(12, 30),
            disposition = GroupBuyDisposition.PENDING,
        )
        val estimatedOnly = activity(
            m.merchant.id, openAt = null, cutoffAt = at(12, 30),
            cutoffIsEstimated = true, disposition = GroupBuyDisposition.WATCHING,
        )
        val joined = activity(
            m.merchant.id, openAt = at(12, 0), cutoffAt = at(12, 30),
            disposition = GroupBuyDisposition.JOINED,
        )

        scheduler.rescheduleAll()

        assertThat(calendarPort.written).hasSize(1)
        val written = calendarPort.written.single()
        assertThat(written.activityId).isEqualTo(watching.id)
        assertThat(written.noReminder).isTrue()
        assertThat(activities.getActivity(watching.id)!!.calendarEventId).isNotNull()
        assertThat(activities.getActivity(pending.id)!!.calendarEventId).isNull()
        assertThat(activities.getActivity(estimatedOnly.id)!!.calendarEventId).isNull()
        assertThat(activities.getActivity(joined.id)!!.calendarEventId).isNull()
    }

    @Test
    fun calendarSync_toggleOff_deletesExistingEvents() = runTest {
        preferences.setCalendarSyncEnabled(true)
        val m = merchant("甜品商家A")
        val target = activity(
            m.merchant.id, openAt = at(12, 0), cutoffAt = at(12, 30),
            disposition = GroupBuyDisposition.WATCHING,
        )
        scheduler.rescheduleAll()
        val eventId = activities.getActivity(target.id)!!.calendarEventId!!

        scheduler.onCalendarSyncToggled(false)

        assertThat(calendarPort.deleted).contains(eventId)
        assertThat(activities.getActivity(target.id)!!.calendarEventId).isNull()
        assertThat(calendarPort.written).hasSize(1) // 仅开启时写入过一次
    }

    @Test
    fun trigger_mergesSameFiveMinuteBucketIntoOneSummaryOrderedByUrgency() = runTest {
        val m = merchant("甜品商家A")
        // 截单 12:00 与 12:03，提前 10 分钟 → 触发 11:50 / 11:53，落在同一 5 分钟桶（11:50 起）。
        val earlier = activity(m.merchant.id, openAt = null, cutoffAt = at(12, 0), summary = "A 套餐")
        val later = activity(m.merchant.id, openAt = null, cutoffAt = at(12, 3), summary = "B 套餐")
        val otherBucket = activity(m.merchant.id, openAt = null, cutoffAt = at(12, 20), summary = "C 套餐")
        scheduler.rescheduleAll()

        val result = trigger.onAlarm(
            GroupBuyReminderPlanner.alarmId(earlier.id, GroupBuyReminderSlot.CUTOFF)
        )

        assertThat(result).isInstanceOf(GroupBuyReminderTrigger.Result.Notified::class.java)
        val notified = result as GroupBuyReminderTrigger.Result.Notified
        assertThat(notified.activityIds).containsExactly(earlier.id, later.id).inOrder()
        assertThat(reminderPort.notified).hasSize(1)
        assertThat(reminderPort.notified.single().activityIds)
            .containsExactly(earlier.id, later.id).inOrder()
        assertThat(reminderPort.notified.single().body).contains("A 套餐")
        assertThat(reminderPort.notified.single().body).contains("B 套餐")
        assertThat(reminderPort.notified.single().activityIds).doesNotContain(otherBucket.id)
    }

    @Test
    fun trigger_firesEvenWhenAlarmArrivesJustAfterTriggerTime() = runTest {
        val m = merchant("甜品商家A")
        // 12:00 截单、提前 10 分钟 → 11:50 触发；系统闹钟常在 11:50 之后几百毫秒才送达。
        val target = activity(m.merchant.id, openAt = null, cutoffAt = at(12, 0), summary = "A 套餐")
        scheduler.rescheduleAll()
        clock.setMillis(at(11, 50) + 5_000)

        val result = trigger.onAlarm(
            GroupBuyReminderPlanner.alarmId(target.id, GroupBuyReminderSlot.CUTOFF)
        )

        assertThat(result).isInstanceOf(GroupBuyReminderTrigger.Result.Notified::class.java)
        assertThat(reminderPort.notified).hasSize(1)
        assertThat(reminderPort.notified.single().activityIds).containsExactly(target.id)
    }

    @Test
    fun trigger_dismissedActivityPostsNoSummary() = runTest {
        val m = merchant("甜品商家A")
        val target = activity(
            m.merchant.id, openAt = at(12, 0), cutoffAt = at(12, 30),
            disposition = GroupBuyDisposition.JOINED,
        )
        scheduler.rescheduleAll()

        val result = trigger.onAlarm(
            GroupBuyReminderPlanner.alarmId(target.id, GroupBuyReminderSlot.CUTOFF)
        )

        assertThat(result).isInstanceOf(GroupBuyReminderTrigger.Result.Dismissed::class.java)
        assertThat(reminderPort.notified).isEmpty()
    }
}
