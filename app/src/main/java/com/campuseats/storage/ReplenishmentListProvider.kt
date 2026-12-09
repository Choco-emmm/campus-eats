package com.campuseats.storage

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine

/**
 * 待补货 / 想买清单的确定性聚合：
 * - 全部「想买」单品入选；
 * - 「常回购」单品仅在当前无现货（囤货现货中没有同商家同品名批次）时入选；
 * - 「单品避雷」绝不出现；
 * - 同一商家、同品名只列一条；常回购待补货排在想买之前。
 */
class ReplenishmentListProvider(
    private val tracked: TrackedItemRepository,
    private val pantry: PantryRepository,
    private val merchants: MerchantRepository,
) {
    fun observeReplenishmentList(): Flow<List<ReplenishmentEntry>> =
        combine(
            tracked.observeAll(),
            pantry.observeStock(),
            merchants.observeMerchants(),
        ) { items, stock, profiles -> aggregate(items, stock, profiles) }

    internal fun aggregate(
        items: List<TrackedItem>,
        stock: List<PantryItem>,
        profiles: List<MerchantProfile>,
    ): List<ReplenishmentEntry> {
        val stockKeys = stock
            .filterNot { it.isDepleted }
            .mapTo(HashSet()) { it.merchantId to it.itemName.trim() }
        val profilesByMerchant = profiles.associateBy { it.merchant.id }
        val seen = mutableSetOf<Pair<String, String>>()
        val entries = mutableListOf<ReplenishmentEntry>()

        items.forEach { item ->
            val key = item.merchantId to item.itemName.trim()
            if (!seen.add(key)) return@forEach
            val reason = when (item.tag) {
                TrackedItemTag.AVOID -> return@forEach
                TrackedItemTag.STAPLE -> {
                    if (key in stockKeys) return@forEach
                    ReplenishmentReason.STAPLE_OUT_OF_STOCK
                }
                TrackedItemTag.WANT_TO_TRY -> ReplenishmentReason.WANT_TO_TRY
            }
            entries += ReplenishmentEntry(
                tracked = item,
                profile = profilesByMerchant[item.merchantId],
                reason = reason,
            )
        }

        return entries.sortedWith(
            compareBy(
                { it.reason.ordinal },
                { -it.tracked.updatedAtEpochMillis },
            )
        )
    }
}
