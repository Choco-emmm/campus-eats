package com.campuseats.storage

import com.campuseats.core.Clock
import com.campuseats.delivery.DeliveryEtaEstimator
import com.campuseats.storage.db.CampusEatsDatabase
import com.campuseats.storage.db.GroupBuyOrderDao
import com.campuseats.storage.db.GroupBuyOrderEntity
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.util.UUID

/**
 * 跟团订单仓库：0..N 笔订单强归属一次开团活动，删除活动时随外键级联清理。
 */
class GroupBuyOrderRepository(
    private val database: CampusEatsDatabase,
    private val clock: Clock,
) {
    private val orderDao: GroupBuyOrderDao = database.groupBuyOrderDao()
    private val activityDao = database.groupBuyActivityDao()
    private val activityLinkDao = database.activityPickupPointDao()

    fun observeOrders(): Flow<List<GroupBuyOrder>> =
        orderDao.observeAll().map { rows -> rows.map { it.toDomain() } }

    fun observeOrdersForActivity(activityId: String): Flow<List<GroupBuyOrder>> =
        orderDao.observeByActivity(activityId).map { rows -> rows.map { it.toDomain() } }

    suspend fun getOrder(orderId: String): GroupBuyOrder? = orderDao.getById(orderId)?.toDomain()

    suspend fun getAllOrders(): List<GroupBuyOrder> = orderDao.getAllOrders().map { it.toDomain() }

    suspend fun upsert(draft: GroupBuyOrderDraft): GroupBuyOrder {
        val activity = requireNotNull(activityDao.getById(draft.activityId)) { "开团活动不存在，无法记录跟团订单" }
        // 订单实际点必须落在活动提供的取餐点集合内（主点计入集合）；越界选择拒绝保存，未选择（null）保留。
        // 活动未显式定义提供集合（旧数据 / 自动捕获未填点）时放宽到旧行为：已知点或空值均可保存。
        val offeredIds = (activityLinkDao.listPointIdsForActivity(activity.id) + listOfNotNull(activity.pickupPointId)).toSet()
        if (offeredIds.isNotEmpty()) {
            require(draft.pickupPointId == null || draft.pickupPointId in offeredIds) {
                "所选取餐点不属于该活动提供的取餐点"
            }
        }

        val items = draft.items
            .map {
                GroupBuyOrderItem(
                    name = it.name.trim(),
                    quantity = it.quantity.coerceAtLeast(1),
                    unitPriceCents = it.unitPriceCents.coerceAtLeast(0),
                )
            }
            .filter { it.name.isNotEmpty() }
        require(items.isNotEmpty()) { "请至少填写一个商品" }

        val existing = draft.id?.takeIf { it.isNotBlank() }?.let { orderDao.getById(it) }
        if (draft.id != null) requireNotNull(existing) { "跟团订单不存在" }

        val autoTotal = items.sumOf { it.subtotalCents }
        val manualTotal = draft.totalPaidCents?.takeIf { it >= 0 && it != autoTotal }
        val now = clock.nowEpochMillis()

        val distanceTier = draft.distanceTierOverride
            ?: DeliveryEtaEstimator.tierOf(draft.origin, draft.destinationProvince)
        val autoEta = if (
            !draft.etaManuallyOverridden &&
            draft.shipDateEpochDay != null &&
            draft.courier != null &&
            distanceTier != null
        ) {
            DeliveryEtaEstimator.estimate(draft.shipDateEpochDay, draft.courier, distanceTier)
        } else {
            null
        }
        val etaStart = if (draft.etaManuallyOverridden) draft.etaStartEpochDay else autoEta?.startEpochDay
        val etaEnd = if (draft.etaManuallyOverridden) draft.etaEndEpochDay else autoEta?.endEpochDay

        val entity = GroupBuyOrderEntity(
            id = existing?.id ?: draft.id ?: UUID.randomUUID().toString(),
            activityId = draft.activityId,
            items = items,
            totalPaidCents = manualTotal,
            totalManuallyOverridden = manualTotal != null,
            shipDateEpochDay = draft.shipDateEpochDay,
            courier = draft.courier,
            origin = draft.origin?.trim()?.takeIf { it.isNotEmpty() },
            destinationProvince = draft.destinationProvince?.trim()?.takeIf { it.isNotEmpty() },
            distanceTierOverride = draft.distanceTierOverride,
            etaStartEpochDay = etaStart,
            etaEndEpochDay = etaEnd,
            etaManuallyOverridden = draft.etaManuallyOverridden,
            calendarEventId = existing?.calendarEventId,
            calendarSyncEnabled = draft.calendarSyncEnabled,
            notes = draft.notes?.trim()?.takeIf { it.isNotEmpty() },
            orderImagePaths = draft.orderImagePaths.map { it.trim() }.filter { it.isNotEmpty() }.take(MAX_ORDER_IMAGES),
            pickupPointId = draft.pickupPointId?.takeIf { it.isNotBlank() },
            pickupPointRaw = draft.pickupPointRaw?.trim()?.takeIf { it.isNotEmpty() },
            createdAtEpochMillis = existing?.createdAtEpochMillis ?: now,
            updatedAtEpochMillis = now,
        )
        orderDao.upsert(entity)
        return entity.toDomain()
    }

    suspend fun updateCalendarEventId(orderId: String, eventId: String?): GroupBuyOrder? {
        orderDao.updateCalendarEventId(orderId, eventId, clock.nowEpochMillis())
        return orderDao.getById(orderId)?.toDomain()
    }

    suspend fun delete(orderId: String) {
        orderDao.delete(orderId)
    }
}
