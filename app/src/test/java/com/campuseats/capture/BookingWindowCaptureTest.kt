package com.campuseats.capture

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.campuseats.parser.WatchSourceType
import com.campuseats.storage.CampusMealSlot
import com.campuseats.storage.CaptureLeadRepository
import com.campuseats.storage.ChannelEntryDraft
import com.campuseats.storage.GroupBuyActivityDraft
import com.campuseats.storage.GroupBuyDisposition
import com.campuseats.storage.GroupBuyRepository
import com.campuseats.storage.MealBookingWindow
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
import java.time.LocalDate
import java.time.ZoneId

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class BookingWindowCaptureTest {

    private lateinit var database: CampusEatsDatabase
    private lateinit var clock: FakeClock
    private lateinit var merchants: MerchantRepository
    private lateinit var groupBuys: GroupBuyRepository
    private lateinit var leadRepository: CaptureLeadRepository
    private lateinit var ocrEngine: FakeOcrEngine

    private val zone: ZoneId = ZoneId.of("Asia/Shanghai")

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        database = Room.inMemoryDatabaseBuilder(context, CampusEatsDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        clock = FakeClock(1_760_000_000_000L)
        merchants = MerchantRepository(database, clock)
        groupBuys = GroupBuyRepository(database, clock)
        leadRepository = CaptureLeadRepository(database, clock, groupBuys)
        ocrEngine = FakeOcrEngine()
    }

    @After
    fun tearDown() {
        database.close()
    }

    private fun millis(y: Int, m: Int, d: Int, h: Int, minute: Int): Long =
        LocalDate.of(y, m, d).atTime(h, minute).atZone(zone).toInstant().toEpochMilli()

    private suspend fun createMerchant(name: String, supplyMode: SupplyMode = SupplyMode.CAMPUS_GROUP_MEAL) =
        merchants.createMerchant(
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
                    )
                ),
            )
        )

    private suspend fun seedOpenActivity(
        merchantId: String,
        date: Long?,
        slot: CampusMealSlot?,
        key: String? = null,
        summary: String = "种子活动",
    ) = groupBuys.upsertAutoCaptured(
        GroupBuyActivityDraft(
            merchantId = merchantId,
            openAtEpochMillis = clock.nowEpochMillis() - 3_600_000L,
            cutoffAtEpochMillis = clock.nowEpochMillis() + 3_600_000L,
            summary = summary,
            mealDateEpochDay = date,
            mealSlot = slot,
            bookingKey = key,
        )
    )!!

    private fun serviceWith(
        dismissal: GroupBuyDismissalPort = NoOpGroupBuyDismissalPort,
        savedPort: GroupBuyActivitySavePort = NoOpGroupBuyActivitySavePort,
    ) = GroupBuyCaptureService(
        ocrEngine = ocrEngine,
        merchants = merchants,
        leadRepository = leadRepository,
        groupBuyRepository = groupBuys,
        clock = clock,
        dismissalPort = dismissal,
        activitySavedPort = savedPort,
    )

    private suspend fun boboWindows(merchantId: String) {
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
    fun countdown_uniqueMatch_updatesCutoff_keepsAccepting_reschedulesReminder() = runTest {
        val merchant = createMerchant("波波团餐")
        boboWindows(merchant.merchant.id)
        val lunch = seedOpenActivity(
            merchant.merchant.id,
            LocalDate.of(2025, 10, 10).toEpochDay(),
            CampusMealSlot.LUNCH,
        )
        clock.setMillis(millis(2025, 10, 10, 10, 25))

        val saved = mutableListOf<String>()
        val subject = serviceWith(savedPort = object : GroupBuyActivitySavePort {
            override suspend fun onActivitySaved(activityId: String) { saved += activityId }
        })

        val outcome = subject.ingestNotification("g", "m1", "波波团餐：还有 10 分钟截单", clock.nowEpochMillis())

        assertThat(outcome).isInstanceOf(GroupBuyCaptureOutcome.CutoffUpdated::class.java)
        val updated = groupBuys.getActivity(lunch.id)!!
        assertThat(updated.cutoffAtEpochMillis).isEqualTo(millis(2025, 10, 10, 10, 35))
        assertThat(updated.isAccepting).isTrue()
        assertThat(updated.bookingState).isEqualTo(com.campuseats.storage.BookingState.ACCEPTING)
        assertThat(updated.cutoffIsEstimated).isFalse()
        assertThat(saved).containsExactly(lunch.id)
    }

    @Test
    fun explicitClose_resolverPicksDinner_closesOnlyDinner_keepsLunchOpen() = runTest {
        val merchant = createMerchant("波波团餐")
        boboWindows(merchant.merchant.id)
        val lunch = seedOpenActivity(
            merchant.merchant.id,
            LocalDate.of(2025, 10, 10).toEpochDay(),
            CampusMealSlot.LUNCH,
        )
        val dinner = seedOpenActivity(
            merchant.merchant.id,
            LocalDate.of(2025, 10, 10).toEpochDay(),
            CampusMealSlot.DINNER,
            summary = "晚餐另一场",
        )
        clock.setMillis(millis(2025, 10, 10, 13, 0))

        val dismissed = mutableListOf<String>()
        val dismissal = object : GroupBuyDismissalPort {
            override suspend fun dismissActivity(activityId: String) { dismissed += activityId }
        }
        val subject = serviceWith(dismissal = dismissal)

        val outcome = subject.ingestNotification("g", "m1", "波波团餐：已停接", clock.nowEpochMillis())

        assertThat(outcome).isInstanceOf(GroupBuyCaptureOutcome.ClosedExisting::class.java)
        assertThat(groupBuys.getActivity(dinner.id)!!.isClosed).isTrue()
        assertThat(groupBuys.getActivity(lunch.id)!!.isClosed).isFalse()
        assertThat(dismissed).containsExactly(dinner.id)
    }

    @Test
    fun explicitClose_singleOpenActivity_closesItAndDismissesReminder() = runTest {
        val merchant = createMerchant("波波团餐")
        val lunch = seedOpenActivity(
            merchant.merchant.id,
            LocalDate.of(2025, 10, 10).toEpochDay(),
            CampusMealSlot.LUNCH,
        )
        clock.setMillis(millis(2025, 10, 10, 10, 31))

        val dismissed = mutableListOf<String>()
        val dismissal = object : GroupBuyDismissalPort {
            override suspend fun dismissActivity(activityId: String) { dismissed += activityId }
        }
        val subject = serviceWith(dismissal = dismissal)

        val outcome = subject.ingestNotification("g", "m1", "波波团餐：现在停接", clock.nowEpochMillis())

        assertThat(outcome).isInstanceOf(GroupBuyCaptureOutcome.ClosedExisting::class.java)
        assertThat(groupBuys.getActivity(lunch.id)!!.isClosed).isTrue()
        assertThat(dismissed).containsExactly(lunch.id)
    }

    @Test
    fun ambiguousScope_closeLandsLead_leavesAllActivitiesOpen() = runTest {
        val merchant = createMerchant("波波团餐")
        val first = seedOpenActivity(merchant.merchant.id, LocalDate.of(2025, 10, 10).toEpochDay(), CampusMealSlot.LUNCH)
        val second = seedOpenActivity(merchant.merchant.id, LocalDate.of(2025, 10, 10).toEpochDay(), CampusMealSlot.DINNER)
        clock.setMillis(millis(2025, 10, 10, 13, 0))

        val subject = serviceWith()
        val outcome = subject.ingestNotification("g", "m1", "波波团餐：现在停接", clock.nowEpochMillis())

        assertThat(outcome).isInstanceOf(GroupBuyCaptureOutcome.LeadCreated::class.java)
        assertThat(groupBuys.getActivity(first.id)!!.isClosed).isFalse()
        assertThat(groupBuys.getActivity(second.id)!!.isClosed).isFalse()
    }

    @Test
    fun manuallyEditedActivity_countdownAndCloseDoNotOverwriteIt() = runTest {
        val merchant = createMerchant("波波团餐")
        val manual = groupBuys.upsert(
            GroupBuyActivityDraft(
                merchantId = merchant.merchant.id,
                openAtEpochMillis = clock.nowEpochMillis() - 3_600_000L,
                cutoffAtEpochMillis = clock.nowEpochMillis() + 3_600_000L,
                summary = "人工确认场次",
                mealDateEpochDay = LocalDate.of(2025, 10, 10).toEpochDay(),
                mealSlot = CampusMealSlot.LUNCH,
            )
        )!!
        val originalCutoff = groupBuys.getActivity(manual.id)!!.cutoffAtEpochMillis
        clock.setMillis(millis(2025, 10, 10, 10, 25))

        val subject = serviceWith()
        val countdown = subject.ingestNotification("g", "m1", "波波团餐：还有 10 分钟截单", clock.nowEpochMillis())
        assertThat(countdown).isInstanceOf(GroupBuyCaptureOutcome.LeadCreated::class.java)

        val close = subject.ingestNotification("g", "m2", "波波团餐：已停接", clock.nowEpochMillis())
        assertThat(close).isInstanceOf(GroupBuyCaptureOutcome.LeadCreated::class.java)

        val reloaded = groupBuys.getActivity(manual.id)!!
        assertThat(reloaded.manuallyEdited).isTrue()
        assertThat(reloaded.cutoffAtEpochMillis).isEqualTo(originalCutoff)
        assertThat(reloaded.isClosed).isFalse()
    }

    @Test
    fun otherMerchantActivitiesAreUnaffectedByThisMerchantWindow() = runTest {
        val merchantA = createMerchant("商家A")
        boboWindows(merchantA.merchant.id)
        val activityA = seedOpenActivity(
            merchantA.merchant.id,
            LocalDate.of(2025, 10, 10).toEpochDay(),
            CampusMealSlot.LUNCH,
        )
        val merchantB = createMerchant("商家B")
        val activityB = seedOpenActivity(
            merchantB.merchant.id,
            LocalDate.of(2025, 10, 10).toEpochDay(),
            CampusMealSlot.LUNCH,
        )
        val originalACutoff = groupBuys.getActivity(activityA.id)!!.cutoffAtEpochMillis
        clock.setMillis(millis(2025, 10, 10, 10, 25))

        val subject = serviceWith()
        // 归属到 B 的倒计时只允许更新 B 自己的唯一开放场次，不得碰到 A 的场次或 A 的窗口推断。
        subject.ingestNotification("g", "m1", "商家B：还有 10 分钟截单", clock.nowEpochMillis())

        val reloadedA = groupBuys.getActivity(activityA.id)!!
        assertThat(reloadedA.cutoffAtEpochMillis).isEqualTo(originalACutoff)
        assertThat(reloadedA.isClosed).isFalse()
        assertThat(groupBuys.getActivity(activityB.id)!!.merchantId).isEqualTo(merchantB.merchant.id)
    }

    @Test
    fun independentBookingKeysAreNotMergedByScopeLookup() = runTest {
        val merchant = createMerchant("波波团餐")
        val date = LocalDate.of(2025, 10, 10).toEpochDay()
        val first = seedOpenActivity(merchant.merchant.id, date, CampusMealSlot.LUNCH, key = "接龙一")
        val second = seedOpenActivity(merchant.merchant.id, date, CampusMealSlot.LUNCH, key = "接龙二")

        val matchedFirst = groupBuys.locateOpenActivities(merchant.merchant.id, date, CampusMealSlot.LUNCH, "接龙一")
        assertThat(matchedFirst.map { it.id }).containsExactly(first.id)

        val matchedSecond = groupBuys.locateOpenActivities(merchant.merchant.id, date, CampusMealSlot.LUNCH, "接龙二")
        assertThat(matchedSecond.map { it.id }).containsExactly(second.id)

        val allForKeylessScope = groupBuys.locateOpenActivities(merchant.merchant.id, date, CampusMealSlot.LUNCH, null)
        assertThat(allForKeylessScope.map { it.id }.toSet()).containsExactly(first.id, second.id)
    }

    @Test
    fun countdownWithoutBoundMerchant_landsSilentLead() = runTest {
        clock.setMillis(millis(2025, 10, 10, 10, 25))
        val subject = serviceWith()

        val outcome = subject.ingestNotification("g", "m1", "某陌生群：还有 10 分钟截单", clock.nowEpochMillis())

        assertThat(outcome).isInstanceOf(GroupBuyCaptureOutcome.LeadCreated::class.java)
        assertThat((outcome as GroupBuyCaptureOutcome.LeadCreated).silent).isTrue()
        assertThat(groupBuys.observeActivities().first()).isEmpty()
    }

    @Test
    fun watchedSourceWithoutSpecificTime_staysLeadAndDoesNotGuessSession() = runTest {
        val merchant = createMerchant("波波团餐")
        boboWindows(merchant.merchant.id)
        val watchSources = WatchSourceRepository(database, clock)
        watchSources.save(
            merchantId = merchant.merchant.id,
            sourceName = "波波福利群",
            sourceType = WatchSourceType.GROUP_CHAT,
        )
        clock.setMillis(millis(2025, 10, 9, 19, 0))

        val watched = GroupBuyCaptureService(
            ocrEngine = ocrEngine,
            merchants = merchants,
            leadRepository = leadRepository,
            groupBuyRepository = groupBuys,
            clock = clock,
            watchSources = watchSources,
        )
        watched.ingestNotification(
            "bobo-group", "m1", "波波团餐：午餐开订", clock.nowEpochMillis(),
        )

        // 无具体时刻的校园团餐仍不自动建场；窗口推断只在落草稿 / 定位时补缺，不放宽晋升门槛。
        assertThat(groupBuys.observeActivities().first()).isEmpty()
    }
}
