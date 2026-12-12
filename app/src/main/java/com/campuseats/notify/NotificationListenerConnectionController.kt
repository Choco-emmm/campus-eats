package com.campuseats.notify

import android.content.ComponentName
import com.campuseats.core.Clock
import com.campuseats.storage.UserPreferencesRepository

/**
 * 监听连接状态编排：正常连接不触发重绑；断连才请求重绑，并记录最近一次重绑时间。
 * 时间戳经注入的 [Clock] 取时，落盘到 [UserPreferencesRepository]；
 * 只有标准重绑调用成功发出后才写入时间戳，避免把未生效的重试记成已重试。
 */
class NotificationListenerConnectionController(
    private val reconnectPort: NotificationReconnectPort,
    private val preferences: UserPreferencesRepository,
    private val clock: Clock,
) {

    /** 进程内最近一次连接状态；只供顶部健康条判断「监听是否断连」，不落盘。 */
    @Volatile
    private var connected: Boolean = false

    /** 当前监听服务是否处于已绑定状态。 */
    val isConnected: Boolean
        get() = connected

    /** 服务正常绑定回调：无需重绑，也不记录重绑时间。 */
    fun onConnected() {
        connected = true
    }

    /** 服务断连回调：经端口请求系统重新绑定；成功发出后才记录本次重绑时间。 */
    suspend fun onDisconnected(component: ComponentName) {
        connected = false
        val rebound = reconnectPort.requestRebind(component)
        if (rebound) {
            preferences.setLastNotifyRebindEpochMillis(clock.nowEpochMillis())
        }
    }
}
