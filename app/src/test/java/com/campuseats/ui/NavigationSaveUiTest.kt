package com.campuseats.ui

import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.material3.Text
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.test.core.app.ApplicationProvider
import com.campuseats.core.AppContainer
import com.campuseats.storage.GroupBuyActivity
import com.campuseats.storage.GroupBuyActivityDraft
import com.campuseats.storage.GroupBuyActivityMode
import com.campuseats.storage.GroupBuyOrderItem
import com.campuseats.storage.MerchantDraft
import com.campuseats.storage.MerchantProfile
import com.campuseats.storage.SupplyMode
import com.campuseats.storage.UserPreferences
import com.campuseats.storage.UserPreferencesRepository
import com.campuseats.testutil.FakeClock
import com.campuseats.testutil.FakeExternalLaunchPort
import com.campuseats.testutil.TestFixtures
import com.campuseats.testutil.UiResourceLifecycleRule
import com.campuseats.testutil.setThemedContent
import com.campuseats.testutil.uiTestRuleChain
import com.campuseats.testutil.waitForCondition
import com.campuseats.testutil.waitForTag
import com.campuseats.testutil.waitForText
import com.campuseats.ui.capture.rememberSmartCaptureHost
import com.campuseats.ui.groupbuy.rememberCalendarCoordinator
import com.campuseats.ui.groupbuy.shareOrderDestination
import com.campuseats.ui.merchant.groupListImportDestination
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
@Config(sdk = [35], qualifiers = "w411dp-h1100dp")
class NavigationSaveUiTest {
    private val composeRule = createComposeRule()
    private val resources = UiResourceLifecycleRule()
    private val temp = TemporaryFolder()
    @get:Rule val rules = uiTestRuleChain(resources, composeRule, temp)

    private lateinit var container: AppContainer
    private lateinit var nav: NavHostController
    private lateinit var previous: NavBackStackEntry
    private lateinit var merchant: MerchantProfile
    private val messages = mutableListOf<String>()

    @Before
    fun setUp() {
        val db = TestFixtures.newInMemoryDb(ApplicationProvider.getApplicationContext())
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        resources.database = db
        resources.prefsScope = scope
        container = AppContainer(
            clock = FakeClock(1_760_000_000_000L),
            database = db,
            preferencesRepository = UserPreferencesRepository(TestFixtures.newTestDataStore(temp.root, scope)),
            externalLaunchPort = FakeExternalLaunchPort(),
        )
        merchant = runBlocking {
            container.merchantRepository.createMerchant(
                MerchantDraft(name = "面包店", supplyMode = SupplyMode.ONLINE_BAKERY, channels = emptyList()),
            )
        }
    }

    private fun assertReturned() {
        composeRule.waitForText("上一页").assertIsDisplayed()
        composeRule.runOnIdle {
            assertThat(nav.currentBackStackEntry).isSameInstanceAs(previous)
            assertThat(nav.previousBackStackEntry).isNull()
        }
    }

    private fun launch(route: String, activities: List<GroupBuyActivity> = emptyList()) {
        composeRule.setThemedContent {
            nav = rememberNavController()
            val scope = rememberCoroutineScope()
            val calendar = rememberCalendarCoordinator(container) { messages.add(it) }
            val captureHost = rememberSmartCaptureHost(container, scope, { _, _ -> }, { messages.add(it) })
            NavHost(
                navController = nav,
                startDestination = "previous",
                enterTransition = { EnterTransition.None },
                exitTransition = { ExitTransition.None },
            ) {
                composable("previous") { Text("上一页") }
                shareOrderDestination(
                    container, nav, captureHost,
                    currentPreferences = { UserPreferences() },
                    currentVisionDecision = { null },
                    calendar = calendar,
                    currentGroupBuyActivities = { activities },
                    currentMerchantNames = { mapOf(merchant.merchant.id to "面包店") },
                )
                groupListImportDestination(
                    container, nav, scope,
                    showMessage = { messages.add(it) },
                    currentActiveMerchants = { listOf(merchant) },
                    currentPreferences = { UserPreferences() },
                    currentVisionDecision = { null },
                    quickCreateMerchant = { _, _ -> error("应绑定已有商家") },
                )
            }
        }
        composeRule.runOnIdle {
            previous = requireNotNull(nav.currentBackStackEntry)
            nav.navigate(route)
        }
    }

    @Test
    fun shareOrder_cancelThenFailedSaveKeepsDraftAndRetrySavesOnceBeforeReturning() {
        val activity = runBlocking {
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
        launch(AppRoutes.SHARE_ORDER, listOf(activity))
        val tag = "share_order_activity_${activity.id}"
        composeRule.waitForTag(tag).performClick()
        composeRule.waitForText("取消").performClick()
        composeRule.onNodeWithTag("order_save").assertDoesNotExist()
        fun orders() = runBlocking { container.groupBuyOrderRepository.observeOrders().first() }
        assertThat(orders()).isEmpty()

        composeRule.waitForTag(tag).performClick()
        composeRule.waitForTag("order_item_name_0").performTextInput("贝果")
        composeRule.onNodeWithTag("order_item_price_0").performTextInput("9")
        val db = resources.database!!.openHelper.writableDatabase
        db.execSQL("CREATE TRIGGER fail_order BEFORE INSERT ON group_buy_orders BEGIN SELECT RAISE(ABORT, '拒绝写入'); END")
        composeRule.onNodeWithTag("order_save").performClick()
        composeRule.waitForCondition("订单写入失败") { messages.any { "拒绝写入" in it } }
        composeRule.onNodeWithText("贝果").assertExists()
        composeRule.runOnIdle { assertThat(nav.currentDestination?.route).isEqualTo(AppRoutes.SHARE_ORDER) }
        assertThat(orders()).isEmpty()

        db.execSQL("DROP TRIGGER fail_order")
        composeRule.onNodeWithTag("order_save").performClick()
        assertReturned()
        val saved = orders().single()
        assertThat(saved.activityId).isEqualTo(activity.id)
        assertThat(saved.items).containsExactly(GroupBuyOrderItem("贝果", 1, 900L))
    }

    @Test
    fun groupList_manualRowKeepsBindingOnFailureAndRetryReturnsWithOneSource() {
        launch("group-list/import")
        composeRule.waitForTag("group_list_add_row").performScrollTo().performClick()
        composeRule.waitForTag("group_list_name_0").performScrollTo().performTextInput("贝果团购群")
        composeRule.waitForTag("group_list_merchant_0_chip_${merchant.merchant.id}").performScrollTo().performClick()

        fun sources() = runBlocking { container.watchSourceRepository.observeAll().first() }
        val db = resources.database!!.openHelper.writableDatabase
        db.execSQL("CREATE TRIGGER fail_source BEFORE INSERT ON watch_sources BEGIN SELECT RAISE(ABORT, '拒绝绑定'); END")
        composeRule.onNodeWithTag("group_list_confirm").performClick()
        composeRule.waitForCondition("绑定发团来源失败") { messages.any { "拒绝绑定" in it } }
        composeRule.onNodeWithText("贝果团购群").assertExists()
        composeRule.runOnIdle { assertThat(nav.currentDestination?.route).isEqualTo(AppRoutes.GROUP_LIST_IMPORT) }
        assertThat(sources()).isEmpty()

        db.execSQL("DROP TRIGGER fail_source")
        composeRule.onNodeWithTag("group_list_confirm").performClick()
        assertReturned()
        val source = sources().single()
        assertThat(source.sourceName).isEqualTo("贝果团购群")
        assertThat(source.merchantId).isEqualTo(merchant.merchant.id)
    }
}
