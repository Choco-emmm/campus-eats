package com.campuseats.storage

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.campuseats.parser.WatchSourceType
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

/**
 * 归档只改商家的可见性标记：不级联删除开团活动 / 跟团订单 / 用餐记录 / 囤货条目 / 发团来源，
 * 且历史回看用的名称索引仍能按原商家还原名称。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class MerchantArchiveHistoryTest {

    private lateinit var database: CampusEatsDatabase
    private lateinit var clock: FakeClock
    private lateinit var merchants: MerchantRepository
    private lateinit var activities: GroupBuyRepository
    private lateinit var orders: GroupBuyOrderRepository
    private lateinit var records: MealRecordRepository
    private lateinit var pantry: PantryRepository
    private lateinit var watchSources: WatchSourceRepository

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
        records = MealRecordRepository(database, clock)
        pantry = PantryRepository(database, clock)
        watchSources = WatchSourceRepository(database, clock)
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun archivingMerchant_keepsActivitiesOrdersRecordsAndPantryItemsResolvable() = runTest {
        val merchant = merchants.createMerchant(
            MerchantDraft(
                name = "归档面馆",
                supplyMode = SupplyMode.CAMPUS_GROUP_MEAL,
                channels = listOf(
                    ChannelEntryDraft(
                        platform = ChannelPlatform.WECHAT_GROUP,
                        label = "面馆群",
                        rawTarget = "归档面馆群",
                        isPreferred = true,
                    )
                ),
            )
        )
        val merchantId = merchant.merchant.id

        val activity = activities.upsert(
            GroupBuyActivityDraft(merchantId = merchantId, summary = "周五牛肉面")
        )
        orders.upsert(
            GroupBuyOrderDraft(
                activityId = activity.id,
                items = listOf(GroupBuyOrderItem("牛肉面", 1, 1800)),
            )
        )
        records.upsert(
            MealRecordDraft(merchantId = merchantId, itemNames = listOf("牛肉面"), sentiment = MealSentiment.GOOD)
        )
        pantry.upsert(
            PantryItemDraft(
                merchantId = merchantId,
                itemName = "挂面",
                quantity = 2,
                unit = "包",
                storageType = PantryStorageType.ROOM_TEMP,
            )
        )
        watchSources.save(
            merchantId = merchantId,
            sourceName = "面馆群",
            sourceType = WatchSourceType.GROUP_CHAT,
        )

        merchants.setArchived(merchantId, archived = true)

        // 归档后抽查默认池：列表、推荐与采购候选用的同一个默认筛选都不再包含它。
        assertThat(merchants.observeMerchants().first().map { it.merchant.id }).doesNotContain(merchantId)
        // 历史子表行数不变，且仍能按原商家 id 取出。
        assertThat(activities.listActivitiesForMerchant(merchantId).map { it.id }).containsExactly(activity.id)
        assertThat(orders.observeOrders().first()).hasSize(1)
        assertThat(records.observeRecords(merchantId).first()).hasSize(1)
        assertThat(pantry.observeForMerchant(merchantId).first()).hasSize(1)
        assertThat(watchSources.observeAll().first().map { it.merchantId }).containsExactly(merchantId)
        // 归档商家本身仍可打开详情回看。
        assertThat(merchants.observeMerchant(merchantId).first()?.merchant?.isArchived).isTrue()
    }

    @Test
    fun merchantNameIndex_keepsArchivedNamesAndSkipsDeletedOnes() = runTest {
        val kept = merchants.createMerchant(MerchantDraft(name = "保留小馆", supplyMode = SupplyMode.DELIVERY, channels = emptyList()))
        val archived = merchants.createMerchant(MerchantDraft(name = "误建面包店", supplyMode = SupplyMode.ONLINE_BAKERY, channels = emptyList()))
        val deleted = merchants.createMerchant(MerchantDraft(name = "已删小铺", supplyMode = SupplyMode.RETAIL_BRAND, channels = emptyList()))

        merchants.setArchived(archived.merchant.id, archived = true)
        merchants.softDeleteMerchant(deleted.merchant.id)

        val index = merchants.observeMerchantNameIndex().first()

        assertThat(index[kept.merchant.id]).isEqualTo("保留小馆")
        assertThat(index[archived.merchant.id]).isEqualTo("误建面包店")
        assertThat(index.containsKey(deleted.merchant.id)).isFalse()
    }

    @Test
    fun restoringArchivedMerchant_bringsItBackToDefaultPoolAndKeepsHistory() = runTest {
        val merchant = merchants.createMerchant(MerchantDraft(name = "恢复奶茶店", supplyMode = SupplyMode.DELIVERY, channels = emptyList()))
        val merchantId = merchant.merchant.id
        records.upsert(MealRecordDraft(merchantId = merchantId, itemNames = listOf("杨枝甘露")))

        merchants.setArchived(merchantId, archived = true)
        assertThat(merchants.observeMerchants().first()).isEmpty()
        assertThat(
            merchants.observeMerchants(MerchantFilter(includeArchived = true)).first().map { it.merchant.id }
        ).containsExactly(merchantId)

        merchants.setArchived(merchantId, archived = false)

        assertThat(merchants.observeMerchants().first().map { it.merchant.id }).containsExactly(merchantId)
        assertThat(merchants.observeMerchant(merchantId).first()?.merchant?.isArchived).isFalse()
        assertThat(records.observeRecords(merchantId).first()).hasSize(1)
    }

    @Test
    fun quickCreatedMerchant_canBeWithdrawnByArchivingWithoutTouchingOtherMerchants() = runTest {
        val kept = merchants.createQuickMerchant("原本的面馆", SupplyMode.CAMPUS_GROUP_MEAL)
        val mistaken = merchants.createQuickMerchant("填错的奶茶店", SupplyMode.CAMPUS_GROUP_MEAL)

        merchants.setArchived(mistaken.merchant.id, archived = true)

        assertThat(merchants.observeMerchants().first().map { it.merchant.id }).containsExactly(kept.merchant.id)
        val archivedView = merchants.observeMerchants(MerchantFilter(includeArchived = true)).first()
        assertThat(archivedView.map { it.merchant.id })
            .containsExactly(kept.merchant.id, mistaken.merchant.id)
    }
}
