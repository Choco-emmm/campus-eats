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
class OrderPantryImportRepositoryTest {

    private lateinit var database: CampusEatsDatabase
    private lateinit var clock: FakeClock
    private lateinit var merchants: MerchantRepository
    private lateinit var activities: GroupBuyRepository
    private lateinit var orders: GroupBuyOrderRepository
    private lateinit var pantry: PantryRepository

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        database = Room.inMemoryDatabaseBuilder(context, CampusEatsDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        clock = FakeClock(1_760_000_000_000L)
        merchants = MerchantRepository(database, clock)
        activities = GroupBuyRepository(database, clock)
        orders = GroupBuyOrderRepository(database, clock)
        pantry = PantryRepository(database, clock)
    }

    @After
    fun tearDown() {
        database.close()
    }

    private suspend fun setupMerchantActivityAndOrder(): Pair<GroupBuyActivity, GroupBuyOrder> {
        val merchant = merchants.createMerchant(
            MerchantDraft(
                name = "线上面包房",
                supplyMode = SupplyMode.ONLINE_BAKERY,
                channels = emptyList(),
            )
        )
        val activity = activities.upsert(
            GroupBuyActivityDraft(
                merchantId = merchant.merchant.id,
                summary = "冷冻贝果团",
                disposition = GroupBuyDisposition.JOINED,
            )
        )
        val order = orders.upsert(
            GroupBuyOrderDraft(
                activityId = activity.id,
                items = listOf(
                    GroupBuyOrderItem("原味贝果", quantity = 2, unitPriceCents = 900),
                    GroupBuyOrderItem("碱水面包", quantity = 3, unitPriceCents = 1200),
                ),
                courier = CourierType.SF_EXPRESS_COLD,
                origin = "广州",
            )
        )
        return activity to order
    }

    private fun draftsOf(activity: GroupBuyActivity, order: GroupBuyOrder): List<PantryItemDraft> =
        order.items.map { item ->
            PantryItemDraft(
                merchantId = activity.merchantId,
                itemName = item.name,
                quantity = item.quantity,
                unit = "份",
                storageType = PantryStorageType.FREEZER,
                referencePriceCents = item.unitPriceCents,
            )
        }

    @Test
    fun importFromOrder_stampsSameSourceOrderId_andPreservesNameQuantityAndPrice() = runTest {
        val (activity, order) = setupMerchantActivityAndOrder()

        val imported = pantry.importOrderItems(order.id, draftsOf(activity, order))

        assertThat(imported).hasSize(2)
        assertThat(imported.map { it.sourceOrderId }).containsExactly(order.id, order.id)
        assertThat(imported.map { it.merchantId }.toSet()).containsExactly(activity.merchantId)

        val byName = imported.associateBy { it.itemName }
        val bagel = byName["原味贝果"]!!
        val pretzel = byName["碱水面包"]!!
        assertThat(bagel.quantity).isEqualTo(2)
        assertThat(bagel.referencePriceCents).isEqualTo(900)
        assertThat(pretzel.quantity).isEqualTo(3)
        assertThat(pretzel.referencePriceCents).isEqualTo(1200)

        val linked = pantry.observeImportedOrderIds().first()
        assertThat(linked).containsExactly(order.id)
    }

    @Test
    fun pantryConsumeEditUndoDelete_doesNotReverseWriteOrderRecord() = runTest {
        val (activity, order) = setupMerchantActivityAndOrder()
        val beforeImport = requireNotNull(orders.getOrder(order.id))

        val imported = pantry.importOrderItems(order.id, draftsOf(activity, order))
        val first = imported.first()

        // 扣减
        val snapshot = pantry.consumeOne(first.id)
        requireNotNull(snapshot)
        // 编辑囤货条目：改名、改数量
        pantry.upsert(
            PantryItemDraft(
                id = first.id,
                merchantId = activity.merchantId,
                itemName = "改名后的贝果",
                quantity = 5,
                unit = "份",
                storageType = PantryStorageType.FRIDGE,
                referencePriceCents = 800,
                sourceOrderId = order.id,
            )
        )
        // 撤销扣减
        pantry.undoConsumption(snapshot)
        // 删除囤货条目
        pantry.delete(imported.last().id)

        val afterMutations = requireNotNull(orders.getOrder(order.id))
        // 逐字段比对：原跟团订单记录不被任何囤货操作反向修改。
        assertThat(afterMutations).isEqualTo(beforeImport)
    }

    @Test
    fun importedOrderIds_clearAfterAllLinkedPantryItemsAreDeleted() = runTest {
        val (activity, order) = setupMerchantActivityAndOrder()
        val imported = pantry.importOrderItems(order.id, draftsOf(activity, order))

        assertThat(pantry.observeImportedOrderIds().first()).containsExactly(order.id)

        imported.forEach { pantry.delete(it.id) }

        assertThat(pantry.observeImportedOrderIds().first()).isEmpty()
    }

    @Test
    fun importRejectsBlankOrderIdAndEmptyDrafts() = runTest {
        val (activity, order) = setupMerchantActivityAndOrder()
        val drafts = draftsOf(activity, order)

        assertThrows(IllegalArgumentException::class.java) {
            kotlinx.coroutines.runBlocking { pantry.importOrderItems(" ", drafts) }
        }
        assertThrows(IllegalArgumentException::class.java) {
            kotlinx.coroutines.runBlocking { pantry.importOrderItems(order.id, emptyList()) }
        }
    }
}
