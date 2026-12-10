package com.campuseats.reminder

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.campuseats.storage.ChannelEntryDraft
import com.campuseats.storage.ChannelPlatform
import com.campuseats.storage.GroupBuyActivityDraft
import com.campuseats.storage.GroupBuyDisposition
import com.campuseats.storage.MerchantDraft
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
import kotlinx.coroutines.flow.first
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
class GroupBuyPreviewReminderTest {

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

    private suspend fun merchant() {
        merchants.createMerchant(
            MerchantDraft(
                name = "线上吐司",
                supplyMode = SupplyMode.ONLINE_BAKERY,
                stance = MerchantStance.TO_EXPLORE,
                channels = listOf(
                    ChannelEntryDraft(
                        platform = ChannelPlatform.WECHAT_GROUP,
                        label = "群接龙",
                        rawTarget = "campus-eats://group/toast",
                        isPreferred = true,
                    ),
                ),
            ),
        )
    }

    private fun at(hour: Int, minute: Int, dayOffset: Long = 0): Long =
        LocalDate.of(2025, 10, 9).plusDays(dayOffset).atTime(hour, minute)
            .atZone(zone).toInstant().toEpochMilli()

    @Test
    fun previewStillUpcoming_triggerDismissesWithoutNotifying() = runTest {
        merchant()
        val merchantId = merchants.observeMerchants().first().first().merchant.id
        val openAt = at(11, 30)
        val preview = activities.upsert(
            GroupBuyActivityDraft(
                merchantId = merchantId,
                openAtEpochMillis = openAt,
                summary = "明天贝果预告",
                disposition = GroupBuyDisposition.PENDING,
            ),
        )
        activities.setFollowed(preview.id, followed = true)
        scheduler.rescheduleAll()

        val alarmId = GroupBuyReminderPlanner.alarmId(preview.id, GroupBuyReminderSlot.OPEN)
        val result = trigger.onAlarm(alarmId)

        assertThat(result).isEqualTo(GroupBuyReminderTrigger.Result.Dismissed)
        assertThat(reminderPort.notified).isEmpty()
    }

    @Test
    fun previewBecomesBookableAtSchedule_keepsIdentityFollowChannelAndSchedulesReminder() = runTest {
        merchant()
        val merchantId = merchants.observeMerchants().first().first().merchant.id
        val openAt = at(11, 30)
        val cutoffAt = openAt + 30 * 60_000L
        val preview = activities.upsert(
            GroupBuyActivityDraft(
                merchantId = merchantId,
                channelEntryId = "ch-1",
                openAtEpochMillis = openAt,
                cutoffAtEpochMillis = cutoffAt,
                summary = "明天贝果预告",
                disposition = GroupBuyDisposition.PENDING,
            ),
        )
        activities.setFollowed(preview.id, followed = true)

        // 到点：时钟推到开订时刻之后，全量重排先转正再排提醒。
        clock.setMillis(openAt + 1_000L)
        scheduler.rescheduleAll()

        val after = activities.observeActivities().first().first()
        assertThat(after.id).isEqualTo(preview.id)
        assertThat(after.followed).isTrue()
        assertThat(after.channelEntryId).isEqualTo("ch-1")
        assertThat(after.bookingState).isEqualTo(com.campuseats.storage.BookingState.ACCEPTING)

        // 转正后截单提醒已按排期调度；到点触发不再被预告门控拦截。
        val cutoffAlarm = reminderPort.scheduledFor(after.id).single {
            it.message.activityIds.contains(after.id) &&
                GroupBuyReminderPlanner.alarmId(after.id, GroupBuyReminderSlot.CUTOFF) == it.message.id
        }
        assertThat(cutoffAlarm.triggerAtEpochMillis).isEqualTo(cutoffAt - 10 * 60_000L)

        val result = trigger.onAlarm(
            GroupBuyReminderPlanner.alarmId(after.id, GroupBuyReminderSlot.CUTOFF)
        )
        assertThat(result).isInstanceOf(GroupBuyReminderTrigger.Result.Notified::class.java)
        assertThat(reminderPort.notified).hasSize(1)
        assertThat(reminderPort.notified.first().activityIds).containsExactly(after.id)
    }
}
