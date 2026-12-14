package com.campuseats.capture

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.campuseats.parser.WatchSourceType
import com.campuseats.storage.BookingState
import com.campuseats.storage.CaptureLeadRepository
import com.campuseats.storage.ChannelEntryDraft
import com.campuseats.storage.ChannelPlatform
import com.campuseats.storage.GroupBuyRepository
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

/**
 * 开订通知判定：绑定群 @所有人 / 关注无 @ / 私聊 / 缺发言人 / 同场重复 / 场次含糊 /
 * 弱信号 / 未绑定群 / 绑定与别名分离。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class NotifyOpenOrderCaptureTest {

    private lateinit var database: CampusEatsDatabase
    private lateinit var clock: FakeClock
    private lateinit var merchants: MerchantRepository
    private lateinit var groupBuys: GroupBuyRepository
    private lateinit var leads: CaptureLeadRepository
    private lateinit var watchSources: WatchSourceRepository
    private lateinit var alerts: TestCaptureAlertPort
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
        leads = CaptureLeadRepository(database, clock, groupBuys)
        watchSources = WatchSourceRepository(database, clock)
        alerts = TestCaptureAlertPort()
        service = GroupBuyCaptureService(
            ocrEngine = FakeOcrEngine(),
            merchants = merchants,
            leadRepository = leads,
            groupBuyRepository = groupBuys,
            clock = clock,
            watchSources = watchSources,
            alerts = alerts,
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
                    platform = ChannelPlatform.WECHAT_GROUP,
                    label = "群接龙",
                    rawTarget = "campus-eats://group/$name",
                    isPreferred = true,
                )
            ),
        )
    )

    private suspend fun bindGroup(merchantId: String, name: String) {
        watchSources.save(merchantId, name, WatchSourceType.GROUP_CHAT)
    }

    private suspend fun bindDm(merchantId: String, name: String) {
        watchSources.save(merchantId, name, WatchSourceType.MERCHANT_DM)
    }

    @Test
    fun boundGroupAtAll_clearOpen_promotesWithReason() = runTest {
        val target = merchant("甜品商家A")
        bindGroup(target.merchant.id, "甜品福利群")

        val outcome = service.ingestNotification(
            groupKey = "甜品福利群",
            messageId = "m1",
            text = "@所有人 甜品商家A：明天 11:30 开团下单",
            epochMillis = now,
        )

        assertThat(outcome).isInstanceOf(GroupBuyCaptureOutcome.AutoPromoted::class.java)
        val promoted = outcome as GroupBuyCaptureOutcome.AutoPromoted
        assertThat(promoted.reason).isNotNull()
        assertThat(promoted.reason).isNotEmpty()
        assertThat(groupBuys.observeActivities().first()).hasSize(1)
        assertThat(alerts.shown).hasSize(1)
    }

    @Test
    fun followedGroupWithoutAt_clearOpenStillPromotes() = runTest {
        val target = merchant("甜品商家A")
        bindGroup(target.merchant.id, "甜品福利群")

        val outcome = service.ingestNotification(
            groupKey = "甜品福利群",
            messageId = "m1",
            text = "甜品商家A：明天 11:30 开团下单",
            epochMillis = now,
        )

        assertThat(outcome).isInstanceOf(GroupBuyCaptureOutcome.AutoPromoted::class.java)
        assertThat(alerts.shown).hasSize(1)
    }

    @Test
    fun boundMerchantDm_runsSamePipeline() = runTest {
        val target = merchant("甜品商家A")
        bindDm(target.merchant.id, "甜品商家A客服")

        val outcome = service.ingestNotification(
            groupKey = "甜品商家A客服",
            messageId = "m1",
            text = "甜品商家A：明天 12:00 开团下单",
            epochMillis = now,
        )

        assertThat(outcome).isInstanceOf(GroupBuyCaptureOutcome.AutoPromoted::class.java)
        assertThat(groupBuys.observeActivities().first()).hasSize(1)
    }

    @Test
    fun boundDm_serviceHandleOnly_openOrderAttributesToBoundMerchant_noAlias() = runTest {
        val target = merchant("甜品商家A")
        bindDm(target.merchant.id, "客服小王")

        // 正文只写客服名、不写店名：归属仍落到已绑定会话的商家；客服名不被写成别名。
        val outcome = service.ingestNotification(
            groupKey = "客服小王",
            messageId = "dm-handle-1",
            text = "客服小王：明天 12:00 开团下单",
            epochMillis = now,
        )

        assertThat(outcome).isInstanceOf(GroupBuyCaptureOutcome.AutoPromoted::class.java)
        assertThat(leads.observePendingLeads().first()).isEmpty()
        val activity = groupBuys.observeActivities().first().single()
        assertThat(activity.merchantId).isEqualTo(target.merchant.id)
        // 正文没有明确截单：截单 / 取餐字段留空，由 UI 兜底，不反推时间。
        assertThat(activity.cutoffAtEpochMillis).isNull()
        assertThat(activity.pickupAtEpochMillis).isNull()
        val stored = merchants.observeMerchant(target.merchant.id).first()
        assertThat(stored?.merchant?.aliases).isEmpty()
    }

    @Test
    fun boundDm_serviceHandleOnly_futureCutoffLandsPendingActivity_noAlias() = runTest {
        val target = merchant("甜品商家A")
        bindDm(target.merchant.id, "客服小王")

        // 未来截单预告：定位不到既有场次时，落待核实开团活动保留原文，不走停接关单、不落停接线索；
        // 绑定会话归属到已知商家，客服名不作为候选店名写入，也不自动落别名。
        val outcome = service.ingestNotification(
            groupKey = "客服小王",
            messageId = "dm-handle-2",
            text = "客服小王：明天 11:30 截单",
            epochMillis = now,
        )

        assertThat(outcome).isInstanceOf(GroupBuyCaptureOutcome.AutoPromoted::class.java)
        val activity = groupBuys.observeActivities().first().single()
        assertThat(activity.merchantId).isEqualTo(target.merchant.id)
        assertThat(activity.bookingState).isEqualTo(BookingState.UNKNOWN)
        assertThat(activity.cutoffAtEpochMillis).isNotNull()
        assertThat(leads.observePendingLeads().first()).isEmpty()
        val stored = merchants.observeMerchant(target.merchant.id).first()
        assertThat(stored?.merchant?.aliases).isEmpty()
    }

    @Test
    fun boundGroupMissingSpeaker_clearOpenStillReminds() = runTest {
        val target = merchant("甜品商家A")
        bindGroup(target.merchant.id, "甜品福利群")

        // 正文没有「商家名：」发言人前缀，仅靠绑定会话归属商家。
        val outcome = service.ingestNotification(
            groupKey = "甜品福利群",
            messageId = "m1",
            text = "@所有人 明天 11:30 开团，栗子泥奶酪球",
            epochMillis = now,
        )

        assertThat(outcome).isInstanceOf(GroupBuyCaptureOutcome.AutoPromoted::class.java)
        val activity = groupBuys.observeActivities().first().single()
        assertThat(activity.merchantId).isEqualTo(target.merchant.id)
        assertThat(alerts.shown).hasSize(1)
    }

    @Test
    fun sameSessionRepeatAndSupplement_reusesOneActivityAndDoesNotDuplicate() = runTest {
        val target = merchant("甜品商家A")
        bindGroup(target.merchant.id, "甜品福利群")

        val first = service.ingestNotification(
            groupKey = "甜品福利群", messageId = "m1",
            text = "甜品商家A：明天 11:30 开团下单", epochMillis = now,
        )
        val firstActivity = (first as GroupBuyCaptureOutcome.AutoPromoted).activities.single()
        clock.advanceByMillis(60_000L)
        val second = service.ingestNotification(
            groupKey = "甜品福利群", messageId = "m2",
            text = "甜品商家A：明天 11:30 追加栗子泥奶酪球", epochMillis = now,
        )

        assertThat(second).isInstanceOf(GroupBuyCaptureOutcome.AutoPromoted::class.java)
        val activities = groupBuys.observeActivities().first()
        assertThat(activities).hasSize(1)
        assertThat(activities.single().id).isEqualTo(firstActivity.id)
    }

    @Test
    fun unboundPreciseMatch_leavesSilentLeadWithoutAlert() = runTest {
        merchant("甜品商家A")

        val first = service.ingestNotification(
            groupKey = "宿舍群", messageId = "m1",
            text = "甜品商家A：开团啦，菜单看群通知", epochMillis = now,
        )

        assertThat(first).isInstanceOf(GroupBuyCaptureOutcome.LeadCreated::class.java)
        val lead1 = (first as GroupBuyCaptureOutcome.LeadCreated)
        // AC7：未绑定来源即使正文精确命中商家也静默留线索，不推送提醒；由核实流程确认归属后绑定来源。
        assertThat(lead1.silent).isTrue()
        assertThat(groupBuys.observeActivities().first()).isEmpty()
        assertThat(alerts.shown).isEmpty()

        clock.advanceByMillis(60_000L)
        val second = service.ingestNotification(
            groupKey = "宿舍群", messageId = "m2",
            text = "甜品商家A：开团啦，菜单看群通知", epochMillis = now,
        )

        assertThat(second).isInstanceOf(GroupBuyCaptureOutcome.LeadCreated::class.java)
        assertThat(leads.observePendingLeads().first()).hasSize(1)
        assertThat(alerts.shown).isEmpty()
    }

    @Test
    fun weakSignals_neverCreateActivityOrReminder() = runTest {
        merchant("甜品商家A")
        val weakCases = listOf(
            "@所有人",
            "[小程序] 本店精选55件口碑好物，快来进店选购吧！",
            "https://example.com/group/123",
            "今天有活动，欢迎看看",
            "请问明天还有团吗？",
        )
        weakCases.forEachIndexed { index, text ->
            val outcome = service.ingestNotification(
                groupKey = "弱信号群", messageId = "w-$index", text = text, epochMillis = now,
            )
            assertThat(outcome).isEqualTo(GroupBuyCaptureOutcome.Ignored)
        }

        assertThat(groupBuys.observeActivities().first()).isEmpty()
        assertThat(leads.observePendingLeads().first()).isEmpty()
        assertThat(alerts.shown).isEmpty()
    }

    @Test
    fun unboundGroupClearOpen_leavesSilentLeadWithoutAlert() = runTest {
        val outcome = service.ingestNotification(
            groupKey = "未收录群", messageId = "m1",
            text = "栗子泥面包团：明天 12:00 开团", epochMillis = now,
        )

        assertThat(outcome).isInstanceOf(GroupBuyCaptureOutcome.LeadCreated::class.java)
        val lead = outcome as GroupBuyCaptureOutcome.LeadCreated
        assertThat(lead.silent).isTrue()
        assertThat(lead.reason).isNotNull()
        assertThat(lead.reason).isNotEmpty()
        assertThat(groupBuys.observeActivities().first()).isEmpty()
        assertThat(alerts.shown).isEmpty()
    }

    @Test
    fun bindingSource_doesNotWriteMerchantAlias() = runTest {
        val target = merchant("甜品商家A")

        watchSources.save(target.merchant.id, "甜品福利群", WatchSourceType.GROUP_CHAT)

        val profile = merchants.observeMerchant(target.merchant.id).first()
        assertThat(profile?.merchant?.aliases).isEmpty()

        // 别名只有显式调用 rememberAlias 才写入；绑定动作本身不碰别名。
        service.rememberAlias(target.merchant.id, "栗子泥面包团")
        val after = merchants.observeMerchant(target.merchant.id).first()
        assertThat(after?.merchant?.aliases).contains("栗子泥面包团")
    }
}

class TestCaptureAlertPort : CaptureAlertPort {
    val shown = mutableListOf<CaptureAlert>()
    override fun show(alert: CaptureAlert) {
        shown += alert
    }
}
