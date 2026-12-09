package com.campuseats.notify

import android.content.Context
import android.content.Intent

/**
 * 通知监听断连后的重绑薄端口：编排 / 连接编排层只依赖此接口，测试注入 Fake。
 */
interface NotificationReconnectPort {
    /** 请求系统重新绑定监听服务；系统侧绑定失败时静默降级。 */
    fun requestRebind()
}

object NoOpNotificationReconnectPort : NotificationReconnectPort {
    override fun requestRebind() = Unit
}

class AndroidNotificationReconnectPort(
    private val context: Context,
) : NotificationReconnectPort {

    override fun requestRebind() {
        runCatching {
            val intent = Intent(context, CampusEatsNotificationListenerService::class.java)
            context.startService(intent)
        }
    }
}
