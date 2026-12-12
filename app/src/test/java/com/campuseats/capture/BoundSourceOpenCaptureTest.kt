package com.campuseats.capture

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.campuseats.parser.TriggerMode
import com.campuseats.parser.WatchSourceType
import com.campuseats.storage.BookingState
import com.campuseats.storage.CampusMealSlot
import com.campuseats.storage.CaptureLeadRepository
import com.campuseats.storage.CaptureLeadSource
import com.campuseats.storage.CaptureLeadStatus
import com.campuseats.storage.ChannelEntryDraft
import com.campuseats.storage.GroupBuyActivityDraft
import com.campuseats.storage.GroupBuyActivityMode
import com.campuseats.storage.GroupBuyDisposition
import com.campuseats.storage.GroupBuyOrderRepository
import com.campuseats.storage.GroupBuyRepository
import com.campuseats.storage.LeadSlot
import com.campuseats.storage.MealBookingWindow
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
import java.time.LocalDate

/**
 * #192 绑定来源明确开订的自动成场：
 * 弱信号暂缓等待正文、绑定会话兜底归属、唯一归场建 / 并同场、场次不明留线索一次性提示、
 * 校园团餐正文优先于常用窗口、线上团购无窗口样本、处置保持未处理、未绑定静默留线索。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class BoundSourceOpenCaptureTest {

    private lateinit var database: CampusEatsDatabase
    private lateinit var clock: FakeClock
    private lateinit var merchants: MerchantRepository
    private lateinit var groupBuys: GroupBuyRepository
    private lateinit var leads: CaptureLeadRepository
    private lateinit var orders: GroupBuyOrderRepository
    private lateinit var watchSources: WatchSourceRepository
    private lateinit var alerts: RecordingAlertPort
    private lateinit var suppression: InMemorySuppressionPort
    private lateinit var service: GroupBuyCaptureService

    private val now: Long get() = clock.nowEpochMillis()
    private val today: LocalDate get() = clock.today()

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        database = Room.inMemoryDatabaseBuilder(context, CampusEatsDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        clock = FakeClock(1_760_000_000_000L) // 2025-10-09 周四 14:13 CST
        merchants = MerchantRepository(database, clock)
        suppression = InMemorySuppressionPort()
        groupBuys = GroupBuyRepository(database, clock, suppression)
        leads = CaptureLeadRepository(database, clock, groupBuys)
        orders = GroupBuyOrderRepository(database, clock)
        watchSources = WatchSourceRepository(database, clock)
        alerts = RecordingAlertPort()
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

    private suspend fun createMerchant(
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
        watchSources.save(
            merchantId, name, WatchSourceType.GROUP_CHAT,
            triggerMode = TriggerMode.ANY_NOTIFICATION,
        )

    private suspend fun bindDm(merchantId: String, name: String) =
        watchSources.save(
            merchantId, name, WatchSourceType.MERCHANT_DM,
            triggerMode = TriggerMode.ANY_NOTIFICATION,
        )

    //region AC1：绑定来源单独 @ / 通用卡片 / 宽泛弱词暂缓等待正文，不建活动、不提醒

    @Test
    fun boundGroupAtAllAlone_isIgnoredWithoutLeadOrAlert() = runTest {
        val target = createMerchant("甜品商家A")
        bindGroup(target.merchant.id, "甜品福利群")

        val outcome = service.ingestNotification(
            groupKey = "甜品福利群", messageId = "m1", text = "@所有人", epochMillis = now,
        )

        assertThat(outcome).isEqualTo(GroupBuyCaptureOutcome.Ignored)
        assertThat(leads.observePendingLeads().first()).isEmpty()
        assertThat(groupBuys.observeActivities().first()).isEmpty()
        assertThat(alerts.shown).isEmpty()
    }

    @Test
    fun boundGenericMiniProgramCard_isIgnoredWithoutLeadOrAlert() = runTest {
        val target = createMerchant("甜品商家A")
        bindGroup(target.merchant.id, "甜品福利群")

        val outcome = service.ingestNotification(
            groupKey = "甜品福利群",
            messageId = "m2",
            text = "[小程序] 本店精选55件口碑好物，快来进店选购吧！",
            epochMillis = now,
        )

        assertThat(outcome).isEqualTo(GroupBuyCaptureOutcome.Ignored)
        assertThat(leads.observePendingLeads().first()).isEmpty()
        assertThat(groupBuys.observeActivities().first()).isEmpty()
        assertThat(alerts.shown).isEmpty()
    }

    //endregion

    //region AC2：群聊 / 客服明确开订，无 @ 无店名也按绑定商家归属；预告沿用正式预告规则

    @Test
    fun boundGroupMissingSpeaker_clearOpen_attributedToBoundMerchant() = runTest {
        val target = createMerchant("甜品商家A")
        bindGroup(target.merchant.id, "甜品福利群")

        val outcome = service.ingestNotification(
            groupKey = "甜品福利群",
            messageId = "m1",
            text = "明天 11:30 开团，栗子泥奶酪球",
            epochMillis = now,
        )

        assertThat(outcome).isInstanceOf(GroupBuyCaptureOutcome.AutoPromoted::class.java)
        val activity = groupBuys.observeActivities().first().single()
        assertThat(activity.merchantId).isEqualTo(target.merchant.id)
        assertThat(leads.observePendingLeads().first()).isEmpty()
    }

    @Test
    fun boundDmMissingSpeaker_clearOpen_attributedToBoundMerchant() = runTest {
        val target = createMerchant("甜品商家A")
        bindDm(target.merchant.id, "客服小王")

        val outcome = service.ingestNotification(
            groupKey = "客服小王", messageId = "dm1", text = "明天 12:00 开团下单", epochMillis = now,
        )

        assertThat(outcome).isInstanceOf(GroupBuyCaptureOutcome.AutoPromoted::class.java)
        val activity = groupBuys.observeActivities().first().single()
        assertThat(activity.merchantId).isEqualTo(target.merchant.id)
        assertThat(activity.cutoffAtEpochMillis).isNull()
        assertThat(activity.pickupAtEpochMillis).isNull()
    }

    //endregion

    //region AC3：场次唯一建 / 并同场；场次不明留线索，同一条消息只提示一次

    @Test
    fun boundUnclearSession_leadsOnce_thenClearOpenPromotesAndRetiresLead() = runTest {
        val target = createMerchant("甜品商家A")
        bindGroup(target.merchant.id, "甜品福利群")

        val first = service.ingestNotification(
            groupKey = "甜品福利群", messageId = "m1",
            text = "甜品商家A：开团啦，菜单看群通知", epochMillis = now,
        )
        assertThat(first).isInstanceOf(GroupBuyCaptureOutcome.LeadCreated::class.java)
        val lead1 = first as GroupBuyCaptureOutcome.LeadCreated
        assertThat(lead1.silent).isFalse()
        assertThat(alerts.shown).hasSize(1)

        clock.advanceByMillis(60_000L)
        val second = service.ingestNotification(
            groupKey = "甜品福利群", messageId = "m2",
            text = "甜品商家A：开团啦，菜单看群通知", epochMillis = now,
        )
        assertThat(second).isInstanceOf(GroupBuyCaptureOutcome.LeadCreated::class.java)
        assertThat(leads.observePendingLeads().first()).hasSize(1)
        // 同一条场次不明消息只提示一次。
        assertThat(alerts.shown).hasSize(1)

        clock.advanceByMillis(60_000L)
        val promoted = service.ingestNotification(
            groupKey = "甜品福利群", messageId = "m3",
            text = "明天 11:30 开团，栗子泥奶酪球", epochMillis = now,
        )
        assertThat(promoted).isInstanceOf(GroupBuyCaptureOutcome.AutoPromoted::class.java)

        // 同身份线索离开收件箱，原文与场次候选保留为回溯证据。
        assertThat(leads.observePendingLeads().first()).isEmpty()
        val retired = leads.observeAllLeads().first()
        assertThat(retired).hasSize(1)
        assertThat(retired.single().status).isEqualTo(CaptureLeadStatus.AUTO_CAPTURED)
        assertThat(retired.single().rawText).contains("开团啦")
    }

    //endregion

    //region AC4：校园团餐未配置 / 未命中窗口，正文唯一定位用餐日 + 餐段即建 / 更；正文优先于常用窗口

    @Test
    fun campusMealBodyEvidence_overridesConfiguredWindow_twoSessions() = runTest {
        val target = createMerchant("波波团餐", SupplyMode.CAMPUS_GROUP_MEAL)
        // 常用窗口按周一 / 周三配置（仅作供给能力基线，不参与自动归场推断）。
        merchants.updateBookingWindow(
            target.merchant.id, CampusMealSlot.LUNCH,
            MealBookingWindow(openMinuteOfDay = 19 * 60, cutoffMinuteOfDay = 10 * 60 + 30, openDayOffset = 1),
        )
        merchants.updateBookingWindow(
            target.merchant.id, CampusMealSlot.DINNER,
            MealBookingWindow(openMinuteOfDay = 12 * 60 + 30, cutoffMinuteOfDay = 14 * 60 + 30, openDayOffset = 1),
        )
        bindGroup(target.merchant.id, "波波福利群")

        val outcome = service.ingestNotification(
            groupKey = "波波福利群",
            messageId = "m1",
            text = "开团：10.14 午餐 11:10-11:50 取餐，10.16 晚餐 18:10-18:50 取餐",
            epochMillis = now,
        )

        assertThat(outcome).isInstanceOf(GroupBuyCaptureOutcome.AutoPromoted::class.java)
        val activities = groupBuys.observeActivities().first()
        assertThat(activities).hasSize(2)

        val lunch = activities.single { it.mealSlot == CampusMealSlot.LUNCH }
        val dinner = activities.single { it.mealSlot == CampusMealSlot.DINNER }
        assertThat(lunch.mealDateEpochDay).isEqualTo(LocalDate.of(2025, 10, 14).toEpochDay())
        assertThat(dinner.mealDateEpochDay).isEqualTo(LocalDate.of(2025, 10, 16).toEpochDay())

        // 不按常用窗口在周一（10.13）/ 周三（10.15）预铺幻影场次。
        val phantomDays = listOf(
            LocalDate.of(2025, 10, 13).toEpochDay(),
            LocalDate.of(2025, 10, 15).toEpochDay(),
        )
        assertThat(activities.none { it.mealDateEpochDay in phantomDays }).isTrue()
    }

    @Test
    fun campusMealWithoutConfiguredWindow_bodyLocatesSession_createsActivity() = runTest {
        val target = createMerchant("二饭团", SupplyMode.CAMPUS_GROUP_MEAL)
        bindGroup(target.merchant.id, "二饭团群")

        val outcome = service.ingestNotification(
            groupKey = "二饭团群",
            messageId = "m1",
            text = "明天午餐 11:10-11:50 取餐，开团接龙",
            epochMillis = now,
        )

        assertThat(outcome).isInstanceOf(GroupBuyCaptureOutcome.AutoPromoted::class.java)
        val activity = groupBuys.observeActivities().first().single()
        assertThat(activity.mealSlot).isEqualTo(CampusMealSlot.LUNCH)
        assertThat(activity.mealDateEpochDay).isEqualTo(today.plusDays(1).toEpochDay())
    }

    //endregion

    //region AC5：线上团购来源宣布开团，无常用窗口 / 无餐段 / 无明确截单时建成线上活动，截单留空

    @Test
    fun onlineBakeryBoundOpen_noWindowNoSlotNoCutoff_buildsOnlineActivity() = runTest {
        val target = createMerchant("线上吐司", SupplyMode.ONLINE_BAKERY)
        bindDm(target.merchant.id, "线上吐司客服")

        val outcome = service.ingestNotification(
            groupKey = "线上吐司客服",
            messageId = "m1",
            text = "线上吐司：今天上新，贝果可订，新品上架",
            epochMillis = now,
        )

        assertThat(outcome).isInstanceOf(GroupBuyCaptureOutcome.AutoPromoted::class.java)
        val activity = groupBuys.observeActivities().first().single()
        assertThat(activity.activityMode).isEqualTo(GroupBuyActivityMode.ONLINE_GROUP_BUY)
        // 线上团购：餐段恒空；无明确截单 / 取餐时刻时留空，由 UI 兜底。
        assertThat(activity.mealSlot).isNull()
        assertThat(activity.pickupAtEpochMillis).isNull()
        assertThat(activity.cutoffAtEpochMillis).isNull()
        assertThat(activity.bookingState).isNotEqualTo(BookingState.CLOSED)
    }

    //endregion

    //region AC6：自动创建的是开团活动，处置保持「未处理」，不自动跟团、不创建跟团订单

    @Test
    fun autoCreatedActivity_staysPending_noOrder_noJoined() = runTest {
        val target = createMerchant("甜品商家A")
        bindGroup(target.merchant.id, "甜品福利群")

        val outcome = service.ingestNotification(
            groupKey = "甜品福利群",
            messageId = "m1",
            text = "明天 11:30 开团，栗子泥奶酪球",
            epochMillis = now,
        )
        assertThat(outcome).isInstanceOf(GroupBuyCaptureOutcome.AutoPromoted::class.java)

        val activity = groupBuys.observeActivities().first().single()
        assertThat(activity.disposition).isEqualTo(GroupBuyDisposition.PENDING)
        assertThat(activity.followed).isFalse()
        assertThat(orders.observeOrdersForActivity(activity.id).first()).isEmpty()
        assertThat(orders.observeOrders().first()).isEmpty()
    }

    //endregion

    //region AC7：未绑定来源明确开订静默留线索，即使精确命中商家也不提醒

    @Test
    fun unboundPreciseMatch_leavesSilentLeadWithoutAlert() = runTest {
        createMerchant("甜品商家A")

        val outcome = service.ingestNotification(
            groupKey = "宿舍群", messageId = "m1",
            text = "甜品商家A：明天 12:00 开团", epochMillis = now,
        )

        assertThat(outcome).isInstanceOf(GroupBuyCaptureOutcome.LeadCreated::class.java)
        val lead = outcome as GroupBuyCaptureOutcome.LeadCreated
        assertThat(lead.silent).isTrue()
        assertThat(groupBuys.observeActivities().first()).isEmpty()
        assertThat(alerts.shown).isEmpty()
    }

    //endregion

    //region 线索状态流转：活动删除后 AUTO_CAPTURED 转 SUPERSEDED，保留历史并一次性抑制

    @Test
    fun deletedAutoActivity_marksLeadsSuperseded_andSuppressesOneRebuild() = runTest {
        val target = createMerchant("甜品商家A")
        val day = today.toEpochDay()
        leads.createLead(
            source = CaptureLeadSource.NOTIFICATION,
            merchantId = target.merchant.id,
            slots = listOf(LeadSlot(dateEpochDay = day)),
        )

        val activity = groupBuys.upsertAutoCaptured(
            GroupBuyActivityDraft(
                merchantId = target.merchant.id,
                mealDateEpochDay = day,
                mealSlot = CampusMealSlot.LUNCH,
                summary = "自动建出的场次",
            ),
        )!!
        leads.markAutoCaptured(activity)
        assertThat(leads.observePendingLeads().first()).isEmpty()
        assertThat(leads.observeAllLeads().first().single().status)
            .isEqualTo(CaptureLeadStatus.AUTO_CAPTURED)

        groupBuys.delete(activity.id)

        val retained = leads.observeAllLeads().first()
        assertThat(retained).hasSize(1)
        assertThat(retained.single().status).isEqualTo(CaptureLeadStatus.SUPERSEDED)
        assertThat(leads.observePendingLeads().first()).isEmpty()

        // 同场次重建被一次性抑制；跨日场次不受影响。
        val blocked = groupBuys.upsertWatchCaptured(
            GroupBuyActivityDraft(
                merchantId = target.merchant.id,
                mealDateEpochDay = day,
                mealSlot = CampusMealSlot.LUNCH,
                summary = "重建消息",
            ),
        )
        assertThat(blocked).isNull()
        assertThat(groupBuys.observeActivities().first()).isEmpty()

        val otherDay = groupBuys.upsertWatchCaptured(
            GroupBuyActivityDraft(
                merchantId = target.merchant.id,
                mealDateEpochDay = day + 1,
                mealSlot = CampusMealSlot.LUNCH,
                summary = "跨日另一场",
            ),
        )
        assertThat(otherDay).isNotNull()
    }

    //endregion
}

private class RecordingAlertPort : CaptureAlertPort {
    val shown = mutableListOf<CaptureAlert>()
    override fun show(alert: CaptureAlert) {
        shown += alert
    }
}

private class InMemorySuppressionPort : AutoCaptureSuppressionPort {
    private val suppressed = mutableSetOf<String>()
    override suspend fun suppressSession(sessionKey: String) {
        suppressed += sessionKey
    }
    override suspend fun consumeSuppression(sessionKey: String): Boolean =
        suppressed.remove(sessionKey)
}
