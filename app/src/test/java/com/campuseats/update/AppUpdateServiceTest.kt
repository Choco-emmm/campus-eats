package com.campuseats.update

import com.campuseats.storage.UserPreferencesRepository
import com.campuseats.testutil.FakeAppUpdateTransport
import com.campuseats.testutil.FakeClock
import com.campuseats.testutil.TestFixtures
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.IOException

class AppUpdateServiceTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var scope: CoroutineScope
    private lateinit var preferences: UserPreferencesRepository
    private lateinit var clock: FakeClock
    private lateinit var transport: FakeAppUpdateTransport
    private lateinit var service: AppUpdateService
    private lateinit var updatesDir: java.io.File

    @Before
    fun setUp() {
        scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        clock = FakeClock()
        updatesDir = tempFolder.newFolder("update_apks")
        preferences = UserPreferencesRepository(
            TestFixtures.newTestDataStore(tempFolder.newFolder("update_prefs"), scope),
        )
        transport = FakeAppUpdateTransport(manifestText = manifestJson(versionCode = 4, versionName = "0.4.0"))
        service = newService()
    }

    @After
    fun tearDown() {
        scope.cancel()
    }

    private fun newService(
        manifestUrl: String = MANIFEST_URL,
        deviceSdk: Int = 34,
        currentVersionCode: Int = 3,
    ): AppUpdateService = AppUpdateService(
        clock = clock,
        preferences = preferences,
        transport = transport,
        manifestUrl = manifestUrl,
        currentVersion = AppVersion(code = currentVersionCode, name = "0.3.0"),
        deviceSdk = deviceSdk,
        updatesDir = updatesDir,
    )

    @Test
    fun `unconfigured manifest url never touches the network`() = runBlocking {
        val offlineService = newService(manifestUrl = "")

        offlineService.checkOnLaunch()
        offlineService.checkManually()

        assertThat(transport.fetchCount).isEqualTo(0)
        assertThat(offlineService.state.value.configured).isFalse()
        assertThat(offlineService.state.value.message).contains("未配置更新源")
    }

    @Test
    fun `automatic check is suppressed inside the 24 hour cooldown`() = runBlocking {
        preferences.setLastUpdateCheckEpochMillis(clock.nowEpochMillis() - 60 * 60 * 1000L)

        service.checkOnLaunch()

        assertThat(transport.fetchCount).isEqualTo(0)
        assertThat(service.state.value.latest).isNull()
    }

    @Test
    fun `automatic check runs once the cooldown has elapsed`() = runBlocking {
        preferences.setLastUpdateCheckEpochMillis(
            clock.nowEpochMillis() - AppUpdateService.AUTO_CHECK_INTERVAL_MILLIS,
        )

        service.checkOnLaunch()

        assertThat(transport.fetchCount).isEqualTo(1)
        assertThat(service.state.value.latest?.versionName).isEqualTo("0.4.0")
    }

    @Test
    fun `automatic check records the check time so the next launch stays quiet`() = runBlocking {
        service.checkOnLaunch()
        service.checkOnLaunch()

        assertThat(transport.fetchCount).isEqualTo(1)
        assertThat(preferences.observePreferences().first().lastUpdateCheckEpochMillis)
            .isEqualTo(clock.nowEpochMillis())
    }

    @Test
    fun `manual check bypasses the cooldown`() = runBlocking {
        preferences.setLastUpdateCheckEpochMillis(clock.nowEpochMillis())

        service.checkManually()

        assertThat(transport.fetchCount).isEqualTo(1)
        assertThat(service.state.value.message).isEqualTo("发现新版本 v0.4.0")
        assertThat(service.state.value.updateAvailable).isTrue()
    }

    @Test
    fun `equal remote version reports already up to date`() = runBlocking {
        transport.manifestText = manifestJson(versionCode = 3, versionName = "0.3.0")

        service.checkManually()

        assertThat(service.state.value.updateAvailable).isFalse()
        assertThat(service.state.value.message).isEqualTo("已是最新版本")
    }

    @Test
    fun `release above the device sdk is never offered`() = runBlocking {
        transport.manifestText = manifestJson(versionCode = 4, versionName = "0.4.0", minSdk = 36)
        val oldDeviceService = newService(deviceSdk = 34)

        oldDeviceService.checkManually()

        assertThat(oldDeviceService.state.value.updateAvailable).isFalse()
        assertThat(oldDeviceService.state.value.bannerVisible).isFalse()
        assertThat(oldDeviceService.state.value.message).isEqualTo("已是最新版本")
    }

    @Test
    fun `automatic check failure is completely silent`() = runBlocking {
        transport.failure = IOException("网络不可用")

        service.checkOnLaunch()

        assertThat(service.state.value.message).isNull()
        assertThat(service.state.value.checking).isFalse()
    }

    @Test
    fun `automatic failure does not consume the cooldown`() = runBlocking {
        transport.failure = IOException("网络不可用")

        service.checkOnLaunch()
        val stored = preferences.observePreferences().first()

        assertThat(stored.lastUpdateCheckEpochMillis).isNull()
    }

    @Test
    fun `manual check failure surfaces a friendly message`() = runBlocking {
        transport.failure = IOException("网络不可用")

        service.checkManually()

        assertThat(service.state.value.message).contains("检查更新失败")
    }

    @Test
    fun `dismissing hides the banner for that version only`() = runBlocking {
        service.checkOnLaunch()
        assertThat(service.state.value.bannerVisible).isTrue()

        service.dismissBanner()
        assertThat(service.state.value.bannerVisible).isFalse()

        clock.advanceByMillis(AppUpdateService.AUTO_CHECK_INTERVAL_MILLIS)
        transport.manifestText = manifestJson(versionCode = 5, versionName = "0.5.0")
        service.checkOnLaunch()

        assertThat(service.state.value.bannerVisible).isTrue()
        assertThat(service.state.value.updateAvailable).isTrue()
    }

    @Test
    fun `offline launch still shows the cached changelog history`() = runBlocking {
        preferences.setCachedUpdateManifestJson(
            manifestJson(
                versionCode = 4,
                versionName = "0.4.0",
                history = listOf("0.4.0" to "2026-12-20", "0.3.0" to "2026-12-08"),
            ),
        )
        transport.failure = IOException("断网")

        service.checkOnLaunch()

        assertThat(service.state.value.history.map { it.versionName })
            .containsExactly("0.4.0", "0.3.0").inOrder()
    }

    @Test
    fun `unknown manifest fields are ignored`() = runBlocking {
        transport.manifestText = """
            {
              "schemaVersion": 2,
              "latest": {
                "versionCode": 4,
                "versionName": "0.4.0",
                "publishedAt": "2026-12-20",
                "apkUrl": "apk/jinchi-v0.4.0.apk",
                "apkSizeBytes": 1024,
                "sha256": "abc",
                "minSdk": 29,
                "notes": "- 新版本。",
                "futureFlag": true
              },
              "history": [],
              "extraSection": { "a": 1 }
            }
        """.trimIndent()

        service.checkManually()

        assertThat(service.state.value.updateAvailable).isTrue()
        assertThat(service.state.value.latest?.versionName).isEqualTo("0.4.0")
    }

    @Test
    fun `relative apk url keeps the manifest host`() = runBlocking {
        transport.manifestText = manifestJson(
            versionCode = 4,
            versionName = "0.4.0",
            apkUrl = "apk/jinchi-v0.4.0.apk",
        )

        service.checkManually()

        assertThat(service.state.value.latest?.apkUrl)
            .isEqualTo("https://jinchi.choconote.cn/apk/jinchi-v0.4.0.apk")
    }

    private fun manifestJson(
        versionCode: Int,
        versionName: String,
        minSdk: Int = 29,
        apkUrl: String = "apk/jinchi-v$versionName.apk",
        history: List<Pair<String, String>> = listOf(versionName to "2026-12-20"),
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
                "apkUrl": "$apkUrl",
                "apkSizeBytes": 1024,
                "sha256": "d2c1",
                "minSdk": $minSdk,
                "notes": "- $versionName 更新。"
              },
              "history": [$historyJson]
            }
        """.trimIndent()
    }

    private companion object {
        const val MANIFEST_URL = "https://jinchi.choconote.cn/latest.json"
    }
}
