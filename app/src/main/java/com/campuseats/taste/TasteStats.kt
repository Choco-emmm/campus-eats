package com.campuseats.taste

import com.campuseats.storage.MealSlot

/** 高频好评品名（近 90 天）及其出现次数。 */
data class ItemStat(
    val name: String,
    val count: Int,
)

/** 高频好评商家（近 90 天）：好评打卡次数与代表好评品名。 */
data class MerchantStat(
    val merchantId: String,
    val name: String?,
    val goodRecordCount: Int,
    val likedItems: List<String>,
)

/**
 * 零 Token 本地确定性统计快照：每次提炼 / 推荐时由有效用餐记录实时计算，不冗余落盘。
 *
 * - [globalAverageCents]：全部有效记录的实付参考均价；
 * - [slotAverageCents]：仅对样本量达标的餐段输出均价，不足或无餐段标记时回退全局均价；
 * - [favoriteMerchants] / [favoriteItems]：近 90 天高频好评商家与品名；
 * - [avoidItemsByMerchant]：单店避坑品，归属具体商家，不外推为全局忌口。
 */
data class TasteStatsSnapshot(
    val globalAverageCents: Long?,
    val slotAverageCents: Map<MealSlot, Long>,
    val favoriteMerchants: List<MerchantStat>,
    val favoriteItems: List<ItemStat>,
    val avoidItemsByMerchant: Map<String, List<String>>,
) {
    companion object {
        val EMPTY = TasteStatsSnapshot(
            globalAverageCents = null,
            slotAverageCents = emptyMap(),
            favoriteMerchants = emptyList(),
            favoriteItems = emptyList(),
            avoidItemsByMerchant = emptyMap(),
        )
    }
}
