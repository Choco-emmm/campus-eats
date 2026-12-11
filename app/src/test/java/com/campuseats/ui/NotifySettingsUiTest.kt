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
import com.campuseats.parser.StoredKeywordList
import com.campuseats.storage.UserPreferencesRepository
import com.campuseats.storage.db.CampusEatsDatabase
import com.campuseats.testutil.FakeClock
import com.campuseats.testutil.FakeExternalLaunchPort
import com.campuseats.testutil.FakeNotificationGateway
import com.campuseats.testutil.UiResourceLifecycleRule
import com.campuseats.testutil.uiTestRuleChain
import com.campuseats.ui.settings.NotifyCaptureSettingsScreen
import com.campuseats.ui.settings.keywordLexiconSummary
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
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
import java.time.ZoneId

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class NotifySettingsUiTest {

    private val composeRule = createComposeRule()
    private val resourceRule = UiResourceLifecycleRule()
    private val tempFolder = TemporaryFolder()

    @get:Rule
    val ruleChain = uiTestRuleChain(resourceRule, composeRule, tempFolder)

    private lateinit var database: CampusEatsDatabase
    private lateinit var clock: FakeClock
    private lateinit var gateway: FakeNotificationGateway
    private lateinit var prefsScope: CoroutineScope
    private lateinit var container: AppContainer

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        database = Room.inMemoryDatabaseBuilder(context, CampusEatsDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        clock = FakeClock(1_760_000_000_000L)
        gateway = FakeNotificationGateway()
        prefsScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val prefsDir = tempFolder.newFolder("notify_ui_prefs")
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
            externalLaunchPort = FakeExternalLaunchPort(),
            notificationGateway = gateway,
        )
        resourceRule.database = database
        resourceRule.prefsScope = prefsScope
    }

    private suspend fun waitLogsEmpty() {
        repeat(30) {
            if (container.captureAuditLogRepository.observeLogs().first().isEmpty()) return
            delay(100)
        }
        error("审计日志未清空")
    }

    @Test
    fun component_listsIgnoredSources_andInvokesCallbacks() {
        var removed: String? = null
        var cleared = false
        composeRule.setContent {
            NotifyCaptureSettingsScreen(
                permissionGranted = false,
                ignoredSources = listOf("甜品团"),
                auditLogs = emptyList(),
                zoneId = ZoneId.of("Asia/Shanghai"),
                onBack = {},
                onOpenPermissionSettings = {},
                onRemoveIgnoredSource = { removed = it },
                onClearAuditLogs = { cleared = true },
            )
        }

        composeRule.onNodeWithText("已屏蔽来源").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("remove_ignored_source_${"甜品团".hashCode()}")
            .performScrollTo()
            .performClick()
        assertThat(removed).isEqualTo("甜品团")

        composeRule.onNodeWithTag("notify_clear_audit_button").performScrollTo().performClick()
        assertThat(cleared).isTrue()
    }

    @Test
    fun component_collapsesKeywordLexiconIntoSummaryEntry() {
        var opened = false
        val global = StoredKeywordList(
            open = listOf("开团", "参团", "出炉"),
            stop = listOf("截单", "闭团"),
            block = listOf("[转账]"),
        )
        composeRule.setContent {
            NotifyCaptureSettingsScreen(
                permissionGranted = true,
                ignoredSources = emptyList(),
                globalKeywords = global,
                auditLogs = emptyList(),
                zoneId = ZoneId.of("Asia/Shanghai"),
                onBack = {},
                onOpenPermissionSettings = {},
                onRemoveIgnoredSource = {},
                onOpenKeywordLexicon = { opened = true },
                onClearAuditLogs = {},
            )
        }

        // 设置页不再平铺完整词表，只留一行生效词数摘要
        composeRule.onNodeWithTag("keyword_lexicon_entry").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("keyword_lexicon_summary", useUnmergedTree = true)
            .assertIsDisplayed()
        composeRule.onNodeWithText(keywordLexiconSummary(global)).assertIsDisplayed()
        composeRule.onNodeWithText("内置开团词", substring = true).assertDoesNotExist()

        composeRule.onNodeWithTag("keyword_lexicon_entry").performClick()
        assertThat(opened).isTrue()
    }

    @Test
    fun appPage_showsSeededAuditLog_andClearsThroughRepository() = runBlocking {
        container.captureAuditLogRepository.record(
            sourceName = "WECHAT_GROUP",
            channelId = "message_channel_1751631527047",
            title = "甜品团",
            bodyPreview = "明天 11:40 开团",
            outcome = "LeadCreated",
            cleaned = false,
            leadId = "lead-ui-1",
        )

        composeRule.setContent { CampusEatsApp(container = container) }
        composeRule.onNodeWithTag("tab_PROFILE").performClick()
        composeRule.onNodeWithTag("profile_notify").performScrollTo().performClick()

        composeRule.onNodeWithText("明天 11:40 开团").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("已捕获线索", substring = true).performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("notify_clear_audit_button").performScrollTo().performClick()
        waitLogsEmpty()
    }

    @Test
    fun expirySummaryCard_showsTimeRow_whenEnabled_andTogglesCallback() {
        var toggled: Boolean? = null
        composeRule.setContent {
            NotifyCaptureSettingsScreen(
                permissionGranted = false,
                ignoredSources = emptyList(),
                auditLogs = emptyList(),
                zoneId = ZoneId.of("Asia/Shanghai"),
                expirySummaryEnabled = true,
                expirySummaryHour = 10,
                expirySummaryMinute = 0,
                onToggleExpirySummary = { toggled = it },
                onBack = {},
                onOpenPermissionSettings = {},
                onRemoveIgnoredSource = {},
                onClearAuditLogs = {},
            )
        }

        composeRule.onNodeWithTag("expiry_summary_switch").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("expiry_summary_time_button").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("expiry_summary_switch").performClick()
        assertThat(toggled).isFalse()
    }

    @Test
    fun expirySummaryCard_hidesTimeRow_whenDisabled() {
        composeRule.setContent {
            NotifyCaptureSettingsScreen(
                permissionGranted = false,
                ignoredSources = emptyList(),
                auditLogs = emptyList(),
                zoneId = ZoneId.of("Asia/Shanghai"),
                expirySummaryEnabled = false,
                onBack = {},
                onOpenPermissionSettings = {},
                onRemoveIgnoredSource = {},
                onClearAuditLogs = {},
            )
        }

        composeRule.onNodeWithTag("expiry_summary_switch").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("expiry_summary_time_button").assertDoesNotExist()
    }

    @Test
    fun adviceCard_showsTimeAndNotifyRow_whenEnabled_andTogglesCallback() {
        var toggled: Boolean? = null
        var notifyToggled: Boolean? = null
        composeRule.setContent {
            NotifyCaptureSettingsScreen(
                permissionGranted = false,
                ignoredSources = emptyList(),
                auditLogs = emptyList(),
                zoneId = ZoneId.of("Asia/Shanghai"),
                adviceAutoGenerateEnabled = true,
                adviceDailyHour = 20,
                adviceDailyMinute = 0,
                adviceNotifyEnabled = true,
                onToggleAdviceAutoGenerate = { toggled = it },
                onToggleAdviceNotify = { notifyToggled = it },
                onBack = {},
                onOpenPermissionSettings = {},
                onRemoveIgnoredSource = {},
                onClearAuditLogs = {},
            )
        }

        composeRule.onNodeWithTag("advice_auto_switch").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("advice_time_button").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("advice_notify_switch").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("advice_auto_switch").performClick()
        assertThat(toggled).isFalse()
        composeRule.onNodeWithTag("advice_notify_switch").performClick()
        assertThat(notifyToggled).isFalse()
    }

    @Test
    fun adviceCard_hidesTimeAndNotifyRow_whenDisabled() {
        composeRule.setContent {
            NotifyCaptureSettingsScreen(
                permissionGranted = false,
                ignoredSources = emptyList(),
                auditLogs = emptyList(),
                zoneId = ZoneId.of("Asia/Shanghai"),
                adviceAutoGenerateEnabled = false,
                onBack = {},
                onOpenPermissionSettings = {},
                onRemoveIgnoredSource = {},
                onClearAuditLogs = {},
            )
        }

        composeRule.onNodeWithTag("advice_auto_switch").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("advice_time_button").assertDoesNotExist()
        composeRule.onNodeWithTag("advice_notify_switch").assertDoesNotExist()
    }

    @Test
    fun permissionButton_opensSystemSettingsThroughGateway() {
        composeRule.setContent { CampusEatsApp(container = container) }

        composeRule.onNodeWithTag("tab_PROFILE").performClick()
        composeRule.onNodeWithTag("profile_notify").performScrollTo().performClick()
        composeRule.onNodeWithTag("notify_permission_button").performClick()

        assertThat(gateway.settingsOpened).isTrue()
    }

    @Test
    fun notifyGuide_shownAndDismissed_whenUnseen() = runBlocking {
        val repo = container.preferencesRepository
        val guideSeen = repo.observePreferences().first().notifyGuideSeen
        composeRule.setContent {
            NotifyCaptureSettingsScreen(
                permissionGranted = false,
                ignoredSources = emptyList(),
                auditLogs = emptyList(),
                zoneId = ZoneId.of("Asia/Shanghai"),
                notifyGuideSeen = guideSeen,
                onGuideDismissed = { runBlocking { repo.markNotifyGuideSeen() } },
                onBack = {},
                onOpenPermissionSettings = {},
                onRemoveIgnoredSource = {},
                onClearAuditLogs = {},
            )
        }

        assertThat(composeRule.onAllNodesWithText("通知监听三步引导").fetchSemanticsNodes()).hasSize(1)
        composeRule.onNodeWithText("通知显示消息详情", substring = true)
            .performScrollTo()
            .assertIsDisplayed()
        composeRule.onNodeWithText("系统锁屏显示通知内容", substring = true).performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("电池与后台", substring = true).performScrollTo().assertIsDisplayed()

        composeRule.onNodeWithTag("notify_guide_dismiss").performScrollTo().performClick()
        assertThat(repo.observePreferences().first().notifyGuideSeen).isTrue()
    }

    @Test
    fun notifyGuide_hidden_whenAlreadySeen() = runBlocking {
        val repo = container.preferencesRepository
        repo.markNotifyGuideSeen()
        val guideSeen = repo.observePreferences().first().notifyGuideSeen

        composeRule.setContent {
            NotifyCaptureSettingsScreen(
                permissionGranted = false,
                ignoredSources = emptyList(),
                auditLogs = emptyList(),
                zoneId = ZoneId.of("Asia/Shanghai"),
                notifyGuideSeen = guideSeen,
                onGuideDismissed = {},
                onBack = {},
                onOpenPermissionSettings = {},
                onRemoveIgnoredSource = {},
                onClearAuditLogs = {},
            )
        }

        composeRule.onNodeWithText("通知监听三步引导").assertDoesNotExist()
    }

    @Test
    fun keepAliveSwitch_defaultOff_invokesToggleCallback() {
        var toggled: Boolean? = null
        composeRule.setContent {
            NotifyCaptureSettingsScreen(
                permissionGranted = false,
                ignoredSources = emptyList(),
                auditLogs = emptyList(),
                zoneId = ZoneId.of("Asia/Shanghai"),
                keepAliveNotificationEnabled = false,
                onToggleKeepAlive = { toggled = it },
                onBack = {},
                onOpenPermissionSettings = {},
                onRemoveIgnoredSource = {},
                onClearAuditLogs = {},
            )
        }

        composeRule.onNodeWithTag("keep_alive_switch").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("keep_alive_switch").performClick()
        assertThat(toggled).isTrue()
    }
}
