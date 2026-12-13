package com.campuseats.capture

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.campuseats.core.DAY_MILLIS
import com.campuseats.parser.ParseMode
import com.campuseats.parser.TriggerMode
import com.campuseats.parser.WatchSourceType
import com.campuseats.storage.ActivityStage
import com.campuseats.storage.ActivityStageRules
import com.campuseats.storage.BookingRepeat
import com.campuseats.storage.BookingState
import com.campuseats.storage.BookingWindowRule
import com.campuseats.storage.CampusMealSlot
import com.campuseats.storage.CaptureLeadRepository
import com.campuseats.storage.GroupBuyActivity
import com.campuseats.storage.GroupBuyActivityDraft
import com.campuseats.storage.GroupBuyActivityMode
import com.campuseats.storage.GroupBuyDisposition
import com.campuseats.storage.GroupBuyRepository
import com.campuseats.storage.MerchantDraft
import com.campuseats.storage.MerchantRepository
import com.campuseats.storage.SupplyMode
import com.campuseats.storage.TimeSource
import com.campuseats.storage.WatchSourceRepository
import com.campuseats.storage.db.CampusEatsDatabase
import com.campuseats.testutil.FakeClock
import com.campuseats.testutil.FakeOcrEngine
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
class CampusCaptureAndExpiry259Test {

    private val zone = ZoneId.of("Asia/Shanghai")
    private lateinit var db: CampusEatsDatabase
    private lateinit var clock: FakeClock
    private lateinit var merchants: MerchantRepository
    private lateinit var groupBuys: GroupBuyRepository
    private lateinit var leads: CaptureLeadRepository
    private lateinit var watchSources: WatchSourceRepository

    private fun epochMillis(date: LocalDate, hour: Int, minute: Int): Long =
        date.atTime(hour, minute).atZone(zone).toInstant().toEpochMilli()

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, CampusEatsDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        clock = FakeClock(epochMillis(LocalDate.of(2026, 12, 13), 21, 16), zone)
        merchants = MerchantRepository(db, clock)
        groupBuys = GroupBuyRepository(db, clock)
        leads = CaptureLeadRepository(db, clock, groupBuys)
        watchSources = WatchSourceRepository(db, clock)
    }

    @After
    fun tearDown() {
        db.close()
    }

    private fun newService(): GroupBuyCaptureService = GroupBuyCaptureService(
        ocrEngine = FakeOcrEngine(),
        merchants = merchants,
        leadRepository = leads,
        groupBuyRepository = groupBuys,
        clock = clock,
        watchSources = watchSources,
    )

    @Test
    fun stageDerive_campusMealWithoutCutoffOrPickup_expiresAtNextDayStart_orAfter24h_whileOnlineNeverExpires() {
        val mealDate = LocalDate.of(2026, 12, 12)
        val created = epochMillis(mealDate, 21, 0)
        val beforeMidnight = epochMillis(mealDate, 23, 59)
        val nextDayZero = epochMillis(mealDate.plusDays(1), 0, 0)

        // 有 mealDate 且无截单/取餐的校园团餐：当天 23:59 保持待核实，次日 00:00 自动归已结束
        val pendingWithDate = GroupBuyActivity(
            id = "a-1",
            merchantId = "m-1",
            activityMode = GroupBuyActivityMode.CAMPUS_GROUP_MEAL,
            channelEntryId = null,
            openAtEpochMillis = null,
            cutoffAtEpochMillis = null,
            cutoffIsEstimated = false,
            pickupAtEpochMillis = null,
            summary = "明天下午团",
            isClosed = false,
            disposition = GroupBuyDisposition.PENDING,
            manuallyEdited = false,
            bookingState = BookingState.UNKNOWN,
            mealDateEpochDay = mealDate.toEpochDay(),
            createdAtEpochMillis = created,
            updatedAtEpochMillis = created,
        )
        assertThat(ActivityStageRules.derive(pendingWithDate, beforeMidnight, zone))
            .isEqualTo(ActivityStage.PENDING_VERIFICATION)
        assertThat(ActivityStageRules.derive(pendingWithDate, nextDayZero, zone))
            .isEqualTo(ActivityStage.ENDED)
        assertThat(ActivityStageRules.isInHistory(pendingWithDate, emptyList(), emptySet(), nextDayZero, zone))
            .isTrue()

        // 无 mealDate 且无截单/取餐的校园团餐：23h59m 仍活跃，满 24h 自动归已结束
        val bookableNoDate = pendingWithDate.copy(
            id = "a-2",
            openAtEpochMillis = created,
            mealDateEpochDay = null,
        )
        assertThat(ActivityStageRules.derive(bookableNoDate, created + DAY_MILLIS - 60_000L, zone))
            .isEqualTo(ActivityStage.BOOKABLE)
        assertThat(ActivityStageRules.derive(bookableNoDate, created + DAY_MILLIS, zone))
            .isEqualTo(ActivityStage.ENDED)

        // 线上团购不受此规则影响
        val onlineNoCutoff = bookableNoDate.copy(
            id = "a-3",
            activityMode = GroupBuyActivityMode.ONLINE_GROUP_BUY,
            mealDateEpochDay = mealDate.toEpochDay(),
        )
        assertThat(ActivityStageRules.derive(onlineNoCutoff, nextDayZero + 5 * DAY_MILLIS, zone))
            .isEqualTo(ActivityStage.BOOKABLE)
    }

    @Test
    fun afternoonNotification_fallsBackToSingleWindow_andMatchesDinnerWhenBothConfigured() = runTest {
        val service = newService()
        val dec14 = LocalDate.of(2026, 12, 14)

        // 商家 1：仅配置 1 条晚餐窗口（19:30 开订，16:30 截单）
        val singleWindowMerchant = merchants.createMerchant(
            MerchantDraft(
                name = "广工青团雪媚娘",
                supplyMode = SupplyMode.CAMPUS_GROUP_MEAL,
                channels = emptyList(),
            ),
        )
        merchants.updateBookingWindowRules(
            singleWindowMerchant.merchant.id,
            listOf(
                BookingWindowRule(
                    id = "r-1",
                    slot = CampusMealSlot.DINNER,
                    repeat = BookingRepeat.DAILY,
                    openMinuteOfDay = 19 * 60 + 30,
                    cutoffMinuteOfDay = 16 * 60 + 30,
                    openDayOffset = 1,
                ),
            ),
        )
        watchSources.save(
            merchantId = singleWindowMerchant.merchant.id,
            sourceType = WatchSourceType.GROUP_CHAT,
            sourceName = "雪媚娘接龙群",
            triggerMode = TriggerMode.ANY_NOTIFICATION,
            parseMode = ParseMode.LOCAL_ONLY,
        )

        val out1 = service.ingestNotification(
            groupKey = "雪媚娘接龙群",
            messageId = "msg-1",
            text = "明天下午配送，有需要请在小程序下单。",
            epochMillis = clock.nowEpochMillis(),
        )
        val landed1 = (out1 as GroupBuyCaptureOutcome.AutoPromoted).activities.single()
        assertThat(landed1.mealSlot).isEqualTo(CampusMealSlot.DINNER)
        assertThat(landed1.openAtEpochMillis).isEqualTo(clock.nowEpochMillis())
        assertThat(landed1.cutoffAtEpochMillis).isEqualTo(epochMillis(dec14, 16, 30))
        assertThat(ActivityStageRules.derive(landed1, clock.nowEpochMillis(), zone))
            .isEqualTo(ActivityStage.BOOKABLE)

        // 商家 2：同时配置午 / 晚两条窗口；收到「明天下午团」应命中晚餐窗口（17:00 截单），而非午餐（11:30 截单）
        val dualWindowMerchant = merchants.createMerchant(
            MerchantDraft(
                name = "甜品双档铺",
                supplyMode = SupplyMode.CAMPUS_GROUP_MEAL,
                channels = emptyList(),
            ),
        )
        merchants.updateBookingWindowRules(
            dualWindowMerchant.merchant.id,
            listOf(
                BookingWindowRule(
                    id = "r-lunch",
                    slot = CampusMealSlot.LUNCH,
                    repeat = BookingRepeat.DAILY,
                    openMinuteOfDay = 9 * 60,
                    cutoffMinuteOfDay = 11 * 60 + 30,
                ),
                BookingWindowRule(
                    id = "r-dinner",
                    slot = CampusMealSlot.DINNER,
                    repeat = BookingRepeat.DAILY,
                    openMinuteOfDay = 14 * 60,
                    cutoffMinuteOfDay = 17 * 60,
                ),
            ),
        )
        watchSources.save(
            merchantId = dualWindowMerchant.merchant.id,
            sourceType = WatchSourceType.GROUP_CHAT,
            sourceName = "甜品双档群",
            triggerMode = TriggerMode.ANY_NOTIFICATION,
            parseMode = ParseMode.LOCAL_ONLY,
        )

        val out2 = service.ingestNotification(
            groupKey = "甜品双档群",
            messageId = "msg-2",
            text = "明天下午团开啦～",
            epochMillis = clock.nowEpochMillis(),
        )
        val landed2 = (out2 as GroupBuyCaptureOutcome.AutoPromoted).activities.single()
        assertThat(landed2.mealSlot).isEqualTo(CampusMealSlot.DINNER)
        assertThat(landed2.cutoffAtEpochMillis).isEqualTo(epochMillis(dec14, 17, 0))
    }

    @Test
    fun historyReuse_rejectsInvertedTemplate_andImmediateOpenUsesNowAsOpenAt() = runTest {
        val service = newService()
        val dec10 = LocalDate.of(2026, 12, 10)
        val dec14 = LocalDate.of(2026, 12, 14)

        // 1. 历史倒挂模板（open 08:00 > cutoff 01:00）必须被拒绝沿用
        val invertedMerchant = merchants.createMerchant(
            MerchantDraft(
                name = "大麦三明治",
                supplyMode = SupplyMode.CAMPUS_GROUP_MEAL,
                channels = emptyList(),
            ),
        )
        watchSources.save(
            merchantId = invertedMerchant.merchant.id,
            sourceType = WatchSourceType.GROUP_CHAT,
            sourceName = "大麦三明治群",
            triggerMode = TriggerMode.ANY_NOTIFICATION,
            parseMode = ParseMode.LOCAL_ONLY,
        )
        groupBuys.upsert(
            GroupBuyActivityDraft(
                merchantId = invertedMerchant.merchant.id,
                activityMode = GroupBuyActivityMode.CAMPUS_GROUP_MEAL,
                openAtEpochMillis = epochMillis(dec10, 8, 0),
                cutoffAtEpochMillis = epochMillis(dec10, 1, 0), // 倒挂！
                pickupAtEpochMillis = epochMillis(dec10, 5, 0),
                summary = "旧倒挂活动",
                mealDateEpochDay = dec10.toEpochDay(),
                mealSlot = CampusMealSlot.LUNCH,
            ),
        )

        val outInverted = service.ingestNotification(
            groupKey = "大麦三明治群",
            messageId = "msg-3",
            text = "12月14日周一午餐接龙开始啦",
            epochMillis = clock.nowEpochMillis(),
        )
        val landedInverted = (outInverted as GroupBuyCaptureOutcome.AutoPromoted).activities.single()
        assertThat(landedInverted.openAtEpochMillis).isEqualTo(clock.nowEpochMillis())
        assertThat(landedInverted.cutoffAtEpochMillis).isNull()
        assertThat(landedInverted.pickupAtEpochMillis).isNull()
        assertThat(landedInverted.summary).doesNotContain("参考上次")

        // 2. 合法历史模板：21:16 收到明天中午开团链接，openAt 取当下（立即 BOOKABLE），仅沿用历史截单 11:30
        val validMerchant = merchants.createMerchant(
            MerchantDraft(
                name = "豆丁",
                supplyMode = SupplyMode.CAMPUS_GROUP_MEAL,
                channels = emptyList(),
            ),
        )
        watchSources.save(
            merchantId = validMerchant.merchant.id,
            sourceType = WatchSourceType.GROUP_CHAT,
            sourceName = "豆丁广工群",
            triggerMode = TriggerMode.ANY_NOTIFICATION,
            parseMode = ParseMode.LOCAL_ONLY,
        )
        groupBuys.upsert(
            GroupBuyActivityDraft(
                merchantId = validMerchant.merchant.id,
                activityMode = GroupBuyActivityMode.CAMPUS_GROUP_MEAL,
                openAtEpochMillis = epochMillis(dec10, 10, 33),
                cutoffAtEpochMillis = epochMillis(dec10, 11, 30),
                pickupAtEpochMillis = epochMillis(dec10, 12, 0),
                summary = "历史中午团",
                mealDateEpochDay = dec10.toEpochDay(),
                mealSlot = CampusMealSlot.LUNCH,
            ),
        )

        val outValid = service.ingestNotification(
            groupKey = "豆丁广工群",
            messageId = "msg-4",
            text = "[小程序] 【12.14 周一中午团】大学城",
            epochMillis = clock.nowEpochMillis(),
        )
        val landedValid = (outValid as GroupBuyCaptureOutcome.AutoPromoted).activities.single()
        assertThat(landedValid.openAtEpochMillis).isEqualTo(clock.nowEpochMillis())
        assertThat(landedValid.cutoffAtEpochMillis).isEqualTo(epochMillis(dec14, 11, 30))
        assertThat(landedValid.pickupAtEpochMillis).isEqualTo(epochMillis(dec14, 12, 0))
        assertThat(landedValid.timeSource).isEqualTo(TimeSource.HISTORY)
        assertThat(ActivityStageRules.derive(landedValid, clock.nowEpochMillis(), zone))
            .isEqualTo(ActivityStage.BOOKABLE)
    }
}
