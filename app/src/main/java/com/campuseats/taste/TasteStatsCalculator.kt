package com.campuseats.taste

import com.campuseats.core.Clock
import com.campuseats.core.DAY_MILLIS
import com.campuseats.storage.MealRecord
import com.campuseats.storage.MealSentiment

/**
 * 零 Token 本地统计底座：从有效用餐记录实时聚合参考均价与近期好评 / 避坑品，
 * 不写回 Room，也不调用任何外部模型。
 */
class TasteStatsCalculator(private val clock: Clock) {

    fun compute(
        records: List<MealRecord>,
        merchantName: (String) -> String?,
    ): TasteStatsSnapshot {
        // 未归属餐不进入口味画像与商家统计（#208）。
        val valid = records.filter { !it.excludeFromTasteProfile && it.isAssigned }
        val now = clock.nowEpochMillis()
        val recentCutoff = now - RECENT_WINDOW_DAYS * DAY_MILLIS

        val globalAverage = valid.mapNotNull { it.paidPriceCents }.averageCentsOrNull()

        val slotPrices = valid
            .filter { it.mealSlot != null && it.paidPriceCents != null }
            .groupBy { it.mealSlot!! }
            .filterValues { it.size >= SLOT_SAMPLE_MIN }
            .mapValues { (_, list) -> list.mapNotNull { it.paidPriceCents }.averageCents() }

        val recent = valid.filter { effectiveTime(it) >= recentCutoff }

        val goodByMerchant = recent
            .filter { it.sentiment == MealSentiment.GOOD }
            .groupBy { it.merchantId!! }
        val favoriteMerchants = goodByMerchant.entries.map { (id, list) ->
            val items = LinkedHashSet<String>()
            list.forEach { items.addAll(it.itemNames) }
            MerchantStat(
                merchantId = id,
                name = merchantName(id),
                goodRecordCount = list.size,
                likedItems = items.toList(),
            )
        }.sortedByDescending { it.goodRecordCount }
            .take(TOP_MERCHANTS)

        val goodItemCounts = mutableMapOf<String, Int>()
        recent.filter { it.sentiment == MealSentiment.GOOD }.forEach { record ->
            record.itemNames.forEach { goodItemCounts.merge(it, 1, Int::plus) }
        }
        val favoriteItems = goodItemCounts.entries
            .map { ItemStat(it.key, it.value) }
            .sortedByDescending { it.count }
            .take(TOP_ITEMS)

        val avoidByMerchant = recent
            .filter { it.sentiment == MealSentiment.BAD }
            .groupBy { it.merchantId!! }
            .mapValues { (_, list) ->
                val items = LinkedHashSet<String>()
                list.forEach { items.addAll(it.itemNames) }
                items.toList().take(MAX_AVOID_ITEMS_PER_MERCHANT)
            }

        return TasteStatsSnapshot(
            globalAverageCents = globalAverage,
            slotAverageCents = slotPrices,
            favoriteMerchants = favoriteMerchants,
            favoriteItems = favoriteItems,
            avoidItemsByMerchant = avoidByMerchant,
        )
    }

    private fun effectiveTime(record: MealRecord): Long =
        record.eatenAtEpochMillis ?: record.createdAtEpochMillis

    private fun List<Long>.averageCents(): Long = sum() / size

    private fun List<Long>.averageCentsOrNull(): Long? = if (isEmpty()) null else averageCents()

    private companion object {
        const val RECENT_WINDOW_DAYS = 90
        const val SLOT_SAMPLE_MIN = 3
        const val TOP_MERCHANTS = 8
        const val TOP_ITEMS = 10
        const val MAX_AVOID_ITEMS_PER_MERCHANT = 5
    }
}
