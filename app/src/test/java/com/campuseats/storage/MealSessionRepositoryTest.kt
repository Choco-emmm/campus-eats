package com.campuseats.storage

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.campuseats.storage.db.CampusEatsDatabase
import com.campuseats.storage.db.GroupBuyActivityEntity
import com.campuseats.testutil.FakeClock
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

/**
 * 按用餐日建团的仓储归场与可订状态回归：跨午夜归场、独立接龙分别成场、
 * 每周团餐逐日独立、未知截单、旧活动含糊保留与人工补充。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class MealSessionRepositoryTest {

    private lateinit var database: CampusEatsDatabase
    private lateinit var clock: FakeClock
    private lateinit var merchants: MerchantRepository
    private lateinit var repository: GroupBuyRepository
    private lateinit var leads: CaptureLeadRepository

    private val zone: ZoneId = ZoneId.of("Asia/Shanghai")
    private val today: LocalDate = LocalDate.of(2025, 10, 9)

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        database = Room.inMemoryDatabaseBuilder(context, CampusEatsDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        clock = FakeClock(1_760_000_000_000L) // 2025-10-09 14:13 CST
        merchants = MerchantRepository(database, clock)
        repository = GroupBuyRepository(database, clock)
        leads = CaptureLeadRepository(database, clock, repository)
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun previousEveningOpen_nextDayLunch_attributedToNextDay() = runTest {
        val merchant = createMerchant()
        val mealDay = today.plusDays(1)
        val activity = repository.upsert(
            GroupBuyActivityDraft(
                merchantId = merchant.merchant.id,
                activityMode = GroupBuyActivityMode.CAMPUS_GROUP_MEAL,
                openAtEpochMillis = at(today, 19, 0),
                cutoffAtEpochMillis = at(mealDay, 10, 30),
                pickupAtEpochMillis = at(mealDay, 12, 0),
                summary = "前晚开订次日午餐",
            )
        )

        assertThat(activity.mealDateEpochDay).isEqualTo(mealDay.toEpochDay())
        assertThat(activity.mealSlot).isEqualTo(CampusMealSlot.LUNCH)
    }

    @Test
    fun crossMidnightNotifications_sameMealMergeIntoOneActivity() = runTest {
        val merchant = createMerchant()
        val mealDay = today.plusDays(1)

        val first = repository.upsertAutoCaptured(
            GroupBuyActivityDraft(
                merchantId = merchant.merchant.id,
                activityMode = GroupBuyActivityMode.CAMPUS_GROUP_MEAL,
                openAtEpochMillis = at(today, 23, 50),
                pickupAtEpochMillis = at(mealDay, 12, 0),
                summary = "跨午夜接龙",
            )
        )
        val second = repository.upsertAutoCaptured(
            GroupBuyActivityDraft(
                merchantId = merchant.merchant.id,
                activityMode = GroupBuyActivityMode.CAMPUS_GROUP_MEAL,
                openAtEpochMillis = at(mealDay, 0, 10),
                pickupAtEpochMillis = at(mealDay, 12, 0),
                summary = "跨午夜接龙补发",
            )
        )

        assertThat(first?.id).isEqualTo(second?.id)
        val all = database.groupBuyActivityDao().listByMerchant(merchant.merchant.id)
        assertThat(all).hasSize(1)
        val merged = all.first().toDomain()
        assertThat(merged.mealDateEpochDay).isEqualTo(mealDay.toEpochDay())
        assertThat(merged.mealSlot).isEqualTo(CampusMealSlot.LUNCH)
    }

    @Test
    fun independentBookings_sameMealStaySeparateActivities() = runTest {
        val merchant = createMerchant()
        val mealDay = today.plusDays(1)

        repository.upsertAutoCaptured(
            GroupBuyActivityDraft(
                merchantId = merchant.merchant.id,
                activityMode = GroupBuyActivityMode.CAMPUS_GROUP_MEAL,
                pickupAtEpochMillis = at(mealDay, 12, 0),
                bookingKey = "link-a",
                summary = "第一条接龙",
            )
        )
        repository.upsertAutoCaptured(
            GroupBuyActivityDraft(
                merchantId = merchant.merchant.id,
                activityMode = GroupBuyActivityMode.CAMPUS_GROUP_MEAL,
                pickupAtEpochMillis = at(mealDay, 12, 0),
                bookingKey = "link-b",
                summary = "第二条接龙",
            )
        )

        val all = database.groupBuyActivityDao().listByMerchant(merchant.merchant.id)
        assertThat(all).hasSize(2)
        val keys = all.map { it.bookingKey }.toSet()
        assertThat(keys).containsExactly("link-a", "link-b")
    }

    @Test
    fun weeklyMeals_eachDayIndependentActivityWithOwnTimes() = runTest {
        val merchant = createMerchant()
        val monday = LocalDate.of(2025, 10, 13)
        val wednesday = LocalDate.of(2025, 10, 15)

        repository.upsert(
            GroupBuyActivityDraft(
                merchantId = merchant.merchant.id,
                activityMode = GroupBuyActivityMode.CAMPUS_GROUP_MEAL,
                openAtEpochMillis = at(monday, 8, 0),
                cutoffAtEpochMillis = at(monday, 10, 30),
                pickupAtEpochMillis = at(monday, 12, 0),
                summary = "周一午餐",
            )
        )
        repository.upsert(
            GroupBuyActivityDraft(
                merchantId = merchant.merchant.id,
                activityMode = GroupBuyActivityMode.CAMPUS_GROUP_MEAL,
                openAtEpochMillis = at(wednesday, 11, 0),
                cutoffAtEpochMillis = at(wednesday, 17, 30),
                pickupAtEpochMillis = at(wednesday, 18, 0),
                summary = "周三晚餐",
            )
        )

        val all = database.groupBuyActivityDao().listByMerchant(merchant.merchant.id)
        assertThat(all).hasSize(2)
        val mondayActivity = all.first { it.mealDateEpochDay == monday.toEpochDay() }.toDomain()
        val wednesdayActivity = all.first { it.mealDateEpochDay == wednesday.toEpochDay() }.toDomain()
        assertThat(mondayActivity.mealSlot).isEqualTo(CampusMealSlot.LUNCH)
        assertThat(wednesdayActivity.mealSlot).isEqualTo(CampusMealSlot.DINNER)
        assertThat(mondayActivity.pickupAtEpochMillis).isEqualTo(at(monday, 12, 0))
        assertThat(wednesdayActivity.pickupAtEpochMillis).isEqualTo(at(wednesday, 18, 0))
        assertThat(mondayActivity.id).isNotEqualTo(wednesdayActivity.id)
    }

    @Test
    fun acceptingWithoutCutoff_keepsNullAndShowsGroupNoticeLabel() = runTest {
        val merchant = createMerchant()
        val activity = repository.upsert(
            GroupBuyActivityDraft(
                merchantId = merchant.merchant.id,
                activityMode = GroupBuyActivityMode.CAMPUS_GROUP_MEAL,
                pickupAtEpochMillis = at(today, 12, 0),
                bookingState = BookingState.ACCEPTING,
                summary = "接单中，截单看群通知",
            )
        )

        assertThat(activity.cutoffAtEpochMillis).isNull()
        assertThat(activity.isAccepting).isTrue()
        assertThat(GroupBuyTimes.cutoffMissingLabel(BookingState.ACCEPTING))
            .isEqualTo(GroupBuyTimes.CUTOFF_UNKNOWN_LABEL)
        assertThat(GroupBuyTimes.cutoffMissingLabel(BookingState.UNKNOWN))
            .isEqualTo(GroupBuyTimes.CUTOFF_PENDING_LABEL)
    }

    @Test
    fun legacyActivity_retainedAsAmbiguousAndCanBeSupplemented() = runTest {
        val merchant = createMerchant()
        val legacy = GroupBuyActivityEntity(
            id = "legacy-1",
            merchantId = merchant.merchant.id,
            activityMode = GroupBuyActivityMode.CAMPUS_GROUP_MEAL,
            channelEntryId = null,
            openAtEpochMillis = clock.nowEpochMillis(),
            cutoffAtEpochMillis = null,
            cutoffIsEstimated = false,
            pickupAtEpochMillis = null,
            summary = "旧版活动",
            isClosed = false,
            disposition = GroupBuyDisposition.PENDING,
            manuallyEdited = false,
            openLeadMinutesOverride = null,
            cutoffLeadMinutesOverride = null,
            calendarEventId = null,
            createdAtEpochMillis = clock.nowEpochMillis(),
            updatedAtEpochMillis = clock.nowEpochMillis(),
        )
        database.groupBuyActivityDao().insertActivity(legacy)

        val loaded = repository.listActivitiesForMerchant(merchant.merchant.id).single()
        assertThat(loaded.mealDateEpochDay).isNull()
        assertThat(loaded.mealSlot).isNull()
        assertThat(loaded.bookingKey).isNull()
        assertThat(loaded.bookingState).isEqualTo(BookingState.UNKNOWN)

        val mealDay = today.plusDays(1)
        val supplemented = repository.upsert(
            GroupBuyActivityDraft(
                id = loaded.id,
                merchantId = merchant.merchant.id,
                activityMode = GroupBuyActivityMode.CAMPUS_GROUP_MEAL,
                pickupAtEpochMillis = at(mealDay, 12, 0),
                mealDateEpochDay = mealDay.toEpochDay(),
                mealSlot = CampusMealSlot.LUNCH,
                summary = "旧版活动",
            )
        )

        assertThat(supplemented.id).isEqualTo(loaded.id)
        assertThat(supplemented.mealDateEpochDay).isEqualTo(mealDay.toEpochDay())
        assertThat(supplemented.mealSlot).isEqualTo(CampusMealSlot.LUNCH)
    }

    @Test
    fun bookingState_isOrthogonalToDisposition() = runTest {
        val merchant = createMerchant()
        val activity = repository.upsert(
            GroupBuyActivityDraft(
                merchantId = merchant.merchant.id,
                activityMode = GroupBuyActivityMode.CAMPUS_GROUP_MEAL,
                pickupAtEpochMillis = at(today, 12, 0),
                bookingState = BookingState.ACCEPTING,
                summary = "正交验证",
            )
        )

        val joined = repository.setDisposition(activity.id, GroupBuyDisposition.JOINED)
        assertThat(joined.bookingState).isEqualTo(BookingState.ACCEPTING)

        val closed = repository.setClosed(activity.id, closed = true)
        assertThat(closed.bookingState).isEqualTo(BookingState.CLOSED)

        val reopened = repository.reopen(activity.id)
        assertThat(reopened.bookingState).isEqualTo(BookingState.ACCEPTING)
    }

    @Test
    fun convertLead_carriesPickedMealDateAndSlot() = runTest {
        val merchant = createMerchant()
        val lead = leads.createLead(
            source = CaptureLeadSource.SHARE_TEXT,
            rawText = "明天午餐团",
            merchantId = merchant.merchant.id,
            slots = listOf(LeadSlot(today.toEpochDay(), pickupMinuteOfDay = 12 * 60)),
        )
        val mealDay = today.plusDays(1)
        val pickedSlot = lead.slots.first().copy(mealSlot = CampusMealSlot.LUNCH)
        val selection = LeadSlotSelection(
            slot = pickedSlot,
            mealDateEpochDay = mealDay.toEpochDay(),
        )

        val activity = leads.convert(lead.id, merchant.merchant.id, listOf(selection)).single()

        assertThat(activity.mealDateEpochDay).isEqualTo(mealDay.toEpochDay())
        assertThat(activity.mealSlot).isEqualTo(CampusMealSlot.LUNCH)
    }

    // AC1：捕获确认转化保留原文里的预订标识；两条独立接龙转化后各持各的键，可辨认两场。
    @Test
    fun convertLead_rawTextWithLink_preservesBookingKey() = runTest {
        val merchant = createMerchant()
        val lead = leads.createLead(
            source = CaptureLeadSource.SHARE_TEXT,
            rawText = "明天午餐 11:10 取餐 #小程序://群接龙/demoToken",
            merchantId = merchant.merchant.id,
            slots = listOf(LeadSlot(today.toEpochDay(), pickupMinuteOfDay = 12 * 60)),
        )
        val mealDay = today.plusDays(1)
        val pickedSlot = lead.slots.first().copy(mealSlot = CampusMealSlot.LUNCH)
        val selection = LeadSlotSelection(
            slot = pickedSlot,
            mealDateEpochDay = mealDay.toEpochDay(),
        )

        val activity = leads.convert(lead.id, merchant.merchant.id, listOf(selection)).single()

        assertThat(activity.mealDateEpochDay).isEqualTo(mealDay.toEpochDay())
        assertThat(activity.mealSlot).isEqualTo(CampusMealSlot.LUNCH)
        assertThat(activity.bookingKey).isEqualTo("MINI_PROGRAM:#小程序://群接龙/demotoken")
    }

    @Test
    fun convertLead_unclearMealDateKeepsAmbiguousNull() = runTest {
        val merchant = createMerchant()
        val lead = leads.createLead(
            source = CaptureLeadSource.SHARE_TEXT,
            rawText = "群里开团",
            merchantId = merchant.merchant.id,
            slots = listOf(LeadSlot(today.toEpochDay(), pickupMinuteOfDay = 12 * 60)),
        )
        val selection = LeadSlotSelection(
            slot = lead.slots.first(),
            mealDateEpochDay = null,
        )

        val activity = leads.convert(lead.id, merchant.merchant.id, listOf(selection)).single()

        assertThat(activity.mealDateEpochDay).isNull()
        assertThat(activity.mealSlot).isNull()
    }

    private suspend fun createMerchant(): MerchantProfile = merchants.createMerchant(
        MerchantDraft(
            name = "校园小馆",
            supplyMode = SupplyMode.CAMPUS_GROUP_MEAL,
            stance = MerchantStance.TO_EXPLORE,
            channels = listOf(
                ChannelEntryDraft(
                    platform = ChannelPlatform.WECHAT_GROUP,
                    label = "群接龙",
                    rawTarget = "campus-eats://group/校园小馆",
                    isPreferred = true,
                )
            ),
        )
    )

    private fun at(date: LocalDate, hour: Int, minute: Int): Long =
        date.atTime(hour, minute).atZone(zone).toInstant().toEpochMilli()
}
