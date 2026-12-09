package com.campuseats.testutil

import android.content.ComponentName
import com.campuseats.notify.KeepAlivePort
import com.campuseats.notify.NotificationReconnectPort
import com.campuseats.notify.WakeLockPort

/**
 * WakeLock 测试 Fake：记录 acquire / release 次数与持锁时长，不触碰 PowerManager。
 */
class FakeWakeLockPort : WakeLockPort {

    var acquireCount: Int = 0
    var releaseCount: Int = 0
    var lastTimeoutMillis: Long? = null

    override fun acquire(timeoutMillis: Long) {
        acquireCount++
        lastTimeoutMillis = timeoutMillis
    }

    override fun release() {
        releaseCount++
    }
}

/**
 * 监听断连重绑测试 Fake：记录是否请求过重绑，不启动任何系统服务。
 */
class FakeNotificationReconnectPort : NotificationReconnectPort {

    var requestRebindCount: Int = 0
    var lastComponentName: ComponentName? = null
    var succeed: Boolean = true

    override fun requestRebind(component: ComponentName): Boolean {
        requestRebindCount++
        lastComponentName = component
        return succeed
    }
}

/**
 * 后台常驻保活通知测试 Fake：记录开关状态，不触碰 NotificationManager。
 */
class FakeKeepAlivePort : KeepAlivePort {

    var enabled: Boolean? = null
    var setCalls: Int = 0

    override fun setKeepAliveNotification(enabled: Boolean) {
        setCalls++
        this.enabled = enabled
    }
}
