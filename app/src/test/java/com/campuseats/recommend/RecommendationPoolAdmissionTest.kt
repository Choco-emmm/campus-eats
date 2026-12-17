package com.campuseats.recommend

import com.campuseats.storage.CampusMealSlot
import com.campuseats.storage.CampusPickupWindow
import com.campuseats.storage.RecommendationPoolPolicy
import com.campuseats.storage.SupplyMode
import com.campuseats.testutil.TestFixtures
import com.google.common.truth.Truth.assertThat
import org.junit.Test

/**
 * 推荐候选池准入纯规则：来源开关 + 实时可订活动 + 取餐窗口。
 * 避雷 / 未出摊硬排除由召回与引擎层负责，本文件只覆盖 policy 准入本身。
 */
class RecommendationPoolAdmissionTest {

    private val today = 100

    private fun merchant(id: String, mode: SupplyMode) =
        TestFixtures.merchantProfile(id = id, name = id, supplyMode = mode).merchant

    private fun meal(
        merchantId: String,
        date: Long?,
        slot: CampusMealSlot? = CampusMealSlot.LUNCH,
    ) = BookableMealActivity(merchantId = merchantId, mealDateEpochDay = date, mealSlot = slot)

    private fun admits(
        mode: SupplyMode,
        activities: List<BookableMealActivity> = emptyList(),
        policy: RecommendationPoolPolicy = RecommendationPoolPolicy.DEFAULT,
        id: String = "m-1",
    ): Boolean = RecommendationPoolAdmission.admits(
        merchant = merchant(id, mode),
        activities = activities,
        todayEpochDay = today,
        policy = policy,
    )

    @Test
    fun delivery_admittedWhenSwitchOn_andExcludedWhenOff() {
        assertThat(admits(SupplyMode.DELIVERY)).isTrue()
        assertThat(
            admits(
                SupplyMode.DELIVERY,
                policy = RecommendationPoolPolicy.DEFAULT.copy(includeDelivery = false),
            ),
        ).isFalse()
    }

    @Test
    fun activeCampusMeal_keepsMerchantWhenActiveSwitchOn() {
        val activity = meal("campus", today.toLong(), CampusMealSlot.LUNCH)
        assertThat(admits(SupplyMode.CAMPUS_GROUP_MEAL, listOf(activity))).isTrue()
        assertThat(
            admits(
                SupplyMode.CAMPUS_GROUP_MEAL,
                listOf(activity),
                policy = RecommendationPoolPolicy.DEFAULT.copy(includeActiveCampusGroupMeal = false),
            ),
        ).isFalse()
    }

    @Test
    fun permanentCampusWithoutActivity_followsPermanentSwitch_defaultClosed() {
        assertThat(admits(SupplyMode.CAMPUS_GROUP_MEAL)).isFalse()
        assertThat(
            admits(
                SupplyMode.CAMPUS_GROUP_MEAL,
                policy = RecommendationPoolPolicy.DEFAULT.copy(
                    includePermanentCampusGroupMealWithoutActivity = true,
                ),
            ),
        ).isTrue()
    }

    @Test
    fun campusWithOutOfWindowActivity_fallsBackToPermanentSwitch() {
        // 明天晚餐活动在「仅今日」窗口下不命中，视为无命中活动 → 走常驻团餐开关。
        val tomorrowDinner = meal("campus", (today + 1).toLong(), CampusMealSlot.DINNER)
        val todayOnly = RecommendationPoolPolicy.DEFAULT.copy(
            campusPickupWindow = CampusPickupWindow.TODAY_ONLY,
        )
        assertThat(admits(SupplyMode.CAMPUS_GROUP_MEAL, listOf(tomorrowDinner), todayOnly)).isFalse()
        val permanentOn = todayOnly.copy(includePermanentCampusGroupMealWithoutActivity = true)
        assertThat(admits(SupplyMode.CAMPUS_GROUP_MEAL, listOf(tomorrowDinner), permanentOn)).isTrue()
    }

    @Test
    fun bakeryAndRetailBrand_neverEnterPoolRegardlessOfPolicy() {
        val permissive = RecommendationPoolPolicy(
            includeDelivery = true,
            includeActiveCampusGroupMeal = true,
            includePermanentCampusGroupMealWithoutActivity = true,
            includePantryStock = true,
            campusPickupWindow = CampusPickupWindow.ANY_BOOKABLE,
        )
        assertThat(admits(SupplyMode.ONLINE_BAKERY, policy = permissive, id = "bakery")).isFalse()
        assertThat(admits(SupplyMode.RETAIL_BRAND, policy = permissive, id = "retail")).isFalse()
    }

    @Test
    fun todayOnlyWindow_admitsTodayMealAndExcludesTomorrow() {
        val policy = RecommendationPoolPolicy.DEFAULT.copy(
            campusPickupWindow = CampusPickupWindow.TODAY_ONLY,
        )
        val todayMeal = meal("campus", today.toLong(), CampusMealSlot.LUNCH)
        val tomorrowMeal = meal("campus", (today + 1).toLong(), CampusMealSlot.LUNCH)
        assertThat(admits(SupplyMode.CAMPUS_GROUP_MEAL, listOf(todayMeal), policy)).isTrue()
        assertThat(admits(SupplyMode.CAMPUS_GROUP_MEAL, listOf(tomorrowMeal), policy)).isFalse()
    }

    @Test
    fun todayAndTomorrowWindow_subdividesTomorrowBreakfastLunchAndDinner() {
        val tomorrowBreakfast = meal("campus", (today + 1).toLong(), CampusMealSlot.BREAKFAST)
        val tomorrowLunch = meal("campus", (today + 1).toLong(), CampusMealSlot.LUNCH)
        val tomorrowDinner = meal("campus", (today + 1).toLong(), CampusMealSlot.DINNER)
        val todayMeal = meal("campus", today.toLong(), CampusMealSlot.DINNER)

        val bothOn = RecommendationPoolPolicy.DEFAULT
        assertThat(admits(SupplyMode.CAMPUS_GROUP_MEAL, listOf(tomorrowBreakfast), bothOn)).isTrue()
        assertThat(admits(SupplyMode.CAMPUS_GROUP_MEAL, listOf(tomorrowLunch), bothOn)).isTrue()
        assertThat(admits(SupplyMode.CAMPUS_GROUP_MEAL, listOf(tomorrowDinner), bothOn)).isTrue()
        assertThat(admits(SupplyMode.CAMPUS_GROUP_MEAL, listOf(todayMeal), bothOn)).isTrue()

        val breakfastOff = bothOn.copy(tomorrowBreakfast = false)
        assertThat(admits(SupplyMode.CAMPUS_GROUP_MEAL, listOf(tomorrowBreakfast), breakfastOff)).isFalse()
        assertThat(admits(SupplyMode.CAMPUS_GROUP_MEAL, listOf(tomorrowLunch), breakfastOff)).isTrue()

        val dinnerOff = bothOn.copy(tomorrowDinner = false)
        assertThat(admits(SupplyMode.CAMPUS_GROUP_MEAL, listOf(tomorrowLunch), dinnerOff)).isTrue()
        assertThat(admits(SupplyMode.CAMPUS_GROUP_MEAL, listOf(tomorrowDinner), dinnerOff)).isFalse()

        val lunchOff = bothOn.copy(tomorrowLunch = false)
        assertThat(admits(SupplyMode.CAMPUS_GROUP_MEAL, listOf(tomorrowLunch), lunchOff)).isFalse()
        assertThat(admits(SupplyMode.CAMPUS_GROUP_MEAL, listOf(tomorrowDinner), lunchOff)).isTrue()
    }

    @Test
    fun tomorrowMealWithUnknownSlot_isNotGuessedIntoLunchOrDinner() {
        val unknownSlot = meal("campus", (today + 1).toLong(), slot = null)
        assertThat(admits(SupplyMode.CAMPUS_GROUP_MEAL, listOf(unknownSlot))).isFalse()
    }

    @Test
    fun anyBookableWindow_admitsMealOnAnyDate() {
        val policy = RecommendationPoolPolicy.DEFAULT.copy(
            campusPickupWindow = CampusPickupWindow.ANY_BOOKABLE,
        )
        val dayAfterTomorrow = meal("campus", (today + 2).toLong(), CampusMealSlot.DINNER)
        val farFuture = meal("campus", (today + 7).toLong(), CampusMealSlot.LUNCH)
        assertThat(admits(SupplyMode.CAMPUS_GROUP_MEAL, listOf(dayAfterTomorrow), policy)).isTrue()
        assertThat(admits(SupplyMode.CAMPUS_GROUP_MEAL, listOf(farFuture), policy)).isTrue()
    }

    @Test
    fun unknownDateActivity_isConservativeUnderRestrictedWindows() {
        val noDate = meal("campus", null, CampusMealSlot.LUNCH)
        assertThat(
            admits(
                SupplyMode.CAMPUS_GROUP_MEAL,
                listOf(noDate),
                RecommendationPoolPolicy.DEFAULT.copy(
                    campusPickupWindow = CampusPickupWindow.TODAY_ONLY,
                ),
            ),
        ).isFalse()
        assertThat(
            admits(
                SupplyMode.CAMPUS_GROUP_MEAL,
                listOf(noDate),
                RecommendationPoolPolicy.DEFAULT,
            ),
        ).isFalse()
        assertThat(
            admits(
                SupplyMode.CAMPUS_GROUP_MEAL,
                listOf(noDate),
                RecommendationPoolPolicy.DEFAULT.copy(
                    campusPickupWindow = CampusPickupWindow.ANY_BOOKABLE,
                ),
            ),
        ).isTrue()
    }
}
