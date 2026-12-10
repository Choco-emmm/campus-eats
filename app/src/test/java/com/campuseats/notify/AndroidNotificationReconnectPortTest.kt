package com.campuseats.notify

import android.content.ComponentName
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * 系统标准重绑适配：调用 [NotificationListenerService.requestRebind] 静态方法，
 * 组件名由服务包名与类名拼成；底层绑定失败时不抛异常，返回 false。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class AndroidNotificationReconnectPortTest {

    private lateinit var port: AndroidNotificationReconnectPort
    private lateinit var component: ComponentName

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        port = AndroidNotificationReconnectPort()
        component = ComponentName(context, CampusEatsNotificationListenerService::class.java)
    }

    @Test
    fun requestRebind_invokesStandardStaticRebindWithoutThrow() {
        val rebound = port.requestRebind(component)

        // 标准重绑已按组件名发起；Robolectric 环境下绑定为影子空实现，不抛异常。
        assertThat(rebound).isTrue()
    }
}
