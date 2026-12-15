package com.campuseats.ui.purchase

import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.datastore.core.DataStoreFactory
import androidx.datastore.core.okio.OkioStorage
import androidx.datastore.preferences.core.PreferencesSerializer
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.campuseats.core.AppContainer
import com.campuseats.storage.ChannelEntryDraft
import com.campuseats.storage.ChannelPlatform
import com.campuseats.storage.GroupBuyActivityDraft
import com.campuseats.storage.GroupBuyActivityMode
import com.campuseats.storage.GroupBuyDisposition
import com.campuseats.storage.MerchantDraft
import com.campuseats.storage.PantrySpaceStatus
import com.campuseats.storage.PantryStorageType
import com.campuseats.storage.SupplyMode
import com.campuseats.storage.TrackedItemDraft
import com.campuseats.storage.TrackedItemTag
import com.campuseats.storage.UserPreferencesRepository
import com.campuseats.testutil.waitForTag
import kotlinx.coroutines.flow.first
import com.campuseats.storage.db.CampusEatsDatabase
import com.campuseats.testutil.FakeClock
import com.campuseats.testutil.FakeExternalLaunchPort
import com.campuseats.testutil.FakeL2Transport
import com.campuseats.testutil.FakeSecretStore
import com.campuseats.testutil.UiResourceLifecycleRule
import com.campuseats.testutil.uiTestRuleChain
import com.campuseats.testutil.waitForNode
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonPrimitive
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
class PurchaseAdviceUiTest {

    private val composeRule = createComposeRule()
    private val resourceRule = UiResourceLifecycleRule()
    private val tempFolder = TemporaryFolder()

    @get:Rule
    val ruleChain = uiTestRuleChain(resourceRule, composeRule, tempFolder)

    private lateinit var database: CampusEatsDatabase
    private lateinit var clock: FakeClock
    private lateinit var prefsScope: CoroutineScope
    private lateinit var fakeLaunch: FakeExternalLaunchPort
    private lateinit var secretStore: FakeSecretStore
    private lateinit var transport: FakeL2Transport
    private lateinit var container: AppContainer
    private lateinit var merchantId: String
    private lateinit var activityId: String

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        database = Room.inMemoryDatabaseBuilder(context, CampusEatsDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        clock = FakeClock(1_760_000_000_000L)
        prefsScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        fakeLaunch = FakeExternalLaunchPort()
        secretStore = FakeSecretStore()
        transport = FakeL2Transport()
        val prefsDir = tempFolder.newFolder("purchase_prefs")
        val dataStore = DataStoreFactory.create(
            storage = OkioStorage(
                fileSystem = FileSystem.SYSTEM,
                serializer = PreferencesSerializer,
                producePath = { File(prefsDir, "purchase.preferences_pb").toOkioPath() },
            ),
            scope = prefsScope,
        )
        container = AppContainer(
            clock = clock,
            database = database,
            preferencesRepository = UserPreferencesRepository(dataStore),
            externalLaunchPort = fakeLaunch,
            secretStoreOverride = secretStore,
            l2TransportOverride = transport,
        )
        resourceRule.database = database
        resourceRule.prefsScope = prefsScope

        runBlocking {
            val profile = container.merchantRepository.createMerchant(
                MerchantDraft(
                    name = "面包房",
                    supplyMode = SupplyMode.ONLINE_BAKERY,
                    channels = listOf(
                        ChannelEntryDraft(
                            platform = ChannelPlatform.WEIDIAN,
                            label = "面包房",
                            rawTarget = "https://weidian.com/?userid=20002",
                            isPreferred = true,
                        ),
                    ),
                ),
            )
            merchantId = profile.merchant.id
            val activity = container.groupBuyRepository.upsert(
                GroupBuyActivityDraft(
                    merchantId = merchantId,
                    activityMode = GroupBuyActivityMode.ONLINE_GROUP_BUY,
                    summary = "本周面包团购",
                    disposition = GroupBuyDisposition.PENDING,
                ),
            )
            activityId = activity.id
            container.trackedItemRepository.upsert(
                TrackedItemDraft(
                    merchantId = merchantId,
                    itemName = "全麦面包",
                    tag = TrackedItemTag.WANT_TO_TRY,
                ),
            )
        }
    }

    private fun openAiBody(inner: String): Result<String> {
        val content = JsonPrimitive(inner).toString()
        return Result.success("""{"choices":[{"message":{"content":$content}}]}""")
    }

    @Test
    fun notConfigured_opensSheetAndShowsLocalFallbackPanel() {
        composeRule.setContent { com.campuseats.ui.CampusEatsApp(container = container) }

        composeRule.onNodeWithTag("tab_GROUP_BUYS").performClick()
        composeRule.waitForTag("group_subtab_PANTRY").performClick()
        composeRule.waitForTag("purchase_entry_pantry").performClick()

        composeRule.waitForTag("purchase_advice_sheet").assertIsDisplayed()
        // 弹层先出现、内容随后异步渲染：先轮询节点存在，再在轮询外断言，避免把「还没画出来」误判为失败。
        composeRule.waitForNode(hasTestTag("purchase_local_panel"), timeoutMillis = 10_000L)
        composeRule.onNodeWithTag("purchase_local_panel").assertIsDisplayed()
        composeRule.waitForNode(hasTestTag("purchase_config_guide"), timeoutMillis = 10_000L)
        composeRule.onNodeWithTag("purchase_config_guide").assertIsDisplayed()
    }

    @Test
    fun configured_decisionWatchDispositionAndChannelJump() {
        runBlocking {
            container.preferencesRepository.updateL2Config("https://api.example.com/v1", "demo-model")
            secretStore.write("sk-test-key")
        }
        val inner = """
            {"summary":"优先补常回购的面包。",
            "groupBuyDecisions":[{"activityId":"$activityId","verdict":"RECOMMEND","reason":"本周团购划算","suggestedItems":["全麦面包"]}],
            "purchaseSuggestions":[{"merchantId":"$merchantId","reason":"面包快吃完了","targetPriceNote":"15 元以内"}],
            "openInspirations":[]}
        """.trimIndent()
        transport.response = openAiBody(inner)

        composeRule.setContent { com.campuseats.ui.CampusEatsApp(container = container) }

        composeRule.onNodeWithTag("tab_GROUP_BUYS").performClick()
        composeRule.waitForTag("group_subtab_PANTRY").performClick()
        composeRule.waitForTag("purchase_entry_pantry").performClick()

        // 等节点出现用非抛异常的轮询：把断言塞进 waitUntil 会在首次轮询就抛错，
        // 结果看似「断言失败」，实际只是弹层还没渲染完。CI 机器较慢，给到 30s。
        composeRule.waitForNode(hasTestTag("purchase_advice_sheet"), timeoutMillis = 30_000L)
        composeRule.waitForNode(hasTestTag("purchase_decision_$activityId"), timeoutMillis = 30_000L)
        composeRule.onNodeWithTag("purchase_decision_$activityId").performScrollTo().assertIsDisplayed()
        // 决策卡片实时展示活动当前状态，生成时间随建议元信息一并展示。
        composeRule.onNodeWithTag("decision_state_$activityId").assertIsDisplayed()
        composeRule.onNodeWithText("正在接单").assertIsDisplayed()

        composeRule.onNodeWithTag("decision_watch_$activityId").performScrollTo().performClick()
        composeRule.waitUntil(timeoutMillis = 10_000L) {
            runBlocking {
                container.groupBuyRepository.getAllActivities().first().disposition == GroupBuyDisposition.WATCHING
            }
        }

        composeRule.onNodeWithTag("decision_channel_$activityId").performScrollTo().performClick()
        composeRule.waitUntil(timeoutMillis = 10_000L) { fakeLaunch.openedUris.isNotEmpty() }
        assertThat(fakeLaunch.openedUris.first().uri).contains("weidian.com")
    }

    @Test
    fun upcomingPreview_decisionCardShowsPreviewStateAndGeneratedAt() {
        val preview = runBlocking {
            container.groupBuyRepository.upsert(
                GroupBuyActivityDraft(
                    merchantId = merchantId,
                    activityMode = GroupBuyActivityMode.ONLINE_GROUP_BUY,
                    openAtEpochMillis = clock.nowEpochMillis() + 24 * 60 * 60_000L,
                    summary = "明天贝果预告 12 元",
                    disposition = GroupBuyDisposition.PENDING,
                ),
            )
        }
        runBlocking {
            container.preferencesRepository.updateL2Config("https://api.example.com/v1", "demo-model")
            secretStore.write("sk-test-key")
        }
        val inner = """
            {"summary":"预告可先对比。",
            "groupBuyDecisions":[{"activityId":"${preview.id}","verdict":"WATCH","reason":"预告价划算","suggestedItems":["贝果"]}],
            "purchaseSuggestions":[],"openInspirations":[]}
        """.trimIndent()
        transport.response = openAiBody(inner)

        composeRule.setContent { com.campuseats.ui.CampusEatsApp(container = container) }

        composeRule.onNodeWithTag("tab_GROUP_BUYS").performClick()
        composeRule.waitForTag("group_subtab_PANTRY").performClick()
        composeRule.waitForTag("purchase_entry_pantry").performClick()

        composeRule.waitForNode(hasTestTag("purchase_decision_${preview.id}"), timeoutMillis = 30_000L)
        // 预告决策卡片展示待开团状态，并保留建议生成时间。
        composeRule.onNodeWithTag("decision_state_${preview.id}").assertIsDisplayed()
        composeRule.onNodeWithText("待开团预告").assertIsDisplayed()
        composeRule.waitForTag("purchase_advice_generated_at").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun pendingOnlineGroup_showsGuideBarOnGroupSubtab() {
        composeRule.setContent { com.campuseats.ui.CampusEatsApp(container = container) }

        composeRule.onNodeWithTag("tab_GROUP_BUYS").performClick()
        composeRule.onNodeWithTag("group_subtab_GROUP").performClick()

        composeRule.waitForTag("purchase_entry_group").assertIsDisplayed()
        composeRule.onNodeWithTag("purchase_entry_group").performClick()
        composeRule.waitForTag("purchase_advice_sheet").assertIsDisplayed()
    }

    @Test
    fun reopenSheetWithinDayReusesPersistedResultWithoutLoadingState() {
        runBlocking {
            container.preferencesRepository.updateL2Config("https://api.example.com/v1", "demo-model")
            secretStore.write("sk-test-key")
        }
        val inner = """
            {"summary":"优先补常回购的面包。",
            "groupBuyDecisions":[{"activityId":"$activityId","verdict":"RECOMMEND","reason":"本周团购划算","suggestedItems":["全麦面包"]}],
            "purchaseSuggestions":[{"merchantId":"$merchantId","reason":"面包快吃完了","targetPriceNote":"15 元以内"}],
            "openInspirations":[]}
        """.trimIndent()
        transport.response = openAiBody(inner)

        composeRule.setContent { com.campuseats.ui.CampusEatsApp(container = container) }

        composeRule.onNodeWithTag("tab_GROUP_BUYS").performClick()
        composeRule.waitForTag("group_subtab_PANTRY").performClick()
        composeRule.waitForTag("purchase_entry_pantry").performClick()
        composeRule.waitUntil(timeoutMillis = 5_000L) { transport.requests.isNotEmpty() }
        composeRule.waitForNode(hasText(SUMMARY_TEXT), timeoutMillis = 10_000L)
        composeRule.onNodeWithText(SUMMARY_TEXT).assertExists()

        // 注意：共享 fake 传输还会被首页每日推荐在挂载时调用一次，基线次数不为 1；
        // 当日再次打开命中持久化结果，只要求相对基线不新增模型调用。
        val callsBeforeReopen = transport.callCount
        composeRule.onNodeWithText("关闭").performClick()
        composeRule.waitForTag("purchase_entry_pantry").performClick()

        // 当日再次打开命中持久化结果：不新增模型调用，也不出现加载态文案。
        composeRule.waitForNode(hasText(SUMMARY_TEXT), timeoutMillis = 10_000L)
        composeRule.onNodeWithText(SUMMARY_TEXT).assertExists()
        assertThat(transport.callCount).isEqualTo(callsBeforeReopen)
        composeRule.onNodeWithText("正在整理采购建议…").assertDoesNotExist()
    }

    @Test
    fun demandInput_carriesOneShotDemandIntoRequest() {
        runBlocking {
            container.preferencesRepository.updateL2Config("https://api.example.com/v1", "demo-model")
            secretStore.write("sk-test-key")
        }
        transport.response = openAiBody(
            """{"summary":"优先补常回购的面包。","groupBuyDecisions":[],
            "purchaseSuggestions":[{"merchantId":"$merchantId","reason":"面包快吃完了","targetPriceNote":null}],
            "openInspirations":[]}""".trimIndent(),
        )

        composeRule.setContent { com.campuseats.ui.CampusEatsApp(container = container) }

        composeRule.onNodeWithTag("tab_GROUP_BUYS").performClick()
        composeRule.waitForTag("group_subtab_PANTRY").performClick()
        composeRule.waitForTag("purchase_entry_pantry").performClick()
        composeRule.waitUntil(timeoutMillis = 5_000L) { transport.requests.isNotEmpty() }

        composeRule.waitForTag("purchase_advice_generated_at")
        composeRule.onNodeWithTag("purchase_demand_input").performTextInput("想补点燕麦")
        composeRule.onNodeWithTag("purchase_regenerate").performClick()
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            transport.requests.any { it.userText.contains("想补点燕麦") }
        }
        assertThat(transport.requests.any { it.userText.contains("想补点燕麦") }).isTrue()

        // 首次自动请求也有生成时间，先等本次需求回显，才能确定看到的是重新生成的建议。
        composeRule.waitForNode(hasTestTag("purchase_advice_demand") and hasText("本次需求：想补点燕麦"))
        composeRule.onNodeWithTag("purchase_advice_demand").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("本次需求：想补点燕麦").assertIsDisplayed()
        composeRule.waitForTag("purchase_advice_generated_at").performScrollTo().assertIsDisplayed()
    }

    private fun openPurchaseSheet() {
        composeRule.setContent { com.campuseats.ui.CampusEatsApp(container = container) }

        composeRule.onNodeWithTag("tab_GROUP_BUYS").performClick()
        composeRule.waitForTag("group_subtab_PANTRY").performClick()
        composeRule.waitForTag("purchase_entry_pantry").performClick()
        composeRule.waitForTag("purchase_advice_sheet").assertIsDisplayed()
    }

    /** 弹层内概览条的展开按钮；弹层背后的囤货页也挂同一概览条，故按卡片祖先定位。 */
    private fun sheetBarToggle() =
        composeRule.onNode(
            hasTestTag("space_overview_toggle")
                .and(hasAnyAncestor(hasTestTag("purchase_space_overview_bar"))),
        )

    @Test
    fun collapsedByDefault_overviewBarVisible_editorNodesAbsent() {
        openPurchaseSheet()

        composeRule.onNodeWithTag("purchase_space_overview_bar").assertIsDisplayed()
        sheetBarToggle().assertIsDisplayed()
        // 未展开时编辑器节点不存在，不占用额外高度。
        composeRule.onNodeWithTag("space_zone_FRIDGE").assertDoesNotExist()
        composeRule.onNodeWithTag("space_zone_ROOM_TEMP").assertDoesNotExist()
        composeRule.onNodeWithTag("space_zone_FREEZER").assertDoesNotExist()
    }

    @Test
    fun expandOverview_showsThreeZoneEditorWithStatusChips() {
        openPurchaseSheet()

        sheetBarToggle().performClick()

        composeRule.waitForTag("space_zone_ROOM_TEMP").assertIsDisplayed()
        composeRule.onNodeWithTag("space_zone_FRIDGE").assertIsDisplayed()
        composeRule.onNodeWithTag("space_zone_FREEZER").assertIsDisplayed()
        composeRule.onNodeWithTag("space_status_FRIDGE_PLENTY").assertIsDisplayed()
        composeRule.onNodeWithTag("space_editor_toggle_FRIDGE").assertIsDisplayed()
    }

    @Test
    fun saveStatus_persistsToRepository() {
        openPurchaseSheet()

        sheetBarToggle().performClick()
        composeRule.onNodeWithTag("space_status_FRIDGE_PLENTY").performClick()

        composeRule.waitUntil {
            runBlocking {
                container.preferencesRepository.observePreferences().first()
                    .pantrySpace[PantryStorageType.FRIDGE]?.status == PantrySpaceStatus.PLENTY
            }
        }
        // 概览条回显：保存后对应状态 chip 立即选中，无需退出视图。
        composeRule.onNodeWithTag("space_status_FRIDGE_PLENTY").assertIsSelected()
        val prefs = runBlocking { container.preferencesRepository.observePreferences().first() }
        assertThat(prefs.pantrySpace[PantryStorageType.FRIDGE]?.status).isEqualTo(PantrySpaceStatus.PLENTY)
    }

    @Test
    fun saveCapAndNote_persistsAndContextReadsNewConfig() {
        runBlocking {
            container.preferencesRepository.updateL2Config("https://api.example.com/v1", "demo-model")
            secretStore.write("sk-test-key")
        }
        transport.response = openAiBody(
            """{"summary":"优先补常回购的面包。","groupBuyDecisions":[],
            "purchaseSuggestions":[{"merchantId":"$merchantId","reason":"面包快吃完了","targetPriceNote":null}],
            "openInspirations":[]}""".trimIndent(),
        )

        openPurchaseSheet()

        sheetBarToggle().performClick()
        composeRule.onNodeWithTag("space_editor_toggle_FRIDGE").performClick()
        composeRule.onNodeWithTag("space_cap_input_FRIDGE").performTextInput("6")
        composeRule.onNodeWithTag("space_cap_save_FRIDGE").performClick()
        composeRule.onNodeWithTag("space_note_input_FRIDGE").performTextInput("剩一格冷藏层")
        composeRule.onNodeWithTag("space_note_save_FRIDGE").performClick()

        composeRule.waitUntil {
            runBlocking {
                val prefs = container.preferencesRepository.observePreferences().first()
                prefs.pantrySpace[PantryStorageType.FRIDGE]?.softItemCap == 6 &&
                    prefs.pantrySpace[PantryStorageType.FRIDGE]?.capacityNote == "剩一格冷藏层"
            }
        }
        val prefs = runBlocking { container.preferencesRepository.observePreferences().first() }
        assertThat(prefs.pantrySpace[PantryStorageType.FRIDGE]?.softItemCap).isEqualTo(6)
        assertThat(prefs.pantrySpace[PantryStorageType.FRIDGE]?.capacityNote).isEqualTo("剩一格冷藏层")

        // 探针：聚合快照流应已读到刚保存的上限与备注。
        val freshSnapshot = runBlocking { container.pantrySpaceInflightService.observeSnapshot().first() }
        val fridgeZone = freshSnapshot.zones.first { it.storageType == PantryStorageType.FRIDGE }
        assertThat(fridgeZone.softItemCap).isEqualTo(6)
        assertThat(fridgeZone.capacityNote).isEqualTo("剩一格冷藏层")

        // 重新生成仍可用，且后续建议上下文读取到刚保存的上限与备注。
        val requestCountBefore = transport.requests.size
        composeRule.onNodeWithTag("purchase_regenerate").performClick()
        composeRule.waitUntil(timeoutMillis = 5_000L) { transport.requests.size > requestCountBefore }
        val lastRequest = transport.requests.last()
        assertThat(lastRequest.userText).contains("上限 6 份")
        assertThat(lastRequest.userText).contains("剩一格冷藏层")
    }

    @Test
    fun collapseOverview_hidesZoneEditorNodes() {
        openPurchaseSheet()

        sheetBarToggle().performClick()
        composeRule.waitForTag("space_zone_FRIDGE").assertIsDisplayed()

        sheetBarToggle().performClick()
        composeRule.onNodeWithTag("space_zone_FRIDGE").assertDoesNotExist()
        composeRule.onNodeWithTag("space_zone_ROOM_TEMP").assertDoesNotExist()
        composeRule.onNodeWithTag("space_zone_FREEZER").assertDoesNotExist()
    }

    private companion object {
        const val SUMMARY_TEXT = "优先补常回购的面包。"
    }
}
