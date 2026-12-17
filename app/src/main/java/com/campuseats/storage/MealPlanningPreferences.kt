package com.campuseats.storage

/** 面向首页推荐与入口的使用场景。与候选池规则分开保存。 */
enum class MealPlanningScene(val title: String, val description: String) {
    GROUP_BUYS("团购与开团追踪", "微信群团餐、线上团购和通知捕获"),
    DELIVERY("日常吃什么与外卖复盘", "翻牌选餐、饮食偏好和用餐复盘"),
    PANTRY("囤货与临期管理", "囤货、采购建议和查价计划"),
}

/** 首页可独立开关的展示区块，不会删除关联业务数据。 */
enum class MealHomeSection(val title: String) {
    FLIP_CARDS("翻牌选餐"),
    GROUP_OVERVIEW("团餐开团概览"),
    ONLINE_GROUP_BUYS("线上团购"),
}

enum class MealPlanningSource(val title: String) {
    DELIVERY("外卖"),
    CAMPUS_GROUP_MEAL("校园团餐"),
    ONLINE_GROUP_BUY("线上团购"),
    PANTRY("家中囤货"),
}

/**
 * 个性化选餐设置。这里的常吃餐次只决定推荐和规划入口，不限制记餐、团餐或提醒餐段。
 * 老版本缺失设置时默认视为已完成引导，升级后不会弹窗打断用户。
 */
data class MealPlanningPreferences(
    val enabledScenes: Set<MealPlanningScene> = MealPlanningScene.entries.toSet(),
    val homeSections: Set<MealHomeSection> = MealHomeSection.entries.toSet(),
    val usualMealSlots: Set<MealSlot> = setOf(MealSlot.BREAKFAST, MealSlot.LUNCH, MealSlot.DINNER),
    val decisionTimes: Map<MealSlot, String> = emptyMap(),
    val preferredSources: Set<MealPlanningSource> = MealPlanningSource.entries.toSet(),
    val onboardingCompleted: Boolean = true,
)
