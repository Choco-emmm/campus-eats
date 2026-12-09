package com.campuseats.storage

import android.content.Context
import androidx.datastore.core.DataStoreFactory
import androidx.datastore.core.okio.OkioStorage
import androidx.datastore.preferences.core.PreferencesSerializer
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.campuseats.storage.db.CampusEatsDatabase
import com.campuseats.testutil.FakeClock
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import okio.FileSystem
import okio.Path.Companion.toOkioPath
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class PantrySpaceInflightServiceTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var database: CampusEatsDatabase
    private lateinit var clock: FakeClock
    private lateinit var merchants: MerchantRepository
    private lateinit var activities: GroupBuyRepository
    private lateinit var orders: GroupBuyOrderRepository
    private lateinit var pantry: PantryRepository
    private lateinit var prefs: UserPreferencesRepository
    private lateinit var service: PantrySpaceInflightService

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

        val prefsDir = tempFolder.newFolder("space_prefs")
        val dataStore = DataStoreFactory.create(
            storage = OkioStorage(
                fileSystem = FileSystem.SYSTEM,
                serializer = PreferencesSerializer,
                producePath = { File(prefsDir, "prefs.preferences_pb").toOkioPath() },
            ),
        )
        prefs = UserPreferencesRepository(dataStore)
        service = PantrySpaceInflightService(
            pantry = pantry,
            orders = orders,
            activities = activities,
            merchants = merchants,
            preferences = prefs,
        )
    }

    @After
    fun tearDown() {
        database.close()
    }

    private suspend fun createMerchant(name: String): String {
        val profile = merchants.createMerchant(
            MerchantDraft(
                name = name,
                supplyMode = SupplyMode.ONLINE_BAKERY,
                channels = emptyList(),
            ),
        )
        return profile.merchant.id
    }

    private suspend fun stockItem(merchantId: String, name: String, quantity: Int, zone: PantryStorageType) {
        pantry.upsert(
            PantryItemDraft(
                merchantId = merchantId,
                itemName = name,
                quantity = quantity,
                unit = "份",
                storageType = zone,
            ),
        )
    }

    private fun snapshotZone(snapshot: PantrySpaceSnapshot, zone: PantryStorageType): ZoneSpaceSummary =
        snapshot.zones.single { it.storageType == zone }

    @Test
    fun defaults_allZonesUnsetAndInflightEmpty() = runTest {
        val snapshot = service.observeSnapshot().first()

        assertThat(snapshot.zones).hasSize(3)
        snapshot.zones.forEach { zone ->
            assertThat(zone.manualStatus).isEqualTo(PantrySpaceStatus.UNSET)
            assertThat(zone.effectiveStatus).isEqualTo(PantrySpaceStatus.UNSET)
            assertThat(zone.softItemCap).isNull()
            assertThat(zone.capacityNote).isNull()
            assertThat(zone.currentItemCount).isEqualTo(0)
            assertThat(zone.remainingAgainstCap).isNull()
        }
        assertThat(snapshot.inflightOrders).isEmpty()
        assertThat(snapshot.inflightItemCount).isEqualTo(0)
    }

    @Test
    fun zoneCounts_sumUndepletedQuantityByStorageType() = runTest {
        val merchantId = createMerchant("囤货店")
        stockItem(merchantId, "常温面", 2, PantryStorageType.ROOM_TEMP)
        stockItem(merchantId, "冷藏奶", 3, PantryStorageType.FRIDGE)
        stockItem(merchantId, "冷冻饺", 5, PantryStorageType.FREEZER)
        // 归零耗尽批次不计入现货件数。
        val depleted = pantry.upsert(
            PantryItemDraft(
                merchantId = merchantId,
                itemName = "耗尽面包",
                quantity = 0,
                unit = "份",
                storageType = PantryStorageType.FRIDGE,
            ),
        )
        pantry.consumeOne(depleted.id)

        val snapshot = service.observeSnapshot().first()

        assertThat(snapshotZone(snapshot, PantryStorageType.ROOM_TEMP).currentItemCount).isEqualTo(2)
        assertThat(snapshotZone(snapshot, PantryStorageType.FRIDGE).currentItemCount).isEqualTo(3)
        assertThat(snapshotZone(snapshot, PantryStorageType.FREEZER).currentItemCount).isEqualTo(5)
    }

    @Test
    fun manualStatusTakesPrecedenceOverCapDerivation() = runTest {
        val merchantId = createMerchant("手动优先店")
        stockItem(merchantId, "冷藏货", 8, PantryStorageType.FRIDGE)
        prefs.setPantrySoftItemCap(PantryStorageType.FRIDGE, 5)
        // 即便件数已超上限，手动标记「充裕」应覆盖按上限推导的「已满」。
        prefs.setPantrySpaceStatus(PantryStorageType.FRIDGE, PantrySpaceStatus.PLENTY)

        val snapshot = service.observeSnapshot().first()
        val fridge = snapshotZone(snapshot, PantryStorageType.FRIDGE)

        assertThat(fridge.manualStatus).isEqualTo(PantrySpaceStatus.PLENTY)
        assertThat(fridge.effectiveStatus).isEqualTo(PantrySpaceStatus.PLENTY)
        assertThat(fridge.remainingAgainstCap).isEqualTo(-3)
    }

    @Test
    fun capComparison_reportsRemainingAndDerivesLevel() = runTest {
        val merchantId = createMerchant("上限对比店")
        stockItem(merchantId, "常温面", 2, PantryStorageType.ROOM_TEMP)
        stockItem(merchantId, "冷藏奶", 6, PantryStorageType.FRIDGE)
        stockItem(merchantId, "冷冻饺", 8, PantryStorageType.FREEZER)
        prefs.setPantrySoftItemCap(PantryStorageType.ROOM_TEMP, 10)
        prefs.setPantrySoftItemCap(PantryStorageType.FRIDGE, 8)
        prefs.setPantrySoftItemCap(PantryStorageType.FREEZER, 8)

        val snapshot = service.observeSnapshot().first()

        val room = snapshotZone(snapshot, PantryStorageType.ROOM_TEMP)
        assertThat(room.effectiveStatus).isEqualTo(PantrySpaceStatus.PLENTY)
        assertThat(room.remainingAgainstCap).isEqualTo(8)

        val fridge = snapshotZone(snapshot, PantryStorageType.FRIDGE)
        assertThat(fridge.effectiveStatus).isEqualTo(PantrySpaceStatus.GETTING_FULL)
        assertThat(fridge.remainingAgainstCap).isEqualTo(2)

        val freezer = snapshotZone(snapshot, PantryStorageType.FREEZER)
        assertThat(freezer.effectiveStatus).isEqualTo(PantrySpaceStatus.FULL)
        assertThat(freezer.remainingAgainstCap).isEqualTo(0)
    }

    @Test
    fun inflight_listsOnlyOnlineGroupBuyNotImported() = runTest {
        val onlineMerchantId = createMerchant("线上面包房")
        val campusMerchantId = createMerchant("食堂团餐")

        val onlineActivity = activities.upsert(
            GroupBuyActivityDraft(
                merchantId = onlineMerchantId,
                activityMode = GroupBuyActivityMode.ONLINE_GROUP_BUY,
                summary = "冷冻贝果团",
                disposition = GroupBuyDisposition.JOINED,
            ),
        )
        val onlineOrder = orders.upsert(
            GroupBuyOrderDraft(
                activityId = onlineActivity.id,
                items = listOf(
                    GroupBuyOrderItem("原味贝果", 2, 900),
                    GroupBuyOrderItem("碱水面包", 3, 1200),
                ),
                courier = CourierType.SF_EXPRESS_COLD,
                origin = "广州",
                shipDateEpochDay = 19_750L,
            ),
        )

        val campusActivity = activities.upsert(
            GroupBuyActivityDraft(
                merchantId = campusMerchantId,
                activityMode = GroupBuyActivityMode.CAMPUS_GROUP_MEAL,
                summary = "今日团餐",
                disposition = GroupBuyDisposition.JOINED,
            ),
        )
        orders.upsert(
            GroupBuyOrderDraft(
                activityId = campusActivity.id,
                items = listOf(GroupBuyOrderItem("便当", 1, 1500)),
            ),
        )

        val snapshot = service.observeSnapshot().first()

        assertThat(snapshot.inflightOrders).hasSize(1)
        val entry = snapshot.inflightOrders.single()
        assertThat(entry.orderId).isEqualTo(onlineOrder.id)
        assertThat(entry.merchantId).isEqualTo(onlineMerchantId)
        assertThat(entry.merchantName).isEqualTo("线上面包房")
        assertThat(entry.itemNames).containsExactly("原味贝果", "碱水面包")
        assertThat(entry.totalItemCount).isEqualTo(5)
        assertThat(entry.shipLabel).contains("顺丰特快/冷链")
        assertThat(entry.shipLabel).contains("发货地 广州")
        assertThat(snapshot.inflightItemCount).isEqualTo(5)
    }

    @Test
    fun importedOrder_dropsOutOfInflightAfterImport() = runTest {
        val merchantId = createMerchant("入库后移出店")
        val activity = activities.upsert(
            GroupBuyActivityDraft(
                merchantId = merchantId,
                summary = "冷冻贝果团",
                disposition = GroupBuyDisposition.JOINED,
            ),
        )
        val order = orders.upsert(
            GroupBuyOrderDraft(
                activityId = activity.id,
                items = listOf(GroupBuyOrderItem("冷冻贝果", 2, 1200)),
            ),
        )

        assertThat(service.observeSnapshot().first().inflightOrders.map { it.orderId })
            .containsExactly(order.id)

        pantry.importOrderItems(
            sourceOrderId = order.id,
            drafts = order.items.map { item ->
                PantryItemDraft(
                    merchantId = merchantId,
                    itemName = item.name,
                    quantity = item.quantity,
                    unit = "份",
                    storageType = PantryStorageType.FREEZER,
                    referencePriceCents = item.unitPriceCents,
                )
            },
        )

        val snapshot = service.observeSnapshot().first()
        assertThat(snapshot.inflightOrders).isEmpty()
        assertThat(snapshot.inflightItemCount).isEqualTo(0)
    }

    @Test
    fun preferences_persistStatusCapAndNoteRoundTrip() = runTest {
        prefs.setPantrySpaceStatus(PantryStorageType.FRIDGE, PantrySpaceStatus.GETTING_FULL)
        prefs.setPantrySoftItemCap(PantryStorageType.FRIDGE, 6)
        prefs.setPantryCapacityNote(PantryStorageType.FRIDGE, "剩一格冷藏层")

        val stored = prefs.observePreferences().first().pantrySpace

        val fridge = stored[PantryStorageType.FRIDGE]!!
        assertThat(fridge.status).isEqualTo(PantrySpaceStatus.GETTING_FULL)
        assertThat(fridge.softItemCap).isEqualTo(6)
        assertThat(fridge.capacityNote).isEqualTo("剩一格冷藏层")

        // 清除手动状态不影响上限与备注。
        prefs.setPantrySpaceStatus(PantryStorageType.FRIDGE, PantrySpaceStatus.UNSET)
        val afterClear = prefs.observePreferences().first().pantrySpace[PantryStorageType.FRIDGE]!!
        assertThat(afterClear.status).isEqualTo(PantrySpaceStatus.UNSET)
        assertThat(afterClear.softItemCap).isEqualTo(6)
        assertThat(afterClear.capacityNote).isEqualTo("剩一格冷藏层")
    }

    @Test(expected = IllegalArgumentException::class)
    fun preferences_rejectsNonPositiveCap() = runTest {
        prefs.setPantrySoftItemCap(PantryStorageType.FREEZER, 0)
    }
}
