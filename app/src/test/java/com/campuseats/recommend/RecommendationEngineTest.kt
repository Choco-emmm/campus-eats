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
}
