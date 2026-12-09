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
import org.junit.Assert.assertThrows
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class PantryRepositoryTest {

    private lateinit var database: CampusEatsDatabase
    private lateinit var clock: FakeClock
    private lateinit var merchants: MerchantRepository
    private lateinit var pantry: PantryRepository

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        database = Room.inMemoryDatabaseBuilder(context, CampusEatsDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        clock = FakeClock(1_760_000_000_000L)
        merchants = MerchantRepository(database, clock)
        pantry = PantryRepository(database, clock)
    }

    @After
    fun tearDown() {
        database.close()
    }

    private suspend fun merchant(name: String = "吐司店"): String {
        val profile = merchants.createMerchant(
            MerchantDraft(
                name = name,
                supplyMode = SupplyMode.ONLINE_BAKERY,
                channels = emptyList(),
            )
        )
        return profile.merchant.id
    }

    private fun draft(
        merchantId: String,
        itemName: String,
        quantity: Int = 3,
        expiresOn: Int? = null,
        producedOn: Int? = null,
        reminderDays: Int = 7,
        id: String? = null,
    ): PantryItemDraft = PantryItemDraft(
        id = id,
        merchantId = merchantId,
        itemName = itemName,
        quantity = quantity,
        unit = "袋",
        storageType = PantryStorageType.FREEZER,
        producedOnEpochDay = producedOn,
        expiresOnEpochDay = expiresOn,
        reminderDaysBefore = reminderDays,
    )

    @Test
    fun upsert_allowsSameMerchantSameNameAsIndependentBatches() = runTest {
        val mid = merchant()
        val today = clock.today().toEpochDay().toInt()

        pantry.upsert(draft(mid, "冷冻贝果", expiresOn = today + 5))
        pantry.upsert(draft(mid, "冷冻贝果", expiresOn = today + 12))

        val all = pantry.observeAll().first()
        assertThat(all.count { it.itemName == "冷冻贝果" }).isEqualTo(2)
        assertThat(all.map { it.id }.distinct().size).isEqualTo(2)
    }

    @Test
    fun freshnessBoundary_expiredExpiringFreshAndNoExpiry() = runTest {
        val mid = merchant()
        val today = clock.today().toEpochDay().toInt()
        val reminder = 7

        val expired = pantry.upsert(draft(mid, "昨天到期", expiresOn = today - 1, reminderDays = reminder))
        val todayDue = pantry.upsert(draft(mid, "今天到期", expiresOn = today, reminderDays = reminder))
        val lastDay = pantry.upsert(draft(mid, "第七天", expiresOn = today + reminder, reminderDays = reminder))
        val fresh = pantry.upsert(draft(mid, "第八天", expiresOn = today + reminder + 1, reminderDays = reminder))
        val noExpiry = pantry.upsert(
            draft(mid, "只记生产", expiresOn = null, producedOn = today - 3, reminderDays = reminder),
        )

        assertThat(expired.freshness(today)).isEqualTo(PantryFreshness.EXPIRED)
        assertThat(todayDue.freshness(today)).isEqualTo(PantryFreshness.EXPIRING)
        assertThat(lastDay.freshness(today)).isEqualTo(PantryFreshness.EXPIRING)
        assertThat(fresh.freshness(today)).isEqualTo(PantryFreshness.FRESH)
        assertThat(noExpiry.freshness(today)).isEqualTo(PantryFreshness.NO_EXPIRY)
        assertThat(noExpiry.storedDays(today)).isEqualTo(3)
        // 无到期日绝不判临期 / 过期。
        assertThat(noExpiry.freshness(today)).isNotEqualTo(PantryFreshness.EXPIRED)
        assertThat(noExpiry.freshness(today)).isNotEqualTo(PantryFreshness.EXPIRING)
    }

    @Test
    fun stockOrder_pinsExpiredAndExpiringFirst_andNoExpiryLast() = runTest {
        val mid = merchant()
        val today = clock.today().toEpochDay().toInt()

        pantry.upsert(draft(mid, "无到期日", expiresOn = null, producedOn = today - 10))
        pantry.upsert(draft(mid, "新鲜", expiresOn = today + 20))
        pantry.upsert(draft(mid, "临期", expiresOn = today + 2))
        pantry.upsert(draft(mid, "已过期", expiresOn = today - 2))

        val stock = pantry.observeStock().first()
        assertThat(stock.map { it.itemName })
            .containsExactly("已过期", "临期", "新鲜", "无到期日")
            .inOrder()
    }

    @Test
    fun consumeOne_reachesZero_depletes_andUndoRestoresSnapshot() = runTest {
        val mid = merchant()
        val saved = pantry.upsert(draft(mid, "贝果", quantity = 2))

        val firstSnapshot = pantry.consumeOne(saved.id)
        assertThat(firstSnapshot!!.previousQuantity).isEqualTo(2)
        var stock = pantry.observeStock().first()
        assertThat(stock.first().quantity).isEqualTo(1)
        assertThat(stock.first().depletedAtEpochMillis).isNull()

        val secondSnapshot = pantry.consumeOne(saved.id)
        assertThat(secondSnapshot!!.previousQuantity).isEqualTo(1)

        // 归零：写入耗尽时间并移出现货；持久化状态而非仅 UI 文案。
        val afterDeplete = pantry.observeAll().first().first()
        assertThat(afterDeplete.quantity).isEqualTo(0)
        assertThat(afterDeplete.depletedAtEpochMillis).isNotNull()
        assertThat(pantry.observeStock().first()).isEmpty()
        val depleted = pantry.observeDepleted().first()
        assertThat(depleted.map { it.id }).containsExactly(saved.id)

        // 撤销：恢复原数量与原现货状态。
        pantry.undoConsumption(secondSnapshot)
        var restored = pantry.observeAll().first().first()
        assertThat(restored.quantity).isEqualTo(1)
        assertThat(restored.depletedAtEpochMillis).isNull()
        assertThat(pantry.observeStock().first().map { it.id }).containsExactly(saved.id)

        // 再撤销到最初的 2。
        pantry.undoConsumption(firstSnapshot)
        restored = pantry.observeAll().first().first()
        assertThat(restored.quantity).isEqualTo(2)
        assertThat(restored.depletedAtEpochMillis).isNull()
    }

    @Test
    fun restock_clearsDepletedStateAndReaddsToStock() = runTest {
        val mid = merchant()
        val saved = pantry.upsert(draft(mid, "贝果", quantity = 1))
        pantry.consumeOne(saved.id)
        assertThat(pantry.observeStock().first()).isEmpty()

        pantry.restock(saved.id, 4)
        val stock = pantry.observeStock().first()
        assertThat(stock).hasSize(1)
        assertThat(stock.first().quantity).isEqualTo(4)
        assertThat(stock.first().depletedAtEpochMillis).isNull()
    }

    @Test
    fun observeForMerchant_onlyReturnsThatMerchantsCurrentStock() = runTest {
        val a = merchant("商家A")
        val b = merchant("商家B")
        pantry.upsert(draft(a, "A 的货"))
        pantry.upsert(draft(b, "B 的货"))

        val forA = pantry.observeForMerchant(a).first()
        assertThat(forA.map { it.merchantId }).containsExactly(a)
        assertThat(forA.first().itemName).isEqualTo("A 的货")
    }

    @Test
    fun urgentStock_onlyIncludesExpiredAndExpiring() = runTest {
        val mid = merchant()
        val today = clock.today().toEpochDay().toInt()
        pantry.upsert(draft(mid, "临期", expiresOn = today + 1))
        pantry.upsert(draft(mid, "新鲜", expiresOn = today + 30))
        pantry.upsert(draft(mid, "无到期日", expiresOn = null))

        val urgent = pantry.observeUrgentStock().first()
        assertThat(urgent.map { it.itemName }).containsExactly("临期")
    }

    @Test
    fun upsert_rejectsUnknownMerchantBlankNameAndNegativeQuantity() = runTest {
        assertThrows(IllegalArgumentException::class.java) {
            kotlinx.coroutines.runBlocking { pantry.upsert(draft("missing-merchant", "贝果")) }
        }
        val mid = merchant()
        assertThrows(IllegalArgumentException::class.java) {
            kotlinx.coroutines.runBlocking { pantry.upsert(draft(mid, "   ")) }
        }
        assertThrows(IllegalArgumentException::class.java) {
            kotlinx.coroutines.runBlocking { pantry.upsert(draft(mid, "贝果", quantity = -1)) }
        }
    }
}
