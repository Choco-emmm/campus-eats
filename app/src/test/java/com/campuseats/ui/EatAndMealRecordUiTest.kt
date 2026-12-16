package com.campuseats.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import com.campuseats.recommend.Recommendation
import com.campuseats.recommend.RecommendationFilters
import com.campuseats.recommend.RecommendationReason
import com.campuseats.storage.ChannelEntry
import com.campuseats.storage.ChannelPlatform
import com.campuseats.storage.CustomGroup
import com.campuseats.storage.MealInsights
import com.campuseats.storage.MealRecord
import com.campuseats.storage.MealRecordDraft
import com.campuseats.storage.MealSentiment
import com.campuseats.storage.MealSlot
import com.campuseats.storage.Merchant
import com.campuseats.storage.MerchantProfile
import com.campuseats.storage.MerchantStance
import com.campuseats.storage.StanceSuggestion
import com.campuseats.storage.SupplyMode
import com.campuseats.testutil.waitForText
import com.campuseats.ui.eat.EatDecisionSection
import com.campuseats.ui.meal.MealRecordEditorScreen
import com.campuseats.ui.meal.MerchantRecordsSection
import com.google.common.truth.Truth.assertThat
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.ZoneId

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class EatAndMealRecordUiTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val zone = ZoneId.of("Asia/Shanghai")
    private val now = 1_760_000_000_000L

    private fun profile(
        id: String,
        name: String,
        stance: MerchantStance = MerchantStance.TO_EXPLORE,
        groups: List<CustomGroup> = emptyList(),
        channels: List<ChannelEntry> = emptyList(),
    ): MerchantProfile = MerchantProfile(
        merchant = Merchant(
            id = id,
            name = name,
            aliases = emptyList(),
            supplyMode = SupplyMode.DELIVERY,
            stance = stance,
            noteUrl = null,
            isArchived = false,
            deletedAtEpochMillis = null,
            createdAtEpochMillis = now,
            updatedAtEpochMillis = now,
        ),
        channels = channels,
        groups = groups,
    )

    private fun rec(
        profile: MerchantProfile,
        reasons: List<RecommendationReason>,
        referencePriceCents: Long? = null,
    ) = Recommendation(
        profile = profile,
        score = 1.0,
        reasons = reasons,
        lastEatenAtEpochMillis = null,
        referencePriceCents = referencePriceCents,
        recentGoodCount = 0,
        urgentCutoffAtEpochMillis = null,
    )

    @Test
    fun flipCard_showsTransparentReasonsSwitchesCardAndLaunchesPreferredChannel() {
        val lunch = CustomGroup(id = "g-lunch", name = "午饭", sortOrder = 0, createdAtEpochMillis = now)
        val a = profile(
            id = "m-a",
            name = "翻牌商家A",
            stance = MerchantStance.FAVORITE,
            groups = listOf(lunch),
            channels = listOf(
                ChannelEntry(
                    id = "c-a",
                    merchantId = "m-a",
                    platform = ChannelPlatform.MEITUAN,
                    label = "美团店",
                    rawTarget = "https://dpurl.cn/a",
                    isPreferred = true,
                    createdAtEpochMillis = now,
                )
            ),
        )
        val b = profile(id = "m-b", name = "翻牌商家B")
        val recommendations = listOf(
            rec(a, listOf(RecommendationReason.Favorite, RecommendationReason.ReferencePrice(1680)), 1680),
            rec(b, listOf(RecommendationReason.NeverEaten)),
        )

        var launched: MerchantProfile? = null
        var filters by mutableStateOf(RecommendationFilters())

        composeRule.setContent {
            Column(Modifier.verticalScroll(rememberScrollState())) {
            EatDecisionSection(
                recommendations = recommendations,
                groups = listOf(lunch),
                filters = filters,
                merchants = listOf(a, b),
                onFiltersChange = { filters = it },
                onLaunch = { launched = it },
                onOpenMerchant = {},
                onAddMerchant = {},
                onOpenMerchantList = {},
            )
            }
        }

        composeRule.onNodeWithTag("eat_recommendation_card").assertIsDisplayed()
        composeRule.onNodeWithText("翻牌商家A").assertIsDisplayed()
        composeRule.onNodeWithText("· 你的「收藏」商家").assertIsDisplayed()
        composeRule.onNodeWithText("· 上次参考价 ¥16.80").assertIsDisplayed()
        composeRule.onAllNodesWithText("#午饭").onFirst().assertIsDisplayed()

        // 「换下一家」翻牌
        composeRule.onNodeWithTag("eat_next_button").performScrollTo().performClick()
        composeRule.waitForText("翻牌商家B").assertIsDisplayed()
        composeRule.onNodeWithText("· 还没打过卡，正好试试").assertIsDisplayed()

        // 「就吃它」把当前商家交给上层 ChannelLauncher
        composeRule.onNodeWithTag("eat_choose_button").performScrollTo().performClick()
        assertThat(launched?.merchant?.name).isEqualTo("翻牌商家B")

        // 筛选按店铺立场下探
        composeRule.onNodeWithTag("eat_filter_stance_AVOID").performScrollTo().performClick()
        assertThat(filters.stance).isEqualTo(MerchantStance.AVOID)
    }

    @Test
    fun flipCard_switchesThroughTransitionAndFiresLightHapticOnEachFlip() {
        val a = profile(id = "m-a", name = "翻牌商家A")
        val b = profile(id = "m-b", name = "翻牌商家B")
        val c = profile(id = "m-c", name = "翻牌商家C")
        val recommendations = listOf(
            rec(a, listOf(RecommendationReason.NeverEaten)),
            rec(b, listOf(RecommendationReason.NeverEaten)),
            rec(c, listOf(RecommendationReason.NeverEaten)),
        )
        val haptics = RecordingHapticFeedback()

        composeRule.setContent {
            CompositionLocalProvider(LocalHapticFeedback provides haptics) {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    EatDecisionSection(
                        recommendations = recommendations,
                        groups = emptyList(),
                        filters = RecommendationFilters(),
                        merchants = listOf(a, b, c),
                        onFiltersChange = {},
                        onLaunch = {},
                        onOpenMerchant = {},
                        onAddMerchant = {},
                        onOpenMerchantList = {},
                    )
                }
            }
        }

        composeRule.onNodeWithText("1 / 3").assertIsDisplayed()
        composeRule.onNodeWithText("翻牌商家A").assertIsDisplayed()

        composeRule.onNodeWithTag("eat_next_button").performScrollTo().performClick()
        composeRule.mainClock.advanceTimeBy(600L)
        composeRule.waitForIdle()

        composeRule.onNodeWithText("2 / 3").assertIsDisplayed()
        composeRule.onNodeWithText("翻牌商家B").assertIsDisplayed()
        composeRule.onNodeWithText("翻牌商家A").assertDoesNotExist()
        assertThat(haptics.performed).containsExactly(HapticFeedbackType.SegmentTick)
    }

    @Test
    fun flipCard_narrowLargeTextAfterFilteringKeepsOnlyRemainingMerchantActionable() {
        val merchants = listOf(profile("a", "Merchant A"), profile("b", "Merchant B"))
        var cards by mutableStateOf(merchants.map { rec(it, listOf(RecommendationReason.NeverEaten)) })
        var opened: String? = null
        var launched: String? = null
        composeRule.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density, fontScale = 1.6f)) {
                Column(Modifier.width(280.dp).verticalScroll(rememberScrollState())) {
                    EatDecisionSection(
                        recommendations = cards,
                        groups = emptyList(),
                        filters = RecommendationFilters(),
                        merchants = merchants,
                        onFiltersChange = {},
                        onLaunch = { launched = it.merchant.id },
                        onOpenMerchant = { opened = it },
                        onAddMerchant = {},
                        onOpenMerchantList = {},
                    )
                }
            }
        }
        composeRule.onNodeWithTag("eat_back_layer_0").assertExists()
        composeRule.onNodeWithTag("eat_next_button").performScrollTo().performClick()
        composeRule.waitForText("Merchant B").performScrollTo().assertIsDisplayed()
        composeRule.runOnIdle { cards = cards.take(1) }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("eat_back_layer_0").assertDoesNotExist()
        composeRule.onNodeWithText("Merchant A").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("eat_choose_button").performScrollTo().assertIsDisplayed().performClick()
        composeRule.onNodeWithTag("eat_open_merchant_button").performScrollTo().assertIsDisplayed().performClick()
        composeRule.runOnIdle {
            assertThat(launched).isEqualTo("a")
            assertThat(opened).isEqualTo("a")
        }
    }

    @Test
    fun flipCard_showsEmptyGuidanceWhenNoMerchantExists() {
        var added = false
        composeRule.setContent {
            Column(Modifier.verticalScroll(rememberScrollState())) {
            EatDecisionSection(
                recommendations = emptyList(),
                groups = emptyList(),
                filters = RecommendationFilters(),
                merchants = emptyList(),
                onFiltersChange = {},
                onLaunch = {},
                onOpenMerchant = {},
                onAddMerchant = { added = true },
                onOpenMerchantList = {},
            )
            }
        }

        composeRule.onNodeWithText("还没有常吃或团餐商家").assertIsDisplayed()
        composeRule.onNodeWithText("添加第一家商家").performClick()
        assertThat(added).isTrue()
    }

    @Test
    fun mealForm_savesPriceItemsCouponSentimentAndPhotoFreeRecord() {
        val merchant = profile(id = "m-e", name = "打卡商家E")
        var saved: MealRecordDraft? = null

        composeRule.setContent {
            MealRecordEditorScreen(
                merchant = merchant,
                existing = null,
                nowEpochMillis = now,
                zoneId = zone,
                onBack = {},
                onSave = { saved = it },
            )
        }

        composeRule.onNodeWithTag("meal_price_input").performScrollTo().performTextInput("12.5")
        composeRule.onNodeWithTag("meal_items_input").performScrollTo().performTextInput("招牌菜A、甜品B")
        composeRule.onNodeWithTag("meal_coupon_input").performScrollTo().performTextInput("神券¥5")
        composeRule.onNodeWithTag("meal_sentiment_GOOD").performScrollTo().performClick()
        composeRule.onNodeWithTag("save_meal_button").performScrollTo().performClick()

        assertThat(saved).isNotNull()
        assertThat(saved!!.merchantId).isEqualTo("m-e")
        assertThat(saved!!.paidPriceCents).isEqualTo(1250L)
        assertThat(saved!!.itemNames).containsExactly("招牌菜A", "甜品B").inOrder()
        assertThat(saved!!.couponNote).isEqualTo("神券¥5")
        assertThat(saved!!.sentiment).isEqualTo(MealSentiment.GOOD)
        assertThat(saved!!.eatenAtEpochMillis).isEqualTo(now)
    }

    @Test
    fun mealForm_untimedRecordKeepsSelectedSlot() {
        val merchant = profile(id = "m-untimed", name = "补录商家")
        var saved: MealRecordDraft? = null

        composeRule.setContent {
            MealRecordEditorScreen(
                merchant = merchant,
                existing = null,
                nowEpochMillis = now,
                zoneId = zone,
                onBack = {},
                onSave = { saved = it },
            )
        }

        composeRule.onNodeWithTag("meal_time_none").performScrollTo().performClick()
        composeRule.onNodeWithTag("meal_slot_DINNER").performScrollTo().performClick()
        composeRule.onNodeWithTag("save_meal_button").performScrollTo().performClick()

        assertThat(saved).isNotNull()
        assertThat(saved!!.eatenAtEpochMillis).isNull()
        assertThat(saved!!.mealSlot).isEqualTo(MealSlot.DINNER)
    }

    @Test
    fun mealForm_unboundRecordSavesSnapshotWithoutBoundMerchant() {
        var saved: MealRecordDraft? = null

        composeRule.setContent {
            MealRecordEditorScreen(
                merchant = null,
                existing = null,
                nowEpochMillis = now,
                zoneId = zone,
                onBack = {},
                onSave = { saved = it },
            )
        }

        composeRule.onNodeWithTag("meal_merchant_snapshot").performScrollTo().performTextInput("校门口糖水铺")
        composeRule.onNodeWithTag("meal_items_input").performScrollTo().performTextInput("绿豆沙")
        composeRule.onNodeWithTag("save_meal_button").performScrollTo().performClick()

        assertThat(saved).isNotNull()
        assertThat(saved!!.merchantId).isNull()
        assertThat(saved!!.merchantNameSnapshot).isEqualTo("校门口糖水铺")
        assertThat(saved!!.itemNames).containsExactly("绿豆沙")
    }

    @Test
    fun mealForm_keepsEditablePrefillAndAllowsPostMealSentimentUpdate() {
        val merchant = profile(id = "m-e", name = "打卡商家E")
        val existing = MealRecord(
            id = "r-1",
            merchantId = "m-e",
            channelEntryId = null,
            eatenAtEpochMillis = now - 3_600_000L,
            mealSlot = null,
            itemNames = listOf("招牌菜A"),
            paidPriceCents = 1800,
            couponNote = null,
            sentiment = null,
            reviewNote = null,
            photoPaths = emptyList(),
            createdAtEpochMillis = now - 3_600_000L,
            updatedAtEpochMillis = now - 3_600_000L,
        )
        var saved: MealRecordDraft? = null

        composeRule.setContent {
            MealRecordEditorScreen(
                merchant = merchant,
                existing = existing,
                nowEpochMillis = now,
                zoneId = zone,
                onBack = {},
                onSave = { saved = it },
                onDelete = {},
            )
        }

        composeRule.onNodeWithText("18.00").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("meal_items_input").performScrollTo()
        composeRule.onAllNodesWithText("招牌菜A").onFirst().assertIsDisplayed()
        composeRule.onNodeWithTag("meal_sentiment_NEUTRAL").performScrollTo().performClick()
        composeRule.onNodeWithTag("save_meal_button").performScrollTo().performClick()

        assertThat(saved!!.id).isEqualTo("r-1")
        assertThat(saved!!.paidPriceCents).isEqualTo(1800L)
        assertThat(saved!!.eatenAtEpochMillis).isEqualTo(now - 3_600_000L)
        assertThat(saved!!.sentiment).isEqualTo(MealSentiment.NEUTRAL)
    }

    @Test
    fun recordsSection_summarizesLikedAndDislikedItemsAndAsksBeforeChangingStance() {
        val merchant = profile(id = "m-f", name = "汇总商家F")
        val records = listOf(
            MealRecord(
                id = "r-2",
                merchantId = "m-f",
                channelEntryId = null,
                eatenAtEpochMillis = now - 3_600_000L,
                mealSlot = null,
                itemNames = listOf("招牌菜A"),
                paidPriceCents = 1250,
                couponNote = "神券¥5",
                sentiment = MealSentiment.GOOD,
                reviewNote = "分量足",
                photoPaths = emptyList(),
                createdAtEpochMillis = now - 3_600_000L,
                updatedAtEpochMillis = now - 3_600_000L,
            )
        )
        val insights = MealInsights.from("m-f", records)
        val suggestion = StanceSuggestion.from(MerchantStance.TO_EXPLORE, records.first())!!

        var accepted: StanceSuggestion? = null
        var added = false

        composeRule.setContent {
            Column(Modifier.verticalScroll(rememberScrollState())) {
            MerchantRecordsSection(
                profile = merchant,
                records = records,
                insights = insights,
                suggestion = suggestion,
                zoneId = zone,
                onAddRecord = { added = true },
                onEditRecord = {},
                onAcceptSuggestion = { accepted = it },
            )
            }
        }

        composeRule.onNodeWithText("历史参考价：¥12.50").assertIsDisplayed()
        composeRule.onNodeWithTag("liked_items_row").assertIsDisplayed()
        composeRule.onNodeWithText("还没有踩雷的品名").assertIsDisplayed()
        composeRule.onAllNodesWithText("招牌菜A").onFirst().assertIsDisplayed()
        composeRule.onNodeWithTag("stance_suggestion_card").assertIsDisplayed()
        composeRule.onNodeWithText("最近一餐给了好评，要把这家流转为「收藏」吗？").assertIsDisplayed()

        // 「暂不」只是收起建议，不修改立场
        composeRule.onNodeWithTag("dismiss_stance_suggestion_button").performClick()
        composeRule.onNodeWithTag("stance_suggestion_card").assertDoesNotExist()
        assertThat(accepted).isNull()

        composeRule.onNodeWithTag("add_meal_record_button").performScrollTo().performClick()
        assertThat(added).isTrue()
    }

    @Test
    fun recordsSection_confirmingSuggestionHandsStanceChangeToCaller() {
        val merchant = profile(id = "m-g", name = "确认商家G")
        val record = MealRecord(
            id = "r-3",
            merchantId = "m-g",
            channelEntryId = null,
            eatenAtEpochMillis = now,
            mealSlot = null,
            itemNames = emptyList(),
            paidPriceCents = 2800,
            couponNote = null,
            sentiment = MealSentiment.BAD,
            reviewNote = null,
            photoPaths = emptyList(),
            createdAtEpochMillis = now,
            updatedAtEpochMillis = now,
        )
        val suggestion = StanceSuggestion.from(MerchantStance.TO_EXPLORE, record)!!

        var accepted: StanceSuggestion? = null
        composeRule.setContent {
            Column(Modifier.verticalScroll(rememberScrollState())) {
            MerchantRecordsSection(
                profile = merchant,
                records = listOf(record),
                insights = MealInsights.from("m-g", listOf(record)),
                suggestion = suggestion,
                zoneId = zone,
                onAddRecord = {},
                onEditRecord = {},
                onAcceptSuggestion = { accepted = it },
            )
            }
        }

        composeRule.onNodeWithText("最近一餐踩雷了，要把这家流转为「避雷」吗？").assertIsDisplayed()
        composeRule.onNodeWithTag("accept_stance_suggestion_button").performClick()
        assertThat(accepted?.suggestedStance).isEqualTo(MerchantStance.AVOID)
    }

    private class RecordingHapticFeedback : HapticFeedback {
        val performed = mutableListOf<HapticFeedbackType>()

        override fun performHapticFeedback(hapticFeedbackType: HapticFeedbackType) {
            performed += hapticFeedbackType
        }
    }
}
