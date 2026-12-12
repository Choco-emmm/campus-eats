package com.campuseats.recommend

import com.campuseats.core.DAY_MILLIS
import com.campuseats.storage.MealRecord
import com.campuseats.storage.MealSentiment
import com.campuseats.storage.TrackedItem

/**
 * 已知菜品候选池组装（ADR-0012）：关注单品 + 历史好评/差评品名 + 近 14 天用餐品名，
 * 归一化去重后交给 Prompt 装配。纯 Kotlin 服务，不触碰仓储与 UI。
 */
class KnownItemsCollector(
    private val recentWindowDays: Long = RECENT_WINDOW_DAYS,
) {
    fun collect(
        trackedItems: List<TrackedItem>,
        records: List<MealRecord>,
        now: Long,
    ): List<String> {
        val recentFrom = now - recentWindowDays * DAY_MILLIS
        val seen = LinkedHashMap<String, String>()

        fun add(raw: String) {
            val normalized = normalizeItemName(raw)
            if (normalized.isEmpty()) return
            seen.putIfAbsent(normalized, raw.trim())
        }

        trackedItems.forEach { add(it.itemName) }
        records.filter { !it.excludeFromTasteProfile && it.isAssigned }.forEach { record ->
            val hasSentimentHistory = record.sentiment == MealSentiment.GOOD ||
                record.sentiment == MealSentiment.BAD
            val isRecent = record.eatenAtEpochMillis != null &&
                record.eatenAtEpochMillis!! >= recentFrom
            if (hasSentimentHistory || isRecent) record.itemNames.forEach(::add)
        }
        return seen.values.toList()
    }

    companion object {
        const val RECENT_WINDOW_DAYS = 14L
    }
}

/** 品名归一化：去除首尾并压缩内部全部空白字符，用于去重比较。 */
fun normalizeItemName(raw: String): String = raw.trim().replace(Regex("\\s+"), "")
