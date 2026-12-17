package com.campuseats.storage

/**
 * 校园团餐取餐时间窗口（GLOSSARY.md「推荐候选池规则」，ADR-0017 §5）：
 * - [TODAY_ONLY]：只纳入今日取餐的可订中校园团餐；
 * - [TODAY_AND_TOMORROW]：今日 + 明天可订中团餐，明天再按早 / 午 / 晚细分勾选；
 * - [ANY_BOOKABLE]：不限取餐日，只要此刻可订中即纳入。
 */
enum class CampusPickupWindow(val code: String, val displayName: String) {
    TODAY_ONLY("TODAY_ONLY", "仅今日取餐"),
    TODAY_AND_TOMORROW("TODAY_AND_TOMORROW", "今日 + 明天"),
    ANY_BOOKABLE("ANY_BOOKABLE", "不限取餐日");

    companion object {
        /** 持久化编码反序列化；未知 / 缺失编码回落默认档，不抛错，避免旧偏好读取炸掉。 */
        fun fromCode(raw: String?): CampusPickupWindow =
            entries.firstOrNull { it.code == raw } ?: TODAY_AND_TOMORROW
    }
}

/**
 * 推荐候选池规则（ADR-0017 §5）：用户可配置的「下一顿吃什么」候选准入。
 *
 * 来源开关：
 * - [includeDelivery]：常驻外卖（默认开）；
 * - [includeActiveCampusGroupMeal]：此刻有可订中活动、且命中取餐窗口的校园团餐（默认开）；
 * - [includePermanentCampusGroupMealWithoutActivity]：无活动但常驻的校园团餐（默认关）；
 * - [includePantryStock]：家里囤货现货作为可选候选（默认关）。
 *
 * 取餐窗口：[campusPickupWindow] 决定校园团餐按哪天取餐准入；[tomorrowBreakfast] / [tomorrowLunch] / [tomorrowDinner]
 * 仅在 [CampusPickupWindow.TODAY_AND_TOMORROW] 下生效，用于分别勾选明天早 / 午 / 晚场。
 *
 * 硬排除（避雷、当日未出摊的临时出摊）不在本规则内，由召回 / 引擎层强制保持，任何配置都不能放开。
 */
data class RecommendationPoolPolicy(
    val includeDelivery: Boolean = true,
    val includeActiveCampusGroupMeal: Boolean = true,
    val includePermanentCampusGroupMealWithoutActivity: Boolean = false,
    val includePantryStock: Boolean = false,
    val campusPickupWindow: CampusPickupWindow = CampusPickupWindow.TODAY_AND_TOMORROW,
    val tomorrowBreakfast: Boolean = true,
    val tomorrowLunch: Boolean = true,
    val tomorrowDinner: Boolean = true,
) {
    companion object {
        /** 出厂默认：外卖开、可订中今明三餐团餐开、无活动常驻团餐关、囤货现货关。 */
        val DEFAULT = RecommendationPoolPolicy()
    }
}
