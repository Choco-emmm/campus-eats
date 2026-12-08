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
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException

class AppUpdateDownloadTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var scope: CoroutineScope
    private lateinit var preferences: UserPreferencesRepository
    private lateinit var transport: FakeAppUpdateTransport
    private lateinit var updatesDir: File
    private lateinit var service: AppUpdateService

    private val apkBytes = "verified-apk-payload".toByteArray()

    @Before
    fun setUp() {
        scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        updatesDir = tempFolder.newFolder("update_apks")
        preferences = UserPreferencesRepository(
            TestFixtures.newTestDataStore(tempFolder.newFolder("download_prefs"), scope),
        )
        transport = FakeAppUpdateTransport(
            manifestText = manifestJson(sha256 = ApkDigest.sha256(writeBytes(apkBytes))),
        )
        transport.apkBytes = apkBytes
        service = AppUpdateService(
            clock = FakeClock(),
            preferences = preferences,
            transport = transport,
            manifestUrl = MANIFEST_URL,
            currentVersion = AppVersion(code = 1, name = "0.1.0"),
            deviceSdk = 34,
            updatesDir = updatesDir,
        )
    }

    @After
    fun tearDown() {
        scope.cancel()
    }

    @Test
    fun `download reports progress and verifies the apk before exposing it`(): Unit = runBlocking {
        transport.downloadChunkCount = 4
        service.checkManually()

        val success = service.downloadUpdate()

        assertThat(success).isTrue()
        assertThat(transport.reportedProgress).isNotEmpty()
        assertThat(transport.reportedProgress.last().first).isEqualTo(apkBytes.size.toLong())
        assertThat(service.state.value.download.phase).isEqualTo(UpdateDownloadPhase.VERIFIED)
        assertThat(service.state.value.download.downloadedBytes).isEqualTo(apkBytes.size.toLong())
        val verified = service.verifiedApkFile()
        assertThat(verified).isNotNull()
        assertThat(verified!!.readBytes()).isEqualTo(apkBytes)
        assertThat(verified.parentFile).isEqualTo(updatesDir)
    }

    @Test
    fun `stale apks are removed before a new download starts`(): Unit = runBlocking {
        val stale = File(updatesDir, "jinchi-v0.1.0.apk").apply { writeText("old") }
        service.checkManually()

        service.downloadUpdate()

        assertThat(stale.exists()).isFalse()
        assertThat(updatesDir.listFiles()!!.map { it.name }).containsExactly("jinchi-v0.6.0.apk")
    }

    @Test
    fun `sha256 mismatch deletes the file and blocks installation`(): Unit = runBlocking {
        transport.manifestText = manifestJson(sha256 = "0".repeat(64))
        service.checkManually()

        val success = service.downloadUpdate()

        assertThat(success).isFalse()
        assertThat(service.state.value.download.phase).isEqualTo(UpdateDownloadPhase.FAILED)
        assertThat(service.state.value.download.errorMessage).contains("校验失败")
        assertThat(service.verifiedApkFile()).isNull()
        assertThat(updatesDir.listFiles()!!.toList()).isEmpty()
    }

    @Test
    fun `network failure marks the download failed without leaving a file`(): Unit = runBlocking {
        transport.downloadFailure = IOException("断网")
        service.checkManually()

        val success = service.downloadUpdate()

        assertThat(success).isFalse()
        assertThat(service.state.value.download.errorMessage).contains("下载失败")
        assertThat(updatesDir.listFiles()!!.toList()).isEmpty()
    }

    @Test
    fun `retry after a failure succeeds with the same release`(): Unit = runBlocking {
        transport.downloadFailure = IOException("断网")
        service.checkManually()
        assertThat(service.downloadUpdate()).isFalse()

        transport.downloadFailure = null

        assertThat(service.downloadUpdate()).isTrue()
        assertThat(service.state.value.download.phase).isEqualTo(UpdateDownloadPhase.VERIFIED)
    }

    @Test
    fun `cancelling an in-flight download leaves no partial file`(): Unit = runBlocking {
        transport.downloadChunkCount = 40
        transport.downloadChunkDelayMillis = 25
        service.checkManually()

        service.startDownload()
        awaitPhase(UpdateDownloadPhase.DOWNLOADING)

        service.cancelDownload()
        awaitPhase(UpdateDownloadPhase.CANCELLED)

        assertThat(service.verifiedApkFile()).isNull()
        assertThat(updatesDir.listFiles()!!.toList()).isEmpty()
    }

    @Test
    fun `sha256 digest matches the known vector`() {
        val file = tempFolder.newFile("abc.apk").apply { writeText("abc") }

        assertThat(ApkDigest.sha256(file)).isEqualTo(
            "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad",
        )
    }

    private fun awaitPhase(phase: UpdateDownloadPhase, timeoutMillis: Long = 5_000L) {
        val deadline = System.nanoTime() + timeoutMillis * 1_000_000L
        while (System.nanoTime() < deadline) {
            if (service.state.value.download.phase == phase) return
            Thread.sleep(10L)
        }
        fail("等待下载状态 $phase 超时，当前为 ${service.state.value.download.phase}")
    }

    private fun writeBytes(bytes: ByteArray): File =
        tempFolder.newFile("expected.apk").apply { writeBytes(bytes) }

    private fun manifestJson(sha256: String): String = """
        {
          "schemaVersion": 1,
          "latest": {
            "versionCode": 2,
            "versionName": "0.6.0",
            "publishedAt": "2026-12-20",
            "apkUrl": "apk/jinchi-v0.6.0.apk",
            "apkSizeBytes": ${apkBytes.size},
            "sha256": "$sha256",
            "minSdk": 29,
            "notes": "- 新版本。"
          },
          "history": [{"versionName":"0.6.0","publishedAt":"2026-12-20","notes":"- 新版本。"}]
        }
    """.trimIndent()

    private companion object {
        const val MANIFEST_URL = "https://jinchi.choconote.cn/latest.json"
    }
}
