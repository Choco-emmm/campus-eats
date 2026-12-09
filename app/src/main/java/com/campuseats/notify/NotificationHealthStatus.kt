package com.campuseats.notify

import com.campuseats.core.PlatformPackages

/**
 * 通知健康卡展示的最近一条通知元数据。
 *
 * 隐私白名单：只持久化通知时间、来源 App 标识、正文长度、标题 / 正文是否存在这四类元数据；
 * 标题文本、正文文本、群名（会话名）一律不落盘、不进日志、不进崩溃上报，
 * 因此本结构根本不声明对应字段，而不是「存了再清空」。
 */
data class NotificationHealthStatus(
    /** 最近一次通知到达时间（epoch 毫秒）；从未收到通知时为 null。 */
    val lastNotifiedEpochMillis: Long?,
    /** 来源 App 包名标识；不记录群名 / 客服名 / 小程序名。 */
    val sourceAppPackage: String?,
    /** 正文长度（字符数，去首尾空白后）；无正文时为 0。 */
    val bodyLength: Int,
    /** 标题是否存在（非空白）；只存标志，不存标题文本。 */
    val titlePresent: Boolean,
    /** 正文是否存在（非空白）；只存标志，不存正文文本。 */
    val bodyPresent: Boolean,
) {
    /** 还没有收到过通知，健康卡展示空态。 */
    val isEmpty: Boolean
        get() = lastNotifiedEpochMillis == null

    /** 标题为空或正文为空：系统通知详情 / 锁屏内容可能被隐藏，需要提示用户检查设置。 */
    val needsVisibilityHint: Boolean
        get() = !titlePresent || !bodyPresent

    companion object {
        val EMPTY = NotificationHealthStatus(
            lastNotifiedEpochMillis = null,
            sourceAppPackage = null,
            bodyLength = 0,
            titlePresent = false,
            bodyPresent = false,
        )
    }
}

/**
 * 来源 App 包名 → 展示名；未收录的包名原样展示。包名常量统一取自 [PlatformPackages]，
 * 这里不重复写第三方包名字面量。
 */
fun sourceAppDisplayName(packageName: String?): String = when (packageName) {
    PlatformPackages.WECHAT -> "微信"
    PlatformPackages.WEWORK -> "企业微信"
    PlatformPackages.WEIDIAN -> "微店"
    else -> packageName ?: "未知应用"
}
