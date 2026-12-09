package com.campuseats.reminder

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.campuseats.storage.MerchantDraft
import com.campuseats.storage.MerchantRepository
import com.campuseats.storage.PantryItem
import com.campuseats.storage.PantryItemDraft
import com.campuseats.storage.PantryRepository
import com.campuseats.storage.PantryStorageType
import com.campuseats.storage.SupplyMode
import com.campuseats.storage.UserPreferencesRepository
import com.campuseats.storage.db.CampusEatsDatabase
import com.campuseats.testutil.FakeClock
import com.campuseats.testutil.FakeNotificationGateway
import com.campuseats.testutil.TestFixtures
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.rules.TemporaryFolder
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate
import java.time.ZoneId

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ExpirySummaryServiceTest {

    private lateinit var database: CampusEatsDatabase
    private lateinit var clock: FakeClock
    private lateinit var merchants: MerchantRepository
    private lateinit var pantry: PantryRepository
    private lateinit var preferences: UserPreferencesRepository
    private lateinit var gateway: FakeNotificationGateway
    private lateinit var service: ExpirySummaryService
    private lateinit var merchantId: String

    private val zone: ZoneId = ZoneId.of("Asia/Shanghai")

    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var dataStoreScope: TestScope

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        database = Room.inMemoryDatabaseBuilder(context, CampusEatsDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        // 2025-10-09 周四 10:00 CST
        clock = FakeClock(
            LocalDate.of(2025, 10, 9).atTime(10, 0).atZone(zone).toInstant().toEpochMilli(),
            zone,
        )
        merchants = MerchantRepository(database, clock)
        pantry = PantryRepository(database, clock)
        dataStoreScope = TestScope(UnconfinedTestDispatcher())
        val dataStore = TestFixtures.newTestDataStore(tempFolder.newFolder("prefs"), dataStoreScope)
        preferences = UserPreferencesRepository(dataStore)
        gateway = FakeNotificationGateway()
        service = ExpirySummaryService(
            pantry = pantry,
            preferences = preferences,
            notificationGateway = gateway,
            clock = clock,
        )
    }

    @After
    fun tearDown() {
        database.close()
        dataStoreScope.cancel()
    }

    private suspend fun seedMerchant() {
        val profile = merchants.createMerchant(
            MerchantDraft(
                name = "囤货商家",
                supplyMode = SupplyMode.ONLINE_BAKERY,
                channels = emptyList(),
            )
        )
        merchantId = profile.merchant.id
    }

    private suspend fun pantryItem(
        itemName: String,
        expiresOn: Int? = null,
        producedOn: Int? = null,
        reminderDays: Int = 7,
        quantity: Int = 3,
    ): PantryItem {
        return pantry.upsert(
            PantryItemDraft(
                merchantId = merchantId,
                itemName = itemName,
                quantity = quantity,
                unit = "袋",
                storageType = PantryStorageType.FREEZER,
                producedOnEpochDay = producedOn,
                expiresOnEpochDay = expiresOn,
                reminderDaysBefore = reminderDays,
            )
        )
    }

    @Test
    fun disabled_postsNoSummary() = runTest {
        seedMerchant()
        val today = clock.today().toEpochDay().toInt()
        pantryItem("昨天到期", expiresOn = today - 1)

        val result = service.onDailyAlarm()

        assertThat(result).isEqualTo(ExpirySummaryService.Result.Disabled)
        assertThat(gateway.posted).isEmpty()
    }

    @Test
    fun freshAndNoExpiryItems_silentlyNoSummary() = runTest {
        seedMerchant()
        preferences.setExpirySummaryEnabled(true)
        val today = clock.today().toEpochDay().toInt()
        pantryItem("很新鲜", expiresOn = today + 30)
        pantryItem("只记生产日期", expiresOn = null, producedOn = today - 3)

        val result = service.onDailyAlarm()

        assertThat(result).isEqualTo(ExpirySummaryService.Result.NoUrgentItems)
        assertThat(gateway.posted).isEmpty()
    }

    @Test
    fun onlyNoExpiryItems_neverReportedAsUrgent() = runTest {
        seedMerchant()
        preferences.setExpirySummaryEnabled(true)
        val today = clock.today().toEpochDay().toInt()
        pantryItem("冷冻面包只记生产", expiresOn = null, producedOn = today - 20)
        pantryItem("常温零食只记生产", expiresOn = null, producedOn = today - 10)

        val result = service.onDailyAlarm()

        assertThat(result).isEqualTo(ExpirySummaryService.Result.NoUrgentItems)
        assertThat(gateway.posted).isEmpty()
    }

    @Test
    fun expiredAndExpiring_mergedIntoOneSummaryWithCountAndNearestItem() = runTest {
        seedMerchant()
        preferences.setExpirySummaryEnabled(true)
        val today = clock.today().toEpochDay().toInt()
        pantryItem("已过期贝果", expiresOn = today - 2)
        pantryItem("三天后到期吐司", expiresOn = today + 3)
        pantryItem("很新鲜牛奶", expiresOn = today + 30)

        val result = service.onDailyAlarm()

        assertThat(result).isInstanceOf(ExpirySummaryService.Result.Notified::class.java)
        val notified = result as ExpirySummaryService.Result.Notified
        // 已过期 + 临期共 2 条合并为一条汇总，按到期日从近到远；新鲜条目不进入。
        assertThat(notified.items.map { it.itemName }).containsExactly("已过期贝果", "三天后到期吐司").inOrder()
        assertThat(gateway.posted).hasSize(1)
        val message = gateway.posted.single()
        assertThat(message.body).contains("2 条")
        assertThat(message.body).contains("已过期贝果")
        assertThat(message.body).doesNotContain("很新鲜牛奶")
    }

    @Test
    fun repeatTriggerSameDay_postsOnlyFirstSummary() = runTest {
        seedMerchant()
        preferences.setExpirySummaryEnabled(true)
        val today = clock.today().toEpochDay().toInt()
        pantryItem("临期酸奶", expiresOn = today + 1)

        val first = service.onDailyAlarm()
        assertThat(first).isInstanceOf(ExpirySummaryService.Result.Notified::class.java)

        val second = service.onDailyAlarm()
        assertThat(second).isEqualTo(ExpirySummaryService.Result.AlreadyNotifiedToday)
        assertThat(gateway.posted).hasSize(1)
    }

    @Test
    fun freshnessBoundary_todayAndLeadDayExpiring_oneDayBeyondIsFresh() = runTest {
        seedMerchant()
        preferences.setExpirySummaryEnabled(true)
        val today = clock.today().toEpochDay().toInt()
        pantryItem("今天到期", expiresOn = today)
        pantryItem("第七天", expiresOn = today + 7)
        pantryItem("第八天", expiresOn = today + 8)

        val result = service.onDailyAlarm()

        val notified = result as ExpirySummaryService.Result.Notified
        assertThat(notified.items.map { it.itemName }).containsExactly("今天到期", "第七天").inOrder()
        assertThat(gateway.posted).hasSize(1)
    }

    @Test
    fun privateUrgentItem_isIncludedInSummaryWithoutMerchant() = runTest {
        preferences.setExpirySummaryEnabled(true)
        val today = clock.today().toEpochDay().toInt()
        pantry.upsert(
            PantryItemDraft(
                merchantId = null,
                itemName = "私寄临期核桃",
                quantity = 2,
                unit = "袋",
                storageType = PantryStorageType.FRIDGE,
                expiresOnEpochDay = today + 1,
                sourceLabel = "老妈寄的",
            ),
        )

        val result = service.onDailyAlarm()

        val notified = result as ExpirySummaryService.Result.Notified
        assertThat(notified.items.map { it.itemName }).containsExactly("私寄临期核桃")
        assertThat(gateway.posted).hasSize(1)
    }

    @Test
    fun depletedUrgentItem_isExcludedFromSummary() = runTest {
        seedMerchant()
        preferences.setExpirySummaryEnabled(true)
        val today = clock.today().toEpochDay().toInt()
        val depleted = pantryItem("已吃完的过期面包", expiresOn = today - 1, quantity = 0)
        pantryItem("临期鸡蛋", expiresOn = today + 2)
        pantry.consumeOne(depleted.id)

        val result = service.onDailyAlarm()

        val notified = result as ExpirySummaryService.Result.Notified
        assertThat(notified.items.map { it.itemName }).containsExactly("临期鸡蛋")
        assertThat(gateway.posted).hasSize(1)
    }
}
