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
        merchantId: String?,
        itemName: String,
        quantity: Int = 3,
        expiresOn: Int? = null,
        producedOn: Int? = null,
        reminderDays: Int = 7,
        id: String? = null,
        sourceLabel: String? = null,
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
        sourceLabel = sourceLabel,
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
    fun depletedRestock_newBatchIndependent_keepsOldDepleted_andOmitsOrderSourceAndDates() = runTest {
        val mid = merchant()
        val today = clock.today().toEpochDay().toInt()
        val saved = pantry.upsert(
            draft(
                mid,
                "冷冻贝果",
                quantity = 1,
                producedOn = today - 3,
                expiresOn = today + 5,
            ).copy(sourceOrderId = "order-1"),
        )
        pantry.consumeOne(saved.id)
        assertThat(pantry.observeStock().first()).isEmpty()
        val source = pantry.observeDepleted().first().first()
        assertThat(source.id).isEqualTo(saved.id)

        // 补货草稿：沿用商家 / 品名 / 单位 / 温区，生产日期、到期日与跟团订单来源引用不带入。
        val restockDraft = PantryItemDraft(
            merchantId = source.merchantId,
            itemName = source.itemName,
            quantity = 2,
            unit = source.unit,
            storageType = source.storageType,
            producedOnEpochDay = null,
            expiresOnEpochDay = null,
            sourceOrderId = null,
        )
        val fresh = pantry.upsert(restockDraft)

        // 旧批次仍留在历史并保持耗尽，可回看；新批次独立进现货。
        val depleted = pantry.observeDepleted().first().first()
        assertThat(depleted.id).isEqualTo(saved.id)
        assertThat(depleted.quantity).isEqualTo(0)
        assertThat(depleted.depletedAtEpochMillis).isNotNull()

        val stock = pantry.observeStock().first()
        assertThat(stock).hasSize(1)
        assertThat(fresh.id).isNotEqualTo(saved.id)
        assertThat(fresh.merchantId).isEqualTo(source.merchantId)
        assertThat(fresh.itemName).isEqualTo(source.itemName)
        assertThat(fresh.unit).isEqualTo(source.unit)
        assertThat(fresh.storageType).isEqualTo(source.storageType)
        assertThat(fresh.sourceOrderId).isNull()
        assertThat(fresh.producedOnEpochDay).isNull()
        assertThat(fresh.expiresOnEpochDay).isNull()

        // 旧订单引用只挂在旧批次上，新批次不进入已导入订单集合。
        assertThat(pantry.observeImportedOrderIds().first()).containsExactly("order-1")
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

    @Test
    fun upsert_privateItem_persistsNullMerchantAndSourceLabel_andConsumeUndoWork() = runTest {
        val saved = pantry.upsert(
            draft(
                merchantId = null,
                itemName = "老妈寄的核桃",
                quantity = 1,
                sourceLabel = "老妈寄的",
            ),
        )
        assertThat(saved.merchantId).isNull()
        assertThat(saved.sourceLabel).isEqualTo("老妈寄的")

        // 私人条目与普通条目同等进入现货列表与临期排序。
        val stock = pantry.observeStock().first()
        assertThat(stock.map { it.itemName }).containsExactly("老妈寄的核桃")

        // 扣减归零进入已耗尽历史，撤销后恢复现货。
        val snapshot = pantry.consumeOne(saved.id)
        requireNotNull(snapshot)
        assertThat(pantry.observeStock().first()).isEmpty()
        assertThat(pantry.observeDepleted().first().map { it.id }).containsExactly(saved.id)
        pantry.undoConsumption(snapshot)
        assertThat(pantry.observeStock().first().map { it.id }).containsExactly(saved.id)
    }

    @Test
    fun upsert_boundItem_ignoresSourceLabel() = runTest {
        val mid = merchant()
        val saved = pantry.upsert(draft(mid, "超市买的牛奶", sourceLabel = "应被忽略"))
        assertThat(saved.merchantId).isEqualTo(mid)
        assertThat(saved.sourceLabel).isNull()
    }

    @Test
    fun upsert_toggleBetweenPrivateAndBound_clearsOrPersistsLabel() = runTest {
        val mid = merchant()
        val privateItem = pantry.upsert(draft(null, "私寄木耳", sourceLabel = "朋友送的"))

        // 改绑商家：来源说明被置空，不随草稿保留。
        val rebound = pantry.upsert(
            draft(mid, "私寄木耳", id = privateItem.id, sourceLabel = "朋友送的"),
        )
        assertThat(rebound.merchantId).isEqualTo(mid)
        assertThat(rebound.sourceLabel).isNull()

        // 再改回私人来源：重新填写的说明得以持久化。
        val againPrivate = pantry.upsert(
            draft(null, "私寄木耳", id = privateItem.id, sourceLabel = "家人寄的"),
        )
        assertThat(againPrivate.merchantId).isNull()
        assertThat(againPrivate.sourceLabel).isEqualTo("家人寄的")
    }

    @Test
    fun privateItem_doesNotCreateMerchantRecord() = runTest {
        val before = merchants.observeMerchants().first().size

        pantry.upsert(draft(null, "私人干货", sourceLabel = null))

        val after = merchants.observeMerchants().first()
        assertThat(after.size).isEqualTo(before)
        assertThat(after.map { it.merchant.name }).doesNotContain("私人干货")
    }
}
