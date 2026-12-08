package com.campuseats.update

import android.app.Application
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import androidx.core.content.FileProvider
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.xmlpull.v1.XmlPullParser
import java.io.File

@RunWith(RobolectricTestRunner::class)
class AndroidApkInstallerPortTest {

    @Before
    fun clearFileProviderPathCache() {
        // FileProvider caches PathStrategy per authority in a static map; Robolectric assigns a
        // fresh temp cacheDir per test method, so stale entries from earlier tests reject later files.
        val cacheField = FileProvider::class.java.getDeclaredField("sCache")
        cacheField.isAccessible = true
        (cacheField.get(null) as? MutableMap<*, *>)?.clear()
    }

    @Test
    fun manifestAndFileProviderPaths_exposeOnlyUpdatesCacheSubdir() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val authority = AndroidApkInstallerPort.authority(app.packageName)
        @Suppress("DEPRECATION")
        val providerInfo = app.packageManager.resolveContentProvider(authority, PackageManager.GET_META_DATA)

        assertWithMessage("Expected FileProvider registered for authority $authority")
            .that(providerInfo)
            .isNotNull()
        assertThat(providerInfo!!.name).isEqualTo(FileProvider::class.java.name)
        assertThat(providerInfo.exported).isFalse()
        assertThat(providerInfo.grantUriPermissions).isTrue()

        val declaredPaths = mutableListOf<Triple<String, String?, String?>>()
        providerInfo.loadXmlMetaData(app.packageManager, "android.support.FILE_PROVIDER_PATHS").use { parser ->
            assertThat(parser).isNotNull()
            var event = parser!!.eventType
            while (event != XmlPullParser.END_DOCUMENT) {
                if (event == XmlPullParser.START_TAG && parser.name != "paths") {
                    declaredPaths += Triple(
                        parser.name,
                        parser.getAttributeValue(null, "name"),
                        parser.getAttributeValue(null, "path"),
                    )
                }
                event = parser.next()
            }
        }

        assertThat(declaredPaths).containsExactly(Triple("cache-path", "updates", "updates/"))
    }

    @Test
    fun launchInstaller_exposesApkThroughFileProviderAndLaunchesViewIntent() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val updatesDir = File(app.cacheDir, "updates").apply { mkdirs() }
        val apkFile = File(updatesDir, "jinchi-test.apk")
        val payload = "fake-apk-bytes".toByteArray()
        apkFile.writeBytes(payload)

        var failure: Throwable? = null
        val port = AndroidApkInstallerPort(
            context = app,
            resolveApkUri = ::resolveUriCrossPlatform,
            onLaunchFailure = { failure = it },
        )
        val result = port.launchInstaller(apkFile)

        assertWithMessage("Unexpected launch failure: ${failure?.stackTraceToString()}")
            .that(result)
            .isEqualTo(InstallLaunchResult.LAUNCHED)
        val launched = shadowOf(app).nextStartedActivity
        assertThat(launched).isNotNull()
        assertThat(launched.action).isEqualTo(Intent.ACTION_VIEW)
        assertThat(launched.type).isEqualTo("application/vnd.android.package-archive")
        assertThat(launched.flags and Intent.FLAG_ACTIVITY_NEW_TASK).isNotEqualTo(0)
        assertThat(launched.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION).isNotEqualTo(0)

        val uri = launched.data
        assertThat(uri).isNotNull()
        assertThat(uri.toString()).isEqualTo("content://${app.packageName}.updates/updates/jinchi-test.apk")
        if (File.separatorChar == '/') {
            val readBack = app.contentResolver.openInputStream(uri!!)?.use { it.readBytes() }
            assertThat(readBack).isEqualTo(payload)
        }
    }

    @Test
    fun launchInstaller_returnsFailedAndReportsCauseWhenFileOutsideConfiguredPath() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val outsideFile = File(app.cacheDir, "outside.apk").apply { writeText("nope") }

        var failure: Throwable? = null
        val result = AndroidApkInstallerPort(app, onLaunchFailure = { failure = it })
            .launchInstaller(outsideFile)

        assertThat(result).isEqualTo(InstallLaunchResult.FAILED)
        assertThat(failure).isInstanceOf(IllegalArgumentException::class.java)
        assertThat(shadowOf(app).nextStartedActivity).isNull()
    }

    @Test
    fun launchInstaller_returnsNoHandlerWhenActivityNotFound() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val updatesDir = File(app.cacheDir, "updates").apply { mkdirs() }
        val apkFile = File(updatesDir, "jinchi-no-handler.apk").apply { writeText("apk") }

        val throwingContext = object : ContextWrapper(app) {
            override fun startActivity(intent: Intent?) {
                throw ActivityNotFoundException("No installer available")
            }
        }

        var failure: Throwable? = null
        val result = AndroidApkInstallerPort(
            context = throwingContext,
            resolveApkUri = ::resolveUriCrossPlatform,
            onLaunchFailure = { failure = it },
        ).launchInstaller(apkFile)

        assertWithMessage("Unexpected launch failure: ${failure?.stackTraceToString()}")
            .that(result)
            .isEqualTo(InstallLaunchResult.NO_HANDLER)
        assertThat(failure).isNull()
    }

    /**
     * androidx.core FileProvider$SimplePathStrategy.belongsToRoot hardcodes '/' as the path
     * separator, which rejects valid Windows canonical paths in local Robolectric runs while
     * working on Android and Linux CI. Use the real FileProvider on POSIX hosts and mirror its
     * updates/ root check on Windows so both environments stay strictly verified.
     */
    private fun resolveUriCrossPlatform(context: Context, authority: String, file: File): Uri {
        if (File.separatorChar == '/') {
            return FileProvider.getUriForFile(context, authority, file)
        }
        val expectedAuthority = AndroidApkInstallerPort.authority(context.packageName)
        require(authority == expectedAuthority) { "Unexpected authority: $authority" }
        val updatesRoot = File(context.cacheDir, "updates").canonicalFile.toPath()
        val targetPath = file.canonicalFile.toPath()
        require(targetPath.startsWith(updatesRoot)) {
            "Failed to find configured root that contains ${file.canonicalPath}"
        }
        val relative = updatesRoot.relativize(targetPath).toString().replace('\\', '/')
        return Uri.parse("content://$authority/updates/$relative")
    }
}
