package com.campuseats.notify

/**
 * 通知系统交互薄端口（Spec #18 防误清红线）。
 *
 * 业务编排层只依赖本接口：权限查询、跳系统设置、`cancelNotification` 全部经此接缝；
 * JVM / Robolectric 测试用 Fake 记录调用，不 mock NotificationManager。
 */
interface NotificationGateway {
    /** 是否已授予「通知使用权」监听权限。 */
    fun isPermissionGranted(): Boolean

    /** 跳转系统「通知使用权」设置页。 */
    fun openPermissionSettings()

    /** 清理一条已落盘确认的通知；红线未通过时编排层不会调用本方法。 */
    fun cancel(packageName: String?, tag: String?, id: Int)
}

object NoOpNotificationGateway : NotificationGateway {
    override fun isPermissionGranted(): Boolean = false
    override fun openPermissionSettings() = Unit
    override fun cancel(packageName: String?, tag: String?, id: Int) = Unit
}
