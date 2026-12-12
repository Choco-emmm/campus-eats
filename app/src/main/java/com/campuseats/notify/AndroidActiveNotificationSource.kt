package com.campuseats.notify

import android.app.Notification

/**
 * 生产实现：经已绑定的监听服务读取通知栏活跃会话，套用渠道策略过滤出可监听会话，
 * 只抽取会话名 / 来源 App / 最近活跃时间；不读取、不缓存任何消息正文。
 *
 * 监听服务未绑定（权限未授予或尚未连接）时返回空候选，由冷启动向导提示先完成权限引导。
 */
class AndroidActiveNotificationSource(
    private val policy: NotificationChannelPolicy = NotificationChannelPolicy(),
) : ActiveNotificationSource {

    override suspend fun activeSessions(): List<ActiveNotificationSourceItem> {
        val service = CampusEatsNotificationListenerService.boundService ?: return emptyList()
        val active = runCatching { service.activeNotifications }.getOrDefault(emptyArray())
        return active.mapNotNull { sbn ->
            val notification = sbn.notification ?: return@mapNotNull null
            val extras = notification.extras
            val snapshot = NotificationSnapshot(
                packageName = sbn.packageName,
                channelId = notification.channelId,
                category = notification.category,
                title = extras?.getString(Notification.EXTRA_TITLE),
                text = extras?.getString(Notification.EXTRA_TEXT),
                key = sbn.key,
                tag = sbn.tag,
                id = sbn.id,
                postTimeMillis = notification.`when`,
            )
            val accepted = policy.decide(snapshot) as? ChannelDecision.Accepted ?: return@mapNotNull null
            ActiveNotificationSourceItem(
                groupName = accepted.sourceKey,
                sourceApp = sourceAppDisplayName(sbn.packageName),
                lastActiveEpochMillis = notification.`when`,
            )
        }
    }
}
