package com.campuseats.notify

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class AndroidNotificationReconnectPortTest {

    private lateinit var context: Context
    private lateinit var port: AndroidNotificationReconnectPort

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        port = AndroidNotificationReconnectPort(context)
    }

    @Test
    fun requestRebind_doesNotThrowWhenSystemBindNudgeFails() {
        port.requestRebind()
    }
}
