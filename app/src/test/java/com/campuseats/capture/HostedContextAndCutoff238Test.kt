package com.campuseats.capture

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.campuseats.core.VisionEnvironment
import com.campuseats.core.VisionMode
import com.campuseats.core.VisionSupport
import com.campuseats.notify.HostedBatchMessage
import com.campuseats.notify.HostedBatchRequest
import com.campuseats.parser.L2ParserClient
import com.campuseats.parser.ParseInput
import com.campuseats.parser.ParseMode
import com.campuseats.parser.TriggerMode
import com.campuseats.parser.WatchSourceType
import com.campuseats.storage.BookingRepeat
import com.campuseats.storage.BookingWindowRule
import com.campuseats.storage.CampusMealSlot
import com.campuseats.storage.CaptureLeadRepository
import com.campuseats.storage.GroupBuyActivityDraft
import com.campuseats.storage.GroupBuyActivityMode
import com.campuseats.storage.GroupBuyRepository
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
class HostedContextAndCutoff238Test {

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
        val today = LocalDate.of(2026, 12, 13)
        clock = FakeClock(epochMillis(today, 20, 30), zone)
        merchants = MerchantRepository(db, clock)
        groupBuys = GroupBuyRepository(db, clock)
        leads = CaptureLeadRepository(db, clock, groupBuys)
        watchSources = WatchSourceRepository(db, clock)
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun ac1_ac2_hostedAndVisionPayloads_includeWindowsRuleNoteAndTodayClosed_andRoutePostCutoff() = runTest {
        val today = LocalDate.of(2026, 12, 13)
        val tomorrow = today.plusDays(1)
        val profile = merchants.createMerchant(
            MerchantDraft(
                name = "幸福小院",
                supplyMode = SupplyMode.CAMPUS_GROUP_MEAL,
                notes = "私人备注绝不外发",
                ruleNote = "前晚20点开明日午饭，11:30截单",
                channels = emptyList(),
            ),
        )
        merchants.updateBookingWindowRules(
            profile.merchant.id,
            listOf(
                BookingWindowRule(
                    id = "w-lunch",
                    slot = CampusMealSlot.LUNCH,
                    repeat = BookingRepeat.DAILY,
                    openMinuteOfDay = 20 * 60,
                    cutoffMinuteOfDay = 11 * 60 + 30,
                    openDayOffset = 1,
                ),
            ),
        )
        watchSources.save(
            merchantId = profile.merchant.id,
            sourceName = "幸福小院群",
            sourceType = WatchSourceType.GROUP_CHAT,
            triggerMode = TriggerMode.ANY_NOTIFICATION,
            parseMode = ParseMode.AI_HOSTED,
        )
        // Seed today's already-cut-off lunch activity (cutoff 11:30 < now 20:30).
        val todayLunch = groupBuys.upsert(
            GroupBuyActivityDraft(
                merchantId = profile.merchant.id,
                activityMode = GroupBuyActivityMode.CAMPUS_GROUP_MEAL,
                openAtEpochMillis = epochMillis(today, 9, 0),
                cutoffAtEpochMillis = epochMillis(today, 11, 30),
                pickupAtEpochMillis = epochMillis(today, 12, 10),
                summary = "今日午饭双拼",
                mealDateEpochDay = today.toEpochDay(),
                mealSlot = CampusMealSlot.LUNCH,
                mealDateResolved = true,
                mealSlotResolved = true,
            ),
        )

        val capturedInputs = mutableListOf<ParseInput>()
        var nextReply = """
            {"actions":[{"action":"CREATE","confidence":"HIGH","supplyMode":"CAMPUS_GROUP_MEAL","openAt":"2026-12-13 20:30","cutoffAt":"2026-12-14 11:30","pickupAt":"2026-12-14 12:10","summary":"明日午饭新开团"}]}
        """.trimIndent()
        val fakeL2 = object : L2ParserClient {
            override suspend fun parse(input: ParseInput): Result<String> {
                capturedInputs += input
                return Result.success(nextReply)
            }
        }
        val service = GroupBuyCaptureService(
            ocrEngine = FakeOcrEngine(),
            merchants = merchants,
            leadRepository = leads,
            groupBuyRepository = groupBuys,
            clock = clock,
            watchSources = watchSources,
            l2Client = fakeL2,
            resolveVision = {
                VisionEnvironment(
                    mode = VisionMode.AUTO,
                    configured = true,
                    support = VisionSupport.SUPPORTED,
                    isOnline = true,
                )
            },
            imageDataUrlProvider = { "data:image/jpeg;base64,AAAA" },
        )

        // 1) Hosted batch with dateless open-group message after today's lunch cutoff -> routes to tomorrow's lunch.
        service.ingestHostedBatch(
            HostedBatchRequest(
                sourceKey = "幸福小院群",
                current = listOf(
                    HostedBatchMessage("m1", "开团啦，双拼饭接龙下单", clock.nowEpochMillis(), null, false),
                ),
                history = emptyList(),
            ),
        )
        assertThat(capturedInputs).hasSize(1)
        val hostedPayload = capturedInputs[0].text
        assertThat(hostedPayload).contains("20:00 开订→11:30 截单")
        assertThat(hostedPayload).contains("前晚20点开明日午饭，11:30截单")
        assertThat(hostedPayload).contains("今日已截团/已结束活动")
        assertThat(hostedPayload).contains("今日午饭双拼")
        assertThat(hostedPayload).doesNotContain("私人备注绝不外发")

        val allAfterOpen = groupBuys.observeActivities().first()
        assertThat(allAfterOpen).hasSize(2)
        assertThat(allAfterOpen.any { it.id == todayLunch.id && it.summary == "今日午饭双拼" }).isTrue()
        assertThat(allAfterOpen.any { it.mealDateEpochDay == tomorrow.toEpochDay() }).isTrue()

        // 2) Pure pickup reminder -> SKIP, no new activity created.
        nextReply = """{"actions":[{"action":"SKIP"}]}"""
        service.ingestHostedBatch(
            HostedBatchRequest(
                sourceKey = "幸福小院群",
                current = listOf(
                    HostedBatchMessage("m2", "餐到了，请到三饭外卖柜取餐", clock.nowEpochMillis() + 1000, null, false),
                ),
                history = emptyList(),
            ),
        )
        assertThat(groupBuys.observeActivities().first()).hasSize(2)

        // 3) Active AI Vision payload also contains booking window summary + ruleNote (and no private notes).
        nextReply = "幸福小院 明天 11:30 截单 双拼饭"
        service.analyzeScreenshot("content://test/poster.jpg")
        assertThat(capturedInputs).hasSize(3)
        val visionPayload = capturedInputs[2].text
        assertThat(visionPayload).contains("20:00 开订→11:30 截单")
        assertThat(visionPayload).contains("前晚20点开明日午饭，11:30截单")
        assertThat(visionPayload).doesNotContain("私人备注绝不外发")
    }

    @Test
    fun ac3_localRules_afterTodayCutoff_createsNextWindowSessionOrNewSessionWithoutOverwritingClosed() = runTest {
        val today = LocalDate.of(2026, 12, 13)
        val tomorrow = today.plusDays(1)
        val profile = merchants.createMerchant(
            MerchantDraft(
                name = "大麦三明治",
                supplyMode = SupplyMode.CAMPUS_GROUP_MEAL,
                channels = emptyList(),
            ),
        )
        merchants.updateBookingWindowRules(
            profile.merchant.id,
            listOf(
                BookingWindowRule(
                    id = "w-lunch",
                    slot = CampusMealSlot.LUNCH,
                    repeat = BookingRepeat.DAILY,
                    openMinuteOfDay = 20 * 60,
                    cutoffMinuteOfDay = 11 * 60 + 30,
                    openDayOffset = 1,
                ),
            ),
        )
        watchSources.save(
            merchantId = profile.merchant.id,
            sourceName = "大麦订餐群",
            sourceType = WatchSourceType.GROUP_CHAT,
            signalCreatesActivity = true,
            triggerMode = TriggerMode.ANY_NOTIFICATION,
            parseMode = ParseMode.LOCAL_ONLY,
        )
        // Seed today's lunch at 09:00 (before its 11:30 cutoff).
        clock.setMillis(epochMillis(today, 9, 0))
        val todayLunch = groupBuys.upsert(
            GroupBuyActivityDraft(
                merchantId = profile.merchant.id,
                activityMode = GroupBuyActivityMode.CAMPUS_GROUP_MEAL,
                openAtEpochMillis = epochMillis(today, 9, 0),
                cutoffAtEpochMillis = epochMillis(today, 11, 30),
                pickupAtEpochMillis = epochMillis(today, 12, 0),
                summary = "今日午饭三明治",
                mealDateEpochDay = today.toEpochDay(),
                mealSlot = CampusMealSlot.LUNCH,
                mealDateResolved = true,
                mealSlotResolved = true,
            ),
        )

        val service = GroupBuyCaptureService(
            ocrEngine = FakeOcrEngine(),
            merchants = merchants,
            leadRepository = leads,
            groupBuyRepository = groupBuys,
            clock = clock,
            watchSources = watchSources,
        )

        // Case A: 20:30 (inside tomorrow's lunch booking window 20:00..11:30) -> creates tomorrow's lunch activity.
        clock.setMillis(epochMillis(today, 20, 30))
        val outA = service.ingestNotification(
            groupKey = "大麦订餐群",
            messageId = "m-next",
            text = "大麦三明治：开团接龙啦",
            epochMillis = clock.nowEpochMillis(),
        )
        assertThat(outA).isInstanceOf(GroupBuyCaptureOutcome.AutoPromoted::class.java)
        val afterA = groupBuys.observeActivities().first()
        assertThat(afterA).hasSize(2)
        assertThat(afterA.first { it.id == todayLunch.id }.summary).isEqualTo("今日午饭三明治")
        assertThat(afterA.any { it.id != todayLunch.id && it.mealDateEpochDay == tomorrow.toEpochDay() && it.mealSlot == CampusMealSlot.LUNCH }).isTrue()

        // Case B: 12:30 (after 11:30 cutoff, NOT inside any booking window) -> never overwrites/merges into cut-off lunch!
        clock.setMillis(epochMillis(today, 12, 30))
        val outB = service.ingestNotification(
            groupKey = "大麦订餐群",
            messageId = "m-extra",
            text = "大麦三明治：加开一场开团接龙",
            epochMillis = clock.nowEpochMillis(),
        )
        assertThat(outB).isInstanceOf(GroupBuyCaptureOutcome.AutoPromoted::class.java)
        val afterB = groupBuys.observeActivities().first()
        assertThat(afterB).hasSize(3)
        assertThat(afterB.first { it.id == todayLunch.id }.summary).isEqualTo("今日午饭三明治")
    }
}
