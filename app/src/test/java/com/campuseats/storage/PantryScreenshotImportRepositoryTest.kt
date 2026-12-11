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
class PantryScreenshotImportRepositoryTest {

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

    private suspend fun setupMerchantActivityAndOrder(): Triple<MerchantProfile, GroupBuyActivity, GroupBuyOrder> {
        val merchant = merchants.createMerchant(
            MerchantDraft(
                name = "线上面包房",
                supplyMode = SupplyMode.ONLINE_BAKERY,
                channels = emptyList(),
            ),
        )
        val activity = activities.upsert(
            GroupBuyActivityDraft(
                merchantId = merchant.merchant.id,
                summary = "冷冻贝果团",
                disposition = GroupBuyDisposition.JOINED,
            ),
        )
        val order = orders.upsert(
            GroupBuyOrderDraft(
                activityId = activity.id,
                items = listOf(
                    GroupBuyOrderItem("原味贝果", quantity = 2, unitPriceCents = 1200),
                    GroupBuyOrderItem("碱水面包", quantity = 3, unitPriceCents = 1500),
                ),
                notes = "切 6 片",
            ),
        )
        return Triple(merchant, activity, order)
    }

    @Test
    fun importBatch_persistsAllSelectedUnderMerchant_withoutOrderLinks() = runTest {
        val (merchant, _, order) = setupMerchantActivityAndOrder()
        val drafts = listOf(
            PantryItemDraft(
                merchantId = merchant.merchant.id,
                itemName = "原味贝果",
                quantity = 2,
                unit = "份",
                storageType = PantryStorageType.FREEZER,
                referencePriceCents = 1200,
            ),
            PantryItemDraft(
                merchantId = merchant.merchant.id,
                itemName = "碱水面包",
                quantity = 3,
                unit = "袋",
                storageType = PantryStorageType.FRIDGE,
                producedOnEpochDay = 19_000,
                expiresOnEpochDay = 19_020,
                referencePriceCents = 1500,
            ),
        )

        val imported = pantry.importPantryItems(drafts)

        assertThat(imported).hasSize(2)
        assertThat(imported.map { it.merchantId }.toSet()).containsExactly(merchant.merchant.id)
        // 截图批量入库不回填来源订单，也不写备注。
        assertThat(imported.all { it.sourceOrderId == null }).isTrue()
        assertThat(imported.all { it.note == null }).isTrue()
        val byName = imported.associateBy { it.itemName }
        assertThat(byName["原味贝果"]!!.quantity).isEqualTo(2)
        assertThat(byName["碱水面包"]!!.producedOnEpochDay).isEqualTo(19_000)
        assertThat(byName["碱水面包"]!!.expiresOnEpochDay).isEqualTo(19_020)

        // 原跟团订单记录不被入库流程反向修改。
        val orderAfter = requireNotNull(orders.getOrder(order.id))
        assertThat(orderAfter).isEqualTo(order)
    }

    @Test
    fun importBatch_allOrNothing_rollsBackWhenAnyRowInvalid() = runTest {
        val (merchant, _, _) = setupMerchantActivityAndOrder()
        val drafts = listOf(
            PantryItemDraft(
                merchantId = merchant.merchant.id,
                itemName = "有效贝果",
                quantity = 2,
                unit = "份",
                storageType = PantryStorageType.FREEZER,
            ),
            PantryItemDraft(
                merchantId = merchant.merchant.id,
                itemName = "   ",
                quantity = 1,
                unit = "份",
                storageType = PantryStorageType.FRIDGE,
            ),
        )

        assertThrows(IllegalArgumentException::class.java) {
            kotlinx.coroutines.runBlocking { pantry.importPantryItems(drafts) }
        }

        // 校验失败不产生任何部分入库。
        assertThat(pantry.observeAll().first()).isEmpty()
    }

    @Test
    fun importBatch_rejectsEmptyDrafts() = runTest {
        assertThrows(IllegalArgumentException::class.java) {
            kotlinx.coroutines.runBlocking { pantry.importPantryItems(emptyList()) }
        }
    }

    @Test
    fun importBatch_rejectsUnknownMerchant() = runTest {
        val drafts = listOf(
            PantryItemDraft(
                merchantId = "missing-merchant",
                itemName = "贝果",
                quantity = 1,
                unit = "份",
                storageType = PantryStorageType.FRIDGE,
            ),
        )
        assertThrows(IllegalArgumentException::class.java) {
            kotlinx.coroutines.runBlocking { pantry.importPantryItems(drafts) }
        }
        assertThat(pantry.observeAll().first()).isEmpty()
    }

    @Test
    fun importBatch_rejectsMissingMerchant() = runTest {
        val drafts = listOf(
            PantryItemDraft(
                merchantId = null,
                itemName = "贝果",
                quantity = 1,
                unit = "份",
                storageType = PantryStorageType.FRIDGE,
            ),
        )
        assertThrows(IllegalArgumentException::class.java) {
            kotlinx.coroutines.runBlocking { pantry.importPantryItems(drafts) }
        }
        assertThat(pantry.observeAll().first()).isEmpty()
    }

    @Test
    fun importBatch_rejectsMixedMerchants() = runTest {
        val (merchant, _, _) = setupMerchantActivityAndOrder()
        val other = merchants.createMerchant(
            MerchantDraft(name = "另一家", supplyMode = SupplyMode.RETAIL_BRAND, channels = emptyList()),
        )
        val drafts = listOf(
            PantryItemDraft(
                merchantId = merchant.merchant.id,
                itemName = "A 的货",
                quantity = 1,
                unit = "份",
                storageType = PantryStorageType.FRIDGE,
            ),
            PantryItemDraft(
                merchantId = other.merchant.id,
                itemName = "B 的货",
                quantity = 1,
                unit = "份",
                storageType = PantryStorageType.FRIDGE,
            ),
        )
        assertThrows(IllegalArgumentException::class.java) {
            kotlinx.coroutines.runBlocking { pantry.importPantryItems(drafts) }
        }
        assertThat(pantry.observeAll().first()).isEmpty()
    }

    @Test
    fun importBatch_producedOnly_savesWithoutExpiryAndIsNotUrgent() = runTest {
        val (merchant, _, _) = setupMerchantActivityAndOrder()
        val today = clock.today().toEpochDay().toInt()
        val drafts = listOf(
            PantryItemDraft(
                merchantId = merchant.merchant.id,
                itemName = "只记生产的面包",
                quantity = 1,
                unit = "份",
                storageType = PantryStorageType.FRIDGE,
                producedOnEpochDay = today - 2,
                expiresOnEpochDay = null,
            ),
        )

        val imported = pantry.importPantryItems(drafts)

        val item = imported.single()
        assertThat(item.expiresOnEpochDay).isNull()
        assertThat(item.freshness(today)).isEqualTo(PantryFreshness.NO_EXPIRY)
        // 无到期日绝不进入临期 / 过期提醒汇总。
        assertThat(pantry.observeUrgentStock().first()).isEmpty()
    }

    @Test
    fun importBatch_leavesActivityDispositionAndNotesUntouched() = runTest {
        val (merchant, activity, order) = setupMerchantActivityAndOrder()
        val activityBefore = requireNotNull(activities.getActivity(activity.id))
        val orderBefore = requireNotNull(orders.getOrder(order.id))

        pantry.importPantryItems(
            listOf(
                PantryItemDraft(
                    merchantId = merchant.merchant.id,
                    itemName = "入库面包",
                    quantity = 1,
                    unit = "份",
                    storageType = PantryStorageType.FRIDGE,
                ),
            ),
        )

        assertThat(requireNotNull(activities.getActivity(activity.id))).isEqualTo(activityBefore)
        assertThat(requireNotNull(orders.getOrder(order.id))).isEqualTo(orderBefore)
    }
}
