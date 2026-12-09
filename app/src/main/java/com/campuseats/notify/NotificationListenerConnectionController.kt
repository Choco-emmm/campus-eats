package com.campuseats.notify

import com.campuseats.core.Clock
import com.campuseats.storage.UserPreferencesRepository

/**
 * 监听连接状态编排：正常连接不触发重绑；断连才请求重绑，并记录最近一次重绑时间。
 * 时间戳经注入的 [Clock] 取时，落盘到 [UserPreferencesRepository]。
 */
class NotificationListenerConnectionController(
    private val reconnectPort: NotificationReconnectPort,
    private val preferences: UserPreferencesRepository,
    private val clock: Clock,
) {

    /** 服务正常绑定回调：无需重绑，也不记录重绑时间。 */
    fun onConnected() = Unit

    /** 服务断连回调：请求系统重新绑定，并记录本次重绑时间。 */
    suspend fun onDisconnected() {
        reconnectPort.requestRebind()
        preferences.setLastNotifyRebindEpochMillis(clock.nowEpochMillis())
    }
}
