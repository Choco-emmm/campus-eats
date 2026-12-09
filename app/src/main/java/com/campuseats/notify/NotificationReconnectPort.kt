package com.campuseats.notify

import android.content.ComponentName
import android.service.notification.NotificationListenerService

/**
 * 通知监听断连后的重绑薄端口：编排 / 连接编排层只依赖此接口，测试注入 Fake。
 * 系统标准重绑是 [NotificationListenerService.requestRebind] 静态方法，按组件名请求系统重新绑定；
 * 返回标准重绑是否已成功发出。
 */
interface NotificationReconnectPort {
    /** 请求系统重新绑定组件 [component]；系统侧绑定失败时返回 false。 */
    fun requestRebind(component: ComponentName): Boolean
}

object NoOpNotificationReconnectPort : NotificationReconnectPort {
    override fun requestRebind(component: ComponentName): Boolean = false
}

/**
 * 系统标准重绑适配：调用 [NotificationListenerService.requestRebind]，
 * 不再用 startService 启动监听服务；后台服务启动 / 绑定限制下该路径才可能恢复绑定。
 */
class AndroidNotificationReconnectPort : NotificationReconnectPort {

    override fun requestRebind(component: ComponentName): Boolean = runCatching {
        NotificationListenerService.requestRebind(component)
        true
    }.getOrDefault(false)
}
