package com.campuseats.notify

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowPowerManager

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class AndroidWakeLockPortTest {

    private lateinit var context: Context
    private lateinit var port: AndroidWakeLockPort

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        port = AndroidWakeLockPort(context)
    }

    @Test
    fun acquireWithTimeout_holdsPartialWakeLock() {
        port.acquire(10_000L)

        val lock = ShadowPowerManager.getLatestWakeLock()
        assertThat(lock).isNotNull()
        assertThat(lock.isHeld).isTrue()
        port.release()
        assertThat(lock.isHeld).isFalse()
    }

    @Test
    fun manifest_requestsWakeLockPermission() {
        val info = context.packageManager.getPackageInfo(
            context.packageName,
            android.content.pm.PackageManager.GET_PERMISSIONS,
        )
        assertThat(info.requestedPermissions?.toList())
            .contains(android.Manifest.permission.WAKE_LOCK)
    }

    @Test
    fun releaseAfterAcquire_isIdempotentWithoutDoubleReleaseCrash() {
        port.acquire(10_000L)
        port.release()
        port.release()
    }

    @Test
    fun reAcquireAfterRelease_worksAgain() {
        port.acquire(10_000L)
        port.release()
        port.acquire(10_000L)
        port.release()

        assertThat(ShadowPowerManager.getLatestWakeLock().isHeld).isFalse()
    }
}
