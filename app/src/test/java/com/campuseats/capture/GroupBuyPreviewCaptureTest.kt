package com.campuseats.capture

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.campuseats.storage.CaptureLeadRepository
import com.campuseats.storage.ChannelEntryDraft
import com.campuseats.storage.GroupBuyActivityDraft
import com.campuseats.storage.GroupBuyRepository
import com.campuseats.storage.GroupBuyDisposition
import com.campuseats.storage.MerchantDraft
import com.campuseats.storage.MerchantProfile
import com.campuseats.storage.MerchantRepository
import com.campuseats.storage.MerchantStance
import com.campuseats.storage.SupplyMode
import com.campuseats.storage.WatchSourceRepository
import com.campuseats.storage.db.CampusEatsDatabase
import com.campuseats.testutil.FakeClock
import com.campuseats.testutil.FakeOcrEngine
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class GroupBuyPreviewCaptureTest {

    private lateinit var database: CampusEatsDatabase
    private lateinit var clock: FakeClock
    private lateinit var merchants: MerchantRepository
    private lateinit var groupBuys: GroupBuyRepository
    private lateinit var leadRepository: CaptureLeadRepository
    private lateinit var service: GroupBuyCaptureService

    private val now: Long get() = clock.nowEpochMillis()

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        database = Room.inMemoryDatabaseBuilder(context, CampusEatsDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        clock = FakeClock(1_760_000_000_000L) // 2025-10-09 周四 14:13 CST
        merchants = MerchantRepository(database, clock)
        groupBuys = GroupBuyRepository(database, clock)
        leadRepository = CaptureLeadRepository(database, clock, groupBuys)
        service = GroupBuyCaptureService(
            ocrEngine = FakeOcrEngine(),
            merchants = merchants,
            leadRepository = leadRepository,
            groupBuyRepository = groupBuys,
            clock = clock,
        )
    }

    @After
    fun tearDown() {
        database.close()
    }

    private suspend fun createOnlineMerchant(name: String): MerchantProfile =
        merchants.createMerchant(
            MerchantDraft(
                name = name,
                supplyMode = SupplyMode.ONLINE_BAKERY,
                stance = MerchantStance.TO_EXPLORE,
                channels = listOf(
                    ChannelEntryDraft(
                        platform = com.campuseats.storage.ChannelPlatform.WECHAT_GROUP,
                        label = "群接龙",
                        rawTarget = "campus-eats://group/$name",
                        isPreferred = true,
                    ),
                ),
            ),
        )

    @Test
    fun confirmedPreview_createsUpcomingOnlineActivityWithTimeSummaryChannel() = runTest {
        val merchant = createOnlineMerchant("线上吐司")

        val outcome = service.ingestNotification(
            groupKey = "group-toast",
            messageId = "m1",
            text = "线上吐司：明天 11:30 预告上新，贝果 9.9 元选品清单",
            epochMillis = now,
        )

        assertThat(outcome).isInstanceOf(GroupBuyCaptureOutcome.AutoPromoted::class.java)
        val activities = groupBuys.observeActivities().first()
        assertThat(activities).hasSize(1)
        val activity = activities.first()
        assertThat(activity.activityMode).isEqualTo(com.campuseats.storage.GroupBuyActivityMode.ONLINE_GROUP_BUY)
        assertThat(activity.bookingState).isEqualTo(com.campuseats.storage.BookingState.UNKNOWN)
        assertThat(activity.openAtEpochMillis).isNotNull()
        assertThat(activity.openAtEpochMillis!!).isGreaterThan(now)
        assertThat(activity.summary.trim().isNotEmpty()).isTrue()
        assertThat(activity.channelEntryId).isEqualTo(merchant.preferredChannel?.id)
    }

    @Test
    fun weakSignalPreviewHint_staysLeadOrIgnored_noUpcomingActivity() = runTest {
        createOnlineMerchant("线上吐司")

        val outcome = service.ingestNotification(
            groupKey = "group-toast",
            messageId = "m2",
            text = "店里预告上新，贝果看起来不错",
            epochMillis = now,
        )

        // 弱信号线索不产生待开团活动。
        assertThat(groupBuys.observeActivities().first()).isEmpty()
        assertThat(outcome).isNotInstanceOf(GroupBuyCaptureOutcome.AutoPromoted::class.java)
    }
}
