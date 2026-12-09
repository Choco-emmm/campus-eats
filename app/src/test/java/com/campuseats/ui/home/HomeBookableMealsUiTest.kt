package com.campuseats.ui.home

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.campuseats.storage.BookingState
import com.campuseats.storage.CampusMealSlot
import com.campuseats.storage.GroupBuyActivity
import com.campuseats.storage.GroupBuyActivityMode
import com.campuseats.storage.GroupBuyDisposition
import com.campuseats.storage.GroupBuyOrder
import com.campuseats.storage.GroupBuyOrderItem
import com.campuseats.storage.HomeGroupSummary
import com.campuseats.storage.Merchant
import com.campuseats.storage.MerchantProfile
import com.campuseats.storage.MerchantStance
import com.campuseats.storage.SupplyMode
import com.google.common.truth.Truth.assertThat
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate
import java.time.ZoneId

/**
 * 首页「现在可订」区块与「待取餐」独立提示的 Compose 接缝：日期 / 餐段标签、
 * 缺截单文案、查看全部入口、待取餐在活动已关闭后仍可达。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w411dp-h1900dp")
class HomeBookableMealsUiTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val zone = ZoneId.of("Asia/Shanghai")
    private val now = 1_760_000_000_000L
    private val today = LocalDate.of(2025, 10, 9)
    private val todayEpochDay = today.toEpochDay()

    private fun profile(id: String, name: String): MerchantProfile = MerchantProfile(
        merchant = Merchant(
            id = id,
            name = name,
            aliases = emptyList(),
            supplyMode = SupplyMode.CAMPUS_GROUP_MEAL,
            stance = MerchantStance.TO_EXPLORE,
            noteUrl = null,
            isArchived = false,
            deletedAtEpochMillis = null,
            createdAtEpochMillis = now,
            updatedAtEpochMillis = now,
        ),
        channels = emptyList(),
        groups = emptyList(),
    )

    private fun activity(
        id: String,
        merchantId: String,
        mealDate: LocalDate?,
        mealSlot: CampusMealSlot?,
        bookingState: BookingState = BookingState.ACCEPTING,
        mode: GroupBuyActivityMode = GroupBuyActivityMode.CAMPUS_GROUP_MEAL,
        isClosed: Boolean = false,
        openAt: Long? = null,
        cutoffAt: Long? = null,
        pickupAt: Long? = null,
    ) = GroupBuyActivity(
        id = id,
        merchantId = merchantId,
        activityMode = mode,
        channelEntryId = null,
        openAtEpochMillis = openAt,
        cutoffAtEpochMillis = cutoffAt,
        cutoffIsEstimated = false,
        pickupAtEpochMillis = pickupAt,
        summary = "",
        isClosed = isClosed,
        disposition = GroupBuyDisposition.PENDING,
        manuallyEdited = true,
        mealDateEpochDay = mealDate?.toEpochDay(),
        mealSlot = mealSlot,
        bookingState = bookingState,
        createdAtEpochMillis = now,
        updatedAtEpochMillis = now,
    )

    private fun order(id: String, activityId: String) = GroupBuyOrder(
        id = id,
        activityId = activityId,
        items = listOf(GroupBuyOrderItem("双拼饭", 1, 1380)),
        totalPaidCents = null,
        totalManuallyOverridden = false,
        shipDateEpochDay = null,
        courier = null,
        origin = null,
        createdAtEpochMillis = now,
        updatedAtEpochMillis = now,
    )

    @Test
    fun bookable_twoSessionsTodayDinnerAndTomorrowLunchBothRender() {
        val dinner = activity(
            "dinner", "m-a", today, CampusMealSlot.DINNER,
            cutoffAt = now + 3_600_000L,
        )
        val tomorrowLunch = activity(
            "lunch", "m-b", today.plusDays(1), CampusMealSlot.LUNCH,
            cutoffAt = now + 86_400_000L,
        )

        composeRule.setContent {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                HomeBookableMealsSection(
                    activities = listOf(dinner, tomorrowLunch),
                    merchantNames = mapOf("m-a" to "一号食堂", "m-b" to "二楼小馆"),
                    todayEpochDay = todayEpochDay,
                    zoneId = zone,
                    onOpenActivity = {},
                    onOpenAll = {},
                )
            }
        }

        composeRule.onNodeWithTag("home_bookable_meal_dinner").assertIsDisplayed()
        composeRule.onNodeWithText("今天").assertIsDisplayed()
        composeRule.onNodeWithText("晚餐").assertIsDisplayed()
        composeRule.onNodeWithTag("home_bookable_meal_lunch").assertIsDisplayed()
        composeRule.onNodeWithText("明天").assertIsDisplayed()
        composeRule.onNodeWithText("午餐").assertIsDisplayed()
        composeRule.onNodeWithText("一号食堂").assertIsDisplayed()
        composeRule.onNodeWithText("二楼小馆").assertIsDisplayed()
    }

    @Test
    fun bookable_unknownBookingStateShowsPendingCutoffCopy() {
        val unknown = activity(
            "unknown", "m-a", today, CampusMealSlot.DINNER,
            bookingState = BookingState.UNKNOWN,
            cutoffAt = null,
            pickupAt = now + 3_600_000L,
        )

        composeRule.setContent {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                HomeBookableMealsSection(
                    activities = listOf(unknown),
                    merchantNames = mapOf("m-a" to "一号食堂"),
                    todayEpochDay = todayEpochDay,
                    zoneId = zone,
                    onOpenActivity = {},
                    onOpenAll = {},
                )
            }
        }

        composeRule.onNodeWithText("待补截单").assertIsDisplayed()
    }

    @Test
    fun bookable_moreThanPreviewLimitShowsViewAllEntry() {
        val activities = (0..2).map { index ->
            activity(
                "act-$index",
                "m-$index",
                today.plusDays(index.toLong()),
                CampusMealSlot.LUNCH,
                cutoffAt = now + 3_600_000L,
            )
        }
        var openedAll = false

        composeRule.setContent {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                HomeBookableMealsSection(
                    activities = activities,
                    merchantNames = emptyMap(),
                    todayEpochDay = todayEpochDay,
                    zoneId = zone,
                    onOpenActivity = {},
                    onOpenAll = { openedAll = true },
                )
            }
        }

        composeRule.onNodeWithTag("home_bookable_view_all").assertIsDisplayed()
        composeRule.onNodeWithTag("home_bookable_view_all").performClick()
        assertThat(openedAll).isTrue()
    }

    @Test
    fun bookable_excludedActivitiesDoNotRenderInHomeScreen() {
        val bookable = activity(
            "kept", "m-a", today, CampusMealSlot.DINNER,
            cutoffAt = now + 3_600_000L,
        )
        val closed = activity(
            "closed", "m-b", today, CampusMealSlot.LUNCH,
            bookingState = BookingState.CLOSED,
        )
        val online = activity(
            "online", "m-c", today, CampusMealSlot.LUNCH,
            mode = GroupBuyActivityMode.ONLINE_GROUP_BUY,
        )
        val future = activity(
            "future", "m-d", today.plusDays(2), CampusMealSlot.LUNCH,
            openAt = now + 3_600_000L,
        )

        val visible = listOf(bookable, closed, online, future).filter {
            HomeGroupSummary.isHomeBookable(it, todayEpochDay, now)
        }

        composeRule.setContent {
            HomeScreen(
                merchants = listOf(profile("m-a", "一号食堂")),
                slots = HomeScreenSlots(),
                todayEpochDay = todayEpochDay.toInt(),
                bookableActivities = visible,
                homeMerchantNames = mapOf("m-a" to "一号食堂"),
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

        composeRule.onNodeWithTag("home_bookable_meal_kept").assertIsDisplayed()
        composeRule.onNodeWithTag("home_bookable_meal_closed").assertIsNotDisplayed()
        composeRule.onNodeWithTag("home_bookable_meal_online").assertIsNotDisplayed()
        composeRule.onNodeWithTag("home_bookable_meal_future").assertIsNotDisplayed()
    }

    @Test
    fun pendingPickup_rendersJoinedOrderAndOpensActivityAfterClose() {
        val joined = activity(
            "closed-joined", "m-a", today, CampusMealSlot.DINNER,
            bookingState = BookingState.CLOSED,
            isClosed = true,
        ).copy(disposition = GroupBuyDisposition.JOINED)
        val pick = order("o-1", joined.id)
        var openedActivityId: String? = null

        composeRule.setContent {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                HomePendingPickupSection(
                    entries = listOf(
                        PendingPickupEntry(joined, pick, "一号食堂"),
                    ),
                    todayEpochDay = todayEpochDay,
                    zoneId = zone,
                    onOpenActivity = { openedActivityId = it.id },
                )
            }
        }

        composeRule.onNodeWithTag("home_pending_pickup").assertIsDisplayed()
        composeRule.onNodeWithTag("home_pending_pickup_o-1").assertIsDisplayed()
        composeRule.onNodeWithText("一号食堂").assertIsDisplayed()
        composeRule.onNodeWithTag("home_pending_pickup_o-1").performClick()
        assertThat(openedActivityId).isEqualTo("closed-joined")
    }

    @Test
    fun pendingPickup_emptySectionDoesNotRender() {
        composeRule.setContent {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                HomePendingPickupSection(
                    entries = emptyList(),
                    todayEpochDay = todayEpochDay,
                    zoneId = zone,
                    onOpenActivity = {},
                )
            }
        }

        composeRule.onNodeWithTag("home_pending_pickup").assertIsNotDisplayed()
    }
}
