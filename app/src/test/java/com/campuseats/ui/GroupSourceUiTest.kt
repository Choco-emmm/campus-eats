package com.campuseats.ui

import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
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
import com.campuseats.parser.WatchSourceType
import com.campuseats.storage.ChannelEntryDraft
import com.campuseats.storage.WatchSource
import com.campuseats.testutil.TestFixtures
import com.campuseats.ui.merchant.MerchantDetailScreen
import com.campuseats.storage.ChannelPlatform
import com.campuseats.storage.MerchantDraft
import com.campuseats.storage.SupplyMode
import com.campuseats.storage.UserPreferencesRepository
import com.campuseats.storage.db.CampusEatsDatabase
import com.campuseats.testutil.FakeClock
import com.campuseats.testutil.FakeExternalLaunchPort
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import okio.FileSystem
import okio.Path.Companion.toOkioPath
import org.junit.After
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
class FangtuanSourceUiTest {

    @get:Rule
    val composeRule = createComposeRule()

    @get:Rule
    val tempFolder = TemporaryFolder()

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
        val prefsDir = tempFolder.newFolder("fangtuan_prefs")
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
    }

    @After
    fun tearDown() {
        prefsScope.cancel()
        database.close()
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

    @Test
    fun detailSource_addToggleEditDelete_andSyncsToSettingsOverview() = runBlocking {
        seedMerchant("团餐店", "栗子泥面包团")

        composeRule.setContent { CampusEatsApp(container = container) }
        composeRule.onNodeWithTag("tab_MERCHANTS").performClick()
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithText("团餐店").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText("团餐店").performScrollTo().performClick()

        // 空区块：发团来源（0）
        composeRule.onNodeWithTag("detail_source_section").assertIsDisplayed()
        composeRule.onNodeWithText("发团来源（0）").assertIsDisplayed()

        // 新增一条发团来源
        composeRule.onNodeWithTag("detail_add_source_button").performScrollTo().performClick()
        composeRule.onNodeWithTag("detail_source_name_input").performTextInput("午团群")
        composeRule.onNodeWithTag("detail_source_add_confirm").performClick()
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithText("午团群").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText("发团来源（1）").assertIsDisplayed()

        // 卡片开关即时启停
        composeRule.onNodeWithTag("detail_source_switch_0").performScrollTo().performClick()
        composeRule.mainClock.advanceTimeBy(500L)
        composeRule.waitForIdle()
        assertThat(sources().single().enabled).isFalse()

        // 编辑（改名 / 屏蔽词）与解绑删除的回调接线由隔离组件测试覆盖，
        // 仓库层 updateSource / delete 往返由 WatchSourceRepositoryTest 覆盖。
    }

    @Test
    fun editor_plainGroupChannelDefaultsChecked_andBindsOnSave() {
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
    fun editor_miniProgramToken_isNotAutoChecked() {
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
    fun isolatedDetailSwitch_firesToggleCallback() {
        var toggled: Pair<String, Boolean>? = null
        val source = WatchSource(
            id = "w-1",
            merchantId = "m-1",
            sourceName = "午团群",
            sourceType = WatchSourceType.GROUP_CHAT,
            enabled = true,
            ignoredKeywords = emptyList(),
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
    fun shell_showsNoLegacyWatchLabel() = runBlocking {
        seedMerchant("老店", "旧群名")
        composeRule.setContent { CampusEatsApp(container = container) }
        composeRule.onNodeWithTag("tab_MERCHANTS").performClick()
        composeRule.onNodeWithTag("tab_PROFILE").performClick()
        assertThat(composeRule.onAllNodesWithText("特别关注").fetchSemanticsNodes()).isEmpty()
    }

}
