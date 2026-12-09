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
