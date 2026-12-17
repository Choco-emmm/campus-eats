package com.campuseats.storage

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.campuseats.storage.db.CampusEatsDatabase
import com.campuseats.testutil.FakeClock
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class MerchantBookingWindowRepositoryTest {

    private lateinit var database: CampusEatsDatabase
    private lateinit var clock: FakeClock
    private lateinit var repository: MerchantRepository

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        database = Room.inMemoryDatabaseBuilder(context, CampusEatsDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        clock = FakeClock(1_760_000_000_000L)
        repository = MerchantRepository(database, clock)
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun editedBreakfastAndLegacyLunchSurviveDatabaseReopen() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        fun open() = Room.databaseBuilder(context, CampusEatsDatabase::class.java, "meal-reopen.db")
            .allowMainThreadQueries().build()
        val day = java.time.LocalDate.of(2026, 12, 11)
        fun at(hour: Int, minute: Int = 0, daysBefore: Long = 0) =
            day.minusDays(daysBefore).atTime(hour, minute).atZone(clock.zoneId()).toInstant().toEpochMilli()
        val window = BookingWindowRule(
            id = "previous-night", slot = CampusMealSlot.BREAKFAST,
            openDayOffset = 1, cutoffDayOffset = 1, openMinuteOfDay = 1140,
            cutoffMinuteOfDay = 1320, pickupMinuteOfDay = 450,
        )
        val first = open()
        val merchants = MerchantRepository(first, clock)
        val merchantId = merchants.createMerchant(
            MerchantDraft(name = "早餐铺", supplyMode = SupplyMode.CAMPUS_GROUP_MEAL, channels = emptyList()),
        ).merchant.id
        val activities = GroupBuyRepository(first, clock)
        val draft = GroupBuyActivityDraft(
            merchantId = merchantId, mealSlot = CampusMealSlot.LUNCH, mealDateEpochDay = day.toEpochDay(),
            openAtEpochMillis = at(19, daysBefore = 1), cutoffAtEpochMillis = at(22, daysBefore = 1),
            pickupAtEpochMillis = at(7, 30),
        )
        val legacy = activities.upsert(draft)
        val edited = activities.upsert(draft.copy(id = activities.upsert(draft).id, mealSlot = CampusMealSlot.BREAKFAST))
        merchants.updateBookingWindowRules(merchantId, listOf(window))
        first.close()

        val second = open()
        try {
            val repo = GroupBuyRepository(second, clock)
            assertThat(repo.getActivity(legacy.id)).isEqualTo(legacy)
            val restored = repo.getActivity(edited.id)!!
            assertThat(restored.mealSlot).isEqualTo(CampusMealSlot.BREAKFAST)
            assertThat(restored.mealDateEpochDay).isEqualTo(day.toEpochDay())
            assertThat(restored.openAtEpochMillis).isEqualTo(at(19, daysBefore = 1))
            assertThat(restored.cutoffAtEpochMillis).isEqualTo(at(22, daysBefore = 1))
            assertThat(restored.pickupAtEpochMillis).isEqualTo(at(7, 30))
            val profile = MerchantRepository(second, clock).observeMerchant(merchantId).first()!!
            assertThat(profile.merchant.bookingWindowRules).containsExactly(window)
            assertThat(repo.upsert(draft.copy(id = edited.id, mealSlot = null, mealSlotResolved = false)).mealSlot).isNull()
        } finally {
            second.close()
        }
    }

    @Test
    fun createMerchant_persistsLunchAndDinnerWindows() = runTest {
        val created = repository.createMerchant(
            MerchantDraft(
                name = "Bobo 团餐",
                supplyMode = SupplyMode.CAMPUS_GROUP_MEAL,
                lunchBookingWindow = MealBookingWindow(
                    openMinuteOfDay = 19 * 60,
                    cutoffMinuteOfDay = 10 * 60 + 30,
                    openDayOffset = 1,
                ),
                dinnerBookingWindow = MealBookingWindow(
                    openMinuteOfDay = 12 * 60 + 30,
                    cutoffMinuteOfDay = 14 * 60 + 30,
                ),
                channels = emptyList(),
            )
        )

        val fetched = repository.observeMerchant(created.merchant.id).first()!!
        assertThat(fetched.merchant.lunchBookingWindow.openMinuteOfDay).isEqualTo(19 * 60)
        assertThat(fetched.merchant.lunchBookingWindow.cutoffMinuteOfDay).isEqualTo(10 * 60 + 30)
        assertThat(fetched.merchant.lunchBookingWindow.openDayOffset).isEqualTo(1)
        assertThat(fetched.merchant.dinnerBookingWindow.openMinuteOfDay).isEqualTo(12 * 60 + 30)
        assertThat(fetched.merchant.dinnerBookingWindow.cutoffMinuteOfDay).isEqualTo(14 * 60 + 30)
    }

    @Test
    fun updateBookingWindow_replacesSingleSlotWindow() = runTest {
        val created = repository.createMerchant(
            MerchantDraft(name = "Bobo 团餐", supplyMode = SupplyMode.CAMPUS_GROUP_MEAL, channels = emptyList()),
        )

        repository.updateBookingWindow(
            created.merchant.id,
            CampusMealSlot.LUNCH,
            MealBookingWindow(openMinuteOfDay = 20 * 60, cutoffMinuteOfDay = 11 * 60, openDayOffset = 2),
        )

        val fetched = repository.observeMerchant(created.merchant.id).first()!!
        assertThat(fetched.merchant.lunchBookingWindow.isConfigured).isTrue()
        assertThat(fetched.merchant.dinnerBookingWindow.isConfigured).isFalse()
    }

    @Test
    fun emptyWindow_clearsConfiguredSlot() = runTest {
        val created = repository.createMerchant(
            MerchantDraft(
                name = "Bobo 团餐",
                supplyMode = SupplyMode.CAMPUS_GROUP_MEAL,
                dinnerBookingWindow = MealBookingWindow(openMinuteOfDay = 12 * 60 + 30, cutoffMinuteOfDay = 14 * 60 + 30),
                channels = emptyList(),
            )
        )

        repository.updateBookingWindow(created.merchant.id, CampusMealSlot.DINNER, MealBookingWindow())

        val fetched = repository.observeMerchant(created.merchant.id).first()!!
        assertThat(fetched.merchant.dinnerBookingWindow.isConfigured).isFalse()
        assertThat(fetched.merchant.lunchBookingWindow.isConfigured).isFalse()
    }

    @Test
    fun updateBookingWindowRules_persistsMultiRuleSet() = runTest {
        val created = repository.createMerchant(
            MerchantDraft(name = "Bobo 团餐", supplyMode = SupplyMode.CAMPUS_GROUP_MEAL, channels = emptyList()),
        )

        repository.updateBookingWindowRules(
            created.merchant.id,
            listOf(
                BookingWindowRule(
                    id = "r1",
                    slot = CampusMealSlot.LUNCH,
                    repeat = BookingRepeat.WEEKLY,
                    weekDays = listOf(1, 4),
                    openMinuteOfDay = 11 * 60,
                    cutoffMinuteOfDay = 12 * 60 + 30,
                ),
                BookingWindowRule(
                    id = "r2",
                    slot = CampusMealSlot.DINNER,
                    repeat = BookingRepeat.MONTHLY,
                    monthDays = listOf(11),
                    openMinuteOfDay = 17 * 60 + 30,
                    cutoffMinuteOfDay = 19 * 60,
                    openDayOffset = 1,
                ),
            ),
        )

        val fetched = repository.observeMerchant(created.merchant.id).first()!!
        val rules = fetched.merchant.bookingWindowRules
        assertThat(rules).hasSize(2)
        assertThat(rules.first().repeat).isEqualTo(BookingRepeat.WEEKLY)
        assertThat(rules.first().weekDays).containsExactly(1, 4)
        assertThat(rules.last().repeat).isEqualTo(BookingRepeat.MONTHLY)
        assertThat(rules.last().monthDays).containsExactly(11)
        // 规则集合投影回填旧午 / 晚窗口，兼容既有展示。
        assertThat(fetched.merchant.lunchBookingWindow.openMinuteOfDay).isEqualTo(11 * 60)
        assertThat(fetched.merchant.dinnerBookingWindow.cutoffMinuteOfDay).isEqualTo(19 * 60)
    }

    @Test
    fun fullDraftUpdate_preservesExistingWindowsWhenDraftOmitsThem() = runTest {
        val created = repository.createMerchant(
            MerchantDraft(
                name = "Bobo 团餐",
                supplyMode = SupplyMode.CAMPUS_GROUP_MEAL,
                lunchBookingWindow = MealBookingWindow(openMinuteOfDay = 19 * 60, cutoffMinuteOfDay = 10 * 60 + 30, openDayOffset = 1),
                channels = emptyList(),
            )
        )

        // 普通商家资料保存（草稿不带窗口）不得清掉既有窗口。
        repository.updateMerchant(
            MerchantDraft(
                id = created.merchant.id,
                name = "Bobo 团餐改名",
                supplyMode = SupplyMode.CAMPUS_GROUP_MEAL,
                channels = emptyList(),
            )
        )

        val fetched = repository.observeMerchant(created.merchant.id).first()!!
        assertThat(fetched.merchant.lunchBookingWindow.openMinuteOfDay).isEqualTo(19 * 60)
        assertThat(fetched.merchant.name).isEqualTo("Bobo 团餐改名")
    }
}
