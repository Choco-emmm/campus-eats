package com.campuseats.storage

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.campuseats.parser.WatchSourceType
import com.campuseats.storage.db.CampusEatsDatabase
import com.campuseats.testutil.FakeClock
import com.campuseats.storage.GroupBuyActivityDraft
import com.campuseats.storage.GroupBuyOrderDraft
import com.campuseats.storage.GroupBuyOrderItem
import com.campuseats.storage.GroupBuyOrderRepository
import com.campuseats.storage.GroupBuyRepository
import com.campuseats.storage.MerchantDraft
import com.campuseats.storage.MerchantRepository
import com.campuseats.storage.SupplyMode
import com.campuseats.storage.WatchSourceRepository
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
class PickupPointRepositoryTest {

    private lateinit var database: CampusEatsDatabase
    private lateinit var clock: FakeClock
    private lateinit var repository: PickupPointRepository
    private lateinit var merchantRepository: MerchantRepository
    private lateinit var watchSourceRepository: WatchSourceRepository
    private lateinit var groupBuyRepository: GroupBuyRepository
    private lateinit var orderRepository: GroupBuyOrderRepository

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        database = Room.inMemoryDatabaseBuilder(context, CampusEatsDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        clock = FakeClock(1_760_000_000_000L)
        repository = PickupPointRepository(database, clock)
        merchantRepository = MerchantRepository(database, clock)
        watchSourceRepository = WatchSourceRepository(database, clock)
        groupBuyRepository = GroupBuyRepository(database, clock)
        orderRepository = GroupBuyOrderRepository(database, clock)
    }

    @After
    fun tearDown() {
        database.close()
    }

    private fun draft(
        name: String,
        aliases: List<String> = emptyList(),
        id: String? = null,
    ) = PickupPointDraft(id = id, name = name, aliases = aliases)

    @Test
    fun upsert_persistsNameAliasesAndTimestamps() = runTest {
        val saved = repository.upsert(draft("三饭", listOf("三饭自提点", " 三饭 ")))

        val all = repository.observeAll().first()
        assertThat(all).hasSize(1)
        assertThat(saved.name).isEqualTo("三饭")
        assertThat(saved.aliases).containsExactly("三饭自提点", "三饭")
        assertThat(saved.createdAtEpochMillis).isEqualTo(clock.nowEpochMillis())
    }

    @Test
    fun upsert_updatesExistingRecordAndMergesNormalizedName() = runTest {
        val saved = repository.upsert(draft("宿舍", listOf("宿舍楼下")))

        val updated = repository.upsert(
            draft(" 宿舍 ", listOf("南区宿舍", " 宿舍 "), id = saved.id),
        )

        assertThat(updated.id).isEqualTo(saved.id)
        assertThat(repository.observeAll().first()).hasSize(1)
        assertThat(updated.aliases).containsExactly("南区宿舍", "宿舍")

        // 不带 id 时命中同名归一化记录，并入更新，不另起重复行。
        repository.upsert(draft("三饭", listOf("三饭自提点")))
        repository.upsert(draft(" 三饭 ", aliases = listOf("三饭自提点")))
        assertThat(repository.observeAll().first()).hasSize(2)
        assertThat(repository.observeAll().first().first { it.name == "三饭" }.aliases)
            .containsExactly("三饭自提点")
    }

    @Test
    fun delete_removesRecord() = runTest {
        val saved = repository.upsert(draft("南门"))

        repository.delete(saved.id)

        assertThat(repository.observeAll().first()).isEmpty()
    }

    @Test
    fun delete_clearsSourceLinksAndNullsActivityOrderAndSourceReferences() = runTest {
        val merchant = merchantRepository.createMerchant(
            MerchantDraft(
                id = "m-1",
                name = "午团商家",
                supplyMode = SupplyMode.CAMPUS_GROUP_MEAL,
                channels = emptyList(),
            ),
        )
        val point = repository.upsert(PickupPointDraft(id = "pp-1", name = "三饭"))
        val source = watchSourceRepository.save(
            merchantId = merchant.merchant.id,
            sourceName = "午团群",
            sourceType = WatchSourceType.GROUP_CHAT,
            pickupPointIds = listOf("pp-1"),
        )
        watchSourceRepository.setLastPickupPointId(source.id, "pp-1")
        val activity = groupBuyRepository.upsert(
            GroupBuyActivityDraft(
                merchantId = merchant.merchant.id,
                summary = "周五团",
                pickupPointId = "pp-1",
            ),
        )
        orderRepository.upsert(
            GroupBuyOrderDraft(
                activityId = activity.id,
                items = listOf(GroupBuyOrderItem("吐司", 1, 800)),
                pickupPointId = "pp-1",
            ),
        )

        repository.delete(point.id)

        // 父行已删，且不残留任何指向该点的悬空引用。
        assertThat(repository.observeAll().first()).isEmpty()
        assertThat(database.sourcePickupPointDao().listPointIdsForSource(source.id)).isEmpty()
        val clearedActivity = groupBuyRepository.observeActivities().first().single()
        assertThat(clearedActivity.pickupPointId).isNull()
        val clearedOrder = orderRepository.observeOrders().first().single()
        assertThat(clearedOrder.pickupPointId).isNull()
        val clearedSource = watchSourceRepository.observeAll().first().single()
        assertThat(clearedSource.lastPickupPointId).isNull()
        // 活动提供点关联行随删除显式清理，不留悬空 FK。
        assertThat(database.activityPickupPointDao().listPointIdsForActivity(activity.id)).isEmpty()
    }

    @Test
    fun delete_clearsActivityProvidedLinksAndKeepsRemainingPoint() = runTest {
        val merchant = merchantRepository.createMerchant(
            MerchantDraft(
                id = "m-1",
                name = "午团商家",
                supplyMode = SupplyMode.CAMPUS_GROUP_MEAL,
                channels = emptyList(),
            ),
        )
        repository.upsert(PickupPointDraft(id = "pp-1", name = "三饭"))
        repository.upsert(PickupPointDraft(id = "pp-2", name = "南门"))
        val activity = groupBuyRepository.upsert(
            GroupBuyActivityDraft(
                merchantId = merchant.merchant.id,
                summary = "周五团",
                pickupPointId = "pp-1",
                providedPickupPointIds = listOf("pp-1", "pp-2"),
            ),
        )

        repository.delete("pp-1")

        val links = database.activityPickupPointDao().listPointIdsForActivity(activity.id)
        assertThat(links).containsExactly("pp-2")
        val clearedActivity = groupBuyRepository.getActivity(activity.id)!!
        assertThat(clearedActivity.pickupPointId).isNull()
        assertThat(clearedActivity.providedPickupPointIds).containsExactly("pp-2")
    }

    @Test
    fun rename_keepsActivityReferenceAndResolvesNewNameById() = runTest {
        val merchant = merchantRepository.createMerchant(
            MerchantDraft(
                id = "m-1",
                name = "午团商家",
                supplyMode = SupplyMode.CAMPUS_GROUP_MEAL,
                channels = emptyList(),
            ),
        )
        val point = repository.upsert(PickupPointDraft(id = "pp-1", name = "三饭"))
        val activity = groupBuyRepository.upsert(
            GroupBuyActivityDraft(
                merchantId = merchant.merchant.id,
                summary = "周五团",
                pickupPointId = "pp-1",
                providedPickupPointIds = listOf("pp-1"),
            ),
        )

        repository.upsert(PickupPointDraft(id = point.id, name = "三饭新名"))

        val renamed = repository.observeAll().first().single()
        assertThat(renamed.name).isEqualTo("三饭新名")
        // 引用不丢：活动仍按 id 关联，展示时解析到新名。
        val kept = groupBuyRepository.getActivity(activity.id)!!
        assertThat(kept.pickupPointId).isEqualTo("pp-1")
        assertThat(kept.providedPickupPointIds).containsExactly("pp-1")
    }

    @Test
    fun moveUp_swapsWithPreviousAndKeepsOrder() = runTest {
        val first = repository.upsert(draft("宿舍"))
        val second = repository.upsert(draft("三饭"))
        val third = repository.upsert(draft("南门"))

        val after = repository.moveUp(second.id)

        assertThat(after.map { it.id }).containsExactly(second.id, first.id, third.id).inOrder()
        // 顶部条目上移保持不变。
        assertThat(repository.moveUp(after.first().id).map { it.id })
            .containsExactly(second.id, first.id, third.id).inOrder()
    }

    @Test
    fun moveDown_swapsWithNextAndKeepsOrder() = runTest {
        val first = repository.upsert(draft("宿舍"))
        val second = repository.upsert(draft("三饭"))

        val after = repository.moveDown(first.id)

        assertThat(after.map { it.id }).containsExactly(second.id, first.id).inOrder()
        // 底部条目下移保持不变。
        assertThat(repository.moveDown(after.last().id).map { it.id })
            .containsExactly(second.id, first.id).inOrder()
    }

    @Test
    fun addFavoritePoint_appendsNewAndReusesExistingByNormalizedName() = runTest {
        val first = repository.addFavoritePoint("三饭", listOf("三饭自提点"))

        val second = repository.addFavoritePoint(" 三饭 ")
        val third = repository.addFavoritePoint("南门", listOf("南区南门"))

        val all = repository.observeAll().first()
        assertThat(all).hasSize(2)
        assertThat(second.id).isEqualTo(first.id)
        assertThat(all.map { it.id }).containsExactly(first.id, third.id).inOrder()
        assertThat(all[1].aliases).containsExactly("南区南门")
    }

    @Test
    fun upsert_rejectsBlankName() = runTest {
        assertThrows(IllegalArgumentException::class.java) {
            kotlinx.coroutines.runBlocking { repository.upsert(draft("   ")) }
        }
    }

    @Test
    fun delete_clearsMerchantDefaultPointsAndActivityActualPickupPointId() = runTest {
        val merchant = merchantRepository.createMerchant(
            MerchantDraft(
                id = "m-default",
                name = "午团商家",
                supplyMode = SupplyMode.CAMPUS_GROUP_MEAL,
                channels = emptyList(),
            ),
        )
        repository.upsert(PickupPointDraft(id = "pp-1", name = "三饭"))
        repository.upsert(PickupPointDraft(id = "pp-2", name = "南门"))
        merchantRepository.replaceDefaultPickupPointIds(merchant.merchant.id, listOf("pp-1", "pp-2"))

        val activity = groupBuyRepository.upsert(
            GroupBuyActivityDraft(
                merchantId = merchant.merchant.id,
                summary = "周五团",
                providedPickupPointIds = listOf("pp-1", "pp-2"),
            ),
        )
        groupBuyRepository.joinCampusActivity(
            activityId = activity.id,
            actualPickupPointId = "pp-1",
            pickupNote = "微辣",
        )

        repository.delete("pp-1")

        val updatedMerchant = merchantRepository.getMerchant(merchant.merchant.id)!!
        assertThat(updatedMerchant.merchant.defaultPickupPointIds).containsExactly("pp-2")
        val updatedActivity = groupBuyRepository.getActivity(activity.id)!!
        assertThat(updatedActivity.actualPickupPointId).isNull()
        assertThat(updatedActivity.providedPickupPointIds).containsExactly("pp-2")
        assertThat(updatedActivity.pickupNote).isEqualTo("微辣")
    }

    @Test
    fun delete_clearsAllFiveReferencesAtomicallyWithoutForeignKeyFailures() = runTest {
        val merchant = merchantRepository.createMerchant(
            MerchantDraft(
                id = "m-all-refs",
                name = "全引用商家",
                supplyMode = SupplyMode.CAMPUS_GROUP_MEAL,
                channels = emptyList(),
            ),
        )
        repository.upsert(PickupPointDraft(id = "pp-del", name = "待删点"))
        merchantRepository.replaceDefaultPickupPointIds(merchant.merchant.id, listOf("pp-del"))
        val source = watchSourceRepository.save(
            merchantId = merchant.merchant.id,
            sourceName = "全引用群",
            sourceType = WatchSourceType.GROUP_CHAT,
            pickupPointIds = listOf("pp-del"),
        )
        watchSourceRepository.setLastPickupPointId(source.id, "pp-del")
        val activity = groupBuyRepository.upsert(
            GroupBuyActivityDraft(
                merchantId = merchant.merchant.id,
                summary = "全引用活动",
                pickupPointId = "pp-del",
                providedPickupPointIds = listOf("pp-del"),
                actualPickupPointId = "pp-del",
            ),
        )

        repository.delete("pp-del")

        assertThat(repository.listAll()).isEmpty()
        assertThat(merchantRepository.getMerchant(merchant.merchant.id)!!.merchant.defaultPickupPointIds).isEmpty()
        assertThat(database.sourcePickupPointDao().listPointIdsForSource(source.id)).isEmpty()
        assertThat(watchSourceRepository.getLastPickupPointId(source.id)).isNull()
        val reloaded = groupBuyRepository.getActivity(activity.id)!!
        assertThat(reloaded.pickupPointId).isNull()
        assertThat(reloaded.actualPickupPointId).isNull()
        assertThat(reloaded.providedPickupPointIds).isEmpty()
        assertThat(reloaded.offeredPickupPointIds).isEmpty()
    }
}
