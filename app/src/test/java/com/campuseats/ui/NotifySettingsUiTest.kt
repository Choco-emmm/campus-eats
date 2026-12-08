package com.campuseats.ui

import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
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
import com.campuseats.storage.UserPreferencesRepository
import com.campuseats.storage.db.CampusEatsDatabase
import com.campuseats.testutil.FakeClock
import com.campuseats.testutil.FakeExternalLaunchPort
import com.campuseats.testutil.FakeNotificationGateway
import com.campuseats.ui.settings.NotifyCaptureSettingsScreen
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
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
import java.time.ZoneId

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class NotifySettingsUiTest {

    @get:Rule
    val composeRule = createComposeRule()

    @get:Rule
    val tempFolder = TemporaryFolder()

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
    }

    @After
    fun tearDown() {
        prefsScope.cancel()
        database.close()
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
                customOpenKeywords = emptyList(),
                customIgnoreKeywords = emptyList(),
                auditLogs = emptyList(),
                zoneId = ZoneId.of("Asia/Shanghai"),
                onBack = {},
                onOpenPermissionSettings = {},
                onRemoveIgnoredSource = { removed = it },
                onAddCustomOpenKeyword = {},
                onRemoveCustomOpenKeyword = {},
                onAddCustomIgnoreKeyword = {},
                onRemoveCustomIgnoreKeyword = {},
                onResetCustomKeywords = {},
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
    fun component_showsBuiltInKeywords_andManagesCustomKeywords() {
        var addedOpen: String? = null
        var addedIgnore: String? = null
        var removedOpen: String? = null
        var reset = false
        composeRule.setContent {
            NotifyCaptureSettingsScreen(
                permissionGranted = true,
                ignoredSources = emptyList(),
                customOpenKeywords = listOf("出炉"),
                customIgnoreKeywords = listOf("广告"),
                auditLogs = emptyList(),
                zoneId = ZoneId.of("Asia/Shanghai"),
                onBack = {},
                onOpenPermissionSettings = {},
                onRemoveIgnoredSource = {},
                onAddCustomOpenKeyword = { addedOpen = it },
                onRemoveCustomOpenKeyword = { removedOpen = it },
                onAddCustomIgnoreKeyword = { addedIgnore = it },
                onRemoveCustomIgnoreKeyword = {},
                onResetCustomKeywords = { reset = true },
                onClearAuditLogs = {},
            )
        }

        // 内置默认词只读展示，用户无需猜测规则
        composeRule.onNodeWithTag("builtin_open_keywords").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("内置开团词：开团、开啦、正在开团、参团、跟团、下单、接龙、上新、开售、报名、团啦")
            .assertIsDisplayed()
        composeRule.onNodeWithTag("builtin_stop_keywords").performScrollTo().assertIsDisplayed()

        composeRule.onNodeWithTag("custom_open_input").performScrollTo().performTextInput("补货")
        composeRule.onNodeWithTag("custom_open_add").performClick()
        assertThat(addedOpen).isEqualTo("补货")

        composeRule.onNodeWithTag("custom_ignore_input").performScrollTo().performTextInput("拼多多")
        composeRule.onNodeWithTag("custom_ignore_add").performClick()
        assertThat(addedIgnore).isEqualTo("拼多多")

        composeRule.onNodeWithTag("remove_custom_open_${"出炉".hashCode()}")
            .performScrollTo()
            .performClick()
        assertThat(removedOpen).isEqualTo("出炉")

        composeRule.onNodeWithTag("reset_custom_keywords").performScrollTo().performClick()
        assertThat(reset).isTrue()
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
    fun permissionButton_opensSystemSettingsThroughGateway() {
        composeRule.setContent { CampusEatsApp(container = container) }

        composeRule.onNodeWithTag("tab_PROFILE").performClick()
        composeRule.onNodeWithTag("profile_notify").performScrollTo().performClick()
        composeRule.onNodeWithTag("notify_permission_button").performClick()

        assertThat(gateway.settingsOpened).isTrue()
    }
}
