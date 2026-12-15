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
import com.campuseats.storage.BookingState
import com.campuseats.storage.BookingWindowRule
import com.campuseats.storage.CampusMealSlot
import com.campuseats.storage.CaptureAuditLogRepository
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
class FutureCutoffCaptureTest {

    private val zone = ZoneId.of("Asia/Shanghai")
    private val dec14 = LocalDate.of(2026, 12, 14)
    private lateinit var db: CampusEatsDatabase
    private lateinit var clock: FakeClock
    private lateinit var merchants: MerchantRepository
    private lateinit var groupBuys: GroupBuyRepository
    private lateinit var leads: CaptureLeadRepository
    private lateinit var watchSources: WatchSourceRepository
    private lateinit var auditRepository: CaptureAuditLogRepository

    private fun epochMillis(date: LocalDate, hour: Int, minute: Int): Long =
        date.atTime(hour, minute).atZone(zone).toInstant().toEpochMilli()

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, CampusEatsDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        clock = FakeClock(epochMillis(dec14, 12, 0), zone)
        merchants = MerchantRepository(db, clock)
        groupBuys = GroupBuyRepository(db, clock)
        leads = CaptureLeadRepository(db, clock, groupBuys)
        watchSources = WatchSourceRepository(db, clock)
        auditRepository = CaptureAuditLogRepository(db, clock)
    }

    @After
    fun tearDown() {
        db.close()
    }

    private suspend fun setupMerchant(
        name: String,
        supplyMode: SupplyMode = SupplyMode.CAMPUS_GROUP_MEAL,
        rules: List<BookingWindowRule> = emptyList(),
        parseMode: ParseMode = ParseMode.LOCAL_ONLY,
    ): String {
        val profile = merchants.createMerchant(
            MerchantDraft(name = name, supplyMode = supplyMode, channels = emptyList()),
        )
        if (rules.isNotEmpty()) merchants.updateBookingWindowRules(profile.merchant.id, rules)
        watchSources.save(
            merchantId = profile.merchant.id,
            sourceType = WatchSourceType.GROUP_CHAT,
            sourceName = "${name}群",
            triggerMode = TriggerMode.ANY_NOTIFICATION,
            parseMode = parseMode,
        )
        return profile.merchant.id
    }

    private fun newService(l2Client: L2ParserClient? = null) = GroupBuyCaptureService(
        ocrEngine = FakeOcrEngine(),
        merchants = merchants,
        leadRepository = leads,
        groupBuyRepository = groupBuys,
        clock = clock,
        watchSources = watchSources,
        l2Client = l2Client,
        resolveVision = {
            VisionEnvironment(VisionMode.AUTO, configured = true, VisionSupport.SUPPORTED, isOnline = true)
        },
        imageDataUrlProvider = { "data:image/jpeg;base64,AAAA" },
    )

    @Test
    fun futureCutoff_onlineActivity_updatesCutoffWithoutClosure() = runTest {
        val merchantId = setupMerchant("雪媚娘小铺", SupplyMode.DELIVERY)
        groupBuys.upsertAutoCaptured(
            GroupBuyActivityDraft(
                merchantId = merchantId,
                activityMode = GroupBuyActivityMode.ONLINE_GROUP_BUY,
                openAtEpochMillis = epochMillis(dec14, 10, 0),
                cutoffAtEpochMillis = epochMillis(dec14, 23, 0),
                summary = "线上团",
            ),
        )

        val outcome = newService().ingestNotification(
            groupKey = "雪媚娘小铺群",
            messageId = "m1",
            text = "雪媚娘小铺：今晚 20:30 截单",
            epochMillis = clock.nowEpochMillis(),
        )

        assertThat(outcome).isInstanceOf(GroupBuyCaptureOutcome.CutoffUpdated::class.java)
        val updated = (outcome as GroupBuyCaptureOutcome.CutoffUpdated).activity
        assertThat(updated.cutoffAtEpochMillis).isEqualTo(epochMillis(dec14, 20, 30))
        assertThat(updated.isClosed).isFalse()
        assertThat(groupBuys.observeActivities().first()).hasSize(1)
    }

    @Test
    fun futureCutoff_campusActivity_updatesCutoffAndKeepsSlot() = runTest {
        val merchantId = setupMerchant("二饭烤肉")
        groupBuys.upsertAutoCaptured(
            GroupBuyActivityDraft(
                merchantId = merchantId,
                activityMode = GroupBuyActivityMode.CAMPUS_GROUP_MEAL,
                openAtEpochMillis = epochMillis(dec14, 10, 0),
                cutoffAtEpochMillis = epochMillis(dec14, 13, 30),
                summary = "今日午饭",
                mealDateEpochDay = dec14.toEpochDay(),
                mealSlot = CampusMealSlot.LUNCH,
            ),
        )

        val outcome = newService().ingestNotification(
            groupKey = "二饭烤肉群",
            messageId = "m2",
            text = "二饭烤肉：今天午餐 13:30 截团",
            epochMillis = clock.nowEpochMillis(),
        )

        assertThat(outcome).isInstanceOf(GroupBuyCaptureOutcome.CutoffUpdated::class.java)
        val updated = (outcome as GroupBuyCaptureOutcome.CutoffUpdated).activity
        assertThat(updated.mealSlot).isEqualTo(CampusMealSlot.LUNCH)
        assertThat(updated.isClosed).isFalse()
    }

    @Test
    fun futureCutoff_protectedActivity_keepsManualCutoffAndLandsPendingActivity() = runTest {
        val merchantId = setupMerchant("二饭烤肉")
        val protectedActivity = groupBuys.upsert(
            GroupBuyActivityDraft(
                merchantId = merchantId,
                activityMode = GroupBuyActivityMode.CAMPUS_GROUP_MEAL,
                openAtEpochMillis = epochMillis(dec14, 10, 0),
                cutoffAtEpochMillis = epochMillis(dec14, 13, 30),
                summary = "人工锁定",
                mealDateEpochDay = dec14.toEpochDay(),
                mealSlot = CampusMealSlot.LUNCH,
            ),
        )

        val outcome = newService().ingestNotification(
            groupKey = "二饭烤肉群",
            messageId = "m3",
            text = "二饭烤肉：今天午餐 13:30 截团",
            epochMillis = clock.nowEpochMillis(),
        )

        // 人工锁定不被覆盖；既存活动保持未关闭，原文落待核实活动。
        val stillProtected = groupBuys.observeActivities().first().first { it.id == protectedActivity.id }
        assertThat(stillProtected.cutoffAtEpochMillis).isEqualTo(epochMillis(dec14, 13, 30))
        assertThat(stillProtected.isClosed).isFalse()
        assertThat(outcome).isInstanceOf(GroupBuyCaptureOutcome.AutoPromoted::class.java)
    }

    @Test
    fun futureCutoff_multipleCandidates_doesNotCloseAny() = runTest {
        val merchantId = setupMerchant("二饭烤肉")
        repeat(2) {
            groupBuys.upsertAutoCaptured(
                GroupBuyActivityDraft(
                    merchantId = merchantId,
                    activityMode = GroupBuyActivityMode.CAMPUS_GROUP_MEAL,
                    openAtEpochMillis = epochMillis(dec14, 10, 0),
                    cutoffAtEpochMillis = epochMillis(dec14, 13, 30),
                    summary = "午饭场次$it",
                    mealDateEpochDay = dec14.toEpochDay(),
                    mealSlot = CampusMealSlot.LUNCH,
                    bookingKey = "接龙$it",
                ),
            )
        }

        val outcome = newService().ingestNotification(
            groupKey = "二饭烤肉群",
            messageId = "m4",
            text = "二饭烤肉：今天午餐 13:30 截团",
            epochMillis = clock.nowEpochMillis(),
        )

        assertThat(outcome).isNotInstanceOf(GroupBuyCaptureOutcome.ClosedExisting::class.java)
        assertThat(groupBuys.observeActivities().first().all { !it.isClosed }).isTrue()

        // ≥2 场无法唯一定位：绝不联动停接、不落停接线索；原文单独落一条待核实开团活动，
        // 既有两场保持原样、不被归并改写。
        assertThat(outcome).isInstanceOf(GroupBuyCaptureOutcome.AutoPromoted::class.java)
        assertThat(leads.observePendingLeads().first()).isEmpty()
        val activities = groupBuys.observeActivities().first()
        val candidates = activities.filter { it.summary?.startsWith("午饭场次") == true }
        assertThat(candidates).hasSize(2)
        assertThat(candidates.all { it.bookingState == BookingState.ACCEPTING }).isTrue()
        val pending = activities.single { it.bookingState == BookingState.UNKNOWN }
        assertThat(pending.summary).contains("今天午餐 13:30 截团")
        assertThat(pending.isClosed).isFalse()
    }

    @Test
    fun futureCutoff_noCandidates_landsPendingActivityKeepingRawText() = runTest {
        setupMerchant("二饭烤肉")

        val outcome = newService().ingestNotification(
            groupKey = "二饭烤肉群",
            messageId = "m9",
            text = "二饭烤肉：今天午餐 13:30 截团",
            epochMillis = clock.nowEpochMillis(),
        )

        assertThat(outcome).isNotInstanceOf(GroupBuyCaptureOutcome.ClosedExisting::class.java)
        assertThat(outcome).isInstanceOf(GroupBuyCaptureOutcome.AutoPromoted::class.java)
        assertThat(leads.observePendingLeads().first()).isEmpty()
        val activities = groupBuys.observeActivities().first()
        assertThat(activities).hasSize(1)
        val pending = activities.single()
        assertThat(pending.bookingState).isEqualTo(BookingState.UNKNOWN)
        assertThat(pending.summary).contains("今天午餐 13:30 截团")
        assertThat(pending.isClosed).isFalse()
    }

    @Test
    fun pureStopWithoutFutureCutoff_closesUniqueActivity() = runTest {
        val merchantId = setupMerchant("二饭烤肉")
        groupBuys.upsert(
            GroupBuyActivityDraft(
                merchantId = merchantId,
                activityMode = GroupBuyActivityMode.CAMPUS_GROUP_MEAL,
                openAtEpochMillis = epochMillis(dec14, 10, 0),
                cutoffAtEpochMillis = epochMillis(dec14, 13, 30),
                summary = "今日午饭",
                mealDateEpochDay = dec14.toEpochDay(),
                mealSlot = CampusMealSlot.LUNCH,
            ),
        )

        val outcome = newService().ingestNotification(
            groupKey = "二饭烤肉群",
            messageId = "m5",
            text = "二饭烤肉：满员停接",
            epochMillis = clock.nowEpochMillis(),
        )

        assertThat(outcome).isInstanceOf(GroupBuyCaptureOutcome.ClosedExisting::class.java)
        assertThat(groupBuys.observeActivities().first().all { it.isClosed }).isTrue()
    }

    @Test
    fun pureFulfillmentNotice_isIgnoredWithoutActivity() = runTest {
        setupMerchant("二饭烤肉")

        val outcome = newService().ingestNotification(
            groupKey = "二饭烤肉群",
            messageId = "m6",
            text = "二饭马上到",
            epochMillis = clock.nowEpochMillis(),
        )

        assertThat(outcome).isEqualTo(GroupBuyCaptureOutcome.FulfillmentIgnored)
        assertThat(groupBuys.observeActivities().first()).isEmpty()
        assertThat(leads.observePendingLeads().first()).isEmpty()
    }

    @Test
    fun openAnnouncementWithCutoffAndPickup_isStillCaptured() = runTest {
        setupMerchant("三饭汉堡")

        val outcome = newService().ingestNotification(
            groupKey = "三饭汉堡群",
            messageId = "m7",
            text = "开始接龙，19:30 截单，20:00 三饭取餐",
            epochMillis = clock.nowEpochMillis(),
        )

        assertThat(outcome).isNotEqualTo(GroupBuyCaptureOutcome.FulfillmentIgnored)
        assertThat(outcome).isNotEqualTo(GroupBuyCaptureOutcome.Ignored)
        val activities = groupBuys.observeActivities().first()
        assertThat(activities).hasSize(1)
        assertThat(activities.single().cutoffAtEpochMillis).isEqualTo(epochMillis(dec14, 19, 30))
        assertThat(activities.single().pickupAtEpochMillis).isEqualTo(epochMillis(dec14, 20, 0))
    }

    @Test
    fun hostedOutboundPrompt_instructsFutureCutoffMerge_fulfillmentSkip_andOnlineNoSlot() = runTest {
        setupMerchant("幸福小院", parseMode = ParseMode.AI_HOSTED)
        val capturedInputs = mutableListOf<ParseInput>()
        val fakeL2 = object : L2ParserClient {
            override suspend fun parse(input: ParseInput): Result<String> {
                capturedInputs += input
                return Result.success("""{"actions":[{"action":"SKIP"}]}""")
            }
        }
        val service = newService(fakeL2)

        service.ingestHostedBatch(
            HostedBatchRequest(
                sourceKey = "幸福小院群",
                current = listOf(
                    HostedBatchMessage("m8", "明天 11:30 截单", clock.nowEpochMillis(), null, false),
                ),
                history = emptyList(),
            ),
        )

        assertThat(capturedInputs).hasSize(1)
        val prompt = capturedInputs[0].systemPrompt
        assertThat(prompt).contains("MERGE_UPDATE")
        assertThat(prompt).contains("cutoffAt")
        assertThat(prompt).contains("STOP_CLOSE")
        assertThat(prompt).contains("SKIP")
        assertThat(prompt).contains("线上团购")
    }
}
