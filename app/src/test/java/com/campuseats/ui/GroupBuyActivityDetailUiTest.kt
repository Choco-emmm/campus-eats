package com.campuseats.ui

import android.content.Context
import android.graphics.Bitmap
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.datastore.core.DataStoreFactory
import androidx.datastore.core.okio.OkioStorage
import androidx.datastore.preferences.core.PreferencesSerializer
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.campuseats.core.AppContainer
import com.campuseats.parser.ParseMode
import com.campuseats.parser.TriggerMode
import com.campuseats.parser.WatchSourceType
import com.campuseats.storage.ActivityListAssembler
import com.campuseats.storage.ActivityStage
import com.campuseats.storage.ActivityStageRules
import com.campuseats.storage.BookingState
import com.campuseats.storage.CampusMealSlot
import com.campuseats.storage.CourierType
import com.campuseats.storage.GroupBuyActivity
import com.campuseats.storage.GroupBuyActivityDraft
import com.campuseats.storage.GroupBuyActivityMode
import com.campuseats.storage.GroupBuyDisposition
import com.campuseats.storage.GroupBuyOrder
import com.campuseats.storage.HostedRerunMarker
import com.campuseats.storage.GroupBuyOrderDraft
import com.campuseats.storage.GroupBuyOrderItem
import com.campuseats.storage.HomeGroupSummary
import com.campuseats.storage.MealSlot
import com.campuseats.storage.Merchant
import com.campuseats.storage.MerchantDraft
import com.campuseats.storage.MerchantProfile
import com.campuseats.storage.MerchantStance
import com.campuseats.storage.PickupPoint
import com.campuseats.storage.PickupPointDraft
import com.campuseats.storage.SupplyMode
import com.campuseats.storage.UserPreferencesRepository
import com.campuseats.storage.db.CampusEatsDatabase
import com.campuseats.testutil.FakeClock
import com.campuseats.testutil.FakeExternalLaunchPort
import com.campuseats.testutil.FakeL2ParserClient
import com.campuseats.testutil.UiResourceLifecycleRule
import com.campuseats.testutil.uiTestRuleChain
import com.campuseats.testutil.waitForTag
import com.campuseats.testutil.waitForText
import com.campuseats.ui.groupbuy.GroupBuysAndLeadsSection
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.runBlocking
import okio.FileSystem
import okio.Path.Companion.toOkioPath
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.io.FileOutputStream
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class GroupBuyActivityDetailUiTest {

    private val composeRule = createComposeRule()
    private val resourceRule = UiResourceLifecycleRule()
    private val tempFolder = TemporaryFolder()

    @get:Rule
    val ruleChain = uiTestRuleChain(resourceRule, composeRule, tempFolder)

    private lateinit var database: CampusEatsDatabase
    private lateinit var clock: FakeClock
    private lateinit var prefsScope: CoroutineScope
    private lateinit var container: AppContainer
    private val zone: ZoneId = ZoneId.of("Asia/Shanghai")
    private val now = 1_760_000_000_000L

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        database = Room.inMemoryDatabaseBuilder(context, CampusEatsDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        clock = FakeClock(now, zone)
        prefsScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val prefsDir = tempFolder.newFolder("detail_prefs")
        val dataStore = DataStoreFactory.create(
            storage = OkioStorage(
                fileSystem = FileSystem.SYSTEM,
                serializer = PreferencesSerializer,
                producePath = { File(prefsDir, "prefs.preferences_pb").toOkioPath() },
            ),
            scope = prefsScope,
        )
        container = AppContainer(
            clock = clock,
            database = database,
            preferencesRepository = UserPreferencesRepository(dataStore, clock),
            externalLaunchPort = FakeExternalLaunchPort(),
        )
        resourceRule.database = database
        resourceRule.prefsScope = prefsScope
    }

    private fun createCampusMerchant(name: String = "三饭打抛饭"): String = runBlocking {
        container.merchantRepository.createMerchant(
            MerchantDraft(
                name = name,
                supplyMode = SupplyMode.CAMPUS_GROUP_MEAL,
                channels = emptyList(),
            ),
        ).merchant.id
    }

    private fun createOnlineMerchant(name: String = "线上贝果店"): String = runBlocking {
        container.merchantRepository.createMerchant(
            MerchantDraft(
                name = name,
                supplyMode = SupplyMode.ONLINE_BAKERY,
                channels = emptyList(),
            ),
        ).merchant.id
    }

    @Test
    fun allNavigationEntriesOpenDetailScreen_andDetailEditNavigatesToEditor() {
        val merchantId = createCampusMerchant()
        val activity = runBlocking {
            container.groupBuyRepository.upsert(
                GroupBuyActivityDraft(
                    merchantId = merchantId,
                    activityMode = GroupBuyActivityMode.CAMPUS_GROUP_MEAL,
                    summary = "今日晚餐打抛饭",
                    openAtEpochMillis = now - 3_600_000L,
                    cutoffAtEpochMillis = now + 3_600_000L,
                    pickupAtEpochMillis = now + 7_200_000L,
                    mealDateEpochDay = clock.today().toEpochDay(),
                    mealSlot = CampusMealSlot.DINNER,
                    bookingState = BookingState.ACCEPTING,
                ),
            )
        }

        composeRule.setContent { CampusEatsApp(container = container) }

        // 1. 首页选中活动的餐段后，「现在可订」进入详情页而非直接编辑页
        composeRule.onNodeWithTag("meal_target_slot_dinner").performScrollTo().performClick()
        composeRule.onNodeWithTag("home_today_action_list").performScrollToNode(hasTestTag("home_bookable_meal_${activity.id}"))
        composeRule.onNodeWithTag("home_bookable_meal_${activity.id}").performClick()
        composeRule.waitForText("开团活动详情").assertIsDisplayed()
        composeRule.onNodeWithText("编辑开团活动").assertDoesNotExist()
        composeRule.onNodeWithTag("activity_detail_edit").performClick()
        composeRule.waitForText("编辑开团活动").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("返回").performClick()
        composeRule.onNodeWithTag("activity_detail_back").performClick()

        // 2. 商家详情「正在开的团」点击进入详情页
        composeRule.onNodeWithTag("tab_MERCHANTS").performClick()
        composeRule.waitForIdle()
        composeRule.waitForTag("merchant_card_$merchantId").performScrollTo().performClick()
        composeRule.onNodeWithTag("merchant_active_activity_0").performScrollTo().performClick()
        composeRule.waitForText("开团活动详情").assertIsDisplayed()
        composeRule.onNodeWithTag("activity_detail_back").performClick()
        composeRule.onNodeWithContentDescription("返回").performClick()

        // 3. 开团列表卡片点击进入详情页
        composeRule.onNodeWithTag("tab_GROUP_BUYS").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("activity_card_0").performScrollTo().performClick()
        composeRule.waitForText("开团活动详情").assertIsDisplayed()
        composeRule.onNodeWithTag("activity_detail_back").performClick()
    }

    @Test
    fun homePendingPickupAndLaunchArgOpenDetailScreen() {
        val merchantId = createCampusMerchant()
        val joined = runBlocking {
            val act = container.groupBuyRepository.upsert(
                GroupBuyActivityDraft(
                    merchantId = merchantId,
                    activityMode = GroupBuyActivityMode.CAMPUS_GROUP_MEAL,
                    summary = "已跟团待取餐",
                    autoCaptured = true,
                    openAtEpochMillis = now - 3_600_000L,
                    cutoffAtEpochMillis = now + 3_600_000L,
                    pickupAtEpochMillis = now + 7_200_000L,
                    mealDateEpochDay = clock.today().toEpochDay(),
                    mealSlot = CampusMealSlot.DINNER,
                    bookingState = BookingState.ACCEPTING,
                ),
            )
            container.captureAuditLogRepository.record(
                null, null, "午餐群", "下单", "AutoPromoted", false, activityId = act.id, hitKeyword = "下单",
            )
            container.captureAuditLogRepository.record(
                null, null, "午餐群", "更新截单", "CutoffUpdated", false, activityId = act.id,
            )
            container.groupBuyRepository.joinCampusActivity(act.id, null, "窗口取餐")
        }

        composeRule.setContent {
            CampusEatsApp(container = container, openGroupActivityId = joined.id)
        }

        composeRule.waitForText("来源：午餐群 · 命中开团词「下单」")
        // 启动直达开团活动 ID 进入详情页而非编辑页
        composeRule.onNodeWithText("开团活动详情").assertIsDisplayed()
        composeRule.onNodeWithText("编辑开团活动").assertDoesNotExist()
        composeRule.onNodeWithTag("activity_detail_back").performClick()

        // 首页「待取餐」点击进入详情页
        composeRule.onNodeWithTag("home_today_action_list").performScrollToNode(hasTestTag("home_pending_pickup_${joined.id}"))
        composeRule.onNodeWithTag("home_pending_pickup_${joined.id}").performClick()
        composeRule.waitForText("开团活动详情").assertIsDisplayed()
    }

    @Test
    fun deletingFromEditorShowsMissingFallbackInDetailAndRecoversOnBack() {
        val merchantId = createCampusMerchant()
        val activity = runBlocking {
            container.groupBuyRepository.upsert(
                GroupBuyActivityDraft(
                    merchantId = merchantId,
                    summary = "将被删除的活动",
                    openAtEpochMillis = now - 3_600_000L,
                    cutoffAtEpochMillis = now + 3_600_000L,
                    bookingState = BookingState.ACCEPTING,
                ),
            )
        }

        composeRule.setContent {
            CampusEatsApp(container = container, openGroupActivityId = activity.id)
        }

        composeRule.onNodeWithText("开团活动详情").assertIsDisplayed()
        composeRule.onNodeWithTag("activity_detail_edit").performClick()
        composeRule.onNodeWithTag("delete_group_activity_button").performClick()
        composeRule.onNodeWithTag("delete_activity_confirm").performClick()
        composeRule.waitForTag("activity_detail_missing")

        composeRule.onNodeWithTag("activity_detail_missing").assertIsDisplayed()
        composeRule.onNodeWithText("该开团活动已删除或不存在").assertIsDisplayed()
        composeRule.onNodeWithTag("activity_detail_missing_back").performClick()
        composeRule.waitForIdle()
        composeRule.waitForTag("tab_TODAY").assertIsDisplayed()
    }

    @Test
    fun pendingVerificationQuickConfirm_exitsPendingWithoutLearning() {
        val merchantId = createCampusMerchant()
        val pending = runBlocking {
            container.groupBuyRepository.upsert(
                GroupBuyActivityDraft(
                    merchantId = merchantId,
                    summary = "AI 自动落库待核实",
                    autoCaptured = true,
                    pendingVerification = true,
                ),
            )
        }

        composeRule.setContent {
            CampusEatsApp(container = container, openGroupActivityId = pending.id)
        }

        composeRule.waitForTag("activity_detail_pending_bar")
        composeRule.onNodeWithTag("activity_detail_confirm_ok").performClick()
        composeRule.waitForText("已确认无误")

        composeRule.onNodeWithTag("activity_detail_pending_bar").assertDoesNotExist()
        composeRule.onNodeWithText("已确认无误").assertIsDisplayed()

        val updated = runBlocking { container.groupBuyRepository.getActivity(pending.id)!! }
        assertThat(updated.bookingState).isEqualTo(BookingState.ACCEPTING)
        assertThat(updated.manuallyEdited).isTrue()
        assertThat(updated.openAtEpochMillis).isNotNull()
        assertThat(ActivityStageRules.derive(updated, now, zone)).isNotEqualTo(ActivityStage.PENDING_VERIFICATION)

        val samples = runBlocking { container.merchantLearningSampleRepository.listUnconsumed(merchantId) }
        assertThat(samples).isEmpty()
    }

    @Test
    fun campusMealDetail_logMealPrefillsSlotAndClearsOnBack() {
        val merchantId = createCampusMerchant("广工打抛饭")
        val openAct = runBlocking {
            container.groupBuyRepository.upsert(
                GroupBuyActivityDraft(
                    merchantId = merchantId,
                    activityMode = GroupBuyActivityMode.CAMPUS_GROUP_MEAL,
                    summary = "周五泰式打抛饭加煎蛋",
                    openAtEpochMillis = now - 3_600_000L,
                    cutoffAtEpochMillis = now + 3_600_000L,
                    pickupAtEpochMillis = now + 7_200_000L,
                    mealDateEpochDay = clock.today().toEpochDay(),
                    mealSlot = CampusMealSlot.DINNER,
                    bookingState = BookingState.ACCEPTING,
                ),
            )
        }

        composeRule.setContent {
            CampusEatsApp(container = container, openGroupActivityId = openAct.id)
        }

        composeRule.waitForText("周五泰式打抛饭加煎蛋")
        // 校园团餐详情禁止物流/发货文案
        composeRule.onAllNodesWithText("发货", substring = true).assertCountEquals(0)
        composeRule.onAllNodesWithText("快递", substring = true).assertCountEquals(0)

        composeRule.onNodeWithTag("activity_detail_log_meal").performScrollTo().performClick()
        composeRule.waitForTag("meal_slot_DINNER").performScrollTo().assertIsSelected()
        composeRule.onNodeWithContentDescription("返回").performClick()
        composeRule.waitForText("开团活动详情")

        // 返回首页再进同一商家手动新记一餐，确认不携带过期 mealPrefill
        composeRule.onNodeWithTag("activity_detail_back").performClick()
        composeRule.waitForTag("tab_MERCHANTS").performClick()
        composeRule.waitForTag("merchant_card_$merchantId").performScrollTo().performClick()
        composeRule.onNodeWithTag("add_meal_record_button").performScrollTo().performClick()
        composeRule.waitForTag("meal_slot_DINNER").performScrollTo().assertIsNotSelected()
        composeRule.onNodeWithTag("meal_slot_${MealSlot.SNACK.name}").performScrollTo().assertIsSelected()
    }

    @Test
    fun campusMealDetail_addPantrySavesItemForMerchant() {
        val merchantId = createCampusMerchant("广工打抛饭")
        val openAct = runBlocking {
            container.groupBuyRepository.upsert(
                GroupBuyActivityDraft(
                    merchantId = merchantId,
                    activityMode = GroupBuyActivityMode.CAMPUS_GROUP_MEAL,
                    summary = "打抛饭",
                    openAtEpochMillis = now - 3_600_000L,
                    cutoffAtEpochMillis = now + 3_600_000L,
                    bookingState = BookingState.ACCEPTING,
                ),
            )
        }

        composeRule.setContent {
            CampusEatsApp(container = container, openGroupActivityId = openAct.id)
        }

        composeRule.waitForText("打抛饭")
        composeRule.onNodeWithTag("activity_detail_add_pantry").performScrollTo().performClick()
        composeRule.waitForTag("pantry_name_input").performTextInput("冷冻打抛酱")
        composeRule.onNodeWithTag("pantry_save_button").performClick()
        composeRule.waitForText("已入库「冷冻打抛酱」")
        val pantryItems = runBlocking { database.pantryItemDao().getAll() }
        assertThat(pantryItems.map { it.itemName }).contains("冷冻打抛酱")
        assertThat(pantryItems.single { it.itemName == "冷冻打抛酱" }.merchantId).isEqualTo(merchantId)
    }

    @Test
    fun campusMealDetail_closedActivityJoinEditPreservesClosedState() {
        val merchantId = createCampusMerchant("广工打抛饭")
        val p1 = runBlocking {
            container.pickupPointRepository.upsert(PickupPointDraft(name = "三饭")).id
        }
        val p2 = runBlocking {
            container.pickupPointRepository.upsert(PickupPointDraft(name = "四饭")).id
        }
        val openAct = runBlocking {
            container.groupBuyRepository.upsert(
                GroupBuyActivityDraft(
                    merchantId = merchantId,
                    activityMode = GroupBuyActivityMode.CAMPUS_GROUP_MEAL,
                    summary = "周五泰式打抛饭",
                    openAtEpochMillis = now - 3_600_000L,
                    cutoffAtEpochMillis = now + 3_600_000L,
                    pickupAtEpochMillis = now + 7_200_000L,
                    mealDateEpochDay = clock.today().toEpochDay(),
                    mealSlot = CampusMealSlot.DINNER,
                    pickupPointId = p1,
                    providedPickupPointIds = listOf(p1, p2),
                    bookingState = BookingState.ACCEPTING,
                ),
            )
        }

        composeRule.setContent {
            CampusEatsApp(container = container, openGroupActivityId = openAct.id)
        }

        composeRule.waitForText("提供取餐点：三饭、四饭")
        composeRule.onNodeWithTag("activity_detail_campus_join").performScrollTo().performClick()
        composeRule.onNodeWithTag("campus_join_point_$p1").performClick()
        composeRule.onNodeWithTag("campus_join_note").performTextInput("不要辣")
        composeRule.onNodeWithTag("campus_join_save").performClick()
        composeRule.waitForText("实选取餐点：三饭")
        composeRule.onNodeWithText("取餐速记：不要辣").performScrollTo().assertIsDisplayed()
        composeRule.mainClock.advanceTimeBy(5_000L)
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("activity_detail_complete").performScrollTo().performClick()
        composeRule.waitForText("已停接")
        composeRule.onNodeWithTag("activity_detail_complete").assertDoesNotExist()
        val closedBeforeEdit = runBlocking { container.groupBuyRepository.getActivity(openAct.id)!! }
        assertThat(closedBeforeEdit.isClosed).isTrue()

        // 修改已结束活动的取餐点与速记，不应复活进首页待取餐
        composeRule.mainClock.advanceTimeBy(5_000L)
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("activity_detail_campus_join").performScrollTo().performClick()
        composeRule.onNodeWithTag("campus_join_point_$p2").performClick()
        composeRule.onNodeWithTag("campus_join_note").performTextClearance()
        composeRule.onNodeWithTag("campus_join_note").performTextInput("加葱花")
        composeRule.onNodeWithTag("campus_join_save").performClick()
        composeRule.waitForText("实选取餐点：四饭")

        val closedAfterEdit = runBlocking { container.groupBuyRepository.getActivity(openAct.id)!! }
        assertThat(closedAfterEdit.isClosed).isTrue()
        assertThat(closedAfterEdit.actualPickupPointId).isEqualTo(p2)
        assertThat(closedAfterEdit.pickupNote).isEqualTo("加葱花")
        assertThat(HomeGroupSummary.isPendingCampusPickup(closedAfterEdit)).isFalse()

        composeRule.onNodeWithTag("activity_detail_back").performClick()
        composeRule.waitForTag("tab_TODAY")
        composeRule.onNodeWithTag("home_pending_pickup").assertDoesNotExist()
    }

    @Test
    fun onlineGroupBuyDetail_displaysOrdersAndOpensFullscreenPhotoPreview() {
        val merchantId = createOnlineMerchant("线上吐司社")
        val photoFile = tempFolder.newFile("order_screenshot.png")
        val bmp = Bitmap.createBitmap(32, 32, Bitmap.Config.ARGB_8888)
        FileOutputStream(photoFile).use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }

        val shipDay = LocalDate.of(2025, 10, 12).toEpochDay()
        val activity = runBlocking {
            container.groupBuyRepository.upsert(
                GroupBuyActivityDraft(
                    merchantId = merchantId,
                    activityMode = GroupBuyActivityMode.ONLINE_GROUP_BUY,
                    summary = "十月贝果开团",
                    openAtEpochMillis = now - 7_200_000L,
                    cutoffAtEpochMillis = now - 3_600_000L,
                    bookingState = BookingState.CLOSED,
                    disposition = GroupBuyDisposition.JOINED,
                ),
            )
        }
        runBlocking {
            container.groupBuyOrderRepository.upsert(
                GroupBuyOrderDraft(
                    activityId = activity.id,
                    items = listOf(GroupBuyOrderItem("全麦贝果", 2, 1200)),
                    shipDateEpochDay = shipDay,
                    courier = CourierType.SF_EXPRESS_COLD,
                    origin = "杭州",
                    orderImagePaths = listOf(photoFile.absolutePath),
                ),
            )
        }

        composeRule.setContent {
            CampusEatsApp(container = container, openGroupActivityId = activity.id)
        }

        composeRule.onNodeWithText("开团活动详情").assertIsDisplayed()
        composeRule.onNodeWithTag("detail_confirm_receipt").assertIsDisplayed()
        composeRule.onNodeWithTag("detail_order_card_0").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("全麦贝果 ×2").assertIsDisplayed()
        composeRule.onNodeWithText("实付 ¥24.00").assertIsDisplayed()

        // 点击订单截图缩略图打开全屏预览，关闭后不删图
        composeRule.onNodeWithTag("detail_order_0_photo_0").performScrollTo().performClick()
        composeRule.waitForTag("photo_preview_dialog").assertIsDisplayed()
        composeRule.onNodeWithText("第 1 / 1 张").assertIsDisplayed()
        composeRule.onNodeWithTag("photo_preview_close").performClick()
        composeRule.onNodeWithTag("photo_preview_dialog").assertDoesNotExist()
    }

    @Test
    fun compactCards_campusHasNoShippingCopy_andAssemblerUsesZone() {
        val nyZone = ZoneId.of("America/New_York")
        // 2025-10-09 22:00 Asia/Shanghai == 2025-10-09 10:00 America/New_York
        val checkTime = Instant.parse("2025-10-09T14:00:00Z").toEpochMilli()
        val nyToday = Instant.ofEpochMilli(checkTime).atZone(nyZone).toLocalDate()
        val shYesterdayEndCheck = GroupBuyActivity(
            id = "a-tz",
            merchantId = "m-1",
            activityMode = GroupBuyActivityMode.CAMPUS_GROUP_MEAL,
            channelEntryId = null,
            openAtEpochMillis = checkTime - 3_600_000L,
            cutoffAtEpochMillis = null,
            cutoffIsEstimated = false,
            pickupAtEpochMillis = null,
            summary = "跨时区午餐",
            isClosed = false,
            disposition = GroupBuyDisposition.PENDING,
            manuallyEdited = true,
            mealDateEpochDay = nyToday.minusDays(1).toEpochDay(),
            bookingState = BookingState.ACCEPTING,
            createdAtEpochMillis = checkTime - 7_200_000L,
            updatedAtEpochMillis = checkTime - 3_600_000L,
        )
        // 在 NY 时区已是次日，应被归入历史而非可订中
        val nyBucket = ActivityListAssembler.partition(
            activities = listOf(shYesterdayEndCheck),
            ordersByActivity = emptyMap(),
            importedOrderIds = emptySet(),
            nowMillis = checkTime,
            zone = nyZone,
        )
        assertThat(nyBucket.bookable).isEmpty()
        assertThat(nyBucket.history.map { it.id }).containsExactly("a-tz")
    }

    @Test
    fun compactCards_campusShowsJoinedSummaryWithoutShipping_onlineShowsTotalAndDate() {
        val campusMerchant = MerchantProfile(
            merchant = Merchant(
                id = "m-c", name = "三饭小馆", aliases = emptyList(),
                supplyMode = SupplyMode.CAMPUS_GROUP_MEAL, stance = MerchantStance.TO_EXPLORE,
                noteUrl = null, isArchived = false, deletedAtEpochMillis = null,
                createdAtEpochMillis = now, updatedAtEpochMillis = now,
            ),
            channels = emptyList(),
            groups = emptyList(),
        )
        val onlineMerchant = MerchantProfile(
            merchant = Merchant(
                id = "m-o", name = "线上吐司", aliases = emptyList(),
                supplyMode = SupplyMode.ONLINE_BAKERY, stance = MerchantStance.TO_EXPLORE,
                noteUrl = null, isArchived = false, deletedAtEpochMillis = null,
                createdAtEpochMillis = now, updatedAtEpochMillis = now,
            ),
            channels = emptyList(),
            groups = emptyList(),
        )
        val campusJoined = GroupBuyActivity(
            id = "a-campus",
            merchantId = "m-c",
            activityMode = GroupBuyActivityMode.CAMPUS_GROUP_MEAL,
            channelEntryId = null,
            openAtEpochMillis = now - 3_600_000L,
            cutoffAtEpochMillis = now + 3_600_000L,
            cutoffIsEstimated = false,
            pickupAtEpochMillis = now + 7_200_000L,
            summary = "打抛饭",
            isClosed = false,
            disposition = GroupBuyDisposition.JOINED,
            manuallyEdited = true,
            actualPickupPointId = "pp-1",
            pickupNote = "少辣",
            bookingState = BookingState.ACCEPTING,
            createdAtEpochMillis = now,
            updatedAtEpochMillis = now,
        )
        val onlineJoined = GroupBuyActivity(
            id = "a-online",
            merchantId = "m-o",
            activityMode = GroupBuyActivityMode.ONLINE_GROUP_BUY,
            channelEntryId = null,
            openAtEpochMillis = now - 3_600_000L,
            cutoffAtEpochMillis = now + 3_600_000L,
            cutoffIsEstimated = false,
            pickupAtEpochMillis = null,
            summary = "冷冻贝果",
            isClosed = false,
            disposition = GroupBuyDisposition.JOINED,
            manuallyEdited = true,
            bookingState = BookingState.ACCEPTING,
            createdAtEpochMillis = now,
            updatedAtEpochMillis = now,
        )
        val shipDay = LocalDate.of(2025, 10, 12).toEpochDay()
        val order = GroupBuyOrder(
            id = "o-1",
            activityId = onlineJoined.id,
            items = listOf(GroupBuyOrderItem("全麦贝果", 2, 1200)),
            totalPaidCents = null,
            totalManuallyOverridden = false,
            shipDateEpochDay = shipDay,
            courier = CourierType.SF_EXPRESS_COLD,
            origin = "杭州",
            createdAtEpochMillis = now,
            updatedAtEpochMillis = now,
        )
        val point = PickupPoint("pp-1", "三饭", emptyList(), 0, now, now)

        composeRule.setContent {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                GroupBuysAndLeadsSection(
                    activities = listOf(campusJoined, onlineJoined),
                    leads = emptyList(),
                    merchants = listOf(campusMerchant, onlineMerchant),
                    zoneId = zone,
                    nowEpochMillis = now,
                    onConvertLead = { _, _, _, _, _, _ -> },
                    onDiscardLead = {},
                    onOpenActivity = {},
                    onCreateActivity = {},
                    onSetDisposition = { _, _ -> },
                    onDeleteActivity = {},
                    ordersByActivity = mapOf(onlineJoined.id to listOf(order)),
                    pickupPointName = { id -> if (id == point.id) point.name else null },
                )
            }
        }

        composeRule.onNodeWithTag("joined_compact_summary_a-campus", useUnmergedTree = true)
            .performScrollTo()
            .assertIsDisplayed()
        composeRule.onNodeWithText("已跟团 · 三饭 · 少辣").assertIsDisplayed()
        composeRule.onNodeWithTag("joined_compact_summary_a-online", useUnmergedTree = true)
            .performScrollTo()
            .assertIsDisplayed()
        composeRule.onNodeWithText("已跟团 · 1 笔 ¥24.00 · 10/12 发货").assertIsDisplayed()
        composeRule.onAllNodesWithText("未填发货日期", substring = true).assertCountEquals(0)
        composeRule.onAllNodesWithText("跟团订单（", substring = true).assertCountEquals(0)
    }

    @Test
    fun missingActivityId_showsFallbackWithoutEditAction() {
        composeRule.setContent {
            CampusEatsApp(container = container, openGroupActivityId = "non-existent-id")
        }
        composeRule.waitForTag("activity_detail_missing")
        composeRule.onNodeWithText("该开团活动已删除或不存在").assertIsDisplayed()
        composeRule.onNodeWithTag("activity_detail_edit").assertDoesNotExist()
        composeRule.onNodeWithTag("activity_detail_missing_back").performClick()
        composeRule.waitForTag("tab_TODAY")
    }

    @Test
    fun pendingVerificationEditComplete_navigatesToEditorAndPreservesDraft() {
        val merchantId = createCampusMerchant("待核实编辑商家")
        val pending = runBlocking {
            container.groupBuyRepository.upsert(
                GroupBuyActivityDraft(
                    merchantId = merchantId,
                    summary = "待编辑补全的活动",
                    autoCaptured = true,
                    pendingVerification = true,
                ),
            )
        }

        composeRule.setContent {
            CampusEatsApp(container = container, openGroupActivityId = pending.id)
        }
        composeRule.waitForTag("activity_detail_pending_bar")
        composeRule.onNodeWithTag("activity_detail_edit_complete").performClick()
        composeRule.waitForText("编辑开团活动").assertIsDisplayed()
        composeRule.onNodeWithTag("activity_summary").performScrollTo()
        composeRule.onNodeWithText("待编辑补全的活动").assertIsDisplayed()
    }

    @Test
    fun hostedRerunBanner_showsOnMarkedActivityAndClearsOnRetrySuccess() {
        val merchantId = createOnlineMerchant("线上吐司社")
        runBlocking {
            container.watchSourceRepository.save(
                merchantId = merchantId,
                sourceName = "吐司社群",
                sourceType = WatchSourceType.GROUP_CHAT,
                triggerMode = TriggerMode.ANY_NOTIFICATION,
                parseMode = ParseMode.AI_HOSTED,
            )
        }
        val activity = runBlocking {
            container.groupBuyRepository.upsert(
                GroupBuyActivityDraft(
                    merchantId = merchantId,
                    activityMode = GroupBuyActivityMode.ONLINE_GROUP_BUY,
                    summary = "本地暂存团",
                    openAtEpochMillis = now - 3_600_000L,
                    cutoffAtEpochMillis = now + 3_600_000L,
                    bookingState = BookingState.ACCEPTING,
                ),
            )
        }
        val hostedJson = """
            {"actions":[{"action":"CREATE","supplyMode":"DELIVERY",
              "cutoffAt":"2025-10-10 12:00","summary":"AI 重跑新团","confidence":"HIGH"}]}
        """.trimIndent()
        val l2 = FakeL2ParserClient(Result.success(hostedJson))
        val testContainer = AppContainer(
            clock = clock,
            database = database,
            preferencesRepository = container.preferencesRepository,
            externalLaunchPort = FakeExternalLaunchPort(),
            l2ClientOverride = l2,
        )
        runBlocking {
            testContainer.preferencesRepository.saveHostedRerun(
                HostedRerunMarker(
                    activityId = activity.id,
                    sourceKey = "吐司社群",
                    sourceName = "吐司社群",
                    rawBatchText = "明天 12:00 截单",
                    capturedAtEpochMillis = now,
                ),
            )
        }

        composeRule.setContent {
            CampusEatsApp(container = testContainer, openGroupActivityId = activity.id)
        }

        composeRule.waitForTag("activity_detail_hosted_rerun_bar")
        composeRule.onNodeWithText("AI 托管暂未连上，已本地暂存").assertIsDisplayed()
        composeRule.onNodeWithTag("activity_detail_retry_hosted").assertIsDisplayed()

        composeRule.onNodeWithTag("activity_detail_retry_hosted").performClick()
        composeRule.waitUntil(5_000) {
            runBlocking { testContainer.preferencesRepository.getHostedRerun(activity.id) == null }
        }

        composeRule.onNodeWithTag("activity_detail_hosted_rerun_bar").assertDoesNotExist()
        val cleared = runBlocking { testContainer.preferencesRepository.getHostedRerun(activity.id) }
        assertThat(cleared).isNull()
    }
}
