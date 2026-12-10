package com.campuseats.ui.groupbuy

import com.campuseats.storage.PickupPoint
import com.campuseats.storage.WatchSource

/**
 * 按归属商家解析活动可选取餐点：取该商家所有发团来源支持点的并集，
 * 再按常用点清单顺序展开。未选商家或该商家未配置支持点时返回空集合，
 * 由调用方展示空态配置引导。
 */
fun supportedPickupPointsFor(
    watchSources: List<WatchSource>,
    pickupPoints: List<PickupPoint>,
    merchantId: String?,
): List<PickupPoint> {
    if (merchantId.isNullOrBlank()) return emptyList()
    val supportedIds = watchSources
        .filter { it.merchantId == merchantId }
        .flatMap { it.pickupPointIds }
        .distinct()
    if (supportedIds.isEmpty()) return emptyList()
    val idSet = supportedIds.toSet()
    return pickupPoints.filter { it.id in idSet }
}
