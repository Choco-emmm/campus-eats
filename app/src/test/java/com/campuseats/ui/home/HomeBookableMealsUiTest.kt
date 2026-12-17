package com.campuseats.ui.home

import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performClick
import com.campuseats.storage.BookingState
import com.campuseats.storage.CampusMealSlot
import com.campuseats.storage.GroupBuyActivity
import com.campuseats.storage.GroupBuyActivityMode
import com.campuseats.storage.GroupBuyDisposition
import com.campuseats.storage.GroupBuyOrder
import com.campuseats.storage.GroupBuyOrderItem
import com.campuseats.storage.HomeGroupSummary
import com.campuseats.storage.MealSlot
import com.campuseats.storage.PendingPickupEntry
import com.campuseats.storage.PickupPoint
import com.campuseats.testutil.FakeClock
import com.google.common.truth.Truth.assertThat
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate
import java.time.ZoneId

/**
 * 首页「现在可订」区块与「待取餐」独立提示的 Compose 接缝（ticket 171）：
 * - 多场可订按用餐日 + 午 / 晚餐分别成行，不合并；
 * - 日期 / 餐段 / 截单文案取自活动最终持久化字段；
 * - 待取餐提示与可订状态正交，活动停接 / 截单后仍可达；
 * - 时间断言走可控 [FakeClock] 与固定时区 Asia/Shanghai。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w411dp-h1900dp")
class HomeBookableMealsUiTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val clock = FakeClock(1_760_000_000_000L) // 2025-10-09 14:13 CST
    private val zone: ZoneId = clock.zoneId()
    private val now: Long = clock.nowEpochMillis()
    private val today: LocalDate = clock.today()
    private val todayEpochDay: Long = today.toEpochDay()

    private fun millis(date: LocalDate, hour: Int, minute: Int): Long =
        date.atTime(hour, minute).atZone(zone).toInstant().toEpochMilli()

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
        disposition: GroupBuyDisposition = GroupBuyDisposition.PENDING,
        summary: String = "",
    ) = GroupBuyActivity(
        id = id,
        merchantId = merchantId,
        activityMode = mode,
        channelEntryId = null,
        openAtEpochMillis = openAt,
        cutoffAtEpochMillis = cutoffAt,
        cutoffIsEstimated = false,
        pickupAtEpochMillis = pickupAt,
        summary = summary,
        isClosed = isClosed,
        disposition = disposition,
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

    private fun mountBookable(activities: List<GroupBuyActivity>, names: Map<String, String>) {
        composeRule.setContent {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                HomeBookableMealsSection(
                    activities = activities,
                    merchantNames = names,
                    todayEpochDay = todayEpochDay,
                    zoneId = zone,
                    onOpenActivity = {},
                    onOpenAll = {},
                )
            }
        }
    }

    private fun mountHome(
        bookable: List<GroupBuyActivity>,
        pending: List<PendingPickupEntry>,
        names: Map<String, String>,
        onOpenActivity: (GroupBuyActivity) -> Unit = {},
        onCompleteCampusActivity: (String) -> Unit = {},
        slots: HomeScreenSlots = HomeScreenSlots(),
        targetDate: LocalDate = today,
        targetSlot: MealSlot = MealSlot.DINNER,
    ) {
        composeRule.setContent {
            HomeScreen(
                merchants = emptyList(),
                slots = slots,
                todayEpochDay = todayEpochDay.toInt(),
                mealTargetEpochDay = targetDate.toEpochDay(),
                mealTargetSlot = targetSlot,
                zoneId = zone,
                bookableActivities = bookable,
                pendingPickupEntries = pending,
                homeMerchantNames = names,
                onOpenGroupActivity = onOpenActivity,
                onCompleteCampusActivity = onCompleteCampusActivity,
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

    // ---- AC1：多场可订按用餐日 + 午 / 晚餐分别成行，不合并 ----

    @Test
    fun bookable_twoSessionsTodayDinnerAndTomorrowLunchBothRender() {
        val dinner = activity(
            "dinner", "m-a", today, CampusMealSlot.DINNER,
            cutoffAt = millis(today, 19, 0),
        )
        val tomorrowLunch = activity(
            "lunch", "m-b", today.plusDays(1), CampusMealSlot.LUNCH,
            cutoffAt = millis(today.plusDays(1), 11, 30),
        )

        mountBookable(listOf(dinner, tomorrowLunch), mapOf("m-a" to "一号食堂", "m-b" to "二楼小馆"))

        composeRule.onNodeWithTag("home_bookable_meal_dinner").assertIsDisplayed()
        composeRule.onNodeWithText("今天").assertIsDisplayed()
        composeRule.onNodeWithText("晚餐").assertIsDisplayed()
        composeRule.onNodeWithText("一号食堂").assertIsDisplayed()
        composeRule.onNodeWithTag("home_bookable_meal_lunch").assertIsDisplayed()
        composeRule.onNodeWithText("明天").assertIsDisplayed()
        composeRule.onNodeWithText("午餐").assertIsDisplayed()
        composeRule.onNodeWithText("二楼小馆").assertIsDisplayed()
    }

    // ---- AC2：日期 / 餐段标签取自活动最终持久化字段，不回解析摘要文本 ----

    @Test
    fun bookable_labelsFollowPersistedFieldsNotSummaryText() {
        // 摘要文本写的是「明天午餐」，但持久化最终字段是今天晚餐；卡片标签必须取自字段。
        val mismatch = activity(
            "mismatch", "m-a", today, CampusMealSlot.DINNER,
            cutoffAt = millis(today, 19, 0),
            summary = "明天午餐特价团",
        )

        mountBookable(listOf(mismatch), mapOf("m-a" to "一号食堂"))

        composeRule.onNodeWithTag("home_bookable_meal_mismatch").assertIsDisplayed()
        composeRule.onNodeWithText("今天").assertIsDisplayed()
        composeRule.onNodeWithText("晚餐").assertIsDisplayed()
        composeRule.onNodeWithText("明天").assertIsNotDisplayed()
        composeRule.onNodeWithText("午餐").assertIsNotDisplayed()
    }

    @Test
    fun homeBookable_filtersRowsBySelectedDateAndMeal() {
        val dinner = activity(
            "dinner", "m-a", today, CampusMealSlot.DINNER,
            cutoffAt = millis(today, 19, 0),
            summary = "今日晚餐团",
        )
        val tomorrowLunch = activity(
            "lunch", "m-b", today.plusDays(1), CampusMealSlot.LUNCH,
            cutoffAt = millis(today.plusDays(1), 11, 30),
            summary = "明日午餐团",
        )

        mountHome(
            bookable = listOf(dinner, tomorrowLunch),
            pending = emptyList(),
            names = mapOf("m-a" to "一号食堂", "m-b" to "二楼小馆"),
        )

        composeRule.onNodeWithTag("home_bookable_meals").assertIsDisplayed()
        // 两场各自成行：行节点分别可定位，没有合并成一条摘要。
        composeRule.onNodeWithTag("home_bookable_meal_dinner").assertIsDisplayed()
        composeRule.onNodeWithTag("home_bookable_meal_lunch").assertDoesNotExist()
        composeRule.onNodeWithTag("meal_target_date_0").assertIsDisplayed()
        composeRule.onNodeWithTag("meal_target_slot_dinner").assertIsDisplayed()
        composeRule.onNodeWithText("一号食堂").assertIsDisplayed()
        composeRule.onNodeWithText("二楼小馆").assertIsNotDisplayed()
        composeRule.onNodeWithTag("home_pending_pickup").assertIsNotDisplayed()
    }

    @Test
    fun emptyOverviewNamesTheSelectedMealTarget() {
        mountHome(
            bookable = emptyList(),
            pending = emptyList(),
            names = emptyMap(),
            targetDate = today.plusDays(1),
            targetSlot = MealSlot.LUNCH,
        )

        composeRule.onNodeWithText("${today.plusDays(1).monthValue}月${today.plusDays(1).dayOfMonth}日 午餐 暂无可跟的团")
            .assertIsDisplayed()
    }
    @Test
    fun homeBookable_usesSharedTomorrowLunchTarget() {
        val todayDinner = activity("dinner", "m-a", today, CampusMealSlot.DINNER, cutoffAt = now + 3_600_000L)
        val tomorrowLunch = activity("lunch", "m-b", today.plusDays(1), CampusMealSlot.LUNCH, cutoffAt = now + 3_600_000L)
        mountHome(
            bookable = listOf(todayDinner, tomorrowLunch),
            pending = emptyList(),
            names = mapOf("m-a" to "一号食堂", "m-b" to "二楼小馆"),
            slots = HomeScreenSlots(
                eatDecisionContent = { _, epochDay, slot ->
                    Text("翻牌目标 $epochDay ${slot.name}", Modifier.testTag("flip_target"))
                },
            ),
            targetDate = today.plusDays(1),
            targetSlot = MealSlot.LUNCH,
        )

        composeRule.onNodeWithText("翻牌目标 ${today.plusDays(1).toEpochDay()} LUNCH").assertIsDisplayed()
        composeRule.onNodeWithText("${today.plusDays(1).monthValue}月${today.plusDays(1).dayOfMonth}日 午餐 可订团餐").assertIsDisplayed()
        composeRule.onNodeWithTag("home_bookable_meal_lunch").assertIsDisplayed()
        composeRule.onNodeWithTag("home_bookable_meal_dinner").assertDoesNotExist()
        composeRule.onNodeWithText("二楼小馆").assertIsDisplayed()
        composeRule.onNodeWithText("一号食堂").assertIsNotDisplayed()
    }

    @Test
    fun bookable_unknownBookingStateShowsPendingCutoffCopy() {
        val unknown = activity(
            "unknown", "m-a", today, CampusMealSlot.DINNER,
            bookingState = BookingState.UNKNOWN,
            cutoffAt = null,
            pickupAt = now + 3_600_000L,
        )

        mountBookable(listOf(unknown), mapOf("m-a" to "一号食堂"))

        composeRule.onNodeWithText("待补截单").assertIsDisplayed()
    }

    @Test
    fun manageExpandedMealsOpensBookableCampusFilter() {
        val activities = (1..4).map {
            activity("a-$it", "m-$it", today, CampusMealSlot.LUNCH, cutoffAt = now + 3_600_000L)
        }
        mountHome(
            bookable = activities,
            pending = emptyList(),
            names = emptyMap(),
            targetSlot = MealSlot.LUNCH,
            slots = HomeScreenSlots(groupActivityContent = { _, segment, mode ->
                androidx.compose.material3.Text("${segment.name} / ${mode?.name}")
            }),
        )
        composeRule.onNodeWithTag("home_bookable_view_all").performScrollTo().performClick()
        composeRule.onNodeWithText("去开团页管理 >").performScrollTo().performClick()
        composeRule.onNodeWithText("BOOKABLE / CAMPUS_GROUP_MEAL").assertExists()
    }

    @Test
    fun bookable_moreThanPreviewLimitShowsViewAllEntry() {
        val activities = (0..3).map { index ->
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
        assertThat(openedAll).isFalse()
        composeRule.onNodeWithTag("home_bookable_meal_act-3").assertExists()
        composeRule.onNodeWithText("收起").performClick()
        composeRule.onNodeWithTag("home_bookable_meal_act-3").assertDoesNotExist()
        composeRule.onNodeWithText("展开全部（共 4 场）").performClick()
        composeRule.onNodeWithText("去开团页管理 >").performScrollTo().performClick()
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
            HomeGroupSummary.isHomeBookable(it, now, zone)
        }

        mountHome(
            bookable = visible,
            pending = emptyList(),
            names = mapOf("m-a" to "一号食堂"),
        )

        composeRule.onNodeWithTag("home_bookable_meal_kept").assertIsDisplayed()
        composeRule.onNodeWithTag("home_bookable_meal_closed").assertIsNotDisplayed()
        composeRule.onNodeWithTag("home_bookable_meal_online").assertIsNotDisplayed()
        composeRule.onNodeWithTag("home_bookable_meal_future").assertIsNotDisplayed()
    }

    @Test
    fun watchedSessionEntersUrgentWindowAndLeavesOnReturnFromBackground() {
        val cutoff = millis(today, 10, 30)
        clock.setMillis(millis(today, 9, 59))
        val activities = listOf(activity("watched", "shop", today, CampusMealSlot.LUNCH,
            cutoffAt = cutoff, disposition = GroupBuyDisposition.WATCHING))
        val owner = object : androidx.lifecycle.LifecycleOwner {
            override val lifecycle = androidx.lifecycle.LifecycleRegistry(this)
        }
        composeRule.runOnIdle { owner.lifecycle.currentState = androidx.lifecycle.Lifecycle.State.RESUMED }
        composeRule.setContent {
            androidx.compose.runtime.CompositionLocalProvider(androidx.lifecycle.compose.LocalLifecycleOwner provides owner) {
                val time = rememberActivityStageTime(activities, clock)
                Text(when {
                    time >= cutoff -> "历史"
                    time >= cutoff - 30 * 60_000L -> "紧急"
                    else -> "可订"
                })
            }
        }
        composeRule.onNodeWithText("可订").assertExists()
        clock.advanceByMillis(60_000)
        composeRule.mainClock.advanceTimeBy(60_100)
        composeRule.onNodeWithText("紧急").assertExists()
        composeRule.runOnIdle { owner.lifecycle.currentState = androidx.lifecycle.Lifecycle.State.CREATED }
        clock.setMillis(millis(today, 11, 6))
        composeRule.runOnIdle { owner.lifecycle.currentState = androidx.lifecycle.Lifecycle.State.RESUMED }
        composeRule.onNodeWithText("历史").assertExists()
    }

    @Test
    fun bookable_rowExitsAtCutoffWithoutDatabaseChange() {
        val activities = listOf(activity("live", "shop", today, CampusMealSlot.DINNER, cutoffAt = now + 1000))
        composeRule.setContent {
            val stageTime = rememberActivityStageTime(activities, clock)
            HomeBookableMealsSection(
                activities.filter { HomeGroupSummary.isHomeBookable(it, stageTime, zone) },
                mapOf("shop" to "小店"), todayEpochDay, zone, {}, {},
            )
        }
        composeRule.onNodeWithTag("home_bookable_meal_live").assertExists()
        clock.advanceByMillis(1000)
        composeRule.mainClock.advanceTimeBy(1100)
        composeRule.onNodeWithTag("home_bookable_meal_live").assertDoesNotExist()
    }

    @Test
    fun bookable_crossMidnightDisplaysCutoffDateAsTodayLunch() {
        val yesterday = today.minusDays(1)
        val crossMidnight = activity(
            id = "cross",
            merchantId = "m-a",
            mealDate = yesterday,
            mealSlot = CampusMealSlot.LUNCH,
            openAt = millis(yesterday, 19, 0),
            cutoffAt = millis(today, 8, 0),
        )
        val checkAt = millis(today, 3, 8)
        assertThat(HomeGroupSummary.isHomeBookable(crossMidnight, checkAt, zone)).isTrue()

        mountBookable(listOf(crossMidnight), mapOf("m-a" to "一号食堂"))

        composeRule.onNodeWithTag("home_bookable_meal_cross").assertIsDisplayed()
        composeRule.onNodeWithText("今天").assertIsDisplayed()
        composeRule.onNodeWithText("午餐").assertIsDisplayed()
    }

    // ---- AC3：待取餐独立于可订摘要，截单 / 停接后仍可见 ----

    @Test
    fun pendingPickup_rendersJoinedOrderAndOpensActivityAfterClose() {
        val joined = activity(
            "closed-joined", "m-a", today, CampusMealSlot.DINNER,
            bookingState = BookingState.CLOSED,
            isClosed = true,
            disposition = GroupBuyDisposition.JOINED,
            cutoffAt = now - 3_600_000L,
        )
        val pick = order("o-1", joined.id)
        var openedActivityId: String? = null

        composeRule.setContent {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                HomePendingPickupSection(
                    entries = listOf(
                        PendingPickupEntry.LegacyOrderEntry(pick, joined, "一号食堂"),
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
    fun homePendingPickup_keepsJoinedOrderVisibleAfterCutoffAndClose() {
        val joined = activity(
            "joined-closed", "m-a", today, CampusMealSlot.DINNER,
            bookingState = BookingState.CLOSED,
            isClosed = true,
            disposition = GroupBuyDisposition.JOINED,
            cutoffAt = now - 3_600_000L,
        )
        val pick = order("o-1", joined.id)
        var openedActivityId: String? = null

        mountHome(
            bookable = emptyList(),
            pending = listOf(PendingPickupEntry.LegacyOrderEntry(pick, joined, "一号食堂")),
            names = mapOf("m-a" to "一号食堂"),
            onOpenActivity = { openedActivityId = it.id },
        )

        // 待取餐区块独立存在：截单 / 停接后仍可见，且不混进「现在可订」摘要。
        composeRule.onNodeWithTag("home_pending_pickup").assertIsDisplayed()
        composeRule.onNodeWithTag("home_pending_pickup_o-1").assertIsDisplayed()
        composeRule.onNodeWithText("一号食堂").assertIsDisplayed()
        composeRule.onNodeWithText("双拼饭×1", substring = true).assertIsDisplayed()
        composeRule.onNodeWithText("¥13.80", substring = true).assertIsDisplayed()
        composeRule.onNodeWithTag("home_bookable_meals").assertIsNotDisplayed()
        composeRule.onNodeWithTag("home_pending_pickup_o-1").performClick()
        assertThat(openedActivityId).isEqualTo("joined-closed")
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

    @Test
    fun pendingPickup_campusEntryRendersWithoutOrderAndCompletesOnButtonClick() {
        val joinedCampus = activity(
            "campus-joined", "m-a", today, CampusMealSlot.DINNER,
            bookingState = BookingState.ACCEPTING,
            isClosed = false,
            disposition = GroupBuyDisposition.JOINED,
            pickupAt = millis(today, 18, 0),
        ).copy(actualPickupPointId = "pp-1", pickupNote = "少葱加香菜")
        val point = PickupPoint("pp-1", "三饭", emptyList(), 0, now, now)
        val completedIds = mutableListOf<String>()

        mountHome(
            bookable = emptyList(),
            pending = listOf(
                PendingPickupEntry.CampusActivityEntry(
                    activity = joinedCampus,
                    merchantName = "一号食堂",
                    actualPickupPoint = point,
                ),
            ),
            names = mapOf("m-a" to "一号食堂"),
            onCompleteCampusActivity = { completedIds += it },
        )

        composeRule.onNodeWithTag("home_pending_pickup").assertIsDisplayed()
        composeRule.onNodeWithTag("home_pending_pickup_campus-joined").assertIsDisplayed()
        composeRule.onNodeWithText("一号食堂").assertIsDisplayed()
        composeRule.onNodeWithText("取餐点：三饭").assertIsDisplayed()
        composeRule.onNodeWithText("取餐速记：少葱加香菜").assertIsDisplayed()
        composeRule.onAllNodesWithText("发货", substring = true).assertCountEquals(0)
        composeRule.onAllNodesWithText("快递", substring = true).assertCountEquals(0)

        composeRule.onNodeWithTag("home_pending_complete_campus-joined").performClick()
        assertThat(completedIds).containsExactly("campus-joined")
    }
}
