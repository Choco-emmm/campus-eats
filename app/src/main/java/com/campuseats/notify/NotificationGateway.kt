package com.campuseats.notify

/**
 * 通知系统交互薄端口。
 *
 * 业务编排层只依赖本接口：权限查询与跳系统设置经此接缝；
 * JVM / Robolectric 测试用 Fake 记录调用，不 mock NotificationManager。
 * 应用不提供清除系统通知的能力。
 */
interface NotificationGateway {
    /** 是否已授予「通知使用权」监听权限。 */
    fun isPermissionGranted(): Boolean

    /** 跳转系统「通知使用权」设置页。 */
    fun openPermissionSettings()
}

object NoOpNotificationGateway : NotificationGateway {
    override fun isPermissionGranted(): Boolean = false
    override fun openPermissionSettings() = Unit
}
