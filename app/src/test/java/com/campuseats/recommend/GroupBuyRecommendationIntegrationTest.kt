package com.campuseats.recommend

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.campuseats.groupbuy.GroupBuyUrgentProvider
import com.campuseats.storage.ChannelEntryDraft
import com.campuseats.storage.ChannelPlatform
import com.campuseats.storage.GroupBuyActivityDraft
import com.campuseats.storage.GroupBuyRepository
import com.campuseats.storage.MealRecordDraft
import com.campuseats.storage.MealRecordRepository
import com.campuseats.storage.MealSentiment
import com.campuseats.storage.MerchantDraft
import com.campuseats.storage.MerchantProfile
import com.campuseats.storage.MerchantRepository
import com.campuseats.storage.MerchantStance
import com.campuseats.storage.SupplyMode
import com.campuseats.storage.db.CampusEatsDatabase
import com.campuseats.testutil.FakeClock
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * 跨工单集成：#13 的临期开团数据必须能抬高 #12 的翻牌排名，形成闭环。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class GroupBuyRecommendationIntegrationTest {

    private lateinit var database: CampusEatsDatabase
    private lateinit var clock: FakeClock
    private lateinit var merchants: MerchantRepository
    private lateinit var records: MealRecordRepository
    private lateinit var groupBuys: GroupBuyRepository
    private lateinit var service: RecommendationService

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        database = Room.inMemoryDatabaseBuilder(context, CampusEatsDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        clock = FakeClock(1_760_000_000_000L)
        merchants = MerchantRepository(database, clock)
        records = MealRecordRepository(database, clock)
        groupBuys = GroupBuyRepository(database, clock)
        service = RecommendationService(
            merchantRepository = merchants,
            mealRecordRepository = records,
            urgentProvider = GroupBuyUrgentProvider(groupBuys),
            clock = clock,
        )
    }

    @After
    fun tearDown() {
        database.close()
    }

    private suspend fun createMerchant(name: String, supplyMode: SupplyMode): MerchantProfile =
        merchants.createMerchant(
            MerchantDraft(
                name = name,
                supplyMode = supplyMode,
                stance = MerchantStance.TO_EXPLORE,
                channels = listOf(
                    ChannelEntryDraft(
                        platform = ChannelPlatform.MEITUAN,
                        label = "外卖店",
                        rawTarget = "https://dpurl.cn/$name",
                        isPreferred = true,
                    )
                ),
            )
        )

    @Test
    fun urgentGroupMealOutranksRecentlyEatenFavoriteDeliveryMerchant() = runTest {
        val favourite = createMerchant("商家X", SupplyMode.DELIVERY)
        merchants.updateStance(favourite.merchant.id, MerchantStance.FAVORITE)
        records.upsert(
            MealRecordDraft(
                merchantId = favourite.merchant.id,
                itemNames = listOf("招牌菜A"),
                paidPriceCents = 1500,
                sentiment = MealSentiment.GOOD,
                eatenAtEpochMillis = clock.nowEpochMillis() - 4 * 86_400_000L,
            )
        )

        val groupMerchant = createMerchant("甜品商家A", SupplyMode.CAMPUS_GROUP_MEAL)
        val baseline = service.observeRecommendations().first()
        assertThat(baseline.first().profile.merchant.id).isEqualTo(favourite.merchant.id)
        assertThat(baseline.first().reasons.any { it is RecommendationReason.GroupMealClosing }).isFalse()

        groupBuys.upsert(
            GroupBuyActivityDraft(
                merchantId = groupMerchant.merchant.id,
                openAtEpochMillis = clock.nowEpochMillis() - 3_600_000L,
                cutoffAtEpochMillis = clock.nowEpochMillis() + 12 * 60_000L,
                pickupAtEpochMillis = clock.nowEpochMillis() + 42 * 60_000L,
                summary = "双拼 13.8 元",
            )
        )

        val ranked = service.observeRecommendations().first()

        assertThat(ranked.first().profile.merchant.id).isEqualTo(groupMerchant.merchant.id)
        assertThat(ranked.first().reasons.any { it is RecommendationReason.GroupMealClosing }).isTrue()
        assertThat(ranked.first().urgentCutoffAtEpochMillis)
            .isEqualTo(clock.nowEpochMillis() + 12 * 60_000L)
    }

    @Test
    fun joinedGroupBuyNoLongerUrgentSoFavouriteStaysOnTop() = runTest {
        val favourite = createMerchant("商家X", SupplyMode.DELIVERY)
        merchants.updateStance(favourite.merchant.id, MerchantStance.FAVORITE)
        val groupMerchant = createMerchant("甜品商家A", SupplyMode.CAMPUS_GROUP_MEAL)
        val activity = groupBuys.upsert(
            GroupBuyActivityDraft(
                merchantId = groupMerchant.merchant.id,
                cutoffAtEpochMillis = clock.nowEpochMillis() + 10 * 60_000L,
            )
        )

        groupBuys.setDisposition(activity.id, com.campuseats.storage.GroupBuyDisposition.JOINED)

        val ranked = service.observeRecommendations().first()

        assertThat(ranked.first().profile.merchant.id).isEqualTo(favourite.merchant.id)
        assertThat(ranked.flatMap { it.reasons }.any { it is RecommendationReason.GroupMealClosing }).isFalse()
    }
}
