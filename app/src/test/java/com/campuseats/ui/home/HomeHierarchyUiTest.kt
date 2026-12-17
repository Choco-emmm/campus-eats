package com.campuseats.ui.home

import androidx.compose.runtime.Composable
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.DpRect
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import com.campuseats.recommend.Recommendation
import com.campuseats.recommend.RecommendationFilters
import com.campuseats.recommend.RecommendationReason
import com.campuseats.storage.BookingState
import com.campuseats.storage.CampusMealSlot
import com.campuseats.storage.ChannelEntry
import com.campuseats.storage.ChannelPlatform
import com.campuseats.storage.GroupBuyActivity
import com.campuseats.storage.GroupBuyActivityMode
import com.campuseats.storage.GroupBuyDisposition
import com.campuseats.storage.GroupBuyOrder
import com.campuseats.storage.GroupBuyOrderItem
import com.campuseats.storage.Merchant
import com.campuseats.storage.MerchantProfile
import com.campuseats.storage.MealPlanningScene
import com.campuseats.storage.MealPlanningPreferences
import com.campuseats.storage.PendingPickupEntry
import com.campuseats.storage.SupplyMode
import com.campuseats.ui.eat.EatDecisionSection
import com.campuseats.ui.groupbuy.UrgentGroupMealBanner
import com.google.common.truth.Truth.assertWithMessage
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.ZoneId

/**
 * 今日行动台首屏垂直顺序（ADR-0017）：紧急状态条（仅在存在时）→ 此刻能跟的团 → 今日待办 → 下一顿吃什么；
 * 无团时可跟团区块折叠为单行，无事项时待办整区隐藏。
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

    private fun bookableActivity(id: String, merchantId: String): GroupBuyActivity = GroupBuyActivity(
        id = id,
        merchantId = merchantId,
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
        activityMode = GroupBuyActivityMode.CAMPUS_GROUP_MEAL,
        mealDateEpochDay = now / 86_400_000L,
        mealSlot = CampusMealSlot.DINNER,
        bookingState = BookingState.ACCEPTING,
    )

    private fun pendingEntry(merchantId: String, merchantName: String): PendingPickupEntry {
        val activity = bookableActivity("pending-$merchantId", merchantId).copy(
            bookingState = BookingState.CLOSED,
            isClosed = true,
            disposition = GroupBuyDisposition.JOINED,
            cutoffAtEpochMillis = now - 3_600_000L,
        )
        val order = GroupBuyOrder(
            id = "order-$merchantId",
            activityId = activity.id,
            items = listOf(GroupBuyOrderItem("双拼饭", 1, 1380)),
            totalPaidCents = null,
            totalManuallyOverridden = false,
            shipDateEpochDay = null,
            courier = null,
            origin = null,
            createdAtEpochMillis = now,
            updatedAtEpochMillis = now,
        )
        return PendingPickupEntry.LegacyOrderEntry(order, activity, merchantName)
    }

    private fun mountHome(
        merchants: List<MerchantProfile>,
        bookable: List<GroupBuyActivity> = emptyList(),
        pending: List<PendingPickupEntry> = emptyList(),
        withUrgentCutoff: Boolean = false,
        mealPlanningPreferences: MealPlanningPreferences = MealPlanningPreferences(),
        decisionContent: (@Composable (List<MerchantProfile>, Long, com.campuseats.storage.MealSlot) -> Unit)? = { pool, _, _ ->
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
                todayEpochDay = (now / 86_400_000L).toInt(),
                mealTargetEpochDay = now / 86_400_000L,
                mealTargetSlot = com.campuseats.storage.MealSlot.DINNER,
                mealPlanningPreferences = mealPlanningPreferences,
                slots = HomeScreenSlots(
                    urgentBanner = if (withUrgentCutoff) {
                        {
                            UrgentGroupMealBanner(
                                activities = listOf(bookableActivity("urgent-1", "m-a")),
                                merchantNames = mapOf("m-a" to "一号食堂"),
                                zoneId = zone,
                                nowEpochMillis = now,
                                onClick = {},
                            )
                        }
                    } else {
                        null
                    },
                    eatDecisionContent = decisionContent,
                ),
                onOpenMerchants = {},
                onCreateMerchant = {},
                onOpenMerchantDetail = {},
                onLaunchPreferred = {},
                onEditMerchant = {},
                onOpenBackup = {},
                onOpenByokSettings = {},
                onOpenNotifySettings = {},
                bookableActivities = bookable,
                pendingPickupEntries = pending,
                homeMerchantNames = mapOf("m-a" to "一号食堂", "m-b" to "二号面包房"),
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
    fun groupOnlyKeepsOnlineMerchantsEvenWhenHomeSectionsAreHidden() {
        val online = profile("shop", "线上面包店")
        mountHome(
            merchants = listOf(online.copy(merchant = online.merchant.copy(supplyMode = SupplyMode.ONLINE_BAKERY))),
            mealPlanningPreferences = MealPlanningPreferences(
                enabledScenes = setOf(MealPlanningScene.GROUP_BUYS),
                homeSections = emptySet(),
            ),
        )
        composeRule.onNodeWithTag("meal_target_selector").assertDoesNotExist()
        composeRule.onNodeWithText("开团").performClick()
        composeRule.onNodeWithTag("group_subtab_PANTRY").assertDoesNotExist()
        composeRule.onNodeWithText("线上面包店").assertIsDisplayed()
    }

    @Test
    fun disablingAllScenesKeepsPickupAndSettingsButRemovesFeatureEntrances() {
        mountHome(
            merchants = emptyList(),
            pending = listOf(pendingEntry("m-a", "一号食堂")),
            mealPlanningPreferences = MealPlanningPreferences(enabledScenes = emptySet()),
        )
        composeRule.onNodeWithTag("home_today_todos").assertIsDisplayed()
        composeRule.onNodeWithTag("tab_GROUP_BUYS").assertDoesNotExist()
        composeRule.onNodeWithTag("topbar_meal_ledger").assertDoesNotExist()
        composeRule.onNodeWithTag("tab_PROFILE").performClick()
        composeRule.onNodeWithTag("profile_meal_planning").assertIsDisplayed()
        composeRule.onNodeWithTag("profile_notify").assertDoesNotExist()
        composeRule.onNodeWithTag("profile_meal_ledger").assertDoesNotExist()
    }

    @Test
    fun actionHome_placesBookableAboveTodoAboveEatDecision() {
        mountHome(
            merchants = listOf(profile("m-a", "一号食堂"), profile("m-b", "二号面包房")),
            bookable = listOf(bookableActivity("act-1", "m-a")),
            pending = listOf(pendingEntry("m-a", "一号食堂")),
        )

        composeRule.onNodeWithTag("home_bookable_meals").assertIsDisplayed()
        composeRule.onNodeWithTag("home_today_todos").assertIsDisplayed()
        composeRule.onNodeWithTag("eat_recommendation_card").assertIsDisplayed()
        assertRenderedAbove("home_bookable_meals", "home_today_todos")
        assertRenderedAbove("home_today_todos", "eat_recommendation_card")
    }

    @Test
    fun homeDisplayPreferencesHideSelectedSectionsAndKeepOperationalTodos() {
        mountHome(
            merchants = listOf(profile("m-a", "一号食堂")),
            bookable = listOf(bookableActivity("act-1", "m-a")),
            pending = listOf(pendingEntry("m-a", "一号食堂")),
            mealPlanningPreferences = MealPlanningPreferences(homeSections = emptySet()),
        )

        composeRule.onNodeWithTag("home_bookable_meals").assertDoesNotExist()
        composeRule.onNodeWithTag("eat_recommendation_card").assertDoesNotExist()
        composeRule.onNodeWithTag("home_today_todos").assertIsDisplayed()
    }

    @Test
    fun actionHome_hidesTodoZoneWhenNoPendingAndNoPantry() {
        mountHome(
            merchants = listOf(profile("m-a", "一号食堂")),
            bookable = listOf(bookableActivity("act-1", "m-a")),
            pending = emptyList(),
        )

        composeRule.onNodeWithTag("home_today_todos").assertDoesNotExist()
    }

    @Test
    fun actionHome_foldsBookableSectionIntoSingleLineWhenNoGroup() {
        mountHome(
            merchants = listOf(profile("m-a", "一号食堂")),
            bookable = emptyList(),
            pending = emptyList(),
        )

        composeRule.onNodeWithTag("home_bookable_meals_empty").assertIsDisplayed()
        composeRule.onNodeWithTag("home_bookable_meals").assertDoesNotExist()
    }

    @Test
    fun whatToEat_keepsUrgentCutoffBannerAboveFlipCardOnlyWhenItExists() {
        mountHome(merchants = listOf(profile("m-a", "一号食堂")), withUrgentCutoff = true)

        composeRule.onNodeWithTag("urgent_banner").assertExists()
        assertRenderedAbove("urgent_banner", "eat_recommendation_card")
    }

    @Test
    fun whatToEat_emptyMerchantPoolShowsGuide() {
        mountHome(merchants = emptyList(), withUrgentCutoff = false)

        composeRule.onNodeWithTag("eat_recommendation_card").assertDoesNotExist()
        composeRule.onNodeWithTag("eat_empty_guide").assertIsDisplayed()
    }

    @Test
    fun homeCard_zeroChannelShowsSupplementButton_channelShowsDirectLaunch() {
        mountHome(
            merchants = listOf(profile("m-zero", "无入口店"), profileWithChannel("m-ch", "有入口店")),
            decisionContent = null,
        )

        composeRule.onNodeWithTag("add_channel_button").assertExists()
        composeRule.onNodeWithTag("launch_preferred_button").assertExists()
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
