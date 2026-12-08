package com.campuseats.notify

import android.app.Notification
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import com.campuseats.CampusEatsApplication
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * 系统通知监听薄适配（Spec #18）：只负责把 [StatusBarNotification] 拆成纯数据
 * [NotificationSnapshot] 交给编排层；渠道判定、白名单、落盘与防误清红线全部在纯 Kotlin
 * 编排层，本类不写任何业务规则。
 */
class CampusEatsNotificationListenerService : NotificationListenerService() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onListenerConnected() {
        super.onListenerConnected()
        gateway()?.activeListener = this
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        val notification = sbn?.notification ?: return
        val snapshot = NotificationSnapshot(
            packageName = sbn.packageName,
            channelId = notification.channelId,
            category = notification.category,
            title = notification.extras?.getString(Notification.EXTRA_TITLE),
            text = notification.extras?.getString(Notification.EXTRA_TEXT),
            key = sbn.key,
            tag = sbn.tag,
            id = sbn.id,
            postTimeMillis = notification.`when`,
        )
        scope.launch {
            val container = (application as? CampusEatsApplication)?.container ?: return@launch
            container.notificationOrchestrator.handle(snapshot)
        }
    }

    override fun onListenerDisconnected() {
        gateway()?.activeListener = null
        super.onListenerDisconnected()
    }

    private fun gateway(): AndroidNotificationGateway? =
        (application as? CampusEatsApplication)?.container?.notificationGateway
            as? AndroidNotificationGateway
}
