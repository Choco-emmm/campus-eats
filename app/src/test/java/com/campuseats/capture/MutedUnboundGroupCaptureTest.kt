package com.campuseats.capture

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.campuseats.parser.TriggerMode
import com.campuseats.parser.WatchSourceType
import com.campuseats.storage.CaptureLeadRepository
import com.campuseats.storage.ChannelEntryDraft
import com.campuseats.storage.ChannelPlatform
import com.campuseats.storage.GroupBuyRepository
import com.campuseats.storage.MerchantDraft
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

/**
 * 已屏蔽未绑定群在捕获入口静默丢弃：不产生线索、不弹横幅；已绑定为发团来源的群不受影响。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class MutedUnboundGroupCaptureTest {

    private lateinit var database: CampusEatsDatabase
    private lateinit var clock: FakeClock
    private lateinit var merchants: MerchantRepository
    private lateinit var groupBuys: GroupBuyRepository
    private lateinit var leads: CaptureLeadRepository
    private lateinit var watchSources: WatchSourceRepository
    private lateinit var alerts: TestCaptureAlertPort

    private val now: Long get() = clock.nowEpochMillis()

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        database = Room.inMemoryDatabaseBuilder(context, CampusEatsDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        clock = FakeClock(1_760_000_000_000L)
        merchants = MerchantRepository(database, clock)
        groupBuys = GroupBuyRepository(database, clock)
        leads = CaptureLeadRepository(database, clock, groupBuys)
        watchSources = WatchSourceRepository(database, clock)
        alerts = TestCaptureAlertPort()
    }

    @After
    fun tearDown() {
        database.close()
    }

    private fun newService(muted: Set<String>): GroupBuyCaptureService =
        GroupBuyCaptureService(
            ocrEngine = FakeOcrEngine(),
            merchants = merchants,
            leadRepository = leads,
            groupBuyRepository = groupBuys,
            clock = clock,
            watchSources = watchSources,
            alerts = alerts,
            mutedUnboundGroupsProvider = { muted },
        )

    @Test
    fun mutedUnboundGroup_openMessage_isIgnoredWithoutLeadOrAlert() = runTest {
        val service = newService(setOf("夜宵拼团群"))

        val outcome = service.ingestNotification(
            groupKey = "夜宵拼团群",
            messageId = "m1",
            text = "栗子泥面包团：明天 12:00 开团下单",
            epochMillis = now,
        )

        assertThat(outcome).isEqualTo(GroupBuyCaptureOutcome.Ignored)
        assertThat(leads.observePendingLeads().first()).isEmpty()
        assertThat(groupBuys.observeActivities().first()).isEmpty()
        assertThat(alerts.shown).isEmpty()
    }

    @Test
    fun mutedGroupComparison_isNormalizedAgainstWhitespaceAndCase() = runTest {
        val service = newService(setOf("夜宵 拼团群"))

        val outcome = service.ingestNotification(
            groupKey = "夜宵拼团群",
            messageId = "m1",
            text = "栗子泥面包团：明天 12:00 开团下单",
            epochMillis = now,
        )

        assertThat(outcome).isEqualTo(GroupBuyCaptureOutcome.Ignored)
        assertThat(leads.observePendingLeads().first()).isEmpty()
    }

    @Test
    fun unmutedUnboundGroup_stillProducesSilentLead() = runTest {
        val service = newService(setOf("其他群"))

        val outcome = service.ingestNotification(
            groupKey = "未收录群",
            messageId = "m1",
            text = "栗子泥面包团：明天 12:00 开团",
            epochMillis = now,
        )

        assertThat(outcome).isInstanceOf(GroupBuyCaptureOutcome.LeadCreated::class.java)
        assertThat(leads.observePendingLeads().first()).hasSize(1)
    }

    @Test
    fun boundWatchSource_isUnaffectedByMutedList() = runTest {
        val target = merchants.createMerchant(
            MerchantDraft(
                name = "甜品商家A",
                supplyMode = SupplyMode.CAMPUS_GROUP_MEAL,
                stance = MerchantStance.TO_EXPLORE,
                channels = listOf(
                    ChannelEntryDraft(
                        platform = ChannelPlatform.WECHAT_GROUP,
                        label = "群接龙",
                        rawTarget = "campus-eats://group/甜品商家A",
                        isPreferred = true,
                    ),
                ),
            ),
        )
        watchSources.save(
            target.merchant.id, "甜品福利群", WatchSourceType.GROUP_CHAT,
            triggerMode = TriggerMode.ANY_NOTIFICATION,
        )
        val service = newService(setOf("甜品福利群"))

        val outcome = service.ingestNotification(
            groupKey = "甜品福利群",
            messageId = "m1",
            text = "@所有人 甜品商家A：明天 11:30 开团下单",
            epochMillis = now,
        )

        assertThat(outcome).isInstanceOf(GroupBuyCaptureOutcome.AutoPromoted::class.java)
        assertThat(groupBuys.observeActivities().first()).hasSize(1)
    }
}
