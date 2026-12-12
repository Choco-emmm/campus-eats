package com.campuseats.recommend

import com.campuseats.storage.CampusMealSlot
import com.campuseats.storage.ChannelPlatform
import com.campuseats.storage.MealSentiment
import com.campuseats.storage.MerchantProfile
import com.campuseats.storage.MerchantSchedule
import com.campuseats.storage.MerchantStance
import com.campuseats.storage.SupplyMode
import com.campuseats.storage.TasteBudget
import com.campuseats.testutil.TestFixtures
import com.google.common.truth.Truth.assertThat
import org.junit.Test

class CandidateRecallTest {

    private val recall = CandidateRecall()
    private val now = TestFixtures.DEFAULT_NOW_EPOCH_MILLIS

    private fun profile(
        id: String,
        name: String,
        stance: MerchantStance = MerchantStance.TO_EXPLORE,
        mode: SupplyMode = SupplyMode.DELIVERY,
        schedule: MerchantSchedule = MerchantSchedule.PERMANENT,
        openOnEpochDay: Int? = null,
    ): MerchantProfile {
        val base = TestFixtures.merchantProfile(
            id = id,
            name = name,
            supplyMode = mode,
            stance = stance,
            platform = ChannelPlatform.MEITUAN,
        )
        return base.copy(merchant = base.merchant.copy(schedule = schedule, openOnEpochDay = openOnEpochDay))
    }

    @Test
    fun threeBucketsRespectQuotaWhenPoolIsLarge() {
        val profiles = buildList {
            repeat(4) { add(profile("campus-$it", "临期团餐$it", mode = SupplyMode.CAMPUS_GROUP_MEAL)) }
            repeat(8) { add(profile("safe-$it", "稳妥店$it", stance = MerchantStance.FAVORITE)) }
            repeat(6) { add(profile("explore-$it", "待探店$it")) }
        }
        val urgent = profiles.associate { it.merchant.id to now + 10 * 60_000L }
        val campusIds = profiles.filter { it.merchant.supplyMode == SupplyMode.CAMPUS_GROUP_MEAL }
            .map { it.merchant.id }
        val bookableMeals = campusIds.map {
            BookableMealActivity(it, mealDateEpochDay = 0, mealSlot = CampusMealSlot.LUNCH)
        }

        val result = recall.recall(
            profiles = profiles,
            records = emptyList(),
            urgentCutoffs = urgent,
            excludedMerchantIds = emptySet(),
            oneShotDemand = null,
            slot = null,
            now = now,
            todayEpochDay = 0,
            bookableMeals = bookableMeals,
        )

        val byBucket = result.groupBy { it.bucket }
        assertThat(byBucket[CandidateBucket.CAMPUS]!!.size).isAtMost(3)
        assertThat(byBucket[CandidateBucket.SAFE]!!.size).isAtMost(7)
        assertThat(byBucket[CandidateBucket.EXPLORE]!!.size).isAtMost(5)
        assertThat(result.size).isAnyOf(12, 13, 14, 15, 16)
    }

    @Test
    fun smallPoolPassesThroughWithoutQuotaTruncation() {
        val profiles = List(10) { profile("m-$it", "小店$it", stance = MerchantStance.FAVORITE) }

        val result = recall.recall(
            profiles = profiles,
            records = emptyList(),
            urgentCutoffs = emptyMap(),
            excludedMerchantIds = emptySet(),
            oneShotDemand = null,
            slot = null,
            now = now,
            todayEpochDay = 0,
        )

        assertThat(result.map { it.profile.merchant.id }).containsExactlyElementsIn(
            profiles.map { it.merchant.id },
        )
    }

    @Test
    fun oneShotDemandBoostsAtMostFourMatches() {
        val profiles = buildList {
            repeat(5) { add(profile("spicy-$it", "麻辣香锅$it")) }
            repeat(12) { add(profile("plain-$it", "清淡粥铺$it")) }
        }

        val result = recall.recall(
            profiles = profiles,
            records = emptyList(),
            urgentCutoffs = emptyMap(),
            excludedMerchantIds = emptySet(),
            oneShotDemand = "麻辣",
            slot = null,
            now = now,
            todayEpochDay = 0,
        )

        val boosted = result.filter { it.oneShotMatched }
        assertThat(boosted.size).isAtMost(4)
        assertThat(boosted.map { it.profile.merchant.name }).containsAtLeastElementsIn(
            profiles.filter { it.merchant.name.contains("麻辣") }.take(4).map { it.merchant.name },
        )
    }

    @Test
    fun oneShotDemandMatchesByReferencePriceWhenNoKeywordOverlap() {
        val cheap = profile("cheap-1", "家常小馆")
        val expensive = (1..16).map { profile("exp-$it", "门店$it") }
        val profiles = listOf(cheap) + expensive
        val olderEatenAt = now - 4L * 24 * 3_600_000L
        val records = buildList {
            add(
                TestFixtures.mealRecord(
                    id = "r-cheap",
                    merchantId = cheap.merchant.id,
                    eatenAtEpochMillis = olderEatenAt,
                    paidPriceCents = 1500L,
                ),
            )
            expensive.forEach { m ->
                add(
                    TestFixtures.mealRecord(
                        id = "r-${m.merchant.id}",
                        merchantId = m.merchant.id,
                        eatenAtEpochMillis = olderEatenAt,
                        paidPriceCents = 8800L,
                    ),
                )
            }
        }

        val result = recall.recall(
            profiles = profiles,
            records = records,
            urgentCutoffs = emptyMap(),
            excludedMerchantIds = emptySet(),
            oneShotDemand = "20元以内",
            slot = null,
            now = now,
            todayEpochDay = 0,
        )

        val boosted = result.filter { it.oneShotMatched }
        assertThat(boosted.map { it.profile.merchant.id }).containsExactly(cheap.merchant.id)
    }

    @Test
    fun recentlyEatenDeliveryIsDowngradedButStillReachableAndUrgentCampusKept() {
        val eatenDelivery = profile("delivery-1", "刚吃外卖")
        val urgentCampus = profile("campus-1", "今日团餐", mode = SupplyMode.CAMPUS_GROUP_MEAL)
        val records = listOf(
            TestFixtures.mealRecord(
                id = "r-1",
                merchantId = eatenDelivery.merchant.id,
                eatenAtEpochMillis = now - hour,
                sentiment = MealSentiment.GOOD,
            ),
            TestFixtures.mealRecord(
                id = "r-2",
                merchantId = urgentCampus.merchant.id,
                eatenAtEpochMillis = now - hour,
                sentiment = MealSentiment.GOOD,
            ),
        )

        val result = recall.recall(
            profiles = listOf(eatenDelivery, urgentCampus),
            records = records,
            urgentCutoffs = mapOf(urgentCampus.merchant.id to now + 15 * 60_000L),
            excludedMerchantIds = emptySet(),
            oneShotDemand = null,
            slot = null,
            now = now,
            todayEpochDay = 0,
            bookableMeals = listOf(
                BookableMealActivity(
                    merchantId = urgentCampus.merchant.id,
                    mealDateEpochDay = 0,
                    mealSlot = CampusMealSlot.LUNCH,
                ),
            ),
        )

        // 72h 内吃过的外卖店不再硬排除，仍可翻到，仅标记降权；今日开团校园团餐不降级。
        val eaten = result.single { it.profile.merchant.id == eatenDelivery.merchant.id }
        assertThat(eaten.recentlyEatenWithinWindow).isTrue()
        val campus = result.single { it.profile.merchant.id == urgentCampus.merchant.id }
        assertThat(campus.recentlyEatenWithinWindow).isFalse()
    }

    @Test
    fun antiRepeatBoundaryStrictlyUnder72HoursDowngrades() {
        val eaten71h = profile("m-71", "71 小时前吃过")
        val eaten73h = profile("m-73", "73 小时前吃过")
        val eaten72h = profile("m-72", "恰好 72 小时前吃过")
        val records = listOf(
            TestFixtures.mealRecord(
                id = "r-71",
                merchantId = eaten71h.merchant.id,
                eatenAtEpochMillis = now - 71 * hour,
            ),
            TestFixtures.mealRecord(
                id = "r-73",
                merchantId = eaten73h.merchant.id,
                eatenAtEpochMillis = now - 73 * hour,
            ),
            TestFixtures.mealRecord(
                id = "r-72",
                merchantId = eaten72h.merchant.id,
                eatenAtEpochMillis = now - 72 * hour,
            ),
        )

        val result = recall.recall(
            profiles = listOf(eaten71h, eaten73h, eaten72h),
            records = records,
            urgentCutoffs = emptyMap(),
            excludedMerchantIds = emptySet(),
            oneShotDemand = null,
            slot = null,
            now = now,
            todayEpochDay = 0,
        )

        val byId = result.associateBy { it.profile.merchant.id }
        assertThat(byId[eaten71h.merchant.id]!!.recentlyEatenWithinWindow).isTrue()
        assertThat(byId[eaten73h.merchant.id]!!.recentlyEatenWithinWindow).isFalse()
        assertThat(byId[eaten72h.merchant.id]!!.recentlyEatenWithinWindow).isFalse()
    }

    @Test
    fun downgradedCandidateRanksAfterFreshOneWithinSafeBucket() {
        val fresh = profile("fresh", "没吃过", stance = MerchantStance.FAVORITE)
        val eaten = profile("eaten", "71 小时前吃过", stance = MerchantStance.FAVORITE)
        val records = listOf(
            TestFixtures.mealRecord(
                id = "r-eaten",
                merchantId = eaten.merchant.id,
                eatenAtEpochMillis = now - 71 * hour,
                sentiment = MealSentiment.GOOD,
            ),
        )

        val result = recall.recall(
            profiles = listOf(fresh, eaten),
            records = records,
            urgentCutoffs = emptyMap(),
            excludedMerchantIds = emptySet(),
            oneShotDemand = null,
            slot = null,
            now = now,
            todayEpochDay = 0,
        )

        assertThat(result.map { it.profile.merchant.id })
            .containsExactly(fresh.merchant.id, eaten.merchant.id)
    }

    @Test
    fun hardFilterDropsAvoidedArchivedDeletedAndOnlineBakery() {
        val avoided = TestFixtures.merchantProfile(id = "avoid", name = "避雷店", stance = MerchantStance.AVOID)
        val archived = TestFixtures.merchantProfile(id = "arch", name = "归档店", isArchived = true)
        val deleted = TestFixtures.merchantProfile(
            id = "del", name = "删除店", deletedAtEpochMillis = now,
        )
        val bakery = TestFixtures.merchantProfile(
            id = "bakery", name = "线上团购", supplyMode = SupplyMode.ONLINE_BAKERY,
        )
        val kept = TestFixtures.merchantProfile(id = "kept", name = "保留店")

        val result = recall.recall(
            profiles = listOf(avoided, archived, deleted, bakery, kept),
            records = emptyList(),
            urgentCutoffs = emptyMap(),
            excludedMerchantIds = emptySet(),
            oneShotDemand = null,
            slot = null,
            now = now,
            todayEpochDay = 0,
        )

        assertThat(result.map { it.profile.merchant.id }).containsExactly(kept.merchant.id)
    }

    @Test
    fun overBudgetCandidatesAreExcludedWhileSlightlyOverRetained() {
        val within = profile("within", "平价店")
        val slightly = profile("slightly", "小贵店")
        val over = profile("over", "超贵店")
        val records = listOf(
            TestFixtures.mealRecord(
                id = "r-1",
                merchantId = within.merchant.id,
                eatenAtEpochMillis = now - 4L * 24 * 3_600_000L,
                paidPriceCents = 2800,
            ),
            TestFixtures.mealRecord(
                id = "r-2",
                merchantId = slightly.merchant.id,
                eatenAtEpochMillis = now - 4L * 24 * 3_600_000L,
                paidPriceCents = 3100,
            ),
            TestFixtures.mealRecord(
                id = "r-3",
                merchantId = over.merchant.id,
                eatenAtEpochMillis = now - 4L * 24 * 3_600_000L,
                paidPriceCents = 8800,
            ),
        )
        val budget = TasteBudget(globalMaxCents = 3000L)

        val result = recall.recall(
            profiles = listOf(within, slightly, over),
            records = records,
            urgentCutoffs = emptyMap(),
            excludedMerchantIds = emptySet(),
            oneShotDemand = null,
            slot = null,
            now = now,
            todayEpochDay = 0,
            budget = budget,
        )

        val ids = result.map { it.profile.merchant.id }
        assertThat(ids).contains(within.merchant.id)
        assertThat(ids).contains(slightly.merchant.id)
        assertThat(ids).doesNotContain(over.merchant.id)
        assertThat(result.first { it.profile.merchant.id == within.merchant.id }.budgetVerdict)
            .isEqualTo(BudgetVerdict.WITHIN_BUDGET)
        assertThat(result.first { it.profile.merchant.id == slightly.merchant.id }.budgetVerdict)
            .isEqualTo(BudgetVerdict.SLIGHTLY_OVER)
    }

    @Test
    fun unassignedRecordDoesNotContributeToMerchantRecall() {
        val fresh = profile("fresh-1", "陌生店")
        val records = listOf(
            TestFixtures.mealRecord(
                id = "r-unbound",
                merchantId = null,
                merchantNameSnapshot = "路边摊",
                eatenAtEpochMillis = now - hour,
                sentiment = MealSentiment.GOOD,
            ),
        )

        val result = recall.recall(
            profiles = listOf(fresh),
            records = records,
            urgentCutoffs = emptyMap(),
            excludedMerchantIds = emptySet(),
            oneShotDemand = null,
            slot = null,
            now = now,
            todayEpochDay = 0,
        )

        val candidate = result.single()
        assertThat(candidate.recentlyEatenWithinWindow).isFalse()
        assertThat(candidate.recentGoodCount).isEqualTo(0)
    }

    @Test
    fun temporaryMerchantWithoutTodayMark_isExcludedFromRecall() {
        val offToday = profile(
            id = "temp-off",
            name = "临时摊（未标记）",
            schedule = MerchantSchedule.TEMPORARY,
            openOnEpochDay = null,
        )
        val permanent = profile("permanent-1", "常驻店", stance = MerchantStance.FAVORITE)

        val result = recall.recall(
            profiles = listOf(offToday, permanent),
            records = emptyList(),
            urgentCutoffs = emptyMap(),
            excludedMerchantIds = emptySet(),
            oneShotDemand = null,
            slot = null,
            now = now,
            todayEpochDay = 0,
        )

        val ids = result.map { it.profile.merchant.id }
        assertThat(ids).contains(permanent.merchant.id)
        assertThat(ids).doesNotContain(offToday.merchant.id)
    }

    @Test
    fun temporaryMerchantMarkedToday_isIncludedInRecall() {
        val openToday = profile(
            id = "temp-open",
            name = "临时摊（今日出摊）",
            schedule = MerchantSchedule.TEMPORARY,
            openOnEpochDay = 0,
        )
        val permanent = profile("permanent-2", "常驻店", stance = MerchantStance.FAVORITE)

        val result = recall.recall(
            profiles = listOf(openToday, permanent),
            records = emptyList(),
            urgentCutoffs = emptyMap(),
            excludedMerchantIds = emptySet(),
            oneShotDemand = null,
            slot = null,
            now = now,
            todayEpochDay = 0,
        )

        val ids = result.map { it.profile.merchant.id }
        assertThat(ids).contains(openToday.merchant.id)
        assertThat(ids).contains(permanent.merchant.id)
    }

    private val hour = 3_600_000L
}
