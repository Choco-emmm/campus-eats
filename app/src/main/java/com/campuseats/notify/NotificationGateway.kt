package com.campuseats.notify

/** 一条本地汇总通知：编排层合并多条临期 / 过期现货后只发这一条。 */
data class LocalSummaryNotification(
    val id: String,
    val title: String,
    val body: String,
    /** 点击通知后直达采购建议视图。 */
    val openPurchaseAdvice: Boolean = false,
)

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

    /** 发布一条本地汇总通知；Fake 记录调用，不触碰 NotificationManager。 */
    fun postSummaryNotification(message: LocalSummaryNotification)
}

object NoOpNotificationGateway : NotificationGateway {
    override fun isPermissionGranted(): Boolean = false
    override fun openPermissionSettings() = Unit
    override fun postSummaryNotification(message: LocalSummaryNotification) = Unit
}
