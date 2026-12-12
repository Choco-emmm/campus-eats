package com.campuseats.capture

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.campuseats.parser.WatchSourceType
import com.campuseats.storage.BookingWindowResolver
import com.campuseats.storage.CampusMealSlot
import com.campuseats.storage.CaptureLeadRepository
import com.campuseats.storage.ChannelEntryDraft
import com.campuseats.storage.ChannelPlatform
import com.campuseats.storage.GroupBuyRepository
import com.campuseats.storage.MealBookingWindow
import com.campuseats.storage.MerchantDraft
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
 * #214 绑定 / 自动成场只认消息里的证据场次：商家常用预订窗口与出摊节奏是「供给能力」，
 * 不能被当成「已发生的事实」去推断并铺出消息里没出现的日期 / 餐段。
 *
 * 窗口推断仍保留给既有场次的定位（倒计时 / 停接联动），手动开团候选、提醒与今日池判断不受影响。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class NoScheduleSeedingCaptureTest {

    private lateinit var database: CampusEatsDatabase
    private lateinit var clock: FakeClock
    private lateinit var merchants: MerchantRepository
    private lateinit var groupBuys: GroupBuyRepository
    private lateinit var watchSources: WatchSourceRepository
    private lateinit var service: GroupBuyCaptureService

    private val zone: ZoneId = ZoneId.of("Asia/Shanghai")

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        database = Room.inMemoryDatabaseBuilder(context, CampusEatsDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        clock = FakeClock(millis(2026, 12, 11, 10, 0))
        merchants = MerchantRepository(database, clock)
        groupBuys = GroupBuyRepository(database, clock)
        watchSources = WatchSourceRepository(database, clock)
        service = GroupBuyCaptureService(
            ocrEngine = FakeOcrEngine(),
            merchants = merchants,
            leadRepository = CaptureLeadRepository(database, clock, groupBuys),
            groupBuyRepository = groupBuys,
            clock = clock,
            watchSources = watchSources,
        )
    }

    @After
    fun tearDown() {
        database.close()
    }

    private fun millis(y: Int, m: Int, d: Int, h: Int, minute: Int): Long =
        LocalDate.of(y, m, d).atTime(h, minute).atZone(zone).toInstant().toEpochMilli()

    private suspend fun merchant(name: String, supplyMode: SupplyMode = SupplyMode.CAMPUS_GROUP_MEAL) =
        merchants.createMerchant(
            MerchantDraft(
                name = name,
                supplyMode = supplyMode,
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

    /** 给商家配齐午 / 晚常用预订窗口（供给能力），用于锁定「窗口推断不会被当成场次事实」。 */
    private suspend fun configureCapabilityWindows(merchantId: String) {
        merchants.updateBookingWindow(
            merchantId, CampusMealSlot.LUNCH,
            MealBookingWindow(openMinuteOfDay = 19 * 60, cutoffMinuteOfDay = 10 * 60 + 30, openDayOffset = 1),
        )
        merchants.updateBookingWindow(
            merchantId, CampusMealSlot.DINNER,
            MealBookingWindow(openMinuteOfDay = 12 * 60 + 30, cutoffMinuteOfDay = 14 * 60 + 30),
        )
    }

    @Test
    fun singleEvidenceBoundSession_createsOnlyThatEvidenceSession() = runTest {
        val target = merchant("南苑三楼黄焖鸡")
        watchSources.save(target.merchant.id, "黄焖鸡团购群", WatchSourceType.GROUP_CHAT)
        configureCapabilityWindows(target.merchant.id)

        val outcome = service.ingestNotification(
            groupKey = "黄焖鸡团购群",
            messageId = "m1",
            text = "[T7] @所有人 12.15 周一午餐｜南苑三楼黄焖鸡 11:00-11:30 取餐 10份起送",
            epochMillis = clock.nowEpochMillis(),
        )

        assertThat(outcome).isInstanceOf(GroupBuyCaptureOutcome.AutoPromoted::class.java)
        val activities = groupBuys.observeActivities().first()
        // 一条证据消息只产生这一条 12.15 场次，不铺 12.17 / 12.18 / 12.19。
        assertThat(activities).hasSize(1)
        val activity = activities.single()
        assertThat(activity.mealDateEpochDay).isEqualTo(LocalDate.of(2026, 12, 15).toEpochDay())
        assertThat(activity.mealSlot).isEqualTo(CampusMealSlot.LUNCH)

        val phantomDays = listOf(17, 18, 19).map { LocalDate.of(2026, 12, it).toEpochDay() }
        assertThat(activities.mapNotNull { it.mealDateEpochDay }.filter { it in phantomDays }).isEmpty()
    }

    @Test
    fun watchDraftDoesNotBorrowWindowInferredDateOrSlot() = runTest {
        val target = merchant("南苑三楼黄焖鸡")
        watchSources.save(target.merchant.id, "黄焖鸡团购群", WatchSourceType.GROUP_CHAT)
        configureCapabilityWindows(target.merchant.id)
        clock.setMillis(millis(2026, 12, 11, 19, 0))

        // 有开团信号、有取餐时刻，但正文没有给出日期与餐段归属；
        // 商家预订窗口只能辅助定位既有场次，不能补缺并据此新建场次。
        service.ingestNotification(
            groupKey = "黄焖鸡团购群",
            messageId = "m1",
            text = "南苑三楼黄焖鸡：@所有人 11:00 取餐",
            epochMillis = clock.nowEpochMillis(),
        )

        val activities = groupBuys.observeActivities().first()
        // 新建场次的日期 / 餐段不得来自预订窗口推断；证据缺失时保留空归属待人工核实。
        val inferred = BookingWindowResolver.resolve(
            clock.nowEpochMillis(), zone,
            target.merchant.lunchBookingWindow, target.merchant.dinnerBookingWindow,
        )
        if (inferred != null) {
            activities.forEach { activity ->
                assertThat(activity.mealDateEpochDay).isNotEqualTo(inferred.mealDateEpochDay)
                assertThat(activity.mealSlot).isNotEqualTo(inferred.slot)
            }
        }
    }
}
