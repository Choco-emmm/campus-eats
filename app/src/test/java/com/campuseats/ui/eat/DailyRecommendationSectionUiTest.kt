package com.campuseats.ui.eat

import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.campuseats.recommend.BudgetVerdict
import com.campuseats.recommend.CandidateBucket
import com.google.common.truth.Truth.assertThat
import com.campuseats.recommend.DailyRecommendationResult
import com.campuseats.recommend.RecommendSlot
import com.campuseats.recommend.RecommendedMerchant
import com.campuseats.recommend.RecommendationSource
import com.campuseats.storage.MerchantStance
import com.campuseats.storage.TemporaryStatus
import com.campuseats.testutil.TestFixtures
import com.campuseats.testutil.setScrollableThemedContent
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class DailyRecommendationSectionUiTest {

    @get:Rule
    val composeRule = createComposeRule()

    private fun coordinator(result: DailyRecommendationResult) = DailyRecommendationCoordinator(
        runner = { _, _, _ -> result },
        onDirty = {},
        scope = TestScope(UnconfinedTestDispatcher()),
        slot = null,
    ).apply { this.result = result }

    @Test
    fun rendersPlaceholderStatusBadgeAndReason() {
        val profile = TestFixtures.merchantProfile(id = "m1", name = "麻辣香锅")
        val result = DailyRecommendationResult(
            items = listOf(
                RecommendedMerchant(
                    profile = profile,
                    slot = RecommendSlot.FIT,
                    badge = "今日团餐",
                    reason = "今天想吃点辣的，这家口碑稳定",
                    bucket = CandidateBucket.CAMPUS,
                ),
            ),
            source = RecommendationSource.AI,
            fallbackNotice = null,
        )
        val activeStatuses = listOf(TemporaryStatus(id = "s1", label = "上火忌口辣"))

        composeRule.setScrollableThemedContent {
            DailyRecommendationSection(
                coordinator = coordinator(result),
                activeStatuses = activeStatuses,
                onOpenProfile = {},
                onMerchantClick = {},
            )
        }

        composeRule.onNodeWithText("这一顿想吃点什么").assertExists()
        composeRule.onNodeWithText("上火忌口辣").assertExists()
        composeRule.onNodeWithText("今日团餐").assertExists()
        composeRule.onNodeWithText("今天想吃点辣的，这家口碑稳定").assertExists()
        composeRule.onNodeWithTag("eat_refresh_button").assertExists()
    }

    @Test
    fun showsRestrainedFallbackNoticeWhenLocalFallback() {
        val result = DailyRecommendationResult(
            items = emptyList(),
            source = RecommendationSource.LOCAL_FALLBACK,
            fallbackNotice = "当前为本地离线推荐，配置 AI 助手后可获得个性化建议",
        )

        composeRule.setScrollableThemedContent {
            DailyRecommendationSection(
                coordinator = coordinator(result),
                activeStatuses = emptyList(),
                onOpenProfile = {},
                onMerchantClick = {},
            )
        }

        composeRule.onNodeWithTag("eat_fallback_notice").assertExists()
        composeRule.onNodeWithText("当前为本地离线推荐，配置 AI 助手后可获得个性化建议").assertExists()
    }

    @Test
    fun rendersStanceAndSlotDualBadgesOnCard() {
        val profile = TestFixtures.merchantProfile(
            id = "m1",
            name = "收藏老店",
            stance = MerchantStance.FAVORITE,
        )
        val result = DailyRecommendationResult(
            items = listOf(
                RecommendedMerchant(
                    profile = profile,
                    slot = RecommendSlot.SAFE,
                    badge = "稳妥复购",
                    reason = "口碑稳定，适合回购",
                    bucket = CandidateBucket.SAFE,
                ),
            ),
            source = RecommendationSource.AI,
            fallbackNotice = null,
        )

        composeRule.setScrollableThemedContent {
            DailyRecommendationSection(
                coordinator = coordinator(result),
                activeStatuses = emptyList(),
                onOpenProfile = {},
                onMerchantClick = {},
            )
        }

        composeRule.onNodeWithTag("eat_stance_badge", useUnmergedTree = true).assertExists()
        composeRule.onNodeWithText("收藏").assertExists()
        composeRule.onNodeWithTag("eat_slot_badge", useUnmergedTree = true).assertExists()
        composeRule.onNodeWithText("稳妥复购").assertExists()
    }

    @Test
    fun refreshButtonShowsAiLabelWhenOnline() {
        val result = DailyRecommendationResult(
            items = emptyList(),
            source = RecommendationSource.AI,
            fallbackNotice = null,
        )

        composeRule.setScrollableThemedContent {
            DailyRecommendationSection(
                coordinator = coordinator(result),
                activeStatuses = emptyList(),
                onOpenProfile = {},
                onMerchantClick = {},
            )
        }

        composeRule.onNodeWithText("让 AI 重新推荐").assertExists()
        composeRule.onNodeWithTag("eat_refresh_button").assertIsEnabled()
    }

    @Test
    fun refreshButtonShowsLocalLabelWhenOffline() {
        val result = DailyRecommendationResult(
            items = emptyList(),
            source = RecommendationSource.LOCAL_FALLBACK,
            fallbackNotice = "当前为本地离线推荐，配置 AI 助手后可获得个性化建议",
        )

        composeRule.setScrollableThemedContent {
            DailyRecommendationSection(
                coordinator = coordinator(result),
                activeStatuses = emptyList(),
                onOpenProfile = {},
                onMerchantClick = {},
            )
        }

        composeRule.onNodeWithText("换一批（本地）").assertExists()
        composeRule.onNodeWithTag("eat_refresh_button").assertIsEnabled()
    }

    @Test
    fun refreshButtonIsDisabledWithLoadingLabelWhileRequestInFlight() {
        var calls = 0
        val result = DailyRecommendationResult(
            items = emptyList(),
            source = RecommendationSource.AI,
            fallbackNotice = null,
        )
        val coord = DailyRecommendationCoordinator(
            runner = { _, _, _ -> calls++; result },
            onDirty = {},
            scope = TestScope(UnconfinedTestDispatcher()),
            slot = null,
        ).apply { this.result = result; loading = true }

        composeRule.setScrollableThemedContent {
            DailyRecommendationSection(
                coordinator = coord,
                activeStatuses = emptyList(),
                onOpenProfile = {},
                onMerchantClick = {},
            )
        }

        composeRule.onNodeWithTag("eat_refresh_button").assertIsNotEnabled()
        composeRule.onNodeWithText("推荐中…").assertExists()
        composeRule.onNodeWithTag("eat_refresh_button").performClick()
        assertThat(calls).isEqualTo(0)
    }

    @Test
    fun profileShortcutIsVisibleWithoutActiveStatusesAndOpensProfile() {
        val result = DailyRecommendationResult(
            items = emptyList(),
            source = RecommendationSource.LOCAL_FALLBACK,
            fallbackNotice = null,
        )
        var opened = 0

        composeRule.setScrollableThemedContent {
            DailyRecommendationSection(
                coordinator = coordinator(result),
                activeStatuses = emptyList(),
                onOpenProfile = { opened++ },
                onMerchantClick = {},
            )
        }

        composeRule.onNodeWithTag("eat_profile_shortcut").assertExists()
        composeRule.onNodeWithTag("eat_profile_shortcut").performClick()
        assertThat(opened).isEqualTo(1)
    }

    @Test
    fun slightlyOverBudgetCardShowsOverBudgetChip() {
        val profile = TestFixtures.merchantProfile(id = "m1", name = "小贵店")
        val result = DailyRecommendationResult(
            items = listOf(
                RecommendedMerchant(
                    profile = profile,
                    slot = RecommendSlot.SAFE,
                    badge = "稳妥复购",
                    reason = "口碑稳定，略超参考预算",
                    bucket = CandidateBucket.SAFE,
                    budgetVerdict = BudgetVerdict.SLIGHTLY_OVER,
                ),
            ),
            source = RecommendationSource.AI,
            fallbackNotice = null,
        )

        composeRule.setScrollableThemedContent {
            DailyRecommendationSection(
                coordinator = coordinator(result),
                activeStatuses = emptyList(),
                onOpenProfile = {},
                onMerchantClick = {},
            )
        }

        composeRule.onNodeWithTag("eat_budget_over", useUnmergedTree = true).assertExists()
        composeRule.onNodeWithText("略超预算", useUnmergedTree = true).assertExists()
    }

    @Test
    fun withinBudgetCardHidesOverBudgetChip() {
        val profile = TestFixtures.merchantProfile(id = "m2", name = "平价店")
        val result = DailyRecommendationResult(
            items = listOf(
                RecommendedMerchant(
                    profile = profile,
                    slot = RecommendSlot.SAFE,
                    badge = "稳妥复购",
                    reason = "回购",
                    bucket = CandidateBucket.SAFE,
                    budgetVerdict = BudgetVerdict.WITHIN_BUDGET,
                ),
            ),
            source = RecommendationSource.AI,
            fallbackNotice = null,
        )

        composeRule.setScrollableThemedContent {
            DailyRecommendationSection(
                coordinator = coordinator(result),
                activeStatuses = emptyList(),
                onOpenProfile = {},
                onMerchantClick = {},
            )
        }

        composeRule.onNodeWithTag("eat_budget_over", useUnmergedTree = true).assertDoesNotExist()
    }
}
