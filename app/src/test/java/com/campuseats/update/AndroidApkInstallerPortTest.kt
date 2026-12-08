package com.campuseats.update

import android.app.Application
import android.content.ActivityNotFoundException
import android.content.ContextWrapper
import android.content.Intent
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import java.io.File

@RunWith(RobolectricTestRunner::class)
class AndroidApkInstallerPortTest {

    @Test
    fun launchInstaller_exposesApkThroughFileProviderAndLaunchesViewIntent() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val updatesDir = File(app.cacheDir, "updates").apply { mkdirs() }
        val apkFile = File(updatesDir, "jinchi-test.apk")
        val payload = "fake-apk-bytes".toByteArray()
        apkFile.writeBytes(payload)

        val port = AndroidApkInstallerPort(app)
        val result = port.launchInstaller(apkFile)

        assertThat(result).isEqualTo(InstallLaunchResult.LAUNCHED)
        val launched = shadowOf(app).nextStartedActivity
        assertThat(launched).isNotNull()
        assertThat(launched.action).isEqualTo(Intent.ACTION_VIEW)
        assertThat(launched.type).isEqualTo("application/vnd.android.package-archive")
        assertThat(launched.flags and Intent.FLAG_ACTIVITY_NEW_TASK).isNotEqualTo(0)
        assertThat(launched.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION).isNotEqualTo(0)

        val uri = launched.data
        assertThat(uri).isNotNull()
        assertThat(uri.toString()).isEqualTo("content://${app.packageName}.updates/updates/jinchi-test.apk")
        val readBack = app.contentResolver.openInputStream(uri!!)?.use { it.readBytes() }
        assertThat(readBack).isEqualTo(payload)
    }

    @Test
    fun launchInstaller_returnsFailedWhenFileOutsideConfiguredFileProviderPath() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val outsideFile = File(app.cacheDir, "outside.apk").apply { writeText("nope") }

        val result = AndroidApkInstallerPort(app).launchInstaller(outsideFile)

        assertThat(result).isEqualTo(InstallLaunchResult.FAILED)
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

        val result = AndroidApkInstallerPort(throwingContext).launchInstaller(apkFile)

        assertThat(result).isEqualTo(InstallLaunchResult.NO_HANDLER)
    }
}
