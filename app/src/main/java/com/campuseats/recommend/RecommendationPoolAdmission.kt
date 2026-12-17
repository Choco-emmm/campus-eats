package com.campuseats.recommend

import com.campuseats.storage.CampusMealSlot
import com.campuseats.storage.CampusPickupWindow
import com.campuseats.storage.Merchant
import com.campuseats.storage.RecommendationPoolPolicy
import com.campuseats.storage.SupplyMode

/**
 * 一场此刻可订中的校园团餐摘要：召回 / 准入层只需要归属商家、用餐日与餐段，
 * 不持有活动全文；实时可订中（[ActivityStageRules] 派生为可订中）由上游端口预先筛好。
 */
data class BookableMealActivity(
    val merchantId: String,
    val mealDateEpochDay: Long?,
    val mealSlot: CampusMealSlot?,
    val activityId: String? = null,
    val urgentCutoff: Long? = null,
)

/**
 * 推荐候选池准入纯函数（ADR-0017 §5）：按 [RecommendationPoolPolicy] 判定商家是否进入每日推荐池。
 *
 * 硬排除（避雷、当日未出摊的临时出摊、归档 / 删除）不在本对象内，由召回与引擎层先强制过滤，
 * 本对象只负责「来源开关 + 实时可订活动 + 取餐窗口」的准入，任何规则组合都不能放开硬排除。
 */
object RecommendationPoolAdmission {

    /** 活动取餐日 / 餐段是否命中设定的取餐时间窗口。 */
    fun matchesPickupWindow(
        activity: BookableMealActivity,
        todayEpochDay: Int,
        policy: RecommendationPoolPolicy,
    ): Boolean {
        when (policy.campusPickupWindow) {
            // 不限取餐日：只要此刻可订中即命中。
            CampusPickupWindow.ANY_BOOKABLE -> return true
            CampusPickupWindow.TODAY_ONLY -> {
                val date = activity.mealDateEpochDay ?: return false
                return date == todayEpochDay.toLong()
            }
            CampusPickupWindow.TODAY_AND_TOMORROW -> {
                val date = activity.mealDateEpochDay ?: return false
                if (date == todayEpochDay.toLong()) return true
                if (date != todayEpochDay + 1L) return false
                return when (activity.mealSlot) {
                    CampusMealSlot.BREAKFAST -> policy.tomorrowBreakfast
                    CampusMealSlot.LUNCH -> policy.tomorrowLunch
                    CampusMealSlot.DINNER -> policy.tomorrowDinner
                    // 明天场次餐段归属含糊：不猜餐段，保守排除。
                    null -> false
                }
            }
        }
    }

    /** 该商家是否存在至少一场命中取餐窗口的可订中校园团餐。 */
    fun hasMatchingBookableMeal(
        activities: List<BookableMealActivity>,
        todayEpochDay: Int,
        policy: RecommendationPoolPolicy,
    ): Boolean = activities.any { matchesPickupWindow(it, todayEpochDay, policy) }

    /**
     * 按供给形态 + 规则判定准入：
     * - 常驻外卖：[RecommendationPoolPolicy.includeDelivery]；
     * - 校园团餐：命中窗口的可订中活动归 [includeActiveCampusGroupMeal]；无命中活动时
     *   （未开团 / 已截团 / 取餐日或餐段不匹配）归 [includePermanentCampusGroupMealWithoutActivity]；
     * - 线上团购 / 零售品牌：不进入每日推荐正餐池，保持既有写死排除，不受囤货开关影响。
     */
    fun admits(
        merchant: Merchant,
        activities: List<BookableMealActivity>,
        todayEpochDay: Int,
        policy: RecommendationPoolPolicy,
    ): Boolean = when (merchant.supplyMode) {
        SupplyMode.DELIVERY -> policy.includeDelivery
        SupplyMode.CAMPUS_GROUP_MEAL -> {
            val hasActive = hasMatchingBookableMeal(activities, todayEpochDay, policy)
            if (hasActive) policy.includeActiveCampusGroupMeal
            else policy.includePermanentCampusGroupMealWithoutActivity
        }
        SupplyMode.ONLINE_BAKERY, SupplyMode.RETAIL_BRAND -> false
    }
}
