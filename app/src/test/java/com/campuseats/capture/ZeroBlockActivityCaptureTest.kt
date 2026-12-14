package com.campuseats.capture

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.campuseats.parser.WatchSourceType
import com.campuseats.storage.CaptureLeadRepository
import com.campuseats.storage.ChannelEntryDraft
import com.campuseats.storage.GroupBuyActivityDraft
import com.campuseats.storage.GroupBuyRepository
import com.campuseats.storage.MerchantDraft
import com.campuseats.storage.MerchantProfile
import com.campuseats.storage.MerchantRepository
import com.campuseats.storage.MerchantStance
import com.campuseats.storage.SupplyMode
import com.campuseats.storage.TimeSource
import com.campuseats.storage.WatchSourceRepository
import com.campuseats.storage.db.CampusEatsDatabase
import com.campuseats.testutil.FakeClock
import com.campuseats.testutil.FakeL2ParserClient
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
import java.time.Instant
import java.time.ZoneId

/**
 * 零阻塞落活动与去重规则升级：已绑定发团来源命中触发且非噪声后，纯本地 / 降级路径
 * 不再因缺日期 / 餐段 / 多槽位而退回捕获线索；线上团购按「进行中活动」跨天合并；
 * 未绑定来源只落线索，且该路径零 AI 外发。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ZeroBlockActivityCaptureTest {

    private lateinit var database: CampusEatsDatabase
    private lateinit var clock: FakeClock
    private lateinit var merchants: MerchantRepository
    private lateinit var groupBuys: GroupBuyRepository
    private lateinit var leads: CaptureLeadRepository
    private lateinit var watchSources: WatchSourceRepository
    private lateinit var service: GroupBuyCaptureService

    private val zone: ZoneId = ZoneId.of("Asia/Shanghai")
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
        leads = CaptureLeadRepository(database, clock, groupBuys)
        watchSources = WatchSourceRepository(database, clock)
        service = GroupBuyCaptureService(
            ocrEngine = FakeOcrEngine(),
            merchants = merchants,
            leadRepository = leads,
            groupBuyRepository = groupBuys,
            clock = clock,
            watchSources = watchSources,
        )
    }

    @After
    fun tearDown() {
        database.close()
    }

    private suspend fun merchant(
        name: String,
        supplyMode: SupplyMode = SupplyMode.CAMPUS_GROUP_MEAL,
    ): MerchantProfile = merchants.createMerchant(
        MerchantDraft(
            name = name,
            supplyMode = supplyMode,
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

    private suspend fun bindGroup(merchantId: String, name: String) =
        watchSources.save(merchantId, name, WatchSourceType.GROUP_CHAT)

    private suspend fun bindDm(merchantId: String, name: String) =
        watchSources.save(merchantId, name, WatchSourceType.MERCHANT_DM)

    // AC1：没有任何日期 / 餐段的团餐通知仍直接落成活动，捕获线索不新增条目。
    @Test
    fun campusMealWithoutDateOrSlot_stillPromotes_andAddsNoLead() = runTest {
        val target = merchant("二饭团")
        bindGroup(target.merchant.id, "二饭团群")

        val outcome = service.ingestNotification(
            groupKey = "二饭团群",
            messageId = "m1",
            text = "二饭团：开团啦，菜单看群通知",
            epochMillis = now,
        )

        assertThat(outcome).isInstanceOf(GroupBuyCaptureOutcome.AutoPromoted::class.java)
        assertThat(groupBuys.observeActivities().first()).hasSize(1)
        assertThat(leads.observePendingLeads().first()).isEmpty()
    }

    // AC2：同时带开团与截单两个时间槽位的通知不再被挡回线索。
    @Test
    fun boundOpenAndCutoffTwoSlots_notFellBackToLead() = runTest {
        val target = merchant("二饭团")
        bindGroup(target.merchant.id, "二饭团群")

        val outcome = service.ingestNotification(
            groupKey = "二饭团群",
            messageId = "m1",
            text = "二饭团：今天 11:10 开团接龙，12:00 截止",
            epochMillis = now,
        )

        assertThat(outcome).isInstanceOf(GroupBuyCaptureOutcome.AutoPromoted::class.java)
        val activity = groupBuys.observeActivities().first().single()
        assertThat(activity.openAtEpochMillis).isNotNull()
        assertThat(activity.cutoffAtEpochMillis).isNotNull()
        assertThat(leads.observePendingLeads().first()).isEmpty()
    }

    // AC3：同一场次的重复通知只合并摘要、不新建第二条活动。
    @Test
    fun sameSessionRepeat_mergesSummary_noSecondActivity() = runTest {
        val target = merchant("二饭团")
        bindGroup(target.merchant.id, "二饭团群")

        service.ingestNotification(
            groupKey = "二饭团群", messageId = "m1",
            text = "二饭团：今天午餐 11:10-11:50 取餐 开团", epochMillis = now,
        )
        val first = groupBuys.observeActivities().first().single()

        clock.advanceByMillis(60_000L)
        val second = service.ingestNotification(
            groupKey = "二饭团群", messageId = "m2",
            text = "二饭团：开团 追加栗子泥奶酪球", epochMillis = now,
        )

        assertThat(second).isInstanceOf(GroupBuyCaptureOutcome.AutoPromoted::class.java)
        val activities = groupBuys.observeActivities().first()
        assertThat(activities).hasSize(1)
        assertThat(activities.single().id).isEqualTo(first.id)
        assertThat(leads.observePendingLeads().first()).isEmpty()
    }

    // AC4：跨天续报的线上团购并入已有进行中活动，不重复建单。
    @Test
    fun onlineGroupBuy_crossDayContinuation_mergesIntoInProgressActivity() = runTest {
        val target = merchant("线上吐司", SupplyMode.ONLINE_BAKERY)
        bindDm(target.merchant.id, "线上吐司客服")

        service.ingestNotification(
            groupKey = "线上吐司客服", messageId = "m1",
            text = "线上吐司：开团 限量贝果", epochMillis = now,
        )
        val first = groupBuys.observeActivities().first().single()

        // 跨天续报 / 补货：活动仍在进行中（未关闭、未过截单），并入同一场。
        clock.advanceByMillis(26 * 3_600_000L)
        val second = service.ingestNotification(
            groupKey = "线上吐司客服", messageId = "m2",
            text = "线上吐司：接龙 补货 追加奶油卷", epochMillis = now,
        )

        assertThat(second).isInstanceOf(GroupBuyCaptureOutcome.AutoPromoted::class.java)
        val activities = groupBuys.observeActivities().first()
        assertThat(activities).hasSize(1)
        assertThat(activities.single().id).isEqualTo(first.id)
        assertThat(leads.observePendingLeads().first()).isEmpty()
    }

    // AC5a：新建且无明确时刻时沿用同餐段历史时刻，并标「参考上次」。
    @Test
    fun noExplicitTime_reusesSameMealSlotHistory_markedReference() = runTest {
        val target = merchant("校园小馆")
        bindGroup(target.merchant.id, "校园小馆团购群")
        val yesterday = Instant.ofEpochMilli(now).atZone(zone).toLocalDate().minusDays(1)
        groupBuys.upsert(
            GroupBuyActivityDraft(
                merchantId = target.merchant.id,
                openAtEpochMillis = yesterday.atTime(11, 0).atZone(zone).toInstant().toEpochMilli(),
                cutoffAtEpochMillis = yesterday.atTime(11, 30).atZone(zone).toInstant().toEpochMilli(),
                pickupAtEpochMillis = yesterday.atTime(12, 0).atZone(zone).toInstant().toEpochMilli(),
                summary = "昨天的午团",
            ),
        )

        clock.setMillis(
            Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
                .atTime(10, 0).atZone(zone).toInstant().toEpochMilli(),
        )
        service.ingestNotification(
            groupKey = "校园小馆团购群", messageId = "m1",
            text = "校园小馆：开团 今天继续团", epochMillis = now,
        )

        val activity = groupBuys.observeActivities().first()
            .single { it.summary != "昨天的午团" }
        val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
        // #259：收到已开团通知且原文无未来开订时刻时，openAt 取通知到达当下（10:00），仅沿用历史截单与取餐时刻。
        assertThat(activity.openAtEpochMillis)
            .isEqualTo(today.atTime(10, 0).atZone(zone).toInstant().toEpochMilli())
        assertThat(activity.cutoffAtEpochMillis)
            .isEqualTo(today.atTime(11, 30).atZone(zone).toInstant().toEpochMilli())
        assertThat(activity.pickupAtEpochMillis)
            .isEqualTo(today.atTime(12, 0).atZone(zone).toInstant().toEpochMilli())
        assertThat(activity.timeSource).isEqualTo(TimeSource.HISTORY)
        assertThat(activity.summary).contains("参考上次")
    }

    // AC5b：无同餐段历史时按当前时刻开团，截单 / 取餐留空，不标参考上次。
    @Test
    fun noHistory_leavesCutoffAndPickupBlank() = runTest {
        val target = merchant("校园小馆")
        bindGroup(target.merchant.id, "校园小馆团购群")
        // 只有午场历史；当前为晚场，不跨餐段套用。
        val yesterday = Instant.ofEpochMilli(now).atZone(zone).toLocalDate().minusDays(1)
        groupBuys.upsert(
            GroupBuyActivityDraft(
                merchantId = target.merchant.id,
                openAtEpochMillis = yesterday.atTime(11, 0).atZone(zone).toInstant().toEpochMilli(),
                cutoffAtEpochMillis = yesterday.atTime(11, 30).atZone(zone).toInstant().toEpochMilli(),
                pickupAtEpochMillis = yesterday.atTime(12, 0).atZone(zone).toInstant().toEpochMilli(),
                summary = "昨天的午团",
            ),
        )

        clock.setMillis(
            Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
                .atTime(14, 30).atZone(zone).toInstant().toEpochMilli(),
        )
        val outcome = service.ingestNotification(
            groupKey = "校园小馆团购群", messageId = "m1",
            text = "校园小馆：开团 今晚继续团", epochMillis = now,
        )

        assertThat(outcome).isInstanceOf(GroupBuyCaptureOutcome.AutoPromoted::class.java)
        val activity = groupBuys.observeActivities().first()
            .single { it.summary != "昨天的午团" }
        assertThat(activity.openAtEpochMillis).isEqualTo(now)
        assertThat(activity.cutoffAtEpochMillis).isNull()
        assertThat(activity.pickupAtEpochMillis).isNull()
        assertThat(activity.summary).doesNotContain("参考上次")
    }

    // AC6：未绑定来源的通知只落线索，且该路径零外发（不调用 L2 / AI 客户端）。
    @Test
    fun unboundNotification_leavesLeadAndNeverCallsAi() = runTest {
        merchant("甜品商家A")
        val l2 = FakeL2ParserClient(Result.success("不应被调用"))
        val subject = GroupBuyCaptureService(
            ocrEngine = FakeOcrEngine(),
            merchants = merchants,
            leadRepository = leads,
            groupBuyRepository = groupBuys,
            clock = clock,
            watchSources = watchSources,
            l2Client = l2,
        )

        val outcome = subject.ingestNotification(
            groupKey = "宿舍群", messageId = "m1",
            text = "甜品商家A：明天 12:00 开团", epochMillis = now,
        )

        assertThat(outcome).isInstanceOf(GroupBuyCaptureOutcome.LeadCreated::class.java)
        assertThat(groupBuys.observeActivities().first()).isEmpty()
        assertThat(leads.observePendingLeads().first()).hasSize(1)
        assertThat(l2.callCount).isEqualTo(0)
    }
}
