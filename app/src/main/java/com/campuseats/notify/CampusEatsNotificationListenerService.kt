package com.campuseats.notify

import android.app.Notification
import android.os.Bundle
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import com.campuseats.CampusEatsApplication
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * 系统通知监听薄适配：只负责把 [StatusBarNotification] 拆成纯数据
 * [NotificationSnapshot] 交给编排层；渠道判定、关键词识别与落盘全部在纯 Kotlin 编排层，
 * 本类不写任何业务规则，也从不改写或清除用户的通知。
 */
class CampusEatsNotificationListenerService : NotificationListenerService() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** 读取 MessagingStyle 折叠消息列表的文本；解析异常时返回 null，不影响基础摘要链路。 */
    private fun readMessagingStyleText(extras: Bundle?): String? = runCatching {
        extras?.getParcelableArray(Notification.EXTRA_MESSAGES)
            ?.filterIsInstance<Notification.MessagingStyle.Message>()
            ?.mapNotNull { it.text?.toString()?.trim() }
            ?.filter { it.isNotEmpty() }
            ?.joinToString("\n")
    }.getOrNull()

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        val notification = sbn?.notification ?: return
        val extras = notification.extras
        val bigText = extras?.getString(Notification.EXTRA_BIG_TEXT)
        val messagingText = readMessagingStyleText(extras)
        val expandedText = listOfNotNull(
            bigText?.takeIf { it.isNotBlank() },
            messagingText?.takeIf { it.isNotBlank() },
        ).joinToString("\n").ifBlank { null }
        val snapshot = NotificationSnapshot(
            packageName = sbn.packageName,
            channelId = notification.channelId,
            category = notification.category,
            title = extras?.getString(Notification.EXTRA_TITLE),
            text = extras?.getString(Notification.EXTRA_TEXT),
            expandedText = expandedText,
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
}
