package com.campuseats.storage

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.campuseats.storage.db.CampusEatsDatabase
import com.campuseats.testutil.FakeClock
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertThrows
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class MealRecordRepositoryTest {

    private lateinit var database: CampusEatsDatabase
    private lateinit var clock: FakeClock
    private lateinit var merchants: MerchantRepository
    private lateinit var repository: MealRecordRepository
    private lateinit var merchant: MerchantProfile

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        database = Room.inMemoryDatabaseBuilder(context, CampusEatsDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        clock = FakeClock(1_760_000_000_000L) // 2025-10-09 14:13 CST
        merchants = MerchantRepository(database, clock)
        repository = MealRecordRepository(database, clock)
        merchant = kotlinx.coroutines.runBlocking { createMerchant("甜品商家A") }
    }

    @After
    fun tearDown() {
        database.close()
    }

    private suspend fun createMerchant(
        name: String,
        stance: MerchantStance = MerchantStance.TO_EXPLORE,
    ): MerchantProfile = merchants.createMerchant(
        MerchantDraft(
            name = name,
            supplyMode = SupplyMode.DELIVERY,
            stance = stance,
            channels = listOf(
                ChannelEntryDraft(
                    platform = ChannelPlatform.MEITUAN,
                    label = "美团店",
                    rawTarget = "https://dpurl.cn/$name",
                    isPreferred = true,
                )
            ),
        )
    )

    @Test
    fun upsert_persistsMerchantBoundRecordWithPriceItemsAndPhotos() = runTest {
        val channelId = merchant.channels.first().id
        val saved = repository.upsert(
            MealRecordDraft(
                merchantId = merchant.merchant.id,
                channelEntryId = channelId,
                eatenAtEpochMillis = clock.nowEpochMillis(),
                mealSlot = MealSlot.LUNCH,
                itemNames = listOf(" 招牌菜A ", "甜品B", "甜品B", ""),
                paidPriceCents = 1250,
                couponNote = "神券¥5",
                sentiment = MealSentiment.GOOD,
                reviewNote = "分量足",
                photoPaths = listOf("/tmp/a.jpg", "/tmp/b.jpg"),
            )
        )

        assertThat(saved.merchantId).isEqualTo(merchant.merchant.id)
        assertThat(saved.channelEntryId).isEqualTo(channelId)
        assertThat(saved.itemNames).containsExactly("招牌菜A", "甜品B").inOrder()
        assertThat(saved.paidPriceCents).isEqualTo(1250L)
        assertThat(saved.paidPriceText).isEqualTo("¥12.50")
        assertThat(saved.eatenAtEpochMillis).isEqualTo(clock.nowEpochMillis())
        assertThat(saved.mealSlot).isEqualTo(MealSlot.LUNCH)
        assertThat(saved.createdAtEpochMillis).isEqualTo(clock.nowEpochMillis())
        assertThat(repository.observeRecords(merchant.merchant.id).first()).hasSize(1)
    }

    @Test
    fun upsert_persistsExplicitlyUntimedRecordWithRetainedSlot() = runTest {
        val saved = repository.upsert(
            MealRecordDraft(
                merchantId = merchant.merchant.id,
                eatenAtEpochMillis = null,
                mealSlot = MealSlot.DINNER,
                itemNames = listOf("夜宵串"),
            )
        )

        assertThat(saved.eatenAtEpochMillis).isNull()
        assertThat(saved.mealSlot).isEqualTo(MealSlot.DINNER)
    }

    @Test
    fun upsert_persistsExcludeFlagAndReadsItBack() = runTest {
        val excluded = repository.upsert(
            MealRecordDraft(
                merchantId = merchant.merchant.id,
                itemNames = listOf("青菜"),
                excludeFromTasteProfile = true,
            ),
        )
        assertThat(excluded.excludeFromTasteProfile).isTrue()

        val saved = repository.observeRecords(merchant.merchant.id).first().first()
        assertThat(saved.excludeFromTasteProfile).isTrue()

        val defaultRecord = repository.upsert(
            MealRecordDraft(merchantId = merchant.merchant.id, itemNames = listOf("米饭")),
        )
        assertThat(defaultRecord.excludeFromTasteProfile).isFalse()
    }

    @Test
    fun upsert_rejectsUnknownBoundMerchantAndTooManyPhotos() = runTest {
        // 空白商家视为未归属餐，允许保存（#208），不报错。
        val blank = repository.upsert(
            MealRecordDraft(merchantId = "  ", itemNames = listOf("散称小食")),
        )
        assertThat(blank.merchantId).isNull()
        assertThrows(IllegalArgumentException::class.java) {
            kotlinx.coroutines.runBlocking {
                repository.upsert(MealRecordDraft(merchantId = "not-exists", paidPriceCents = 900))
            }
        }
        assertThrows(IllegalArgumentException::class.java) {
            kotlinx.coroutines.runBlocking {
                repository.upsert(
                    MealRecordDraft(
                        merchantId = merchant.merchant.id,
                        photoPaths = listOf("/1.jpg", "/2.jpg", "/3.jpg", "/4.jpg"),
                    )
                )
            }
        }
        assertThat(repository.observeRecords(merchant.merchant.id).first()).isEmpty()
    }

    @Test
    fun upsert_allowsPriceFirstThenSentimentLaterAndKeepsCreatedAt() = runTest {
        val first = repository.upsert(
            MealRecordDraft(
                merchantId = merchant.merchant.id,
                paidPriceCents = 1800,
                itemNames = listOf("招牌菜A"),
            )
        )
        assertThat(first.sentiment).isNull()

        clock.advanceByMillis(60_000L)
        val updated = repository.upsert(
            MealRecordDraft(
                id = first.id,
                merchantId = merchant.merchant.id,
                paidPriceCents = 1800,
                itemNames = listOf("招牌菜A"),
                sentiment = MealSentiment.BAD,
                reviewNote = "太咸",
            )
        )

        assertThat(updated.id).isEqualTo(first.id)
        assertThat(updated.createdAtEpochMillis).isEqualTo(first.createdAtEpochMillis)
        assertThat(updated.updatedAtEpochMillis).isEqualTo(clock.nowEpochMillis())
        assertThat(updated.sentiment).isEqualTo(MealSentiment.BAD)
        assertThat(repository.observeRecords(merchant.merchant.id).first()).hasSize(1)
    }

    @Test
    fun insights_aggregatesLikedAndDislikedItemsAndLatestReferencePrice() = runTest {
        repository.upsert(
            MealRecordDraft(
                merchantId = merchant.merchant.id,
                eatenAtEpochMillis = clock.nowEpochMillis() - 3 * 86_400_000L,
                itemNames = listOf("招牌菜A", "甜品B"),
                paidPriceCents = 1500,
                sentiment = MealSentiment.GOOD,
            )
        )
        repository.upsert(
            MealRecordDraft(
                merchantId = merchant.merchant.id,
                eatenAtEpochMillis = clock.nowEpochMillis() - 2 * 86_400_000L,
                itemNames = listOf("汤品C"),
                paidPriceCents = 1200,
                sentiment = MealSentiment.BAD,
            )
        )
        repository.upsert(
            MealRecordDraft(
                merchantId = merchant.merchant.id,
                eatenAtEpochMillis = clock.nowEpochMillis() - 86_400_000L,
                itemNames = listOf("招牌菜A", "新品D"),
                paidPriceCents = 1380,
                sentiment = MealSentiment.GOOD,
            )
        )

        val insights = repository.observeInsights(merchant.merchant.id).first()

        assertThat(insights.likedItems).containsExactly("招牌菜A", "新品D", "甜品B")
        assertThat(insights.dislikedItems).containsExactly("汤品C")
        assertThat(insights.referencePriceCents).isEqualTo(1380L)
        assertThat(insights.referencePriceText).isEqualTo("¥13.80")
        assertThat(insights.totalRecords).isEqualTo(3)
        assertThat(insights.latestSentiment).isEqualTo(MealSentiment.GOOD)
    }

    @Test
    fun stanceSuggestion_onlyFollowsLatestSentimentAndNeverChangesStanceByItself() = runTest {
        repository.upsert(
            MealRecordDraft(
                merchantId = merchant.merchant.id,
                itemNames = listOf("招牌菜A"),
                sentiment = MealSentiment.GOOD,
            )
        )

        val suggestion = repository.observeStanceSuggestion(merchant.merchant.id).first()
        assertThat(suggestion?.suggestedStance).isEqualTo(MerchantStance.FAVORITE)
        // 建议本身不写入任何立场变化
        assertThat(merchants.observeMerchant(merchant.merchant.id).first()?.merchant?.stance)
            .isEqualTo(MerchantStance.TO_EXPLORE)

        clock.advanceByMillis(1_000L)
        merchants.updateStance(merchant.merchant.id, MerchantStance.FAVORITE)
        assertThat(repository.observeStanceSuggestion(merchant.merchant.id).first()).isNull()

        clock.advanceByMillis(1_000L)
        repository.upsert(
            MealRecordDraft(
                merchantId = merchant.merchant.id,
                itemNames = listOf("汤品C"),
                sentiment = MealSentiment.BAD,
            )
        )
        assertThat(repository.observeStanceSuggestion(merchant.merchant.id).first()?.suggestedStance)
            .isEqualTo(MerchantStance.AVOID)
    }

    @Test
    fun upsert_unassignedRecordKeepsSnapshotAndStaysOutOfMerchantQuery() = runTest {
        val saved = repository.upsert(
            MealRecordDraft(
                merchantId = null,
                merchantNameSnapshot = " 校门口糖水铺 ",
                itemNames = listOf("绿豆沙"),
                paidPriceCents = 800,
                sentiment = MealSentiment.GOOD,
            ),
        )

        assertThat(saved.merchantId).isNull()
        assertThat(saved.merchantNameSnapshot).isEqualTo("校门口糖水铺")
        assertThat(saved.channelEntryId).isNull()
        // 未归属餐不出现在任何商家维度的记录列表里。
        assertThat(repository.observeRecords(merchant.merchant.id).first()).isEmpty()
        val all = repository.allRecords()
        assertThat(all).hasSize(1)
        assertThat(all.first().merchantNameSnapshot).isEqualTo("校门口糖水铺")
    }

    @Test
    fun upsert_unassignedRecordCanRebindToExistingMerchantAndEntersInsights() = runTest {
        val unbound = repository.upsert(
            MealRecordDraft(
                merchantId = null,
                merchantNameSnapshot = "糖水铺",
                itemNames = listOf("番薯糖水"),
                paidPriceCents = 900,
                sentiment = MealSentiment.GOOD,
            ),
        )
        assertThat(unbound.merchantId).isNull()

        val rebound = repository.upsert(
            MealRecordDraft(
                id = unbound.id,
                merchantId = merchant.merchant.id,
                itemNames = listOf("番薯糖水"),
                paidPriceCents = 900,
                sentiment = MealSentiment.GOOD,
            ),
        )

        assertThat(rebound.merchantId).isEqualTo(merchant.merchant.id)
        assertThat(rebound.merchantNameSnapshot).isNull()
        val merchantRecords = repository.observeRecords(merchant.merchant.id).first()
        assertThat(merchantRecords).hasSize(1)
        val insights = repository.observeInsights(merchant.merchant.id).first()
        assertThat(insights.totalRecords).isEqualTo(1)
        assertThat(insights.likedItems).containsExactly("番薯糖水")
    }

    @Test
    fun upsert_rejectsMovingAssignedRecordToAnotherMerchant() = runTest {
        val second = createMerchant("第二家")
        val bound = repository.upsert(
            MealRecordDraft(merchantId = merchant.merchant.id, itemNames = listOf("招牌菜A")),
        )

        assertThrows(IllegalStateException::class.java) {
            kotlinx.coroutines.runBlocking {
                repository.upsert(
                    MealRecordDraft(id = bound.id, merchantId = second.merchant.id, itemNames = listOf("招牌菜A")),
                )
            }
        }
        assertThat(repository.observeRecords(second.merchant.id).first()).isEmpty()
    }

    @Test
    fun hasRecordInWindow_supportsPriceCheckSilencing() = runTest {
        val now = clock.nowEpochMillis()
        repository.upsert(
            MealRecordDraft(merchantId = merchant.merchant.id, eatenAtEpochMillis = now - 3_600_000L)
        )

        assertThat(repository.hasRecordInWindow(now - 7_200_000L, now)).isTrue()
        assertThat(repository.hasRecordInWindow(now - 7_200_000L, now - 3_600_001L)).isFalse()
    }
}
