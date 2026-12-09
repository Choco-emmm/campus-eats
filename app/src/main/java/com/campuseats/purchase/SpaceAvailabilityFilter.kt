package com.campuseats.purchase

import com.campuseats.storage.GroupBuyActivity
import com.campuseats.storage.MerchantProfile
import com.campuseats.storage.PantryItem
import com.campuseats.storage.PantrySpaceSnapshot
import com.campuseats.storage.PantrySpaceStatus
import com.campuseats.storage.PantryStorageType
import com.campuseats.storage.TrackedItem

/** 被确定性剔除的候选记录：保留剔除原因，便于测试断言与后续界面说明。 */
data class FilteredCandidate(
    val kind: Kind,
    val label: String,
    val reason: String,
) {
    enum class Kind { MERCHANT, TRACKED_ITEM, ACTIVITY }
}

/**
 * 空间可用性确定性过滤：某温区被标记为「无此空间」时，把已有囤货证据归属到
 * 该温区的商家 / 关注单品 / 开团活动剔出候选池。
 *
 * 数据模型没有单品级保存方式标签，温区归属只能用本机已录入囤货的存放方式作证据；
 * 没有囤货证据的候选不臆测归属，一律保留（宁可不剔，不误剔）。
 */
internal object SpaceAvailabilityFilter {

    /** 被标记为「无此空间」的温区。 */
    fun unavailableZones(snapshot: PantrySpaceSnapshot): Set<PantryStorageType> =
        snapshot.zones
            .filter { it.effectiveStatus == PantrySpaceStatus.UNAVAILABLE }
            .map { it.storageType }
            .toSet()

    /** 商家名下未耗尽囤货所覆盖的温区。 */
    fun merchantZones(stock: List<PantryItem>): Map<String, Set<PantryStorageType>> =
        stock.filterNot { it.isDepleted }
            .filter { it.merchantId != null }
            .groupBy { it.merchantId!! }
            .mapValues { (_, items) -> items.map { it.storageType }.toSet() }

    /** 同商家同品名囤货所覆盖的温区。 */
    fun itemZones(stock: List<PantryItem>): Map<TrackedItemKey, Set<PantryStorageType>> =
        stock.filterNot { it.isDepleted }
            .groupBy { TrackedItemKey(it.merchantId, it.itemName.trim()) }
            .mapValues { (_, items) -> items.map { it.storageType }.toSet() }

    /** 商家是否有任一未耗尽囤货落在不可用温区。 */
    fun merchantBlocked(
        merchantId: String,
        merchantZones: Map<String, Set<PantryStorageType>>,
        unavailable: Set<PantryStorageType>,
    ): Boolean = (merchantZones[merchantId] ?: emptySet()).intersect(unavailable).isNotEmpty()

    /** 单品是否有任一未耗尽囤货落在不可用温区。 */
    fun itemBlocked(
        merchantId: String,
        itemName: String,
        itemZones: Map<TrackedItemKey, Set<PantryStorageType>>,
        unavailable: Set<PantryStorageType>,
    ): Boolean = (itemZones[TrackedItemKey(merchantId, itemName)] ?: emptySet()).intersect(unavailable).isNotEmpty()
}

/** 同商家同品名的稳定键：跨复用处统一拼接，避免散落字符串键。 */
data class TrackedItemKey(val merchantId: String?, val itemName: String)
