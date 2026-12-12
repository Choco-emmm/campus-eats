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
class GroupBuyOrderRepositoryTest {

    private lateinit var database: CampusEatsDatabase
    private lateinit var clock: FakeClock
    private lateinit var merchants: MerchantRepository
    private lateinit var activities: GroupBuyRepository
    private lateinit var orders: GroupBuyOrderRepository
    private lateinit var pickupPoints: PickupPointRepository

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
        pickupPoints = PickupPointRepository(database, clock)
    }

    @After
    fun tearDown() {
        database.close()
    }

    private suspend fun activity(): GroupBuyActivity {
        val merchant = merchants.createMerchant(
            MerchantDraft(
                name = "吐司店",
                supplyMode = SupplyMode.ONLINE_BAKERY,
                channels = listOf(
                    ChannelEntryDraft(
                        platform = ChannelPlatform.WEIDIAN,
                        label = "微店",
                        rawTarget = "campus-eats://shop/toast",
                        isPreferred = true,
                    )
                ),
            )
        )
        return activities.upsert(
            GroupBuyActivityDraft(
                merchantId = merchant.merchant.id,
                summary = "周五吐司团",
                disposition = GroupBuyDisposition.JOINED,
            )
        )
    }

    @Test
    fun upsertComputesTotalFromItemsWhenNotOverridden() = runTest {
        val target = activity()
        val order = orders.upsert(
            GroupBuyOrderDraft(
                activityId = target.id,
                items = listOf(
                    GroupBuyOrderItem("生吐司", quantity = 2, unitPriceCents = 1800),
                    GroupBuyOrderItem("贝果", quantity = 1, unitPriceCents = 900),
                )
            )
        )

        assertThat(order.autoTotalCents).isEqualTo(4500)
        assertThat(order.effectiveTotalCents).isEqualTo(4500)
        assertThat(order.totalManuallyOverridden).isFalse()
        assertThat(order.items.size).isEqualTo(2)
    }

    @Test
    fun manualTotalIsKeptAfterEditingItems() = runTest {
        val target = activity()
        val created = orders.upsert(
            GroupBuyOrderDraft(
                activityId = target.id,
                items = listOf(GroupBuyOrderItem("生吐司", 1, 1800)),
                totalPaidCents = 1500,
                courier = CourierType.SF_EXPRESS_COLD,
                origin = "杭州",
            )
        )
        assertThat(created.totalManuallyOverridden).isTrue()
        assertThat(created.effectiveTotalCents).isEqualTo(1500)

        val updated = orders.upsert(
            GroupBuyOrderDraft(
                id = created.id,
                activityId = target.id,
                items = listOf(GroupBuyOrderItem("生吐司", 2, 1800)),
                totalPaidCents = 1500,
            )
        )
        assertThat(updated.items.single().quantity).isEqualTo(2)
        assertThat(updated.effectiveTotalCents).isEqualTo(1500)
        assertThat(updated.courier).isNull()
    }

    @Test
    fun ordersAreGroupedByActivityAndDeletedWithIt() = runTest {
        val target = activity()
        orders.upsert(
            GroupBuyOrderDraft(
                activityId = target.id,
                items = listOf(GroupBuyOrderItem("贝果", 1, 900)),
            )
        )
        assertThat(orders.observeOrdersForActivity(target.id).first()).hasSize(1)

        activities.delete(target.id)

        assertThat(orders.observeOrders().first()).isEmpty()
    }

    @Test
    fun rejectsEmptyItemsAndUnknownActivity() = runTest {
        val target = activity()
        assertThrows(IllegalArgumentException::class.java) {
            kotlinx.coroutines.runBlocking {
                orders.upsert(GroupBuyOrderDraft(activityId = target.id, items = emptyList()))
            }
        }
        assertThrows(IllegalArgumentException::class.java) {
            kotlinx.coroutines.runBlocking {
                orders.upsert(
                    GroupBuyOrderDraft(
                        activityId = "missing",
                        items = listOf(GroupBuyOrderItem("贝果", 1, 900)),
                    )
                )
            }
        }
    }

    @Test
    fun upsert_persistsSelectedPickupPointAndAllowsUnknownNullToSave() = runTest {
        val target = activity()
        pickupPoints.upsert(PickupPointDraft(id = "pp-1", name = "三饭"))

        val withPoint = orders.upsert(
            GroupBuyOrderDraft(
                activityId = target.id,
                items = listOf(GroupBuyOrderItem("贝果", 1, 900)),
                pickupPointId = "pp-1",
            ),
        )
        assertThat(withPoint.pickupPointId).isEqualTo("pp-1")
        assertThat(orders.getOrder(withPoint.id)?.pickupPointId).isEqualTo("pp-1")

        // 未知取餐点（未匹配）：为空也能保存成功并落库，不抛错。
        val unmatched = orders.upsert(
            GroupBuyOrderDraft(
                activityId = target.id,
                items = listOf(GroupBuyOrderItem("吐司", 1, 800)),
                pickupPointId = null,
            ),
        )
        assertThat(unmatched.pickupPointId).isNull()
        assertThat(orders.getOrder(unmatched.id)?.pickupPointId).isNull()
    }

    @Test
    fun orderPoint_outsideActivityProvidedSet_isRejected_andInsiderSavesWithReadBack() = runTest {
        val target = activity()
        pickupPoints.upsert(PickupPointDraft(id = "pp-1", name = "三饭"))
        pickupPoints.upsert(PickupPointDraft(id = "pp-2", name = "南门"))
        pickupPoints.upsert(PickupPointDraft(id = "pp-3", name = "东门"))
        activities.upsert(
            GroupBuyActivityDraft(
                id = target.id,
                merchantId = target.merchantId,
                pickupPointId = "pp-1",
                providedPickupPointIds = listOf("pp-1", "pp-2"),
            )
        )

        assertThrows(IllegalArgumentException::class.java) {
            kotlinx.coroutines.runBlocking {
                orders.upsert(
                    GroupBuyOrderDraft(
                        activityId = target.id,
                        items = listOf(GroupBuyOrderItem("贝果", 1, 900)),
                        pickupPointId = "pp-3",
                    ),
                )
            }
        }

        val saved = orders.upsert(
            GroupBuyOrderDraft(
                activityId = target.id,
                items = listOf(GroupBuyOrderItem("贝果", 1, 900)),
                pickupPointId = "pp-2",
            ),
        )
        assertThat(saved.pickupPointId).isEqualTo("pp-2")
        assertThat(orders.getOrder(saved.id)?.pickupPointId).isEqualTo("pp-2")
    }

    @Test
    fun switchingOrderPickupPoint_recordsLatestChoiceWithoutTouchingOtherOrders() = runTest {
        val target = activity()
        pickupPoints.upsert(PickupPointDraft(id = "pp-1", name = "三饭"))
        pickupPoints.upsert(PickupPointDraft(id = "pp-2", name = "南门"))
        activities.upsert(
            GroupBuyActivityDraft(
                id = target.id,
                merchantId = target.merchantId,
                pickupPointId = "pp-1",
                providedPickupPointIds = listOf("pp-1", "pp-2"),
            )
        )

        val first = orders.upsert(
            GroupBuyOrderDraft(
                activityId = target.id,
                items = listOf(GroupBuyOrderItem("贝果", 1, 900)),
                pickupPointId = "pp-1",
            ),
        )
        val second = orders.upsert(
            GroupBuyOrderDraft(
                activityId = target.id,
                items = listOf(GroupBuyOrderItem("吐司", 1, 800)),
                pickupPointId = "pp-1",
            ),
        )

        // 一键切换：同一活动的两笔订单各记各的实际取餐点。
        val switched = orders.upsert(
            GroupBuyOrderDraft(
                id = first.id,
                activityId = target.id,
                items = first.items,
                pickupPointId = "pp-2",
            ),
        )

        assertThat(switched.pickupPointId).isEqualTo("pp-2")
        assertThat(orders.getOrder(first.id)?.pickupPointId).isEqualTo("pp-2")
        assertThat(orders.getOrder(second.id)?.pickupPointId).isEqualTo("pp-1")
    }

    @Test
    fun legacyActivity_primaryPointAcceptedWithoutProvidedLinks() = runTest {
        val target = activity()
        pickupPoints.upsert(PickupPointDraft(id = "pp-1", name = "三饭"))
        activities.upsert(
            GroupBuyActivityDraft(
                id = target.id,
                merchantId = target.merchantId,
                pickupPointId = "pp-1",
            )
        )

        val saved = orders.upsert(
            GroupBuyOrderDraft(
                activityId = target.id,
                items = listOf(GroupBuyOrderItem("吐司", 1, 800)),
                pickupPointId = "pp-1",
            ),
        )
        assertThat(saved.pickupPointId).isEqualTo("pp-1")
    }
}
