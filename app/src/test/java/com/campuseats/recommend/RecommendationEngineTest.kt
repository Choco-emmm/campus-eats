package com.campuseats.recommend

import com.campuseats.storage.MerchantStance
import com.campuseats.storage.SupplyMode
import com.campuseats.testutil.TestFixtures
import com.google.common.truth.Truth.assertThat
import org.junit.Test

class RecommendationEngineTest {

    private val engine = RecommendationEngine()
    private val now = TestFixtures.DEFAULT_NOW_EPOCH_MILLIS

    private fun profile(id: String, name: String, mode: SupplyMode) =
        TestFixtures.merchantProfile(
            id = id,
            name = name,
            supplyMode = mode,
            stance = MerchantStance.FAVORITE,
        )

    @Test
    fun retailBrand_isNeverReturnedByDailyFlipEngine() {
        val retail = profile("retail", "农心", SupplyMode.RETAIL_BRAND)
        val delivery = profile("delivery", "黄焖鸡米饭", SupplyMode.DELIVERY)
        val campus = profile("campus", "今日团餐", SupplyMode.CAMPUS_GROUP_MEAL)
        val bakery = profile("bakery", "线上团购店", SupplyMode.ONLINE_BAKERY)

        val result = engine.rank(
            candidates = listOf(retail, delivery, campus, bakery),
            recordsByMerchant = emptyMap(),
            urgentCutoffs = emptyMap(),
            filters = RecommendationFilters(),
            nowEpochMillis = now,
        )

        val ids = result.map { it.profile.merchant.id }
        assertThat(ids).doesNotContain(retail.merchant.id)
        assertThat(ids).doesNotContain(bakery.merchant.id)
        assertThat(ids).containsExactly(delivery.merchant.id, campus.merchant.id)
    }

    @Test
    fun recentlyEatenWithin72HoursIsDowngradedButKeptAndRanksAfterFresh() {
        val fresh = profile("fresh", "没吃过", SupplyMode.DELIVERY)
        val eaten71h = profile("eaten-71", "71 小时前吃过", SupplyMode.DELIVERY)
        val eaten73h = profile("eaten-73", "73 小时前吃过", SupplyMode.DELIVERY)
        val records = mapOf(
            eaten71h.merchant.id to listOf(
                TestFixtures.mealRecord(
                    id = "r-71",
                    merchantId = eaten71h.merchant.id,
                    eatenAtEpochMillis = now - 71 * HOUR,
                ),
            ),
            eaten73h.merchant.id to listOf(
                TestFixtures.mealRecord(
                    id = "r-73",
                    merchantId = eaten73h.merchant.id,
                    eatenAtEpochMillis = now - 73 * HOUR,
                ),
            ),
        )

        val result = engine.rank(
            candidates = listOf(fresh, eaten71h, eaten73h),
            recordsByMerchant = records,
            urgentCutoffs = emptyMap(),
            filters = RecommendationFilters(),
            nowEpochMillis = now,
            antiRepeatMode = AntiRepeatMode.DOWNGRAGE,
        )

        val byId = result.associateBy { it.profile.merchant.id }
        assertThat(byId.keys).containsExactly(fresh.merchant.id, eaten71h.merchant.id, eaten73h.merchant.id)
        assertThat(byId[eaten71h.merchant.id]!!.recentlyEatenWithinWindow).isTrue()
        assertThat(byId[eaten73h.merchant.id]!!.recentlyEatenWithinWindow).isFalse()
        // 降权的 71h 店排在没吃过的新店之后。
        val ids = result.map { it.profile.merchant.id }
        assertThat(ids.indexOf(fresh.merchant.id)).isLessThan(ids.indexOf(eaten71h.merchant.id))
    }

    @Test
    fun retailBrand_staysExcludedEvenWhenFavoriteAndRecentlyEaten() {
        val retail = profile("retail-fav", "三养", SupplyMode.RETAIL_BRAND)
        val record = TestFixtures.mealRecord(
            id = "r-retail",
            merchantId = retail.merchant.id,
            eatenAtEpochMillis = now - 3_600_000L,
        )

        val result = engine.rank(
            candidates = listOf(retail),
            recordsByMerchant = mapOf(retail.merchant.id to listOf(record)),
            urgentCutoffs = emptyMap(),
            filters = RecommendationFilters(),
            nowEpochMillis = now,
        )

        assertThat(result).isEmpty()
    }

    private companion object {
        const val HOUR = 3_600_000L
    }
}
