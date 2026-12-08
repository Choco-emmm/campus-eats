package com.campuseats.notify

import android.content.Context
import android.content.Intent
import android.provider.Settings

/**
 * 生产端口实现：权限查询读 `Settings.Secure`，跳转系统「通知使用权」设置页。
 */
class AndroidNotificationGateway(
    private val context: Context,
) : NotificationGateway {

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

    private companion object {
        const val ENABLED_NOTIFICATION_LISTENERS_KEY = "enabled_notification_listeners"
    }
}
