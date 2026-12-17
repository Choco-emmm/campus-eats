package com.campuseats.capture

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.campuseats.parser.StoredKeywordList
import com.campuseats.parser.TriggerMode
import com.campuseats.parser.WatchSourceType
import com.campuseats.storage.BookingRepeat
import com.campuseats.storage.BookingWindowRule
import com.campuseats.storage.CampusMealSlot
import com.campuseats.storage.CaptureLeadRepository
import com.campuseats.storage.ChannelEntryDraft
import com.campuseats.storage.ChannelPlatform
import com.campuseats.storage.GroupBuyActivityDraft
import com.campuseats.storage.GroupBuyRepository
import com.campuseats.storage.MerchantDraft
import com.campuseats.storage.MerchantProfile
import com.campuseats.storage.MerchantRepository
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
import java.time.ZoneId

/**
 * #195 多条预订窗口规则在通知归场中的落点：
 * 唯一匹配辅助归到正确用餐日与餐段；多窗口歧义保留候选；未命中继续用正文；
 * 规则本身不建活动、不发可订提醒。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class BookingRulesCaptureTest {

    private lateinit var database: CampusEatsDatabase
    private lateinit var clock: FakeClock
    private lateinit var merchants: MerchantRepository
    private lateinit var groupBuys: GroupBuyRepository
    private lateinit var leads: CaptureLeadRepository
    private lateinit var watchSources: WatchSourceRepository
    private lateinit var alerts: RecordingAlertPort
    private lateinit var service: GroupBuyCaptureService

    private val zone: ZoneId = ZoneId.of("Asia/Shanghai")

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        database = Room.inMemoryDatabaseBuilder(context, CampusEatsDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        clock = FakeClock(millis(2026, 12, 11, 11, 30))
        merchants = MerchantRepository(database, clock)
        groupBuys = GroupBuyRepository(database, clock)
        leads = CaptureLeadRepository(database, clock, groupBuys)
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

    private fun millis(y: Int, m: Int, d: Int, h: Int, minute: Int): Long =
        LocalDate.of(y, m, d).atTime(h, minute).atZone(zone).toInstant().toEpochMilli()

    private suspend fun merchant(name: String): MerchantProfile = merchants.createMerchant(
        MerchantDraft(
            name = name,
            supplyMode = SupplyMode.CAMPUS_GROUP_MEAL,
            channels = listOf(
                ChannelEntryDraft(
                    platform = ChannelPlatform.WECHAT_GROUP,
                    label = "群接龙",
                    rawTarget = "campus-eats://group/$name",
                    isPreferred = true,
                ),
            ),
        ),
    )

    private suspend fun seedActivity(
        merchantId: String,
        date: LocalDate,
        slot: CampusMealSlot,
        openMinuteOfDay: Int,
        cutoffMinuteOfDay: Int,
        pickupMinuteOfDay: Int?,
        summary: String,
    ) = groupBuys.upsertAutoCaptured(
        GroupBuyActivityDraft(
            merchantId = merchantId,
            openAtEpochMillis = millis(date.year, date.monthValue, date.dayOfMonth, openMinuteOfDay / 60, openMinuteOfDay % 60),
            cutoffAtEpochMillis = millis(date.year, date.monthValue, date.dayOfMonth, cutoffMinuteOfDay / 60, cutoffMinuteOfDay % 60),
            pickupAtEpochMillis = pickupMinuteOfDay?.let {
                millis(date.year, date.monthValue, date.dayOfMonth, it / 60, it % 60)
            },
            summary = summary,
            mealDateEpochDay = date.toEpochDay(),
            mealSlot = slot,
        ),
    )!!

    private fun rule(
        slot: CampusMealSlot,
        repeat: BookingRepeat = BookingRepeat.DAILY,
        weekDays: List<Int> = emptyList(),
        monthDays: List<Int> = emptyList(),
        openMinuteOfDay: Int,
        cutoffMinuteOfDay: Int,
        openDayOffset: Int = 0,
    ) = BookingWindowRule(
        id = slot.name + repeat.name,
        slot = slot,
        repeat = repeat,
        weekDays = weekDays,
        monthDays = monthDays,
        openMinuteOfDay = openMinuteOfDay,
        cutoffMinuteOfDay = cutoffMinuteOfDay,
        openDayOffset = openDayOffset,
    )

    @Test
    fun previousEveningRelayResolvesBreakfastEvenWithoutAnEarlierActivity() = runTest {
        clock.setMillis(millis(2026, 12, 11, 20, 0))
        val target = merchant("豆浆铺")
        watchSources.save(target.merchant.id, "豆浆铺团购群", WatchSourceType.GROUP_CHAT)
        val window = BookingWindowRule(
            id = "breakfast", slot = CampusMealSlot.BREAKFAST,
            openDayOffset = 1, cutoffDayOffset = 1, openMinuteOfDay = 1140,
            cutoffMinuteOfDay = 1320, pickupMinuteOfDay = 450,
        )
        merchants.updateBookingWindowRules(target.merchant.id, listOf(window))
        service.ingestNotification("豆浆铺团购群", "m1", "@所有人 豆浆铺开团，开始接龙", clock.nowEpochMillis())
        val saved = groupBuys.getAllActivities().single()
        assertThat(saved.mealSlot).isEqualTo(CampusMealSlot.BREAKFAST)
        assertThat(saved.mealDateEpochDay).isEqualTo(LocalDate.of(2026, 12, 12).toEpochDay())
        assertThat(saved.cutoffAtEpochMillis).isEqualTo(millis(2026, 12, 11, 22, 0))
        assertThat(saved.pickupAtEpochMillis).isEqualTo(millis(2026, 12, 12, 7, 30))
    }

    @Test
    fun uniqueWindowMatch_locatesExistingSessionByInferredDateAndSlot() = runTest {
        val target = merchant("黄焖鸡")
        watchSources.save(
            target.merchant.id,
            "黄焖鸡团购群",
            WatchSourceType.GROUP_CHAT,
            StoredKeywordList(stop = listOf("暂停接单")),
        )
        merchants.updateBookingWindowRules(
            target.merchant.id,
            listOf(rule(CampusMealSlot.LUNCH, openMinuteOfDay = 11 * 60, cutoffMinuteOfDay = 12 * 60 + 30)),
        )
        val seeded = seedActivity(
            target.merchant.id,
            LocalDate.of(2026, 12, 11),
            CampusMealSlot.LUNCH,
            openMinuteOfDay = 11 * 60,
            cutoffMinuteOfDay = 12 * 60 + 30,
            pickupMinuteOfDay = 12 * 60 + 10,
            summary = "12.11 午餐",
        )

        // 正文没有日期与餐段；唯一命中的窗口把停接消息归到今日午餐既有场次。
        val outcome = service.ingestNotification(
            groupKey = "黄焖鸡团购群",
            messageId = "m1",
            text = "黄焖鸡：暂停接单",
            epochMillis = clock.nowEpochMillis(),
        )

        assertThat(outcome).isInstanceOf(GroupBuyCaptureOutcome.ClosedExisting::class.java)
        val closed = groupBuys.getActivity(seeded.id)!!
        assertThat(closed.isClosed).isTrue()
        assertThat(closed.mealDateEpochDay).isEqualTo(LocalDate.of(2026, 12, 11).toEpochDay())
        assertThat(closed.mealSlot).isEqualTo(CampusMealSlot.LUNCH)
    }

    @Test
    fun boundTimeOnlyMessage_promotesWithBoundarySlot_noLead() = runTest {
        val target = merchant("黄焖鸡")
        watchSources.save(target.merchant.id, "黄焖鸡团购群", WatchSourceType.GROUP_CHAT)
        merchants.updateBookingWindowRules(
            target.merchant.id,
            listOf(
                rule(CampusMealSlot.LUNCH, openMinuteOfDay = 11 * 60, cutoffMinuteOfDay = 12 * 60 + 30),
                rule(CampusMealSlot.DINNER, openMinuteOfDay = 11 * 60 + 30, cutoffMinuteOfDay = 13 * 60),
            ),
        )

        val outcome = service.ingestNotification(
            groupKey = "黄焖鸡团购群",
            messageId = "m1",
            text = "黄焖鸡：@所有人 11:00 取餐",
            epochMillis = clock.nowEpochMillis(),
        )

        // 已绑定来源带具体时刻即落活动；日期回退当日，餐段按 13:00 边界推断，不再退回线索。
        assertThat(outcome).isInstanceOf(GroupBuyCaptureOutcome.AutoPromoted::class.java)
        val activity = groupBuys.observeActivities().first().single()
        assertThat(activity.mealSlot).isEqualTo(CampusMealSlot.LUNCH)
        assertThat(leads.observePendingLeads().first()).isEmpty()
    }

    @Test
    fun outsideWindow_bodyDateAndSlotStillUsed() = runTest {
        clock.setMillis(millis(2026, 12, 11, 18, 0))
        val target = merchant("黄焖鸡")
        watchSources.save(target.merchant.id, "黄焖鸡团购群", WatchSourceType.GROUP_CHAT)
        merchants.updateBookingWindowRules(
            target.merchant.id,
            listOf(rule(CampusMealSlot.LUNCH, openMinuteOfDay = 11 * 60, cutoffMinuteOfDay = 12 * 60 + 30)),
        )

        val outcome = service.ingestNotification(
            groupKey = "黄焖鸡团购群",
            messageId = "m1",
            text = "[T7] @所有人 12.15 周一午餐｜黄焖鸡 11:00-11:30 取餐",
            epochMillis = clock.nowEpochMillis(),
        )

        assertThat(outcome).isInstanceOf(GroupBuyCaptureOutcome.AutoPromoted::class.java)
        val activity = groupBuys.observeActivities().first().single()
        assertThat(activity.mealDateEpochDay).isEqualTo(LocalDate.of(2026, 12, 15).toEpochDay())
        assertThat(activity.mealSlot).isEqualTo(CampusMealSlot.LUNCH)
    }

    @Test
    fun rulesAlone_doNotSeedActivityOrReminder() = runTest {
        val target = merchant("黄焖鸡")
        watchSources.save(
            target.merchant.id, "黄焖鸡团购群", WatchSourceType.GROUP_CHAT,
            triggerMode = TriggerMode.CONDITIONAL,
            triggerKeywords = listOf("开团", "下单", "接龙"),
        )
        merchants.updateBookingWindowRules(
            target.merchant.id,
            listOf(
                rule(CampusMealSlot.LUNCH, openMinuteOfDay = 11 * 60, cutoffMinuteOfDay = 12 * 60 + 30),
                rule(CampusMealSlot.DINNER, openMinuteOfDay = 12 * 60 + 30, cutoffMinuteOfDay = 14 * 60 + 30),
            ),
        )

        // 弱信号、无开团证据：规则到点本身既不建活动，也不发可订提醒。
        val outcome = service.ingestNotification(
            groupKey = "黄焖鸡团购群",
            messageId = "m1",
            text = "@所有人 快来看看新品",
            epochMillis = clock.nowEpochMillis(),
        )

        assertThat(outcome).isEqualTo(GroupBuyCaptureOutcome.Ignored)
        assertThat(groupBuys.observeActivities().first()).isEmpty()
        assertThat(leads.observePendingLeads().first()).isEmpty()
        assertThat(alerts.shown).isEmpty()
    }

    private class RecordingAlertPort : CaptureAlertPort {
        val shown = mutableListOf<CaptureAlert>()
        override fun show(alert: CaptureAlert) {
            shown += alert
        }
    }
}
