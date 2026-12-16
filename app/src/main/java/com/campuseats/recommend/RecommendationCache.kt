package com.campuseats.recommend

import com.campuseats.core.Clock
import com.campuseats.storage.MealSlot
import java.time.LocalDate

/**
 * 按餐段的本地推荐缓存：跨自然日 / 换餐段自然失效；画像、用餐记录或避雷变更仅本地标脏，
 * 不立即后台连发 API；单次当下需求结果为临时结果，不覆盖同餐段常规自动缓存。
 */
class RecommendationCache(private val clock: Clock) {

    private data class Entry(
        val storedOn: LocalDate,
        val targetEpochDay: Long,
        var regularResult: DailyRecommendationResult?,
        var oneShotResult: DailyRecommendationResult?,
        var dirty: Boolean,
    )

    private val entries = mutableMapOf<String, Entry>()

    fun regular(
        slot: MealSlot?,
        targetEpochDay: Long = clock.today().toEpochDay(),
    ): DailyRecommendationResult? = entry(slot, targetEpochDay)?.let {
        if (it.dirty || it.storedOn != clock.today()) null else it.regularResult
    }

    fun oneShot(
        slot: MealSlot?,
        targetEpochDay: Long = clock.today().toEpochDay(),
    ): DailyRecommendationResult? = entry(slot, targetEpochDay)?.let {
        if (it.storedOn != clock.today()) null else it.oneShotResult
    }

    fun storeRegular(
        slot: MealSlot?,
        targetEpochDay: Long = clock.today().toEpochDay(),
        result: DailyRecommendationResult,
    ) {
        val existing = entry(slot, targetEpochDay)
        if (existing != null) {
            existing.regularResult = result
            existing.dirty = false
        } else {
            entries[key(slot, targetEpochDay)] = Entry(clock.today(), targetEpochDay, result, null, dirty = false)
        }
    }

    /** 单次当下需求结果只写临时槽位，不覆盖常规自动缓存。 */
    fun storeOneShot(
        slot: MealSlot?,
        targetEpochDay: Long = clock.today().toEpochDay(),
        result: DailyRecommendationResult,
    ) {
        val existing = entry(slot, targetEpochDay)
        if (existing != null) {
            existing.oneShotResult = result
        } else {
            entries[key(slot, targetEpochDay)] = Entry(clock.today(), targetEpochDay, null, result, dirty = false)
        }
    }

    /** 画像 / 记录 / 避雷变更：仅本地标脏，待回到首页或手动刷新时再发单次请求。 */
    fun markDirty() {
        entries.values.forEach { it.dirty = true }
    }

    private fun entry(slot: MealSlot?, targetEpochDay: Long): Entry? = entries[key(slot, targetEpochDay)]

    private fun key(slot: MealSlot?, targetEpochDay: Long): String =
        "${slot?.name ?: "ANY"}|$targetEpochDay"
}
