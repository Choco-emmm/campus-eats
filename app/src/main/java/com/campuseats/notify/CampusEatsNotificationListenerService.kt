package com.campuseats.notify

import android.app.Notification
import android.content.ComponentName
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

    companion object {
        /** 当前已绑定的监听服务实例；断连 / 解绑时清空。读取通知栏活跃会话只能经由本实例。 */
        @Volatile
        var boundService: CampusEatsNotificationListenerService? = null
            private set
    }

    /**
     * 读取 MessagingStyle 消息列表与多行文本。
     * 消息原始值兼容数组 / 列表 / 单条对象 / 纯文本；类型不符的元素跳过，
     * 单条类型异常不会丢掉整条通知。
     */
    private fun readExpandedText(extras: Bundle?): String? {
        extras ?: return null
        val messages = NotificationMessageReader.readMessageTexts(
            runCatching { extras.get(Notification.EXTRA_MESSAGES) }.getOrNull(),
        )
        val textLines = NotificationMessageReader.readMessageTexts(
            runCatching { extras.get(Notification.EXTRA_TEXT_LINES) }.getOrNull(),
        )
        val bigText = extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString()
        return NotificationMessageReader.mergeExpandedText(bigText, messages, textLines)
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        val notification = sbn?.notification ?: return
        val extras = notification.extras
        val expandedText = readExpandedText(extras)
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

    override fun onListenerConnected() {
        boundService = this
        val container = (application as? CampusEatsApplication)?.container ?: return
        container.notificationListenerConnectionController.onConnected()
    }

    override fun onListenerDisconnected() {
        boundService = null
        val container = (application as? CampusEatsApplication)?.container ?: return
        val component = ComponentName(packageName, javaClass.name)
        scope.launch {
            container.notificationListenerConnectionController.onDisconnected(component)
        }
    }
}
