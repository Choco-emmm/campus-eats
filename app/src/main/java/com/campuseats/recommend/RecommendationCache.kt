package com.campuseats.recommend

import com.campuseats.core.Clock
import com.campuseats.storage.MealSlot
import java.time.LocalDate

/**
 * 按餐段的本地推荐缓存：跨自然日 / 换餐段自然失效；画像、用餐记录或避雷变更仅本地标脏，
 * 不立即后台连发 API；单次当下需求结果为临时结果，不覆盖同餐段常规自动缓存。
 */
class RecommendationCache(private val clock: Clock) {

    private class Entry(
        val date: LocalDate,
        var regularItems: List<RecommendedMerchant>?,
        var oneShotItems: List<RecommendedMerchant>?,
        var dirty: Boolean,
    )

    private val entries = mutableMapOf<String, Entry>()

    fun regular(slot: MealSlot?): List<RecommendedMerchant>? {
        val entry = entry(slot) ?: return null
        return if (entry.dirty || entry.date != clock.today()) null else entry.regularItems
    }

    fun oneShot(slot: MealSlot?): List<RecommendedMerchant>? {
        val entry = entry(slot) ?: return null
        return if (entry.date != clock.today()) null else entry.oneShotItems
    }

    fun storeRegular(slot: MealSlot?, items: List<RecommendedMerchant>) {
        val existing = entry(slot)
        if (existing != null) {
            existing.regularItems = items
            existing.dirty = false
        } else {
            entries[key(slot)] = Entry(clock.today(), items, null, dirty = false)
        }
    }

    /** 单次当下需求结果只写临时槽位，不覆盖常规自动缓存。 */
    fun storeOneShot(slot: MealSlot?, items: List<RecommendedMerchant>) {
        val existing = entry(slot)
        if (existing != null) {
            existing.oneShotItems = items
        } else {
            entries[key(slot)] = Entry(clock.today(), null, items, dirty = false)
        }
    }

    /** 画像 / 记录 / 避雷变更：仅本地标脏，待回到首页或手动刷新时再发单次请求。 */
    fun markDirty() {
        entries.values.forEach { it.dirty = true }
    }

    private fun entry(slot: MealSlot?): Entry? = entries[key(slot)]

    private fun key(slot: MealSlot?): String = slot?.name ?: "ANY"
}
