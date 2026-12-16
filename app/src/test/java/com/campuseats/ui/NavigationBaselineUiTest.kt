package com.campuseats.ui

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.navigation.NavDestination
import androidx.navigation.NavHostController
import androidx.test.core.app.ApplicationProvider
import com.campuseats.capture.MealPhotoPort
import com.campuseats.core.AppContainer
import com.campuseats.storage.GroupBuyActivityDraft
import com.campuseats.storage.GroupBuyActivityMode
import com.campuseats.storage.MerchantDraft
import com.campuseats.storage.PriceCheckPlanDraft
import com.campuseats.storage.SupplyMode
import com.campuseats.storage.UserPreferencesRepository
import com.campuseats.testutil.FakeClock
import com.campuseats.testutil.FakeExternalLaunchPort
import com.campuseats.testutil.FakeOcrEngine
import com.campuseats.testutil.TestFixtures
import com.campuseats.testutil.UiResourceLifecycleRule
import com.campuseats.testutil.uiTestRuleChain
import com.campuseats.testutil.waitForNode
import com.campuseats.testutil.waitForTag
import com.campuseats.testutil.waitForText
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w411dp-h1900dp")
class NavigationBaselineUiTest {
    private val composeRule = createComposeRule()
    private val resources = UiResourceLifecycleRule()
    private val temp = TemporaryFolder()
    @get:Rule val rules = uiTestRuleChain(resources, composeRule, temp)

    private val attemptedPhotos = mutableListOf<String>()
    private val ocr = FakeOcrEngine(text = "美团\n甜品商家A\n收藏\n月售 100")
    private lateinit var container: AppContainer
    private lateinit var nav: NavHostController
    private lateinit var registrations: List<NavDestination>
    private var text by mutableStateOf<String?>(null)
    private var images by mutableStateOf(emptyList<String>())
    private var activityId by mutableStateOf<String?>(null)
    private var advice by mutableStateOf(false)

    @Before
    fun setUp() {
        val db = TestFixtures.newInMemoryDb(ApplicationProvider.getApplicationContext())
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        resources.database = db
        resources.prefsScope = scope
        container = AppContainer(
            clock = FakeClock(1_760_000_000_000L),
            database = db,
            mealPhotoPort = object : MealPhotoPort {
                override suspend fun importCompressed(imageUri: String): String? {
                    attemptedPhotos += imageUri
                    throw SecurityException("无法读取图片")
                }
            },
            preferencesRepository = UserPreferencesRepository(TestFixtures.newTestDataStore(temp.root, scope)),
            externalLaunchPort = FakeExternalLaunchPort(),
            ocrEngine = ocr,
        )
    }

    private fun launch() {
        composeRule.setContent {
            CompositionLocalProvider(LocalGraphObserver provides { builder, controller ->
                registrations = builder.registrationSnapshot()
                nav = controller
            }) {
                CampusEatsApp(container, sharedText = text, sharedImageUris = images,
                    openGroupActivityId = activityId, openPurchaseAdvice = advice)
            }
        }
        composeRule.waitForIdle()
    }

    private fun assertHome() {
        composeRule.waitForTag("tab_TODAY")
        composeRule.runOnIdle {
            assertThat(nav.currentDestination?.route).isEqualTo("home")
            assertThat(nav.previousBackStackEntry).isNull()
        }
    }

    @Test
    fun assembledGraph_preservesOrderArgumentsAndUniqueDestinations() {
        launch()
        assertHome()
        composeRule.runOnIdle {
            assertRegistrationBaseline(registrations)
            assertRegistrationMutationsRejected(registrations)
            assertThat(nav.graph.map { it.route }).containsExactlyElementsIn(registrations.map { it.route })
        }
    }

    @Test
    fun actualBackStack_decodesImageUrisOnceAndAppliesDefaults() {
        launch()
        val uri = "content://demo/餐 单+%2F?name=午&meal=1#图片"
        composeRule.runOnIdle {
            fun check(route: String, destination: String, vararg args: Pair<String, String?>) {
                nav.navigate(route)
                val entry = requireNotNull(nav.currentBackStackEntry)
                assertThat(entry.destination.route).isEqualTo(destination)
                for ((key, value) in args) assertThat(entry.arguments?.getString(key)).isEqualTo(value)
                assertThat(nav.popBackStack()).isTrue()
            }
            check(AppRoutes.mealCapture(uri), AppRoutes.MEAL_CAPTURE, "uri" to uri)
            check(AppRoutes.groupCapture(uri), AppRoutes.GROUP_CAPTURE, "uri" to uri)
            check(AppRoutes.pantryImport(uri), AppRoutes.PANTRY_IMPORT, "uri" to uri)
            check(AppRoutes.groupListImport(uri), AppRoutes.GROUP_LIST_IMPORT, "uri" to uri)
            check("group-list/import", AppRoutes.GROUP_LIST_IMPORT, "uri" to "")
            check("merchant/new", AppRoutes.MERCHANT_NEW, "supplyMode" to "DELIVERY")
            check(AppRoutes.newMealRecord("m"), AppRoutes.MEAL_NEW, "merchantId" to "m")
            check(AppRoutes.newUnboundMealRecord(), AppRoutes.MEAL_NEW_UNBOUND)
            check(AppRoutes.editMealRecord("r", null), AppRoutes.MEAL_EDIT, "recordId" to "r", "merchantId" to null)
            check(AppRoutes.priceCheckEdit("p"), AppRoutes.PRICE_CHECK_EDIT, "planId" to "p")
        }
        assertHome()
    }

    @Test
    fun newActivity_opensEditorInsteadOfDetail() {
        launch()
        composeRule.waitForTag("tab_GROUP_BUYS").performClick()
        composeRule.waitForTag("create_group_activity_button").performScrollTo().performClick()
        composeRule.waitForText("新建开团活动").assertIsDisplayed()
        composeRule.onNodeWithTag("save_activity_button").assertExists()
        composeRule.onNodeWithContentDescription("返回").performClick()
        composeRule.waitForTag("create_group_activity_button").assertIsDisplayed()
        assertHome()
    }

    @Test
    fun ledger_unboundMealSurvivesFailedSaveAndCancelledEdit() {
        val db = resources.database!!.openHelper.writableDatabase
        db.execSQL("CREATE TRIGGER fail_meal BEFORE INSERT ON meal_records BEGIN SELECT RAISE(ABORT, '拒绝记餐'); END")
        launch()
        composeRule.waitForTag("topbar_meal_ledger").performClick()
        composeRule.waitForTag("meal_tab_add").performClick()
        composeRule.waitForTag("meal_merchant_picker_skip").assertIsDisplayed().performClick()
        composeRule.waitForTag("meal_merchant_snapshot").performScrollTo().performTextInput("校门口糖水铺")
        composeRule.onNodeWithTag("meal_items_input").performScrollTo().performTextInput("绿豆沙")
        composeRule.onNodeWithTag("save_meal_button").performScrollTo().performClick()
        composeRule.waitForNode(hasText("拒绝记餐", substring = true))
        composeRule.runOnIdle { assertThat(nav.currentDestination?.route).isEqualTo(AppRoutes.MEAL_NEW_UNBOUND) }
        composeRule.onNodeWithText("绿豆沙").assertExists()
        fun records() = runBlocking { container.mealRecordRepository.observeAllRecords().first() }
        assertThat(records()).isEmpty()

        db.execSQL("DROP TRIGGER fail_meal")
        composeRule.onNodeWithTag("save_meal_button").performScrollTo().performClick()
        composeRule.waitForTag("ledger_back")
        val saved = records().single()
        assertThat(saved.merchantId).isNull()
        assertThat(saved.merchantNameSnapshot).isEqualTo("校门口糖水铺")
        assertThat(saved.itemNames).containsExactly("绿豆沙")
        composeRule.waitForTag("ledger_record_${saved.id}").performScrollTo().performClick()
        composeRule.waitForTag("meal_items_input").performScrollTo().performTextReplacement("红豆沙")
        composeRule.onNodeWithContentDescription("返回").performClick()
        composeRule.waitForTag("ledger_record_${saved.id}").assertIsDisplayed()
        assertThat(records()).containsExactly(saved)
        composeRule.onNodeWithTag("ledger_back").performClick()
        assertHome()
    }

    @Test
    fun pantryImport_deniedImageAccessKeepsDialogUntilCancelWithoutWriting() {
        launch()
        val uri = "content://demo/订单+%2F.png?x=1&y=2"
        composeRule.runOnIdle { nav.navigate(AppRoutes.pantryImport(uri)) }
        composeRule.waitForText("这张截图读取失败，换一张试试").assertExists()
        assertThat(attemptedPhotos).containsExactly(uri)
        composeRule.waitForTag("pantry_import_cancel").performClick()
        assertHome()
        assertThat(runBlocking { resources.database!!.pantryItemDao().getAll() }).isEmpty()
    }

    @Test
    fun merchantWriteFailure_keepsEditorAndDraft() {
        val db = resources.database!!.openHelper.writableDatabase
        db.execSQL("CREATE TRIGGER fail_insert BEFORE INSERT ON merchants BEGIN SELECT RAISE(ABORT, '拒绝写入'); END")
        launch()
        composeRule.onNodeWithText("添加第一家商家").performScrollTo().performClick()
        composeRule.waitForTag("merchant_name_input").performTextInput("午餐店")
        composeRule.onNodeWithTag("save_merchant_button").performClick()
        composeRule.waitForNode(hasText("拒绝写入", substring = true))
        composeRule.onNodeWithText("午餐店").assertExists()
        composeRule.runOnIdle { assertThat(nav.currentDestination?.route).isEqualTo(AppRoutes.MERCHANT_NEW) }
    }

    @Test
    fun priceCheck_cancelNewAndEditReturnsToScheduleAndKeepsPlan() {
        val plans = container.priceCheckPlanRepository
        val saved = runBlocking { plans.upsert(PriceCheckPlanDraft(name = "晚饭前比价", triggerMinuteOfDay = 18 * 60)) }
        launch()
        composeRule.waitForTag("tab_PROFILE").performClick()
        composeRule.waitForTag("profile_schedule_reminder").performScrollTo().performClick()
        composeRule.waitForTag("plan_list_create_button").performScrollTo().performClick()
        composeRule.waitForTag("plan_name").performTextReplacement("未保存")
        composeRule.onNodeWithContentDescription("返回").performClick()
        composeRule.waitForTag("plan_row_${saved.id}").performScrollTo().performClick()
        composeRule.waitForNode(hasTestTag("plan_name") and hasText("晚饭前比价"))
        composeRule.onNodeWithTag("plan_name").performTextReplacement("未保存")
        composeRule.onNodeWithContentDescription("返回").performClick()
        composeRule.waitForTag("plan_row_${saved.id}").assertExists()
        assertThat(runBlocking { plans.observePlans().first() }).containsExactly(saved)
        composeRule.onNodeWithContentDescription("返回").performClick()
        assertHome()
    }

    @Test
    fun priceCheck_saveEditReturnsToScheduleAndUpdatesOnlyExistingPlan() {
        val plans = container.priceCheckPlanRepository
        val saved = runBlocking {
            plans.upsert(
                PriceCheckPlanDraft(
                    name = "晚饭前比价",
                    triggerMinuteOfDay = 18 * 60
                )
            )
        }

        launch()

        composeRule.waitForTag("tab_PROFILE").performClick()
        composeRule.waitForTag("profile_schedule_reminder").performScrollTo().performClick()
        composeRule.waitForTag("plan_row_${saved.id}").performScrollTo().performClick()

        composeRule.waitForNode(hasTestTag("plan_name") and hasText("晚饭前比价"))
        composeRule.onNodeWithTag("plan_name").performTextReplacement("午饭前比价")

        composeRule.onNodeWithTag("plan_time").performTextClearance()
        composeRule.onNodeWithTag("plan_time").performTextInput("11:45")

        composeRule.onNodeWithTag("save_plan_button").performScrollTo().performClick()

        composeRule.waitForTag("plan_row_${saved.id}")
        composeRule.onNodeWithTag("plan_name").assertDoesNotExist()

        val updated = runBlocking { plans.observePlans().first() }.single()
        assertThat(updated.id).isEqualTo(saved.id)
        assertThat(updated.name).isEqualTo("午饭前比价")
        assertThat(updated.triggerMinuteOfDay).isEqualTo(11 * 60 + 45)

        composeRule.onNodeWithContentDescription("返回").performClick()
        assertHome()
    }

    @Test
    fun openBackupSettingsAndReturn() {
        launch()
        composeRule.waitForTag("tab_PROFILE").performClick()
        composeRule.waitForTag("profile_backup").performScrollTo().performClick()
        composeRule.waitForTag("import_full_merge_button").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithContentDescription("返回").performClick()
        composeRule.waitForTag("profile_backup").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("import_full_merge_button").assertDoesNotExist()
    }

    @Test
    fun notification_consumesEachDistinctActivityOnce() {
        activityId = "first"
        launch()
        for (id in listOf("first", "second")) {
            activityId = id
            composeRule.waitForTag("activity_detail_missing")
            text = " " + text.orEmpty()
            composeRule.runOnIdle {
                assertThat(nav.currentBackStackEntry?.arguments?.getString("activityId")).isEqualTo(id)
            }
            composeRule.onNodeWithTag("activity_detail_missing_back").performClick()
            activityId = null
            composeRule.waitForIdle()
            activityId = id
            assertHome()
        }
    }

    @Test
    fun purchaseAdvice_staysDismissedUntilNextRequest() {
        advice = true
        launch()
        repeat(2) {
            advice = true
            composeRule.waitForTag("purchase_advice_sheet")
            text = " " + text.orEmpty()
            composeRule.onNodeWithText("关闭").performScrollTo().performClick()
            text = " " + text.orEmpty()
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("purchase_advice_sheet").assertDoesNotExist()
            assertHome()
            advice = false
            composeRule.waitForIdle()
        }
    }

    @Test
    fun sharedText_returnsOnceAndAcceptsNewText() {
        fun bill(shop: String) = "订单已完成\n商品费用\n$shop >\n共1件\n招牌菜A\n合计 ¥11\n实付 ¥8.5"
        text = bill("午餐甲")
        launch()
        for (input in listOf("午餐甲", "晚餐乙")) {
            text = bill(input)
            composeRule.waitForTag("capture_kind_meal").performClick()
            composeRule.waitForNode(hasTestTag("capture_order_0") and hasText(input))
            composeRule.onNodeWithTag("capture_order_0").assertIsDisplayed()
            images = images + " "
            composeRule.onNodeWithTag("capture_back").performClick()
            assertHome()
            images = images + " "
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("capture_kind_picker").assertDoesNotExist()
        }
    }

    @Test
    fun sharedBatches_eachImageReadOnceAcrossRecompositionAndBack() {
        val batches = listOf(listOf("content://demo/a", "content://demo/b"), listOf("content://demo/c", "content://demo/d"))
        images = batches.first()
        launch()
        for (batch in batches) {
            images = batch
            composeRule.waitForTag("capture_kind_favorites").performClick()
            composeRule.waitForTag("favorites_summary")
            images = batch + batch.first() + " "
            composeRule.waitForIdle()
            composeRule.onNodeWithContentDescription("返回").performClick()
            assertHome()
            images = batch
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("capture_kind_picker").assertDoesNotExist()
        }
        assertThat(ocr.requestedUris).containsExactlyElementsIn(batches.flatten())
    }

    @Test
    @Config(qualifiers = "w411dp-h820dp")
    fun groupList_cancelReturnsToMerchantTabWithoutBinding() {
        launch()
        composeRule.waitForTag("tab_MERCHANTS").performClick()
        composeRule.waitForTag("merchant_search_input")
        composeRule.runOnIdle { nav.navigate("group-list/import") }
        composeRule.waitForTag("group_list_confirm").performClick()
        composeRule.waitForTag("group_list_error").assertExists()
        composeRule.onNodeWithTag("group_list_cancel").performClick()
        composeRule.waitForTag("merchant_search_input").assertIsDisplayed()
        assertHome()
        assertThat(runBlocking { container.watchSourceRepository.observeAll().first() }).isEmpty()
    }

    @Test
    @Config(qualifiers = "w411dp-h820dp")
    fun shareOrder_showsOpenOnlineActivityAndBackReturnsHomeWithoutWriting() {
        val activity = runBlocking {
            val merchant = container.merchantRepository.createMerchant(
                MerchantDraft(name = "面包店", supplyMode = SupplyMode.ONLINE_BAKERY, channels = emptyList()),
            )
            container.groupBuyRepository.upsert(
                GroupBuyActivityDraft(
                    merchantId = merchant.merchant.id,
                    activityMode = GroupBuyActivityMode.ONLINE_GROUP_BUY,
                    summary = "贝果开团",
                    openAtEpochMillis = container.clock.nowEpochMillis() - 60_000L,
                    cutoffAtEpochMillis = container.clock.nowEpochMillis() + 3_600_000L,
                ),
            )
        }
        images = listOf("content://demo/paid.png")
        launch()
        composeRule.waitForTag("capture_kind_order").performClick()
        val tag = "share_order_activity_${activity.id}"
        composeRule.waitForTag(tag).assertIsDisplayed()
        composeRule.onNodeWithContentDescription("返回").performClick()
        assertHome()
        assertThat(runBlocking { container.groupBuyOrderRepository.observeOrders().first() }).isEmpty()
    }
}
