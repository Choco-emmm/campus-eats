package com.campuseats.ui.home

import androidx.compose.runtime.Composable
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.DpRect
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import com.campuseats.recommend.Recommendation
import com.campuseats.recommend.RecommendationFilters
import com.campuseats.recommend.RecommendationReason
import com.campuseats.storage.ChannelEntry
import com.campuseats.storage.ChannelPlatform
import com.campuseats.storage.GroupBuyActivity
import com.campuseats.storage.GroupBuyActivityMode
import com.campuseats.storage.GroupBuyDisposition
import com.campuseats.storage.Merchant
import com.campuseats.storage.MerchantProfile
import com.campuseats.storage.PriceCheckPlan
import com.campuseats.storage.SupplyMode
import com.campuseats.ui.capture.EatQuickCaptureBar
import com.campuseats.ui.eat.EatDecisionSection
import com.campuseats.ui.groupbuy.UrgentGroupMealBanner
import com.campuseats.ui.pricecheck.PriceCheckSection
import com.google.common.truth.Truth.assertWithMessage
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.ZoneId

/**
 * 「今天吃什么」首屏垂直顺序：紧急截单条（仅在存在时）→ 翻牌主卡 / 空态引导 → 次级快捷区 → 查价计划。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w411dp-h1900dp")
class HomeHierarchyUiTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val zone = ZoneId.of("Asia/Shanghai")
    private val now = 1_760_000_000_000L

    private fun profile(id: String, name: String): MerchantProfile = MerchantProfile(
        merchant = Merchant(
            id = id,
            name = name,
            aliases = emptyList(),
            supplyMode = SupplyMode.DELIVERY,
            stance = com.campuseats.storage.MerchantStance.TO_EXPLORE,
            noteUrl = null,
            isArchived = false,
            deletedAtEpochMillis = null,
            createdAtEpochMillis = now,
            updatedAtEpochMillis = now,
        ),
        channels = emptyList(),
        groups = emptyList(),
    )

    private fun profileWithChannel(id: String, name: String): MerchantProfile = MerchantProfile(
        merchant = Merchant(
            id = id,
            name = name,
            aliases = emptyList(),
            supplyMode = SupplyMode.DELIVERY,
            stance = com.campuseats.storage.MerchantStance.TO_EXPLORE,
            noteUrl = null,
            isArchived = false,
            deletedAtEpochMillis = null,
            createdAtEpochMillis = now,
            updatedAtEpochMillis = now,
        ),
        channels = listOf(
            ChannelEntry(
                id = "ch-$id",
                merchantId = id,
                platform = ChannelPlatform.MINI_PROGRAM,
                label = "小程序",
                rawTarget = "#小程序://$id/demo",
                isPreferred = true,
                createdAtEpochMillis = now,
            ),
        ),
        groups = emptyList(),
    )

    private fun recommendation(profile: MerchantProfile): Recommendation = Recommendation(
        profile = profile,
        score = 1.0,
        reasons = listOf(RecommendationReason.NeverEaten),
        lastEatenAtEpochMillis = null,
        referencePriceCents = null,
        recentGoodCount = 0,
        urgentCutoffAtEpochMillis = null,
    )

    private fun urgentActivity(): GroupBuyActivity = GroupBuyActivity(
        id = "act-1",
        merchantId = "m-a",
        channelEntryId = null,
        openAtEpochMillis = now - 3_600_000L,
        cutoffAtEpochMillis = now + 20 * 60_000L,
        cutoffIsEstimated = false,
        pickupAtEpochMillis = null,
        summary = "今晚截单",
        isClosed = false,
        disposition = GroupBuyDisposition.PENDING,
        manuallyEdited = false,
        createdAtEpochMillis = now,
        updatedAtEpochMillis = now,
    )

    private fun mountHome(
        merchants: List<MerchantProfile>,
        withUrgentCutoff: Boolean,
        decisionContent: (@Composable (List<MerchantProfile>) -> Unit)? = { pool ->
            EatDecisionSection(
                recommendations = pool.map(::recommendation),
                groups = emptyList(),
                filters = RecommendationFilters(),
                merchants = pool,
                onFiltersChange = {},
                onLaunch = {},
                onOpenMerchant = {},
                onAddMerchant = {},
                onOpenMerchantList = {},
            )
        },
    ) {
        composeRule.setContent {
            HomeScreen(
                merchants = merchants,
                slots = HomeScreenSlots(
                    urgentBanner = if (withUrgentCutoff) {
                        {
                            UrgentGroupMealBanner(
                                activities = listOf(urgentActivity()),
                                merchantNames = mapOf("m-a" to "一号食堂"),
                                zoneId = zone,
                                nowEpochMillis = now,
                                onClick = {},
                            )
                        }
                    } else {
                        null
                    },
                    eatQuickCapture = { EatQuickCaptureBar(onPickImage = {}) },
                    eatDecisionContent = decisionContent,
                    priceCheckSection = {
                        PriceCheckSection(
                            plans = listOf(
                                PriceCheckPlan(
                                    id = "plan-1",
                                    name = "晚饭前比价",
                                    triggerMinuteOfDay = 18 * 60,
                                    repeatDays = emptySet(),
                                    groupId = null,
                                    merchantIds = emptyList(),
                                    silentWhenLogged = true,
                                    enabled = true,
                                    couponUrl = null,
                                    createdAtEpochMillis = now,
                                    updatedAtEpochMillis = now,
                                ),
                            ),
                            zoneId = zone,
                            nowEpochMillis = now,
                            onLaunchPlan = {},
                            onOpenCoupon = {},
                        )
                    },
                ),
                onOpenMerchants = {},
                onCreateMerchant = {},
                onOpenMerchantDetail = {},
                onLaunchPreferred = {},
                onEditMerchant = {},
                onOpenBackup = {},
                onOpenByokSettings = {},
                onOpenNotifySettings = {},
            )
        }
    }

    private fun bounds(tag: String): DpRect = composeRule.onNodeWithTag(tag).getUnclippedBoundsInRoot()

    private fun assertRenderedAbove(upperTag: String, lowerTag: String) {
        val upper = bounds(upperTag)
        val lower = bounds(lowerTag)
        assertWithMessage("「$upperTag」应渲染在「$lowerTag」之上").that(upper.bottom).isLessThan(lower.top)
    }

    @Test
    fun whatToEat_rendersFlipCardAboveQuickCaptureAndPriceCheckPlan() {
        mountHome(merchants = listOf(profile("m-a", "一号食堂"), profile("m-b", "二号面包房")), withUrgentCutoff = false)

        composeRule.onNodeWithTag("urgent_banner").assertDoesNotExist()
        assertRenderedAbove("eat_recommendation_card", "eat_quick_capture")
        assertRenderedAbove("eat_quick_capture", "price_check_section")
    }

    @Test
    fun whatToEat_keepsUrgentCutoffBannerAboveFlipCardOnlyWhenItExists() {
        mountHome(merchants = listOf(profile("m-a", "一号食堂")), withUrgentCutoff = true)

        composeRule.onNodeWithTag("urgent_banner").assertExists()
        assertRenderedAbove("urgent_banner", "eat_recommendation_card")
        assertRenderedAbove("eat_recommendation_card", "eat_quick_capture")
    }

    @Test
    fun whatToEat_emptyMerchantPoolShowsGuideAboveQuickCapture() {
        mountHome(merchants = emptyList(), withUrgentCutoff = false)

        composeRule.onNodeWithTag("eat_recommendation_card").assertDoesNotExist()
        assertRenderedAbove("eat_empty_guide", "eat_quick_capture")
    }

    @Test
    fun homeCard_zeroChannelShowsSupplementButton_channelShowsDirectLaunch() {
        mountHome(
            merchants = listOf(profile("m-zero", "无入口店"), profileWithChannel("m-ch", "有入口店")),
            withUrgentCutoff = false,
            decisionContent = null,
        )

        composeRule.onNodeWithTag("add_channel_button").assertExists()
        composeRule.onNodeWithTag("launch_preferred_button").assertExists()
    }

    @Test
    fun home_rendersTodayCampusMealsAboveEatDecision() {
        composeRule.setContent {
            HomeScreen(
                merchants = listOf(profile("m-a", "一号食堂")),
                slots = HomeScreenSlots(
                    todayCampusMeals = {
                        TodayCampusMealsSection(
                            activities = listOf(urgentActivity().copy(activityMode = GroupBuyActivityMode.CAMPUS_GROUP_MEAL)),
                            merchantNames = mapOf("m-a" to "一号食堂"),
                            zoneId = zone,
                            onOpenActivity = {},
                        )
                    },
                    eatDecisionContent = { pool ->
                        EatDecisionSection(
                            recommendations = pool.map(::recommendation),
                            groups = emptyList(),
                            filters = RecommendationFilters(),
                            merchants = pool,
                            onFiltersChange = {},
                            onLaunch = {},
                            onOpenMerchant = {},
                            onAddMerchant = {},
                            onOpenMerchantList = {},
                        )
                    },
                ),
                onOpenMerchants = {},
                onCreateMerchant = {},
                onOpenMerchantDetail = {},
                onLaunchPreferred = {},
                onEditMerchant = {},
                onOpenBackup = {},
                onOpenByokSettings = {},
                onOpenNotifySettings = {},
            )
        }

        composeRule.onNodeWithTag("today_campus_meals").assertExists()
        assertRenderedAbove("today_campus_meals", "eat_recommendation_card")
    }

    @Test
    fun homeTopBar_keepsTitleAndSubtitleOnSingleLineWithoutWrapping() {
        mountHome(merchants = listOf(profile("m-a", "一号食堂")), withUrgentCutoff = false)

        val title = bounds("home_top_bar_title")
        val subtitle = bounds("home_top_bar_subtitle")

        assertWithMessage("标题高度 ${title.height} 应保持单行").that(title.height <= 40.dp).isTrue()
        assertWithMessage("副标题高度 ${subtitle.height} 应保持单行").that(subtitle.height <= 28.dp).isTrue()
    }
}
