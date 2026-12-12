package com.campuseats.ui

import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.datastore.core.DataStoreFactory
import androidx.datastore.core.okio.OkioStorage
import androidx.datastore.preferences.core.PreferencesSerializer
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.campuseats.core.AppContainer
import com.campuseats.parser.StoredKeywordList
import com.campuseats.parser.WatchSourceType
import com.campuseats.storage.CaptureLeadSource
import com.campuseats.storage.ChannelEntryDraft
import com.campuseats.storage.LeadSlot
import com.campuseats.storage.PantryItemDraft
import com.campuseats.storage.PantryStorageType
import com.campuseats.storage.WatchSource
import com.campuseats.testutil.TestFixtures
import com.campuseats.testutil.UiResourceLifecycleRule
import com.campuseats.testutil.uiTestRuleChain
import com.campuseats.ui.merchant.MerchantDetailScreen
import com.campuseats.storage.ChannelPlatform
import com.campuseats.storage.MerchantDraft
import com.campuseats.storage.SupplyMode
import com.campuseats.storage.UserPreferencesRepository
import com.campuseats.storage.db.CampusEatsDatabase
import com.campuseats.testutil.FakeClock
import com.campuseats.testutil.FakeExternalLaunchPort
import com.campuseats.testutil.waitForNode
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import okio.FileSystem
import okio.Path.Companion.toOkioPath
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class GroupSourceUiTest {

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
        val prefsDir = tempFolder.newFolder("group_source_prefs")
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

    private fun sources() = runBlocking { container.watchSourceRepository.observeAll().first() }

    private fun merchants() = runBlocking { container.merchantRepository.observeMerchants().first() }

    private fun seedMerchant(name: String, rawTarget: String): String = runBlocking {
        val profile = container.merchantRepository.createMerchant(
            MerchantDraft(
                name = name,
                supplyMode = SupplyMode.CAMPUS_GROUP_MEAL,
                channels = listOf(
                    ChannelEntryDraft(
                        platform = ChannelPlatform.WECHAT_GROUP,
                        rawTarget = rawTarget,
                        isPreferred = true,
                    ),
                ),
            ),
        )
        profile.merchant.id
    }

    private fun openMerchantDetail(name: String) {
        composeRule.onNodeWithTag("tab_MERCHANTS").performClick()
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithText(name).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText(name).performScrollTo().performClick()
    }

    @Test
    fun detailSourceAddsAndTogglesSource() = runBlocking {
        seedMerchant("团餐店", "栗子泥面包团")

        composeRule.setContent { CampusEatsApp(container = container) }
        openMerchantDetail("团餐店")

        // 空区块：发团来源（0）。预订窗口卡片在来源区块之上，需先滚到该区块。
        composeRule.onNodeWithTag("detail_source_section").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("发团来源（0）").performScrollTo().assertIsDisplayed()

        // 新增一条发团来源
        composeRule.onNodeWithTag("detail_add_source_button").performScrollTo().performClick()
        composeRule.onNodeWithTag("detail_source_name_input").performTextInput("午团群")
        composeRule.onNodeWithTag("detail_source_add_confirm").performClick()
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithText("午团群").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText("发团来源（1）").performScrollTo().assertIsDisplayed()

        // 卡片开关即时启停：轮询仓储直到启停态落库，避免异步写库未落地时读到旧快照。
        composeRule.onNodeWithTag("detail_source_switch_0").performScrollTo().performClick()
        composeRule.mainClock.advanceTimeBy(500L)
        composeRule.waitForIdle()

        composeRule.waitUntil(timeoutMillis = 5_000L) {
            sources().singleOrNull()?.enabled == false
        }

        val after = sources().single()
        // 未被合并语义误路由到卡片行：编辑弹窗不应弹出。
        val editDialogOpen = composeRule
            .onAllNodesWithTag("detail_source_edit_name_input")
            .fetchSemanticsNodes().isNotEmpty()
        assertThat(editDialogOpen).isFalse()
        assertThat(after.enabled).isFalse()
    }

    @Test
    fun detailSourceEditRenamesAndUpdatesKeywords(): Unit = runBlocking {
        seedMerchant("团餐店", "栗子泥面包团")

        composeRule.setContent { CampusEatsApp(container = container) }
        openMerchantDetail("团餐店")

        composeRule.onNodeWithTag("detail_add_source_button").performScrollTo().performClick()
        composeRule.onNodeWithTag("detail_source_name_input").performTextInput("午团群")
        composeRule.onNodeWithTag("detail_source_add_confirm").performClick()
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithText("午团群").fetchSemanticsNodes().isNotEmpty()
        }

        // 点卡片打开编辑弹窗：改名 + 专属屏蔽词
        composeRule.onNodeWithTag("detail_source_card_0").performScrollTo()
        composeRule.onNodeWithTag("detail_source_card_0").performSemanticsAction(SemanticsActions.OnClick)
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("detail_source_edit_name_input")
            .performTextReplacement("晚团群")
        composeRule.onNodeWithTag("detail_source_edit_block_input")
            .performTextReplacement("外卖红包")
        composeRule.onNodeWithTag("detail_source_edit_save").performClick()
        composeRule.waitForIdle()

        composeRule.waitUntil(timeoutMillis = 5_000L) {
            val source = sources().singleOrNull()
            source?.sourceName == "晚团群" && source.keywordList.block == listOf("外卖红包")
        }

        val source = sources().single()
        assertThat(source.sourceName).isEqualTo("晚团群")
        assertThat(source.keywordList.block).containsExactly("外卖红包")
    }

    @Test
    fun detailSourceDeleteRemovesSource() = runBlocking {
        seedMerchant("团餐店", "栗子泥面包团")

        composeRule.setContent { CampusEatsApp(container = container) }
        openMerchantDetail("团餐店")

        composeRule.onNodeWithTag("detail_add_source_button").performScrollTo().performClick()
        composeRule.onNodeWithTag("detail_source_name_input").performTextInput("午团群")
        composeRule.onNodeWithTag("detail_source_add_confirm").performClick()
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithText("午团群").fetchSemanticsNodes().isNotEmpty()
        }

        composeRule.onNodeWithTag("detail_source_card_0").performScrollTo()
        composeRule.onNodeWithTag("detail_source_card_0").performSemanticsAction(SemanticsActions.OnClick)
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("detail_source_edit_delete").performClick()
        composeRule.waitForIdle()

        composeRule.waitUntil(timeoutMillis = 5_000L) { sources().isEmpty() }
        assertThat(sources()).isEmpty()
    }

    @Test
    fun detailSourceAddedSyncsToSettingsOverview(): Unit = runBlocking {
        seedMerchant("团餐店", "栗子泥面包团")

        composeRule.setContent { CampusEatsApp(container = container) }
        openMerchantDetail("团餐店")

        composeRule.onNodeWithTag("detail_add_source_button").performScrollTo().performClick()
        composeRule.onNodeWithTag("detail_source_name_input").performTextInput("午团群")
        composeRule.onNodeWithTag("detail_source_add_confirm").performClick()
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithText("午团群").fetchSemanticsNodes().isNotEmpty()
        }

        // 确认新增弹窗已关闭，再返回我的 → 通知监听设置
        composeRule.onNodeWithTag("detail_source_add_confirm").assertDoesNotExist()
        composeRule.onNodeWithContentDescription("返回").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("tab_PROFILE").assertIsDisplayed()
            .performSemanticsAction(SemanticsActions.OnClick)
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("profile_notify").performScrollTo().performClick()
        // 总览与详情页共享同一仓库，新增来源应同步出现在总览列表
        composeRule.waitForNode(hasText("午团群"), timeoutMillis = 5_000L)
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            sources().any { it.sourceName == "午团群" }
        }
        assertThat(sources().map { it.sourceName }).contains("午团群")
    }

    @Test
    fun editorPlainGroupChannelDefaultsCheckedAndBindsOnSave() {
        composeRule.setContent { CampusEatsApp(container = container) }
        composeRule.onNodeWithText("添加第一家商家").performScrollTo().performClick()
        composeRule.onNodeWithTag("merchant_name_input").performTextInput("新店团餐")

        composeRule.onNodeWithTag("channel_0_platform_WECHAT_GROUP").performScrollTo().performClick()
        composeRule.onNodeWithTag("channel_0_target_input").performTextInput("栗子泥面包团")
        // 纯群名微信群入口默认勾选联动
        composeRule.onNodeWithTag("channel_0_bind_source").performScrollTo().assertIsDisplayed()

        composeRule.onNodeWithTag("save_merchant_button").performClick()
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            runBlocking { container.merchantRepository.observeMerchants().first().isNotEmpty() }
        }
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            runBlocking { container.watchSourceRepository.observeAll().first().isNotEmpty() }
        }

        val stored = merchants()
        assertThat(stored).hasSize(1)
        assertThat(stored.single().channels.single().rawTarget).isEqualTo("栗子泥面包团")
        assertThat(sources()).hasSize(1)
        assertThat(sources().single().sourceName).isEqualTo("栗子泥面包团")
    }

    @Test
    fun editorMiniProgramTokenIsNotAutoChecked() {
        composeRule.setContent { CampusEatsApp(container = container) }
        composeRule.onNodeWithText("添加第一家商家").performScrollTo().performClick()
        composeRule.onNodeWithTag("merchant_name_input").performTextInput("口令面包店")

        composeRule.onNodeWithTag("channel_0_platform_WECHAT_GROUP").performScrollTo().performClick()
        composeRule.onNodeWithTag("channel_0_target_input")
            .performTextInput("#小程序://面包店/demo")

        composeRule.onNodeWithTag("save_merchant_button").performClick()
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            runBlocking { container.merchantRepository.observeMerchants().first().isNotEmpty() }
        }

        // 小程序口令不自动勾选联动：保存后不产生发团来源
        assertThat(sources()).isEmpty()
    }

    @Test
    fun editorHttpUrlIsNotAutoChecked() {
        composeRule.setContent { CampusEatsApp(container = container) }
        composeRule.onNodeWithText("添加第一家商家").performScrollTo().performClick()
        composeRule.onNodeWithTag("merchant_name_input").performTextInput("网址面包店")

        composeRule.onNodeWithTag("channel_0_platform_WECHAT_GROUP").performScrollTo().performClick()
        composeRule.onNodeWithTag("channel_0_target_input")
            .performTextInput("https://example.com/group/123")

        composeRule.onNodeWithTag("save_merchant_button").performClick()
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            runBlocking { container.merchantRepository.observeMerchants().first().isNotEmpty() }
        }

        // http(s) 网址不自动勾选联动：保存后不产生发团来源
        assertThat(sources()).isEmpty()
    }

    @Test
    fun isolatedDetailSwitchFiresToggleCallback() {
        var toggled: Pair<String, Boolean>? = null
        val source = WatchSource(
            id = "w-1",
            merchantId = "m-1",
            sourceName = "午团群",
            sourceType = WatchSourceType.GROUP_CHAT,
            enabled = true,
            keywordList = StoredKeywordList(),
            createdAtEpochMillis = 1L,
        )
        composeRule.setContent {
            MerchantDetailScreen(
                profile = TestFixtures.merchantProfile(id = "m-1", name = "团餐店"),
                onBack = {},
                onEdit = {},
                onUpdateStance = {},
                onToggleArchive = {},
                onSoftDelete = {},
                onLaunchChannel = {},
                onLaunchNoteUrl = {},
                watchSources = listOf(source),
                onToggleWatchSource = { id, enabled -> toggled = id to enabled },
            )
        }
        composeRule.onNodeWithTag("detail_source_switch_0").performScrollTo().performClick()
        assertThat(toggled).isEqualTo("w-1" to false)
    }

    @Test
    fun shellShowsNoLegacyWatchLabel() = runBlocking {
        seedMerchant("老店", "旧群名")
        composeRule.setContent { CampusEatsApp(container = container) }
        composeRule.onNodeWithTag("tab_MERCHANTS").performClick()
        composeRule.onNodeWithTag("tab_PROFILE").performClick()
        assertThat(composeRule.onAllNodesWithText("特别关注").fetchSemanticsNodes()).isEmpty()
    }

    private fun todayEpochDay(): Int =
        Instant.ofEpochMilli(clock.nowEpochMillis()).atZone(ZoneId.of("Asia/Shanghai"))
            .toLocalDate().toEpochDay().toInt()

    private fun tomorrowEpochDay(): Int = todayEpochDay() + 1

    @Test
    fun emptySourceBlockCollapsesByDefaultAndExpandsOnDemand(): Unit = runBlocking {
        seedMerchant("团餐店", "栗子泥面包团")

        composeRule.setContent { CampusEatsApp(container = container) }
        openMerchantDetail("团餐店")

        // 空来源区块：标题入口保留，空态正文默认收起不可见
        composeRule.onNodeWithTag("detail_source_section").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("发团来源（0）").assertIsDisplayed()
        composeRule
            .onNodeWithText("尚未绑定发团来源；绑定后该群 / 客服的开团消息可直接生成今日活动。")
            .assertDoesNotExist()

        composeRule.onNodeWithTag("detail_source_expand").performScrollTo().performClick()
        composeRule
            .onNodeWithText("尚未绑定发团来源；绑定后该群 / 客服的开团消息可直接生成今日活动。")
            .performScrollTo()
            .assertIsDisplayed()
    }

    @Test
    fun emptyPantryBlockCollapsesByDefaultAndExpandsOnDemand(): Unit = runBlocking {
        seedMerchant("团餐店", "栗子泥面包团")

        composeRule.setContent { CampusEatsApp(container = container) }
        openMerchantDetail("团餐店")

        // 空库存区块：标题入口保留，空态正文默认收起不可见
        composeRule.onNodeWithTag("detail_pantry_section").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("当前库存（0）").assertIsDisplayed()
        composeRule
            .onNodeWithText("这家商家还没有在库批次，到货后可按批次录入。")
            .assertDoesNotExist()

        composeRule.onNodeWithTag("detail_pantry_expand").performScrollTo().performClick()
        composeRule
            .onNodeWithText("这家商家还没有在库批次，到货后可按批次录入。")
            .performScrollTo()
            .assertIsDisplayed()
    }

    @Test
    fun nonEmptySourceAndPantryBlocksVisibleByDefault(): Unit = runBlocking {
        val merchantId = seedMerchant("团餐店", "栗子泥面包团")
        container.watchSourceRepository.save(
            merchantId = merchantId,
            sourceName = "午团群",
            sourceType = WatchSourceType.GROUP_CHAT,
        )
        container.pantryRepository.upsert(
            PantryItemDraft(
                merchantId = merchantId,
                itemName = "双拼饭",
                quantity = 2,
                unit = "份",
                storageType = PantryStorageType.ROOM_TEMP,
            ),
        )

        composeRule.waitUntil(timeoutMillis = 5_000L) { sources().isNotEmpty() }
        composeRule.setContent { CampusEatsApp(container = container) }
        openMerchantDetail("团餐店")

        // 已有内容的区块默认展开：来源卡片与库存条目直接可见
        composeRule.onNodeWithText("午团群").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("双拼饭").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun bindingCustomerServiceSourceKeepsExistingAlias(): Unit = runBlocking {
        val merchantId = container.merchantRepository.createMerchant(
            MerchantDraft(
                name = "团餐店",
                supplyMode = SupplyMode.CAMPUS_GROUP_MEAL,
                aliases = listOf("老店别名"),
                channels = listOf(
                    ChannelEntryDraft(
                        platform = ChannelPlatform.WECHAT_GROUP,
                        rawTarget = "栗子泥面包团",
                        isPreferred = true,
                    ),
                ),
            ),
        ).merchant.id

        composeRule.setContent { CampusEatsApp(container = container) }
        openMerchantDetail("团餐店")

        // 从详情新增一条私聊 / 客服来源：只写来源记录，不得覆盖既有别名
        composeRule.onNodeWithTag("detail_add_source_button").performScrollTo().performClick()
        composeRule.onNodeWithTag("detail_source_type_MERCHANT_DM").performClick()
        composeRule.onNodeWithTag("detail_source_name_input").performTextInput("客服小王")
        composeRule.onNodeWithTag("detail_source_add_confirm").performClick()

        composeRule.waitUntil(timeoutMillis = 5_000L) {
            sources().any { it.sourceName == "客服小王" }
        }

        val stored = merchants().single().merchant
        assertThat(stored.aliases).containsExactly("老店别名")
        assertThat(sources().single().sourceName).isEqualTo("客服小王")
    }

    @Test
    fun settingsToggleMatchesDetailStateAcrossPages(): Unit = runBlocking {
        val merchantId = seedMerchant("团餐店", "栗子泥面包团")
        container.watchSourceRepository.save(
            merchantId = merchantId,
            sourceName = "午团群",
            sourceType = WatchSourceType.GROUP_CHAT,
        )

        composeRule.setContent { CampusEatsApp(container = container) }
        openMerchantDetail("团餐店")
        composeRule.onNodeWithTag("detail_source_switch_0").performScrollTo().assertIsDisplayed()

        // 到设置总览关闭该来源
        composeRule.onNodeWithContentDescription("返回").performClick()
        composeRule.onNodeWithTag("tab_PROFILE").performClick()
        composeRule.onNodeWithTag("profile_notify").performScrollTo().performClick()
        val source = sources().single()
        composeRule.onNodeWithTag("watch_toggle_${source.id.hashCode()}").performScrollTo().performClick()
        composeRule.waitUntil(timeoutMillis = 5_000L) { sources().single().enabled == false }

        // 返回商家详情：同一仓储，详情开关应同步为关闭态
        composeRule.onNodeWithContentDescription("返回").performClick()
        composeRule.onNodeWithTag("tab_MERCHANTS").performClick()
        openMerchantDetail("团餐店")
        composeRule.waitUntil(timeoutMillis = 5_000L) { sources().single().enabled == false }
        assertThat(sources().single().enabled).isFalse()
    }

    @Test
    fun settingsRowJumpOpensMerchantDetail(): Unit = runBlocking {
        val merchantId = seedMerchant("团餐店", "栗子泥面包团")
        container.watchSourceRepository.save(
            merchantId = merchantId,
            sourceName = "午团群",
            sourceType = WatchSourceType.GROUP_CHAT,
        )

        composeRule.setContent { CampusEatsApp(container = container) }
        composeRule.onNodeWithTag("tab_PROFILE").performClick()
        composeRule.onNodeWithTag("profile_notify").performScrollTo().performClick()
        composeRule.waitForNode(hasText("午团群"), timeoutMillis = 5_000L)

        val source = sources().single()
        composeRule.onNodeWithTag("watch_open_${source.id.hashCode()}")
            .performScrollTo()
            .performClick()

        // 总览跳转进入对应商家详情
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithTag("detail_source_section").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText("团餐店").assertIsDisplayed()
    }

    @Test
    fun leadConvertWithoutAliasConfirmDoesNotWriteAlias(): Unit = runBlocking {
        val merchantId = seedMerchant("团餐店", "栗子泥面包团")
        val lead = container.captureLeadRepository.createLead(
            source = CaptureLeadSource.SHARE_TEXT,
            rawText = "双拼 13.8 元 群里接龙",
            candidateMerchantName = "候选店名",
            slots = listOf(LeadSlot(dateEpochDay = todayEpochDay().toLong(), pickupMinuteOfDay = 12 * 60)),
        )

        composeRule.setContent { CampusEatsApp(container = container) }
        composeRule.onNodeWithTag("tab_GROUP_BUYS").performClick()
        composeRule.onNodeWithTag("lead_convert_0").performScrollTo().performClick()

        // 别名勾选默认关闭：绑定商家后不把候选名写进别名
        composeRule.onNodeWithTag("lead_merchant_picker_bind_alias").assertIsDisplayed()
        composeRule.onNodeWithTag("lead_merchant_picker_row_$merchantId").performClick()

        composeRule.waitUntil(timeoutMillis = 5_000L) {
            runBlocking {
                container.captureLeadRepository.getLead(lead.id)?.status !=
                    com.campuseats.storage.CaptureLeadStatus.PENDING
            }
        }
        assertThat(merchants().single().merchant.aliases).isEmpty()
    }

    @Test
    fun leadConvertWithAliasConfirmWritesAlias(): Unit = runBlocking {
        val merchantId = seedMerchant("团餐店", "栗子泥面包团")
        val lead = container.captureLeadRepository.createLead(
            source = CaptureLeadSource.SHARE_TEXT,
            rawText = "双拼 13.8 元 群里接龙",
            candidateMerchantName = "候选店名",
            slots = listOf(LeadSlot(dateEpochDay = todayEpochDay().toLong(), pickupMinuteOfDay = 12 * 60)),
        )

        composeRule.setContent { CampusEatsApp(container = container) }
        composeRule.onNodeWithTag("tab_GROUP_BUYS").performClick()
        composeRule.onNodeWithTag("lead_convert_0").performScrollTo().performClick()

        // 显式勾选「把候选名记为商家别名」后才写入
        composeRule.onNodeWithTag("lead_merchant_picker_bind_alias").performClick()
        composeRule.onNodeWithTag("lead_merchant_picker_row_$merchantId").performClick()

        composeRule.waitUntil(timeoutMillis = 5_000L) {
            runBlocking {
                container.captureLeadRepository.getLead(lead.id)?.status !=
                    com.campuseats.storage.CaptureLeadStatus.PENDING
            }
        }
        assertThat(merchants().single().merchant.aliases).containsExactly("候选店名")
    }

    @Test
    fun dmLeadBoundToMerchant_persistsActivityAndSessionSource_withoutAlias(): Unit = runBlocking {
        val merchantId = seedMerchant("团餐店", "栗子泥面包团")
        val lead = container.captureLeadRepository.createLead(
            source = CaptureLeadSource.NOTIFICATION,
            rawText = "客服小王：明天 11:30 截单，12:00 开团",
            candidateMerchantName = "客服小王",
            slots = listOf(
                LeadSlot(
                    dateEpochDay = tomorrowEpochDay().toLong(),
                    openMinuteOfDay = 12 * 60,
                    cutoffMinuteOfDay = 11 * 60 + 30,
                ),
            ),
        )
        // 捕获审计把线索挂回到收到通知的会话标题，绑定来源时沿用同一会话口径。
        container.captureAuditLogRepository.record(
            sourceName = "WECHAT_GROUP",
            channelId = null,
            title = "客服小王",
            bodyPreview = "客服小王：明天 11:30 截单，12:00 开团",
            outcome = "LeadCreated",
            cleaned = false,
            leadId = lead.id,
        )

        composeRule.setContent { CampusEatsApp(container = container) }
        composeRule.onNodeWithTag("tab_GROUP_BUYS").performClick()
        composeRule.onNodeWithTag("lead_convert_0").performScrollTo().performClick()

        // 别名勾选默认关闭：绑定商家 / 来源不会把客服名写成别名。
        composeRule.onNodeWithTag("lead_merchant_picker_bind_alias").assertIsDisplayed()
        composeRule.onNodeWithTag("lead_merchant_picker_row_$merchantId").performClick()

        composeRule.waitUntil(timeoutMillis = 5_000L) {
            runBlocking {
                container.captureLeadRepository.getLead(lead.id)?.status !=
                    com.campuseats.storage.CaptureLeadStatus.PENDING
            }
        }
        val activities = runBlocking { container.groupBuyRepository.observeActivities().first() }
        assertThat(activities).hasSize(1)
        assertThat(activities.single().merchantId).isEqualTo(merchantId)
        // 线索场次里明确写出的截单时间随活动保留。
        assertThat(activities.single().cutoffAtEpochMillis)
            .isEqualTo(Instant.parse("2025-10-10T03:30:00Z").toEpochMilli())
        assertThat(sources().single().sourceName).isEqualTo("客服小王")
        assertThat(merchants().single().merchant.aliases).isEmpty()
    }

    @Test
    fun dmLeadAliasConfirm_writesServiceHandleAsAlias(): Unit = runBlocking {
        val merchantId = seedMerchant("团餐店", "栗子泥面包团")
        val lead = container.captureLeadRepository.createLead(
            source = CaptureLeadSource.NOTIFICATION,
            rawText = "客服小王：明天 11:30 截单，12:00 开团",
            candidateMerchantName = "客服小王",
            slots = listOf(
                LeadSlot(
                    dateEpochDay = tomorrowEpochDay().toLong(),
                    openMinuteOfDay = 12 * 60,
                    cutoffMinuteOfDay = 11 * 60 + 30,
                ),
            ),
        )

        composeRule.setContent { CampusEatsApp(container = container) }
        composeRule.onNodeWithTag("tab_GROUP_BUYS").performClick()
        composeRule.onNodeWithTag("lead_convert_0").performScrollTo().performClick()

        // 显式勾选确认后，客服名才作为别名写入。
        composeRule.onNodeWithTag("lead_merchant_picker_bind_alias").performClick()
        composeRule.onNodeWithTag("lead_merchant_picker_row_$merchantId").performClick()

        composeRule.waitUntil(timeoutMillis = 5_000L) {
            runBlocking {
                container.captureLeadRepository.getLead(lead.id)?.status !=
                    com.campuseats.storage.CaptureLeadStatus.PENDING
            }
        }
        assertThat(merchants().single().merchant.aliases).containsExactly("客服小王")
    }
}
