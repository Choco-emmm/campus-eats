package com.campuseats.recommend

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.campuseats.storage.CampusMealSlot
import com.campuseats.storage.ChannelEntryDraft
import com.campuseats.storage.ChannelPlatform
import com.campuseats.storage.MealRecordRepository
import com.campuseats.storage.MealRecordDraft
import com.campuseats.storage.MealSlot
import com.campuseats.storage.MealSentiment
import com.campuseats.storage.MerchantDraft
import com.campuseats.storage.MerchantProfile
import com.campuseats.storage.MerchantRepository
import com.campuseats.storage.MerchantStance
import com.campuseats.storage.SupplyMode
import com.campuseats.storage.db.CampusEatsDatabase
import com.campuseats.testutil.FakeClock
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

private class FakeUrgentProvider : UrgentGroupMealProvider {
    val cutoffs = MutableStateFlow<Map<String, Long>>(emptyMap())
    override fun observeUrgentCutoffs() = cutoffs
}

private class FakeBookableProvider : BookableActivityProvider {
    val meals = MutableStateFlow<List<BookableMealActivity>>(emptyList())
    override fun observeBookableMeals() = meals
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class RecommendationServiceTest {

    private lateinit var database: CampusEatsDatabase
    private lateinit var clock: FakeClock
    private lateinit var merchants: MerchantRepository
    private lateinit var records: MealRecordRepository
    private lateinit var urgent: FakeUrgentProvider
    private lateinit var bookable: FakeBookableProvider
    private lateinit var service: RecommendationService

    private val day = 86_400_000L
    private val hour = 3_600_000L

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        database = Room.inMemoryDatabaseBuilder(context, CampusEatsDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        clock = FakeClock(1_760_000_000_000L) // 2025-10-09 14:13 CST
        merchants = MerchantRepository(database, clock)
        records = MealRecordRepository(database, clock)
        urgent = FakeUrgentProvider()
        bookable = FakeBookableProvider()
        service = RecommendationService(
            merchants,
            records,
            urgent,
            clock,
            bookableProvider = bookable,
        )
    }

    @After
    fun tearDown() {
        database.close()
    }

    private fun bookableToday(merchantId: String) {
        bookable.meals.value = listOf(
            BookableMealActivity(
                merchantId = merchantId,
                mealDateEpochDay = clock.today().toEpochDay(),
                mealSlot = CampusMealSlot.LUNCH,
            ),
        )
    }

    private suspend fun merchant(
        name: String,
        stance: MerchantStance = MerchantStance.TO_EXPLORE,
        mode: SupplyMode = SupplyMode.DELIVERY,
        groupIds: Set<String> = emptySet(),
        platform: ChannelPlatform = ChannelPlatform.MEITUAN,
    ): MerchantProfile = merchants.createMerchant(
        MerchantDraft(
            name = name,
            supplyMode = mode,
            stance = stance,
            groupIds = groupIds,
            channels = listOf(
                ChannelEntryDraft(
                    platform = platform,
                    label = "$name 入口",
                    rawTarget = "https://dpurl.cn/$name",
                    isPreferred = true,
                )
            ),
        )
    )

    @Test
    fun targetDoesNotBorrowAnotherMealOrItsUrgency() = runTest {
        val id = merchant("多场食堂", mode = SupplyMode.CAMPUS_GROUP_MEAL).merchant.id
        val today = clock.today().toEpochDay()
        val lunch = BookableMealActivity(id, today, CampusMealSlot.LUNCH, urgentCutoff = clock.nowEpochMillis() + 60_000L)
        val dinner = BookableMealActivity(id, today + 1, CampusMealSlot.DINNER)
        bookable.meals.value = listOf(lunch, dinner)
        urgent.cutoffs.value = mapOf(id to lunch.urgentCutoff!!)
        suspend fun picks(date: Long, meal: MealSlot) = service.observeRecommendations(
            targetEpochDay = date, targetSlot = meal,
        ).first()
        assertThat(picks(today, MealSlot.LUNCH).single().urgentCutoffAtEpochMillis).isEqualTo(lunch.urgentCutoff)
        assertThat(picks(today + 1, MealSlot.DINNER).single().urgentCutoffAtEpochMillis).isNull()
        assertThat(picks(today, MealSlot.DINNER)).isEmpty()
        assertThat(picks(today + 1, MealSlot.BREAKFAST)).isEmpty()
    }

    @Test
    fun pool_excludesAvoidedAndBakeryMerchantsByDefault() = runTest {
        val delivery = merchant("外卖商家A", stance = MerchantStance.TO_EXPLORE)
        val avoided = merchant("避雷商家B", stance = MerchantStance.AVOID)
        val bakery = merchant("面包商家C", mode = SupplyMode.ONLINE_BAKERY)
        val campus = merchant("团餐商家D", mode = SupplyMode.CAMPUS_GROUP_MEAL)
        bookableToday(campus.merchant.id)

        val result = service.observeRecommendations().first()

        assertThat(result.map { it.merchantName })
            .containsExactly("团餐商家D", "外卖商家A")
        assertThat(result.map { it.profile.merchant.id })
            .doesNotContain(avoided.merchant.id)
        assertThat(result.map { it.profile.merchant.id })
            .doesNotContain(bakery.merchant.id)
        assertThat(result.map { it.profile.merchant.id }).contains(delivery.merchant.id)
        assertThat(result.map { it.profile.merchant.id }).contains(campus.merchant.id)
    }

    @Test
    fun pool_excludesArchivedMerchantUntilItIsRestored() = runTest {
        val kept = merchant("在营商家J")
        val archived = merchant("误建商家K")

        merchants.setArchived(archived.merchant.id, archived = true)

        val archivedPool = service.observeRecommendations().first()
        assertThat(archivedPool.map { it.profile.merchant.id }).contains(kept.merchant.id)
        assertThat(archivedPool.map { it.profile.merchant.id }).doesNotContain(archived.merchant.id)

        merchants.setArchived(archived.merchant.id, archived = false)

        val restoredPool = service.observeRecommendations().first()
        assertThat(restoredPool.map { it.profile.merchant.id }).contains(archived.merchant.id)
    }

    @Test
    fun antiRepeat_excludesSameMerchantWithin3DaysAcrossAllChannels() = runTest {
        val multiChannel = merchants.createMerchant(
            MerchantDraft(
                name = "多渠商家E",
                supplyMode = SupplyMode.DELIVERY,
                channels = listOf(
                    ChannelEntryDraft(platform = ChannelPlatform.MEITUAN, label = "美团", rawTarget = "https://dpurl.cn/e-mt", isPreferred = true),
                    ChannelEntryDraft(platform = ChannelPlatform.TAOBAO_SHANGOU, label = "闪购", rawTarget = "￥DEMO_E￥"),
                ),
            )
        )
        val other = merchant("外卖商家F")

        // 在闪购渠道吃过，美团渠道也不能再被推荐（跨渠道避腻）
        val dinner = records.upsert(
            MealRecordDraft(
                merchantId = multiChannel.merchant.id,
                channelEntryId = multiChannel.channels.last().id,
                eatenAtEpochMillis = clock.nowEpochMillis() - 2 * day,
            )
        )

        val within = service.observeRecommendations().first()
        assertThat(within.map { it.merchantName }).containsExactly("外卖商家F")
        assertThat(within.map { it.profile.merchant.id }).doesNotContain(multiChannel.merchant.id)

        // 距今 4 天（>72h）后重新回到候选池
        records.upsert(
            MealRecordDraft(
                id = dinner.id,
                merchantId = multiChannel.merchant.id,
                channelEntryId = multiChannel.channels.last().id,
                eatenAtEpochMillis = clock.nowEpochMillis() - 4 * day,
            )
        )
        val beyond = service.observeRecommendations().first()
        assertThat(beyond.map { it.profile.merchant.id }).contains(multiChannel.merchant.id)
        assertThat(beyond.first { it.profile.merchant.id == multiChannel.merchant.id }.reasonTexts)
            .contains("上次吃过：4 天前")
        assertThat(other.merchant.id).isNotEmpty()
    }

    @Test
    fun recentGoodSentimentOutranksPlainMerchantAndBadSentimentSinksIt() = runTest {
        val plain = merchant("普通商家G", stance = MerchantStance.TO_EXPLORE)
        val loved = merchant("好评商家H", stance = MerchantStance.TO_EXPLORE)
        val meh = merchant("踩雷商家I", stance = MerchantStance.TO_EXPLORE)

        records.upsert(
            MealRecordDraft(
                merchantId = loved.merchant.id,
                eatenAtEpochMillis = clock.nowEpochMillis() - 5 * day,
                sentiment = MealSentiment.GOOD,
            )
        )
        records.upsert(
            MealRecordDraft(
                merchantId = meh.merchant.id,
                eatenAtEpochMillis = clock.nowEpochMillis() - 5 * day,
                sentiment = MealSentiment.BAD,
            )
        )

        val result = service.observeRecommendations().first()
        val order = result.map { it.merchantName }
        assertThat(order).containsExactly("好评商家H", "普通商家G", "踩雷商家I").inOrder()

        val lovedRec = result.first { it.merchantName == "好评商家H" }
        assertThat(lovedRec.reasonTexts).contains("近 14 天收到 1 次好评")
        assertThat(lovedRec.recentGoodCount).isEqualTo(1)
        assertThat(result.first { it.merchantName == "踩雷商家I" }.reasonTexts)
            .contains("近 14 天有 1 次踩雷")
        assertThat(plain.merchant.id).isNotEmpty()
    }

    @Test
    fun urgentCampusGroupMealIsBoostedToTheTop() = runTest {
        val familiar = merchant("收藏商家J", stance = MerchantStance.FAVORITE)
        val urgentCampus = merchant(
            "临期团餐K",
            stance = MerchantStance.TO_EXPLORE,
            mode = SupplyMode.CAMPUS_GROUP_MEAL,
        )
        urgent.cutoffs.value = mapOf(urgentCampus.merchant.id to clock.nowEpochMillis() + 12 * 60_000L)
        bookableToday(urgentCampus.merchant.id)

        val result = service.observeRecommendations().first()

        assertThat(result.first().merchantName).isEqualTo("临期团餐K")
        assertThat(result.first().reasonTexts).contains("校园团餐 12 分钟后截单")
        assertThat(result.map { it.merchantName }).contains("收藏商家J")
        assertThat(familiar.merchant.id).isNotEmpty()
    }

    @Test
    fun urgentGroupMealStillSurfacesEvenIfEatenTodaySoUserDoesNotMissCutoff() = runTest {
        val campus = merchant("临期团餐L", mode = SupplyMode.CAMPUS_GROUP_MEAL)
        records.upsert(
            MealRecordDraft(
                merchantId = campus.merchant.id,
                eatenAtEpochMillis = clock.nowEpochMillis() - hour,
                sentiment = MealSentiment.GOOD,
            )
        )
        urgent.cutoffs.value = mapOf(campus.merchant.id to clock.nowEpochMillis() + 20 * 60_000L)
        bookableToday(campus.merchant.id)

        val result = service.observeRecommendations().first()
        assertThat(result.map { it.merchantName }).containsExactly("临期团餐L")
    }

    @Test
    fun filtersSupportCustomGroupAndExplicitStanceIncludingAvoid() = runTest {
        val lunch = merchants.createGroup("午饭")
        val light = merchants.createGroup("轻食")
        val lunchFav = merchant("午饭商家M", stance = MerchantStance.FAVORITE, groupIds = setOf(lunch.id))
        val lightFav = merchant("轻食商家N", stance = MerchantStance.FAVORITE, groupIds = setOf(light.id))
        val lunchAvoid = merchant("避雷商家O", stance = MerchantStance.AVOID, groupIds = setOf(lunch.id))

        val byGroup = service.observeRecommendations(RecommendationFilters(groupId = lunch.id)).first()
        assertThat(byGroup.map { it.merchantName }).containsExactly("午饭商家M")

        val byStance = service.observeRecommendations(RecommendationFilters(stance = MerchantStance.AVOID)).first()
        assertThat(byStance.map { it.merchantName }).containsExactly("避雷商家O")

        val combined = service
            .observeRecommendations(RecommendationFilters(groupId = lunch.id, stance = MerchantStance.AVOID))
            .first()
        assertThat(combined.map { it.merchantName }).containsExactly("避雷商家O")

        assertThat(lunchFav.merchant.id).isNotEmpty()
        assertThat(lightFav.merchant.id).isNotEmpty()
    }

    @Test
    fun untimedRecordDoesNotTriggerAntiRepeatAndStillFeedsReferencePrice() = runTest {
        val untimed = merchant("补录商家Q")
        val plain = merchant("普通商家R")

        // 不记时间的补录记录不触发 72 小时防重复，但仍纳入参考价。
        records.upsert(
            MealRecordDraft(
                merchantId = untimed.merchant.id,
                eatenAtEpochMillis = null,
                paidPriceCents = 1500,
                sentiment = MealSentiment.GOOD,
            )
        )

        val result = service.observeRecommendations().first()
        assertThat(result.map { it.profile.merchant.id }).contains(untimed.merchant.id)
        val untimedRec = result.first { it.profile.merchant.id == untimed.merchant.id }
        assertThat(untimedRec.referencePriceCents).isEqualTo(1500L)
        assertThat(result.map { it.merchantName }).contains("普通商家R")
    }

    @Test
    fun untimedRecordIsExcludedFromFourteenDayRecentSentimentWeight() = runTest {
        val untimed = merchant("补录好评商家S")
        val timed = merchant("近期好评商家T")

        records.upsert(
            MealRecordDraft(
                merchantId = untimed.merchant.id,
                eatenAtEpochMillis = null,
                sentiment = MealSentiment.GOOD,
            )
        )
        records.upsert(
            MealRecordDraft(
                merchantId = timed.merchant.id,
                eatenAtEpochMillis = clock.nowEpochMillis() - 5 * day,
                sentiment = MealSentiment.GOOD,
            )
        )

        val result = service.observeRecommendations().first()
        val untimedRec = result.first { it.profile.merchant.id == untimed.merchant.id }
        val timedRec = result.first { it.profile.merchant.id == timed.merchant.id }
        assertThat(untimedRec.recentGoodCount).isEqualTo(0)
        assertThat(timedRec.recentGoodCount).isEqualTo(1)
    }

    @Test
    fun neutralImpressionMerchantParticipatesNormallyInPool() = runTest {
        val neutral = merchant("一般商家U", stance = MerchantStance.NEUTRAL)

        val result = service.observeRecommendations().first()
        assertThat(result.map { it.profile.merchant.id }).contains(neutral.merchant.id)
    }

    @Test
    fun flipOrderIsStableWithinTheSameMomentAndReasonsCarryReferencePrice() = runTest {
        val a = merchant("翻牌商家P1")
        val b = merchant("翻牌商家P2")
        val c = merchant("翻牌商家P3")
        records.upsert(
            MealRecordDraft(
                merchantId = a.merchant.id,
                eatenAtEpochMillis = clock.nowEpochMillis() - 8 * day,
                paidPriceCents = 1680,
                sentiment = MealSentiment.GOOD,
            )
        )

        val first = service.observeRecommendations().first()
        val second = service.observeRecommendations().first()
        assertThat(first.map { it.merchantName }).isEqualTo(second.map { it.merchantName })

        val aRec = first.first { it.merchantName == "翻牌商家P1" }
        assertThat(aRec.referencePriceCents).isEqualTo(1680L)
        assertThat(aRec.reasonTexts).contains("上次参考价 ¥16.80")
        assertThat(b.merchant.id).isNotEmpty()
        assertThat(c.merchant.id).isNotEmpty()
    }
}
