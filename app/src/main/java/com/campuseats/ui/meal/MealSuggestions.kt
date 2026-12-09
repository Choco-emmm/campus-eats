package com.campuseats.ui.meal

import com.campuseats.core.DAY_MILLIS
import com.campuseats.storage.MealRecord
import com.campuseats.storage.TrackedItem

/**
 * 记一餐品名快捷点选候选：本商家关注单品（三档全部）在前，
 * 最近 90 天历史用餐品名在后；去重并保持原始顺序，最多保留 [MAX_SUGGESTIONS] 个。
 * 传入的记录已按商家归属筛选，本函数只负责时间窗、去重与截断。
 */
internal object MealSuggestions {

    const val HISTORY_WINDOW_DAYS: Long = 90
    const val MAX_SUGGESTIONS: Int = 8

    fun from(tracked: List<TrackedItem>, records: List<MealRecord>, now: Long): List<String> {
        val recentFrom = now - HISTORY_WINDOW_DAYS * DAY_MILLIS
        val seen = LinkedHashSet<String>()
        tracked.forEach { add(seen, it.itemName) }
        records.filter { record ->
            record.eatenAtEpochMillis != null && record.eatenAtEpochMillis!! >= recentFrom
        }.forEach { record -> record.itemNames.forEach { add(seen, it) } }
        return seen.toList().take(MAX_SUGGESTIONS)
    }

    private fun add(seen: MutableSet<String>, raw: String) {
        val cleaned = raw.trim()
        if (cleaned.isNotEmpty()) seen.add(cleaned)
    }
}
