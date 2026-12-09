package com.campuseats.testutil

import com.campuseats.notify.LocalSummaryNotification
import com.campuseats.notify.NotificationGateway

/**
 * 通知端口 Fake：记录是否跳转过系统设置页与发布过的汇总通知，不触碰 NotificationManager。
 */
class FakeNotificationGateway(
    var permissionGranted: Boolean = false,
) : NotificationGateway {

    var settingsOpened: Boolean = false
    val posted = mutableListOf<LocalSummaryNotification>()

    override fun isPermissionGranted(): Boolean = permissionGranted

    override fun openPermissionSettings() {
        settingsOpened = true
    }

    override fun postSummaryNotification(message: LocalSummaryNotification) {
        posted += message
    }
}
