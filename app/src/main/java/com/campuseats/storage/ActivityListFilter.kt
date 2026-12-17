package com.campuseats.storage

/**
 * 开团活动列表的可搜索文本面：商家名、别名、来源群名、活动摘要。
 * 来源群名按活动归属商家解析；摘要取自活动自身。
 */
data class ActivitySearchable(
    val activity: GroupBuyActivity,
    val merchantName: String?,
    val aliases: List<String>,
    val sourceNames: List<String>,
)

enum class TimelineMealFilter(val label: String, val slot: CampusMealSlot? = null) {
    ALL("全部餐段"),
    BREAKFAST("早餐", CampusMealSlot.BREAKFAST),
    LUNCH("午餐", CampusMealSlot.LUNCH),
    DINNER("晚餐", CampusMealSlot.DINNER),
    UNSPECIFIED("未指定"),
}

/**
 * 列表筛选条件：形态、餐段、标签、关键词叠加生效，互不清空；
 * 关键词只作用于分区结果之上，不改变分区归属。
 *
 * 匹配为纯函数：仓库层只取数并解析商家名 / 别名 / 来源群名，Compose 只负责连线。
 * 首版不做拼音、首字母、同义词与模糊纠错。
 */
data class ActivityListFilter(
    val mode: GroupBuyActivityMode? = null,
    val tag: String? = null,
    val keyword: String = "",
    val meal: TimelineMealFilter = TimelineMealFilter.ALL,
) {
    fun matches(item: ActivitySearchable): Boolean {
        val activity = item.activity
        if (mode != null && activity.activityMode != mode) return false
        if (mode == GroupBuyActivityMode.CAMPUS_GROUP_MEAL && meal != TimelineMealFilter.ALL &&
            activity.mealSlot != meal.slot
        ) return false
        if (tag != null) {
            val normalizedTag = ActivityTags.normalizeKey(tag)
            if (activity.tags.none { ActivityTags.normalizeKey(it) == normalizedTag }) return false
        }
        val query = keyword.trim().lowercase()
        if (query.isEmpty()) return true
        val sources = buildList {
            item.merchantName?.let { add(it) }
            addAll(item.aliases)
            addAll(item.sourceNames)
            add(activity.summary)
        }
        return sources.any { it.trim().lowercase().contains(query) }
    }

    fun apply(items: List<ActivitySearchable>): List<ActivitySearchable> =
        items.filter { matches(it) }
}
