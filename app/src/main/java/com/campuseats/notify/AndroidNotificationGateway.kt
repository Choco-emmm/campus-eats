package com.campuseats.notify

import android.content.Context
import android.content.Intent
import android.provider.Settings

/**
 * 生产端口实现：权限查询读 `Settings.Secure`，跳转系统「通知使用权」设置页；
 * `cancelNotification` 转发到已连接的监听服务实例（只有监听服务能取消观察到的通知）。
 */
class AndroidNotificationGateway(
    private val context: Context,
) : NotificationGateway {

    /** 由监听服务在连接 / 销毁时注册与解绑。 */
    @Volatile
    var activeListener: CampusEatsNotificationListenerService? = null

    override fun isPermissionGranted(): Boolean {
        return runCatching {
            val enabled = Settings.Secure.getString(
                context.contentResolver,
                ENABLED_NOTIFICATION_LISTENERS_KEY,
            ) ?: return false
            val self = context.packageName
            enabled.split(":").any { it == self || it.startsWith("$self/") }
        }.getOrDefault(false)
    }

    override fun openPermissionSettings() {
        runCatching {
            val intent = Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
        }
    }

    override fun cancel(packageName: String?, tag: String?, id: Int) {
        activeListener?.cancelNotification(packageName, tag, id)
    }

    private companion object {
        const val ENABLED_NOTIFICATION_LISTENERS_KEY = "enabled_notification_listeners"
    }
}
