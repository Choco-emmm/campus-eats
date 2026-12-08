package com.campuseats.testutil

import com.campuseats.notify.NotificationGateway

/**
 * 通知端口 Fake：记录收到的 `cancelNotification` 调用与设置跳转，不触碰 NotificationManager。
 */
class FakeNotificationGateway(
    var permissionGranted: Boolean = false,
) : NotificationGateway {

    data class CancelRequest(val packageName: String?, val tag: String?, val id: Int)

    val cancelled = mutableListOf<CancelRequest>()
    var settingsOpened: Boolean = false

    override fun isPermissionGranted(): Boolean = permissionGranted

    override fun openPermissionSettings() {
        settingsOpened = true
    }

    override fun cancel(packageName: String?, tag: String?, id: Int) {
        cancelled.add(CancelRequest(packageName, tag, id))
    }
}
