package com.campuseats.core

import android.content.Context
import android.net.ConnectivityManager
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class AndroidNetworkAvailabilityPortTest {

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
    }

    @Test
    fun noConnectivityService_reportsOffline() {
        val port = AndroidNetworkAvailabilityPort(context)

        // Robolectric 默认无活动网络；接缝离线判定只影响 AI 直传，不阻断离线 OCR。
        assertThat(port.isOnline()).isFalse()
    }

    @Test
    fun noOpPort_reportsOffline() {
        assertThat(NoOpNetworkAvailabilityPort.isOnline()).isFalse()
    }
}
