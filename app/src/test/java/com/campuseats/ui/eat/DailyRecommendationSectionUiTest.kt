package com.campuseats.ui.eat

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import com.campuseats.recommend.BudgetVerdict
import com.campuseats.recommend.CandidateBucket
import com.google.common.truth.Truth.assertThat
import com.campuseats.recommend.DailyRecommendationResult
import com.campuseats.recommend.LastAiRecommendation
import com.campuseats.recommend.RecommendSlot
import com.campuseats.recommend.RecommendedMerchant
import com.campuseats.recommend.RecommendationSource
import com.campuseats.storage.MerchantProfile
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
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class DailyRecommendationSectionUiTest {

    @get:Rule
    val composeRule = createComposeRule()

    private class Spy {
        var runnerCalls = 0
        var localCalls = 0
        var lastDemand: String? = null
    }

    private val zone = ZoneId.of("Asia/Shanghai")
    private val fixedEpoch = 1_760_000_000_000L

    private fun aiResult(profile: MerchantProfile, reason: String, badge: String = "稳妥复购") =
        DailyRecommendationResult(
            items = listOf(
                RecommendedMerchant(
                    profile = profile,
                    slot = RecommendSlot.SAFE,
                    badge = badge,
                    reason = reason,
                    bucket = CandidateBucket.SAFE,
                ),
            ),
            source = RecommendationSource.AI,
            fallbackNotice = null,
        )

    private fun localResult(notice: String? = null) = DailyRecommendationResult(
        items = emptyList(),
        source = RecommendationSource.LOCAL_FALLBACK,
        fallbackNotice = notice,
    )

    private fun recallSnapshot(demand: String?, epoch: Long): LastAiRecommendation {
        val profile = TestFixtures.merchantProfile(id = "m1", name = "麻辣香锅")
        return LastAiRecommendation(
            generatedAtEpochMillis = epoch,
            demandSnapshot = demand,
            items = listOf(
                RecommendedMerchant(
                    profile = profile,
                    slot = RecommendSlot.SAFE,
                    badge = "稳妥复购",
                    reason = "回购辣香锅",
                    bucket = CandidateBucket.SAFE,
                ),
            ),
        )
    }

    private fun coordinator(
        result: DailyRecommendationResult?,
        spy: Spy = Spy(),
        lastAi: LastAiRecommendation? = null,
        loading: Boolean = false,
        aiAvailable: Boolean = true,
    ) = DailyRecommendationCoordinator(
        runner = { _, demand, _, _ ->
            spy.runnerCalls++
            spy.lastDemand = demand
            result ?: localResult()
        },
        localRunner = { spy.localCalls++; result ?: localResult() },
        onDirty = {},
        scope = TestScope(UnconfinedTestDispatcher()),
        slot = null,
    ).apply {
        this.result = result
        this.lastAi = lastAi
        this.loading = loading
        this.aiAvailable = aiAvailable
    }

    @Test
    fun poolRuleChangesRecalculateLocallyEvenWhenAiIsOnline() {
        val spy = Spy()
        val coordinator = coordinator(null, spy)
        coordinator.refreshLocal()
        assertThat(spy.localCalls).isEqualTo(1)
        assertThat(spy.runnerCalls).isEqualTo(0)
        assertThat(coordinator.result).isNotNull()
    }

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

        composeRule.onNodeWithText("这一顿想吃点什么，留空也可以").assertExists()
        composeRule.onNodeWithText("上火忌口辣").assertExists()
        composeRule.onNodeWithText("今日团餐").assertExists()
        composeRule.onNodeWithText("今天想吃点辣的，这家口碑稳定").assertExists()
        // AI 可用时底部是「让 AI 重新推荐」，不并列本地翻牌入口。
        composeRule.onNodeWithTag("eat_ai_request_button").assertExists()
        composeRule.onNodeWithText("让 AI 重新推荐").assertExists()
        composeRule.onNodeWithTag("eat_local_flip_button").assertDoesNotExist()
    }

    @Test
    fun showsRestrainedFallbackNoticeWhenLocalFallback() {
        val result = localResult("当前为本地离线推荐，配置 AI 助手后可获得个性化建议")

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
        val result = aiResult(profile, "口碑稳定，适合回购")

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
    fun aiRefreshButtonIsEnabledWhenIdle() {
        composeRule.setScrollableThemedContent {
            DailyRecommendationSection(
                coordinator = coordinator(localResult()),
                activeStatuses = emptyList(),
                onOpenProfile = {},
                onMerchantClick = {},
            )
        }

        composeRule.onNodeWithTag("eat_ai_request_button").assertIsEnabled()
    }

    @Test
    fun actionButtonsAreDisabledWithLoadingLabelWhileRequestInFlight() {
        val spy = Spy()
        val coord = coordinator(localResult(), spy = spy, loading = true)

        composeRule.setScrollableThemedContent {
            DailyRecommendationSection(
                coordinator = coord,
                activeStatuses = emptyList(),
                onOpenProfile = {},
                onMerchantClick = {},
            )
        }

        composeRule.onNodeWithTag("eat_ai_request_button").assertIsNotEnabled()
        composeRule.onNodeWithText("推荐中…").assertExists()
        composeRule.onNodeWithTag("eat_ai_request_button").performClick()
        assertThat(spy.runnerCalls).isEqualTo(0)
    }

    @Test
    fun profileShortcutIsVisibleWithoutActiveStatusesAndOpensProfile() {
        val result = localResult()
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

    @Test
    fun recallBlockShowsDemandAndGeneratedTime() {
        val snapshot = recallSnapshot("想吃辣", fixedEpoch)
        val expectedTime = DateTimeFormatter.ofPattern("MM-dd HH:mm")
            .format(Instant.ofEpochMilli(fixedEpoch).atZone(zone))

        composeRule.setScrollableThemedContent {
            DailyRecommendationSection(
                coordinator = coordinator(localResult(), lastAi = snapshot),
                activeStatuses = emptyList(),
                onOpenProfile = {},
                onMerchantClick = {},
                zoneId = zone,
            )
        }

        composeRule.onNodeWithTag("eat_last_ai_block").assertIsDisplayed()
        composeRule.onNodeWithTag("eat_last_ai_demand").assertIsDisplayed()
        composeRule.onNodeWithText("需求：想吃辣").assertExists()
        composeRule.onNodeWithTag("eat_last_ai_time").assertIsDisplayed()
        composeRule.onNodeWithText(expectedTime).assertExists()
    }

    @Test
    fun lastAiBlockStaysVisibleWhileRequestLoading() {
        val snapshot = recallSnapshot("想吃辣", fixedEpoch)
        val coord = coordinator(result = null, lastAi = snapshot, loading = true)

        composeRule.setScrollableThemedContent {
            DailyRecommendationSection(
                coordinator = coord,
                activeStatuses = emptyList(),
                onOpenProfile = {},
                onMerchantClick = {},
            )
        }

        // 新请求加载中：上次成功回看块仍可见，不被空态替换。
        composeRule.onNodeWithTag("eat_last_ai_block").assertIsDisplayed()
        composeRule.onNodeWithText("需求：想吃辣").assertExists()
        composeRule.onNodeWithTag("eat_last_ai_card").assertExists()
    }

    @Test
    fun lastAiBlockStaysVisibleAfterFailureFallback() {
        val snapshot = recallSnapshot("想吃辣", fixedEpoch)
        val coord = coordinator(
            result = localResult("当前为本地离线推荐，配置 AI 助手后可获得个性化建议"),
            lastAi = snapshot,
        )

        composeRule.setScrollableThemedContent {
            DailyRecommendationSection(
                coordinator = coord,
                activeStatuses = emptyList(),
                onOpenProfile = {},
                onMerchantClick = {},
            )
        }

        // 请求失败降级本地：回看块保留，降级提示并存而不覆盖回看。
        composeRule.onNodeWithTag("eat_last_ai_block").assertIsDisplayed()
        composeRule.onNodeWithText("需求：想吃辣").assertExists()
        composeRule.onNodeWithTag("eat_fallback_notice").assertExists()
    }

    @Test
    fun unconfiguredShowsLocalRefreshAndLocalFlipDoesNotCallRunner() {
        val spy = Spy()
        val coord = coordinator(localResult(), spy = spy, aiAvailable = false)

        composeRule.setScrollableThemedContent {
            DailyRecommendationSection(
                coordinator = coord,
                activeStatuses = emptyList(),
                onOpenProfile = {},
                onMerchantClick = {},
            )
        }

        composeRule.onNodeWithTag("eat_local_flip_button").assertIsDisplayed()
        composeRule.onNodeWithText("换一批（本地）").assertExists()
        composeRule.onNodeWithTag("eat_ai_request_button").assertDoesNotExist()

        composeRule.onNodeWithTag("eat_local_flip_button").performClick()
        assertThat(spy.localCalls).isEqualTo(1)
        assertThat(spy.runnerCalls).isEqualTo(0)
    }

    @Test
    fun submitOneShotAndBatchRefreshAreIndependentActions() {
        val profile = TestFixtures.merchantProfile(id = "m1", name = "麻辣香锅")
        val spy = Spy()
        val coord = coordinator(aiResult(profile, "回购"), spy = spy)

        composeRule.setScrollableThemedContent {
            DailyRecommendationSection(
                coordinator = coord,
                activeStatuses = emptyList(),
                onOpenProfile = {},
                onMerchantClick = {},
            )
        }

        // 右侧发送箭头：提交单次当下需求，走手动 AI 请求。
        composeRule.onNodeWithTag("eat_oneshot_input").performTextInput("想吃香锅")
        composeRule.onNodeWithTag("eat_oneshot_submit").performClick()
        assertThat(spy.runnerCalls).isEqualTo(1)
        assertThat(spy.lastDemand).isEqualTo("想吃香锅")
        assertThat(spy.localCalls).isEqualTo(0)

        // 底部换一批：独立动作，再次触发 AI 刷新，不复用发送箭头回调。
        composeRule.onNodeWithTag("eat_ai_request_button").performClick()
        assertThat(spy.runnerCalls).isEqualTo(2)
        assertThat(spy.localCalls).isEqualTo(0)
    }
}
