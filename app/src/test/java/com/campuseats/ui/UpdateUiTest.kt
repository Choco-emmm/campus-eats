package com.campuseats.ui

import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.campuseats.core.AppContainer
import com.campuseats.storage.UserPreferencesRepository
import com.campuseats.storage.db.CampusEatsDatabase
import com.campuseats.testutil.FakeAppUpdateTransport
import com.campuseats.testutil.FakeApkInstallerPort
import com.campuseats.testutil.FakeClock
import com.campuseats.testutil.FakeExternalLaunchPort
import com.campuseats.testutil.TestFixtures
import com.campuseats.testutil.UiResourceLifecycleRule
import com.campuseats.testutil.setScrollableThemedContent
import com.campuseats.testutil.setThemedContent
import com.campuseats.testutil.uiTestRuleChain
import com.campuseats.testutil.waitForNode
import com.campuseats.update.AppUpdateService
import com.campuseats.update.InstallLaunchResult
import com.campuseats.ui.update.AppUpdateRoute
import com.campuseats.ui.update.HomeUpdateBanner
import com.campuseats.ui.update.ProfileUpdateEntry
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.runBlocking
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class UpdateUiTest {

    private val composeRule = createComposeRule()
    private val resourceRule = UiResourceLifecycleRule()
    private val tempFolder = TemporaryFolder()

    @get:Rule
    val ruleChain = uiTestRuleChain(resourceRule, composeRule, tempFolder)

    private lateinit var database: CampusEatsDatabase
    private lateinit var prefsScope: CoroutineScope
    private lateinit var transport: FakeAppUpdateTransport
    private lateinit var container: AppContainer
    private lateinit var service: AppUpdateService
    private val externalLaunchPort = FakeExternalLaunchPort()
    private val installer = FakeApkInstallerPort()
    private val apkBytes = "fake-apk".toByteArray()
    private lateinit var apkSha256: String

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        database = Room.inMemoryDatabaseBuilder(context, CampusEatsDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        prefsScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        apkSha256 = com.campuseats.update.ApkDigest.sha256(
            tempFolder.newFile("expected.apk").apply { writeBytes(apkBytes) },
        )
        transport = FakeAppUpdateTransport(manifestText = manifestJson())
        transport.apkBytes = apkBytes
        container = AppContainer(
            clock = FakeClock(),
            database = database,
            preferencesRepository = UserPreferencesRepository(
                TestFixtures.newTestDataStore(tempFolder.newFolder("update_ui_prefs"), prefsScope),
            ),
            externalLaunchPort = externalLaunchPort,
            appUpdateTransportOverride = transport,
            apkInstallerPort = installer,
            updatesDir = tempFolder.newFolder("update_ui_apks"),
        )
        service = container.appUpdateService
        resourceRule.database = database
        resourceRule.prefsScope = prefsScope
    }

    @Test
    fun `home banner appears for a newer version and disappears after being dismissed`() {
        runBlocking { service.checkManually() }

        composeRule.setScrollableThemedContent { HomeUpdateBanner(service, onOpenUpdate = {}) }
        composeRule.onNodeWithTag("home_update_banner").assertIsDisplayed()
        composeRule.onNodeWithText("发现新版本 v0.6.0").assertIsDisplayed()

        composeRule.onNodeWithTag("home_update_dismiss").performClick()

        composeRule.awaitUntil { service.state.value.bannerVisible.not() }
        composeRule.waitForIdle()
        assertThat(composeRule.onAllNodesWithTagCount("home_update_banner")).isEqualTo(0)
    }

    @Test
    fun `home banner is absent when the app is already current`() {
        transport.manifestText = manifestJson(versionCode = 1, versionName = "0.1.0")

        runBlocking { service.checkManually() }

        composeRule.setScrollableThemedContent { HomeUpdateBanner(service, onOpenUpdate = {}) }
        composeRule.waitForIdle()
        assertThat(composeRule.onAllNodesWithTagCount("home_update_banner")).isEqualTo(0)
    }

    @Test
    fun `profile entry shows the current version and an update badge`() {
        runBlocking { service.checkManually() }

        composeRule.setScrollableThemedContent { ProfileUpdateEntry(service, onOpenUpdate = {}) }

        composeRule.onNodeWithTag("profile_update").assertIsDisplayed()
        composeRule.onNodeWithTag("profile_update_badge", useUnmergedTree = true).assertExists()
        composeRule.onNodeWithText("有新版本", useUnmergedTree = true).assertExists()
    }

    @Test
    fun `profile entry has no badge when up to date`() {
        transport.manifestText = manifestJson(versionCode = 1, versionName = "0.1.0")
        runBlocking { service.checkManually() }

        composeRule.setScrollableThemedContent { ProfileUpdateEntry(service, onOpenUpdate = {}) }

        composeRule.onNodeWithTag("profile_update").assertIsDisplayed()
        assertThat(composeRule.onAllNodesWithTagCount("profile_update_badge")).isEqualTo(0)
    }

    @Test
    fun `update screen renders current version changelog history and manual check result`() {
        transport.manifestText = manifestJson(history = listOf("0.6.0" to "2026-12-20", "0.5.0" to "2026-12-01"))

        composeRule.setThemedContent {
            AppUpdateRoute(service = service, installer = installer, onBack = {}, onOpenBrowserDownload = {})
        }
        composeRule.onNodeWithTag("update_current_version").assertIsDisplayed()
        composeRule.waitForNode(hasText("v0.1.0"))
        composeRule.onNodeWithTag("update_check_button").performScrollTo().performClick()

        composeRule.waitForNode(hasTestTag("update_message"))
        composeRule.onNodeWithText("发现新版本 v0.6.0").assertIsDisplayed()
        composeRule.onNodeWithText("历史更新日志").performScrollTo().assertIsDisplayed()
        assertThat(composeRule.onAllNodesWithTagCount("update_history_item")).isAtLeast(2)
    }

    @Test
    fun `browser download fallback opens the manifest apk url`() {
        runBlocking { service.checkManually() }
        var openedUrl: String? = null

        composeRule.setThemedContent {
            AppUpdateRoute(
                service = service,
                installer = installer,
                onBack = {},
                onOpenBrowserDownload = { openedUrl = it },
            )
        }

        composeRule.onNodeWithTag("update_browser_download").performScrollTo().performClick()

        assertThat(openedUrl).isEqualTo("https://jinchi.choconote.cn/apk/jinchi-v0.6.0.apk")
    }

    @Test
    fun `manual check reports already up to date`() {
        transport.manifestText = manifestJson(versionCode = 1, versionName = "0.1.0")

        composeRule.setThemedContent {
            AppUpdateRoute(service = service, installer = installer, onBack = {}, onOpenBrowserDownload = {})
        }
        composeRule.onNodeWithTag("update_check_button").performScrollTo().performClick()

        composeRule.waitForNode(hasText("已是最新版本"))
        composeRule.onNodeWithTag("update_message").assertIsDisplayed()
    }

    @Test
    fun `in-app download verifies the apk and launches the system installer`() {
        runBlocking { service.checkManually() }

        composeRule.setThemedContent {
            AppUpdateRoute(service = service, installer = installer, onBack = {}, onOpenBrowserDownload = {})
        }
        composeRule.onNodeWithTag("update_download_button").performScrollTo().performClick()

        composeRule.waitForNode(hasTestTag("update_verified_note"))
        composeRule.awaitUntil { installer.installRequests.isNotEmpty() }

        assertThat(installer.installRequests).hasSize(1)
        assertThat(installer.installRequests.first().exists()).isTrue()
    }

    @Test
    fun `a device without an install handler falls back to the browser download hint`() {
        installer.launchResult = InstallLaunchResult.NO_HANDLER
        runBlocking { service.checkManually() }

        composeRule.setThemedContent {
            AppUpdateRoute(service = service, installer = installer, onBack = {}, onOpenBrowserDownload = {})
        }
        composeRule.onNodeWithTag("update_download_button").performScrollTo().performClick()

        composeRule.waitForNode(hasTestTag("update_install_error"))
        composeRule.onNodeWithText("再次尝试").assertExists()
        composeRule.onNodeWithTag("update_browser_download").performScrollTo().assertExists()
    }

    @Test
    fun `missing install permission shows guidance and opens the settings screen`() {
        installer.canInstall = false
        runBlocking { service.checkManually() }

        composeRule.setThemedContent {
            AppUpdateRoute(service = service, installer = installer, onBack = {}, onOpenBrowserDownload = {})
        }
        composeRule.onNodeWithTag("update_download_button").performScrollTo().performClick()

        composeRule.waitForNode(hasTestTag("update_permission_guide"))
        assertThat(installer.permissionSettingsOpened).isEqualTo(1)
        assertThat(installer.installRequests).isEmpty()

        composeRule.onNodeWithTag("update_permission_button").performScrollTo().performClick()
        assertThat(installer.permissionSettingsOpened).isEqualTo(2)
    }

    @Test
    fun `tampered apk shows an error and never opens the installer`() {
        transport.manifestText = manifestJson(sha256 = "0".repeat(64))
        runBlocking { service.checkManually() }

        composeRule.setThemedContent {
            AppUpdateRoute(service = service, installer = installer, onBack = {}, onOpenBrowserDownload = {})
        }
        composeRule.onNodeWithTag("update_download_button").performScrollTo().performClick()

        composeRule.waitForNode(hasTestTag("update_download_error"))
        composeRule.onNodeWithText("重试下载").assertExists()
        assertThat(installer.installRequests).isEmpty()
    }

    @Test
    fun `cancelling a download leaves a retry affordance`() {
        transport.downloadChunkCount = 40
        transport.downloadChunkDelayMillis = 25
        runBlocking { service.checkManually() }

        composeRule.setThemedContent {
            AppUpdateRoute(service = service, installer = installer, onBack = {}, onOpenBrowserDownload = {})
        }
        composeRule.onNodeWithTag("update_download_button").performScrollTo().performClick()
        composeRule.waitForNode(hasTestTag("update_cancel_button"))

        composeRule.onNodeWithTag("update_cancel_button").performScrollTo().performClick()

        composeRule.waitForNode(hasText("重试下载"))
        assertThat(installer.installRequests).isEmpty()
    }

    private fun androidx.compose.ui.test.junit4.ComposeContentTestRule.onAllNodesWithTagCount(tag: String): Int =
        onAllNodes(hasTestTag(tag)).fetchSemanticsNodes().size

    /** Robolectric 不会为 IO 协程自动 pump 主线程，这里手动轮询直到条件满足。 */
    private fun androidx.compose.ui.test.junit4.ComposeContentTestRule.awaitUntil(
        timeoutMillis: Long = 3_000L,
        condition: () -> Boolean,
    ) {
        val deadline = System.nanoTime() + timeoutMillis * 1_000_000L
        while (System.nanoTime() < deadline) {
            waitForIdle()
            if (condition()) return
            Thread.sleep(25L)
        }
        check(condition()) { "等待条件超时（${timeoutMillis}ms）" }
    }

    private fun manifestJson(
        versionCode: Int = 2,
        versionName: String = "0.6.0",
        history: List<Pair<String, String>> = listOf(versionName to "2026-12-20"),
        sha256: String = apkSha256,
    ): String {
        val historyJson = history.joinToString(",") { (name, date) ->
            """{"versionName":"$name","publishedAt":"$date","notes":"- $name 更新。"}"""
        }
        return """
            {
              "schemaVersion": 1,
              "latest": {
                "versionCode": $versionCode,
                "versionName": "$versionName",
                "publishedAt": "2026-12-20",
                "apkUrl": "apk/jinchi-v$versionName.apk",
                "apkSizeBytes": ${apkBytes.size},
                "sha256": "$sha256",
                "minSdk": 29,
                "notes": "- $versionName 更新。"
              },
              "history": [$historyJson]
            }
        """.trimIndent()
    }
}
