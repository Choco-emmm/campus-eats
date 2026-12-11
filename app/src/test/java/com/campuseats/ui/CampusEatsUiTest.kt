package com.campuseats.ui

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.datastore.core.DataStoreFactory
import androidx.datastore.core.okio.OkioStorage
import androidx.datastore.preferences.core.PreferencesSerializer
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.campuseats.core.AppContainer
import com.campuseats.core.PlatformPackages
import com.campuseats.storage.ChannelEntryDraft
import com.campuseats.storage.ChannelPlatform
import com.campuseats.storage.MerchantDraft
import com.campuseats.storage.MerchantStance
import com.campuseats.storage.PriceCheckPlanDraft
import com.campuseats.storage.SupplyMode
import com.campuseats.storage.UserPreferencesRepository
import com.campuseats.storage.db.CampusEatsDatabase
import com.campuseats.testutil.FakeClock
import com.campuseats.testutil.FakeExternalLaunchPort
import com.campuseats.testutil.FakeOcrEngine
import com.campuseats.testutil.UiResourceLifecycleRule
import com.campuseats.testutil.uiTestRuleChain
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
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

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w411dp-h1900dp")
class CampusEatsUiTest {

    private val composeRule = createComposeRule()
    private val resourceRule = UiResourceLifecycleRule()
    private val tempFolder = TemporaryFolder()

    @get:Rule
    val ruleChain = uiTestRuleChain(resourceRule, composeRule, tempFolder)

    private lateinit var database: CampusEatsDatabase
    private lateinit var clock: FakeClock
    private lateinit var launchPort: FakeExternalLaunchPort
    private lateinit var prefsScope: CoroutineScope
    private lateinit var container: AppContainer

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        database = Room.inMemoryDatabaseBuilder(context, CampusEatsDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        clock = FakeClock(1_760_000_000_000L)
        launchPort = FakeExternalLaunchPort()
        prefsScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val prefsDir = tempFolder.newFolder("ui_prefs")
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
            preferencesRepository = UserPreferencesRepository(dataStore),
            externalLaunchPort = launchPort,
        )
        resourceRule.database = database
        resourceRule.prefsScope = prefsScope
    }

    @Test
    fun homeShell_showsFiveTabsAndUnifiedMealRecordsTerminology() {
        composeRule.setContent {
            CampusEatsApp(container = container)
        }

        // 五 Tab：首页 / 开团 / 商家 / 用餐记录 / 我的
        composeRule.onNodeWithTag("tab_HOME").assertIsDisplayed()
        composeRule.onNodeWithTag("tab_GROUP_BUYS").assertIsDisplayed()
        composeRule.onNodeWithTag("tab_MERCHANTS").assertIsDisplayed()
        composeRule.onNodeWithTag("tab_MEALS").assertIsDisplayed()
        composeRule.onNodeWithTag("tab_PROFILE").assertIsDisplayed()

        // 全应用不再出现旧术语「用餐账本」「商家库与账本」
        assertThat(composeRule.onAllNodesWithText("用餐账本").fetchSemanticsNodes()).isEmpty()
        assertThat(composeRule.onAllNodesWithText("商家库与账本").fetchSemanticsNodes()).isEmpty()

        // 默认首页：今日校园团餐卡 + 空态引导
        composeRule.onNodeWithTag("today_campus_meals").assertIsDisplayed()
        composeRule.onNodeWithText("还没有常吃或团餐商家").assertIsDisplayed()

        // 商家 Tab：直接承载搜索 / 收藏截图导入 / 新建商家，无账本切换栏
        composeRule.onNodeWithTag("tab_MERCHANTS").performClick()
        composeRule.onNodeWithTag("merchant_search_input").assertIsDisplayed()
        composeRule.onNodeWithTag("merchant_import_favorites").assertIsDisplayed()
        composeRule.onNodeWithTag("fab_create_merchant").assertIsDisplayed()
        composeRule.onNodeWithTag("merchant_section_LEDGER").assertDoesNotExist()

        // 用餐记录 Tab：流水 + 记一餐，无「商家库与账本」二级入口
        composeRule.onNodeWithTag("tab_MEALS").performClick()
        composeRule.onNodeWithTag("meal_tab_summary").assertIsDisplayed()
        composeRule.onNodeWithTag("meal_tab_add").assertIsDisplayed()
        composeRule.onNodeWithTag("meal_tab_merchants").assertDoesNotExist()

        // 开团 Tab
        composeRule.onNodeWithTag("tab_GROUP_BUYS").performClick()
        composeRule.onNodeWithText("捕获线索收件箱").performScrollTo().assertIsDisplayed()

        // 我的 Tab：只保留设置类入口，不再有商家管理
        composeRule.onNodeWithTag("tab_PROFILE").performClick()
        composeRule.onNodeWithTag("profile_merchants").assertDoesNotExist()
        composeRule.onNodeWithTag("profile_backup").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("profile_notify").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("profile_byok").performScrollTo().assertIsDisplayed()

        // 回到首页
        composeRule.onNodeWithTag("tab_HOME").performClick()
        composeRule.onNodeWithText("还没有常吃或团餐商家").assertIsDisplayed()
    }

    @Test
    fun merchantTab_showsGroupListImportEntry() {
        composeRule.setContent {
            CampusEatsApp(container = container)
        }

        composeRule.onNodeWithTag("tab_MERCHANTS").performClick()
        // 商家页同时承载收藏截图导入与微信群列表截图导入两个入口，互不遮蔽。
        composeRule.onNodeWithTag("merchant_import_favorites").assertIsDisplayed()
        composeRule.onNodeWithTag("merchant_import_group_list").assertIsDisplayed()
    }

    @Test
    fun merchantFlow_createFilterAndLaunchPreferredChannelThroughPort() {
        runBlocking {
            container.merchantRepository.createGroup("午饭")
        }

        composeRule.setContent {
            CampusEatsApp(container = container)
        }

        // Navigate from home empty state CTA to create merchant
        composeRule.onNodeWithText("添加第一家商家").performScrollTo().performClick()

        // Fill merchant name
        composeRule.onNodeWithTag("merchant_name_input").performTextInput("测试餐馆A")

        // Select stance 收藏
        composeRule.onNodeWithTag("stance_FAVORITE").performScrollTo().performClick()

        // Select custom group 午饭
        composeRule.onNodeWithText("午饭").performScrollTo().performClick()

        // Select channel platform 淘宝闪购 and fill share code
        composeRule.onNodeWithTag("channel_0_platform_TAOBAO_SHANGOU").performScrollTo().performClick()
        composeRule.onNodeWithTag("channel_0_target_input").performScrollTo().performTextInput("￥DEMO_UI_CODE￥")

        // Save merchant and wait for async Room insert + popBackStack to Home
        composeRule.onNodeWithTag("save_merchant_button").performClick()
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodes(hasTestTag("tab_PROFILE")).fetchSemanticsNodes().isNotEmpty()
        }
        // 让保存成功的 Snackbar 消失，避免遮住底部导航栏
        composeRule.mainClock.advanceTimeBy(5_000L)
        composeRule.waitForIdle()

        // 「商家」Tab 直达商家库
        composeRule.onNodeWithTag("tab_MERCHANTS").performClick()

        // Wait for Room Flow emission and verify merchant is displayed
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithText("测试餐馆A").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText("测试餐馆A").assertIsDisplayed()
        composeRule.onNodeWithTag("launch_preferred_button").performSemanticsAction(SemanticsActions.OnClick)

        // Assert thin ExternalLaunchPort received clipboard copy + Taobao launch
        assertThat(launchPort.clipboardCopies.map { it.text }).contains("￥DEMO_UI_CODE￥")
        assertThat(launchPort.launchedPackages).contains("com.taobao.taobao")
    }

    @Test
    fun merchantEditor_persistsWechatMiniProgramChannelAndLaunchesWithPasteHint() {
        composeRule.setContent {
            CampusEatsApp(container = container)
        }

        composeRule.onNodeWithText("添加第一家商家").performScrollTo().performClick()
        composeRule.onNodeWithTag("merchant_name_input").performTextInput("小程序面包C")
        composeRule.onNodeWithTag("channel_0_platform_MINI_PROGRAM").performScrollTo().performClick()
        composeRule.onNodeWithTag("channel_0_target_input").performScrollTo()
            .performTextInput("#小程序://面包店/demoC")

        composeRule.onNodeWithTag("save_merchant_button").performClick()
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodes(hasTestTag("tab_PROFILE")).fetchSemanticsNodes().isNotEmpty()
        }
        // 让保存成功的 Snackbar 消失，避免遮住底部导航栏
        composeRule.mainClock.advanceTimeBy(5_000L)
        composeRule.waitForIdle()

        val stored = runBlocking { container.merchantRepository.observeMerchants().first() }
        assertThat(stored.single().channels.single().platform)
            .isEqualTo(ChannelPlatform.MINI_PROGRAM)
        assertThat(stored.single().channels.single().rawTarget)
            .isEqualTo("#小程序://面包店/demoC")

        composeRule.onNodeWithTag("tab_MERCHANTS").performClick()
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithText("小程序面包C").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("launch_preferred_button").performSemanticsAction(SemanticsActions.OnClick)

        assertThat(launchPort.clipboardCopies.map { it.text }).contains("#小程序://面包店/demoC")
        // 引导确认窗：确认后才真正拉起微信
        composeRule.onNodeWithText("前往微信").performClick()
        assertThat(launchPort.launchedPackages).contains("com.tencent.mm")
    }

    @Test
    fun merchantEditor_perservesTaobaoWholeShareSegmentAndCopiesItOnLaunch() {
        val taobaoSample =
            "67💲ulUK6kUQ4Oi£ https://m.tb.cn/h.jtYJsYz  HU591 我分享给你了一个超赞的内容，快来看看吧"

        composeRule.setContent {
            CampusEatsApp(container = container)
        }

        composeRule.onNodeWithText("添加第一家商家").performScrollTo().performClick()
        composeRule.onNodeWithTag("merchant_name_input").performTextInput("整段分享商家")
        composeRule.onNodeWithTag("channel_0_platform_TAOBAO_SHANGOU").performScrollTo().performClick()
        composeRule.onNodeWithTag("channel_0_target_input").performScrollTo()
            .performTextInput(taobaoSample)

        composeRule.onNodeWithTag("save_merchant_button").performClick()
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodes(hasTestTag("tab_PROFILE")).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.mainClock.advanceTimeBy(5_000L)
        composeRule.waitForIdle()

        val stored = runBlocking { container.merchantRepository.observeMerchants().first() }
        val storedChannel = stored.single().channels.single()
        assertThat(storedChannel.platform).isEqualTo(ChannelPlatform.TAOBAO_SHANGOU)
        assertThat(storedChannel.rawTarget).isEqualTo(taobaoSample)
        assertThat(storedChannel.rawTarget).contains("💲")
        assertThat(storedChannel.rawTarget).contains("£")
        assertThat(storedChannel.rawTarget).contains("HU591")
        assertThat(storedChannel.rawTarget)
            .contains("我分享给你了一个超赞的内容，快来看看吧")

        composeRule.onNodeWithTag("tab_MERCHANTS").performClick()
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithText("整段分享商家").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("launch_preferred_button").performSemanticsAction(SemanticsActions.OnClick)

        assertThat(launchPort.clipboardCopies.map { it.text }).contains(taobaoSample)
        assertThat(launchPort.launchedPackages).contains(PlatformPackages.TAOBAO)
    }

    @Test
    fun sharedImage_opensFourWayChooserAndRoutesToMealRecordOcr() {
        val ocr = FakeOcrEngine(text = "")
        val imageContainer = AppContainer(
            clock = clock,
            database = database,
            preferencesRepository = container.preferencesRepository,
            externalLaunchPort = launchPort,
            ocrEngine = ocr,
        )
        var sharedImages by mutableStateOf<List<String>>(emptyList())

        composeRule.setContent {
            CampusEatsApp(container = imageContainer, sharedImageUris = sharedImages)
        }
        composeRule.waitForIdle()

        sharedImages = listOf("content://demo/meal-order.png")

        // 分享图片不再直连记一餐，而是先给四选一分流。
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodes(hasTestTag("share_image_chooser")).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText("这 1 张图用来做什么？").assertIsDisplayed()
        composeRule.onNodeWithTag("share_intent_MEAL").performClick()

        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodes(hasTestTag("capture_no_orders")).fetchSemanticsNodes().isNotEmpty()
        }
        assertThat(ocr.requestedUris).containsExactly("content://demo/meal-order.png")
        assertThat(composeRule.onAllNodesWithText("导入分享的商家").fetchSemanticsNodes()).isEmpty()
    }

    @Test
    fun sharedMultipleImages_routeToFavoritesImportTogether() {
        val ocr = FakeOcrEngine(text = "美团\n甜品商家A\n收藏\n月售 100")
        val imageContainer = AppContainer(
            clock = clock,
            database = database,
            preferencesRepository = container.preferencesRepository,
            externalLaunchPort = launchPort,
            ocrEngine = ocr,
        )
        var sharedImages by mutableStateOf<List<String>>(emptyList())

        composeRule.setContent {
            CampusEatsApp(container = imageContainer, sharedImageUris = sharedImages)
        }
        composeRule.waitForIdle()

        sharedImages = listOf("content://demo/fav-1.png", "content://demo/fav-2.png")

        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodes(hasTestTag("share_image_chooser")).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText("这 2 张图用来做什么？").assertIsDisplayed()
        composeRule.onNodeWithTag("share_intent_FAVORITES").performScrollTo().performClick()

        composeRule.waitUntil(timeoutMillis = 8_000L) {
            composeRule.onAllNodes(hasTestTag("favorites_summary")).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText("导入收藏商家").assertIsDisplayed()
        composeRule.onNodeWithText("识别到 1 家候选商家，默认按待探入库。").assertExists()
        composeRule.onNodeWithTag("favorites_save").assertExists()
        assertThat(ocr.requestedUris).containsExactly("content://demo/fav-1.png", "content://demo/fav-2.png")
    }

    @Test
    fun sharedImageOrderIntent_opensActivityPickerWithoutOcr() {
        val ocr = FakeOcrEngine(text = "")
        val imageContainer = AppContainer(
            clock = clock,
            database = database,
            preferencesRepository = container.preferencesRepository,
            externalLaunchPort = launchPort,
            ocrEngine = ocr,
        )
        var sharedImages by mutableStateOf<List<String>>(emptyList())

        composeRule.setContent {
            CampusEatsApp(container = imageContainer, sharedImageUris = sharedImages)
        }
        composeRule.waitForIdle()

        sharedImages = listOf("content://demo/paid-order.png")

        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodes(hasTestTag("share_image_chooser")).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("share_intent_ORDER").performScrollTo().performClick()

        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithText("还没有进行中的开团活动").fetchSemanticsNodes().isNotEmpty()
        }
        assertThat(ocr.requestedUris).isEmpty()
    }

    @Test
    fun sharedImagePantryImportIntentRoutesToImportDialogWithoutRePicking() {
        val ocr = FakeOcrEngine(text = "")
        val imageContainer = AppContainer(
            clock = clock,
            database = database,
            preferencesRepository = container.preferencesRepository,
            externalLaunchPort = launchPort,
            ocrEngine = ocr,
        )
        var sharedImages by mutableStateOf<List<String>>(emptyList())

        composeRule.setContent {
            CampusEatsApp(container = imageContainer, sharedImageUris = sharedImages)
        }
        composeRule.waitForIdle()

        sharedImages = listOf("content://demo/order-screenshot.png")

        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodes(hasTestTag("share_image_chooser")).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText("这 1 张图用来做什么？").assertIsDisplayed()
        composeRule.onNodeWithTag("share_intent_PANTRY_IMPORT").performScrollTo().performClick()

        // 直接进入囤货入库确认表单，不再弹系统选图器。
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodes(hasTestTag("pantry_import_cancel")).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText("跟团订单截图识别入库").assertIsDisplayed()
    }

    @Test
    fun merchantDetail_showsAllChannelsAndSupportsSoftDelete() {
        runBlocking {
            container.merchantRepository.createMerchant(
                MerchantDraft(
                    name = "测试面包B",
                    aliases = listOf("面包B别名"),
                    supplyMode = SupplyMode.ONLINE_BAKERY,
                    stance = MerchantStance.TO_EXPLORE,
                    noteUrl = "https://example.com/bakery-b",
                    channels = listOf(
                        ChannelEntryDraft(
                            platform = ChannelPlatform.WEIDIAN,
                            label = "微店主店",
                            rawTarget = "https://weidian.com/?userid=20002",
                            isPreferred = true,
                        ),
                        ChannelEntryDraft(
                            platform = ChannelPlatform.MINI_PROGRAM,
                            label = "快团团备用",
                            rawTarget = "#小程序://快团团/demoB2",
                            isPreferred = false,
                        ),
                    ),
                )
            )
        }

        composeRule.setContent {
            CampusEatsApp(container = container)
        }

        // 「商家」Tab 直达商家库后点击商家详情
        composeRule.onNodeWithTag("tab_MERCHANTS").performClick()
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithText("测试面包B").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText("测试面包B").performScrollTo().performClick()

        // Wait for detail load, verify both channels are displayed and launch preferred Weidian URL
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithText("微店 · 微店主店").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText("微店 · 微店主店").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("小程序 · 快团团备用").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("detail_launch_channel_0").performScrollTo().performClick()

        assertThat(launchPort.openedUris.map { it.uri })
            .contains("https://weidian.com/?userid=20002")

        // Verify feedback snackbar appears and dismisses after short duration
        composeRule.waitUntil(timeoutMillis = 3_000L) {
            composeRule.onAllNodesWithText("正在打开微店").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.mainClock.advanceTimeBy(4_500L)
        composeRule.waitForIdle()

        // Soft delete the merchant
        composeRule.onNodeWithTag("detail_delete_button").performScrollTo().performClick()
        composeRule.waitUntil(timeoutMillis = 3_000L) {
            composeRule.onAllNodes(hasText("确认删除")).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("confirm_delete_button").performClick()

        // Wait for return to list and verify merchant is no longer shown
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithText("测试面包B").fetchSemanticsNodes().isEmpty()
        }
        assertThat(composeRule.onAllNodesWithText("测试面包B").fetchSemanticsNodes()).isEmpty()
    }

    @Test
    fun priceCheckPlan_managedFromProfile_homeShowsOnlyEnabledPendingToday() {
        val saved = runBlocking {
            container.priceCheckPlanRepository.upsert(
                PriceCheckPlanDraft(
                    name = "晚饭前比价",
                    triggerMinuteOfDay = 18 * 60,
                    couponUrl = "https://example.com/coupon",
                ),
            )
        }

        composeRule.setContent {
            CampusEatsApp(container = container)
        }

        // 首页：当天待执行的已启用计划可见，去比价与神券入口都在
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithText("晚饭前比价").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("price_check_section").assertIsDisplayed()
        composeRule.onNodeWithTag("price_check_launch_${saved.id}").assertIsDisplayed()
        composeRule.onNodeWithTag("price_check_coupon_${saved.id}").assertIsDisplayed()

        // 「我的」进入查价计划管理：列表、新建入口、启停开关都在
        composeRule.onNodeWithTag("tab_PROFILE").performClick()
        composeRule.onNodeWithTag("profile_price_check").performScrollTo().performClick()
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodes(hasTestTag("plan_list_create_button")).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText("查价计划").assertIsDisplayed()
        composeRule.onNodeWithTag("plan_row_${saved.id}").assertIsDisplayed()
        composeRule.onNodeWithTag("plan_toggle_${saved.id}").performClick()

        // 停用后返回首页：待执行卡不再展示
        composeRule.onNodeWithContentDescription("返回").performClick()
        composeRule.onNodeWithTag("tab_HOME").performClick()
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodes(hasTestTag("price_check_section")).fetchSemanticsNodes().isEmpty()
        }
        composeRule.onNodeWithTag("price_check_section").assertDoesNotExist()
    }

}
