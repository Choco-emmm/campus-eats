package com.campuseats.capture

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.campuseats.parser.ParseMode
import com.campuseats.parser.TriggerMode
import com.campuseats.parser.WatchSourceType
import com.campuseats.storage.ActivityStage
import com.campuseats.storage.ActivityStageRules
import com.campuseats.storage.BookingRepeat
import com.campuseats.storage.BookingWindowRule
import com.campuseats.storage.CampusMealSlot
import com.campuseats.storage.CaptureLeadRepository
import com.campuseats.storage.GroupBuyActivityDraft
import com.campuseats.storage.GroupBuyActivityMode
import com.campuseats.storage.GroupBuyRepository
import com.campuseats.storage.HomeGroupSummary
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

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class CampusCaptureParser265Test {

    private val zone = ZoneId.of("Asia/Shanghai")
    private val dec14 = LocalDate.of(2026, 12, 14)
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
        clock = FakeClock(epochMillis(dec14, 9, 24), zone)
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

    private suspend fun setupCampusMerchant(
        name: String,
        groupName: String,
        rules: List<BookingWindowRule> = emptyList(),
    ): String {
        val profile = merchants.createMerchant(
            MerchantDraft(
                name = name,
                supplyMode = SupplyMode.CAMPUS_GROUP_MEAL,
                channels = emptyList(),
            ),
        )
        if (rules.isNotEmpty()) {
            merchants.updateBookingWindowRules(profile.merchant.id, rules)
        }
        watchSources.save(
            merchantId = profile.merchant.id,
            sourceType = WatchSourceType.GROUP_CHAT,
            sourceName = groupName,
            triggerMode = TriggerMode.ANY_NOTIFICATION,
            parseMode = ParseMode.LOCAL_ONLY,
        )
        return profile.merchant.id
    }

    @Test
    fun afternoonMealCutoff1030_emitsSingleDinnerActivityWith1030Cutoff() = runTest {
        clock.setMillis(epochMillis(dec14, 9, 0))
        setupCampusMerchant("雪媚娘小铺", "雪媚娘群")
        val service = newService()

        val outcome = service.ingestNotification(
            groupKey = "雪媚娘群",
            messageId = "msg-1",
            text = "接龙开团，下午餐截团时间 10:30 分",
            epochMillis = clock.nowEpochMillis(),
        )

        val activities = (outcome as GroupBuyCaptureOutcome.AutoPromoted).activities
        assertThat(activities).hasSize(1)
        val landed = activities.single()
        assertThat(landed.mealSlot).isEqualTo(CampusMealSlot.DINNER)
        assertThat(landed.cutoffAtEpochMillis).isEqualTo(epochMillis(dec14, 10, 30))
        assertThat(landed.openAtEpochMillis).isEqualTo(epochMillis(dec14, 9, 0))
        assertThat(groupBuys.observeActivities().first()).hasSize(1)
    }

    @Test
    fun afternoonMealMultiClauseCutoff1030_doesNotSplitIntoLunchAndDinner() = runTest {
        clock.setMillis(epochMillis(dec14, 9, 0))
        setupCampusMerchant("阿婆甜品", "阿婆群")
        val service = newService()

        val outcome = service.ingestNotification(
            groupKey = "阿婆群",
            messageId = "msg-2",
            text = "今天下午餐接龙开团，截团时间 10:30 分",
            epochMillis = clock.nowEpochMillis(),
        )

        val activities = (outcome as GroupBuyCaptureOutcome.AutoPromoted).activities
        assertThat(activities).hasSize(1)
        assertThat(activities.single().mealSlot).isEqualTo(CampusMealSlot.DINNER)
        assertThat(activities.single().cutoffAtEpochMillis).isEqualTo(epochMillis(dec14, 10, 30))
    }

    @Test
    fun delayedCutoffNotice_neverProducesOpenAfterCutoff_withoutRule() = runTest {
        clock.setMillis(epochMillis(dec14, 9, 24))
        setupCampusMerchant("早茶铺", "早茶群")
        val service = newService()

        val outcome = service.ingestNotification(
            groupKey = "早茶群",
            messageId = "msg-3",
            text = "接龙开团，9:00 截单",
            epochMillis = clock.nowEpochMillis(),
        )

        val landed = (outcome as GroupBuyCaptureOutcome.AutoPromoted).activities.single()
        assertThat(landed.cutoffAtEpochMillis).isEqualTo(epochMillis(dec14, 9, 0))
        assertThat(landed.openAtEpochMillis).isNull()
        assertThat(ActivityStageRules.derive(landed, clock.nowEpochMillis(), zone))
            .isEqualTo(ActivityStage.CUTOFF)
        assertThat(HomeGroupSummary.isHomeBookable(landed, clock.nowEpochMillis(), zone)).isFalse()
    }

    @Test
    fun delayedCutoffNotice_usesMatchedRuleOpenTimeWhenEarlierThanCutoff() = runTest {
        clock.setMillis(epochMillis(dec14, 9, 24))
        setupCampusMerchant(
            name = "跨夜早餐铺",
            groupName = "跨夜早餐群",
            rules = listOf(
                BookingWindowRule(
                    id = "r-lunch",
                    slot = CampusMealSlot.LUNCH,
                    repeat = BookingRepeat.DAILY,
                    openMinuteOfDay = 19 * 60,
                    cutoffMinuteOfDay = 9 * 60,
                    openDayOffset = 1,
                ),
            ),
        )
        val service = newService()

        val outcome = service.ingestNotification(
            groupKey = "跨夜早餐群",
            messageId = "msg-4",
            text = "今天午餐接龙开团，9:00 截单",
            epochMillis = clock.nowEpochMillis(),
        )

        val landed = (outcome as GroupBuyCaptureOutcome.AutoPromoted).activities.single()
        assertThat(landed.cutoffAtEpochMillis).isEqualTo(epochMillis(dec14, 9, 0))
        assertThat(landed.openAtEpochMillis).isEqualTo(epochMillis(dec14.minusDays(1), 19, 0))
        assertThat(landed.openAtEpochMillis!! <= landed.cutoffAtEpochMillis!!).isTrue()
    }

    @Test
    fun explicitLunchText_isNeverOverriddenBySingleDinnerRuleOrDinnerWindowMatch() = runTest {
        clock.setMillis(epochMillis(dec14, 10, 0))
        val merchantId = setupCampusMerchant(
            name = "晚档甜品铺",
            groupName = "晚档甜品群",
            rules = listOf(
                BookingWindowRule(
                    id = "r-dinner",
                    slot = CampusMealSlot.DINNER,
                    repeat = BookingRepeat.DAILY,
                    openMinuteOfDay = 9 * 60,
                    cutoffMinuteOfDay = 17 * 60,
                ),
            ),
        )
        // 即使当日已有已截团活动触发 BookingWindowResolver 命中晚餐窗口，明确写「中午团 / 午餐」仍保持 LUNCH。
        groupBuys.upsert(
            GroupBuyActivityDraft(
                merchantId = merchantId,
                activityMode = GroupBuyActivityMode.CAMPUS_GROUP_MEAL,
                openAtEpochMillis = epochMillis(dec14, 7, 0),
                cutoffAtEpochMillis = epochMillis(dec14, 8, 30),
                isClosed = true,
                summary = "已结束早餐",
                mealDateEpochDay = dec14.toEpochDay(),
                mealSlot = CampusMealSlot.LUNCH,
            ),
        )
        val service = newService()

        val lunchOutcome = service.ingestNotification(
            groupKey = "晚档甜品群",
            messageId = "msg-5",
            text = "今天中午团接龙开啦",
            epochMillis = clock.nowEpochMillis(),
        )
        val lunchActivity = (lunchOutcome as GroupBuyCaptureOutcome.AutoPromoted).activities.single()
        assertThat(lunchActivity.mealSlot).isEqualTo(CampusMealSlot.LUNCH)

        // 无明确餐段词时，仍回落到唯一配置的 DINNER 规则。
        clock.advanceByMillis(120_000L)
        val fallbackOutcome = service.ingestNotification(
            groupKey = "晚档甜品群",
            messageId = "msg-6",
            text = "明天开订接龙，需要请下单",
            epochMillis = clock.nowEpochMillis(),
        )
        val fallbackActivity = (fallbackOutcome as GroupBuyCaptureOutcome.AutoPromoted).activities.single()
        assertThat(fallbackActivity.mealSlot).isEqualTo(CampusMealSlot.DINNER)
    }

    @Test
    fun crossMidnightBookableActivity_isHomeBookableBeforeCutoffAndExitsImmediatelyAtCutoff() = runTest {
        val sun = LocalDate.of(2026, 12, 13)
        val mon = LocalDate.of(2026, 12, 14)
        val merchantId = setupCampusMerchant("二饭烤肉", "二饭烤肉群")
        val activity = groupBuys.upsert(
            GroupBuyActivityDraft(
                merchantId = merchantId,
                activityMode = GroupBuyActivityMode.CAMPUS_GROUP_MEAL,
                openAtEpochMillis = epochMillis(sun, 19, 0),
                cutoffAtEpochMillis = epochMillis(mon, 8, 0),
                mealDateEpochDay = sun.toEpochDay(),
                mealSlot = CampusMealSlot.LUNCH,
                summary = "周一午餐跨夜开订",
            ),
        )

        val mon0308 = epochMillis(mon, 3, 8)
        val mon0800 = epochMillis(mon, 8, 0)
        assertThat(HomeGroupSummary.isHomeBookable(activity, mon0308, zone)).isTrue()
        assertThat(HomeGroupSummary.displayMealDate(activity, zone)).isEqualTo(mon)
        assertThat(HomeGroupSummary.isHomeBookable(activity, mon0800, zone)).isFalse()
    }
}
