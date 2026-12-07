package com.campuseats.notify

/**
 * 通知来源（Spec #18）：按平台与会话形态区分，白名单与自动清理开关均按来源分别配置。
 */
enum class NotifySource(val displayName: String) {
    WECHAT_GROUP("微信群"),
    WECHAT_SERVICE_NOTICE("微信服务通知"),
    WECOM_SERVICE("企微客服"),
    WEIDIAN("微店"),
}

/**
 * 从系统 `StatusBarNotification` 抽取的纯数据快照。
 *
 * Service 适配层只负责把 Android 对象拆成这些原始字段；业务判断全部在纯 Kotlin 编排层，
 * 单测可直接构造快照，无需 Robolectric 或 mock NotificationManager。
 */
data class NotificationSnapshot(
    val packageName: String,
    val channelId: String?,
    val category: String?,
    val title: String?,
    val text: String?,
    val key: String,
    val tag: String?,
    val id: Int,
    val postTimeMillis: Long,
) {
    /** 标题 + 正文拼接的展示文本，供关键词 / 白名单匹配。 */
    val displayText: String
        get() = listOfNotNull(title?.trim(), text?.trim())
            .filter { it.isNotEmpty() }
            .joinToString(" ")
}

/**
 * 用户在 DataStore 中配置的分来源白名单（Spec #18）。
 * 名称匹配走规范化（去空白、忽略大小写），不硬编码任何真实群名 / 商家名。
 */
data class NotificationWhitelist(
    val wechatGroupNames: List<String> = emptyList(),
    val wecomServiceNames: List<String> = emptyList(),
    val wechatServiceNoticeMiniPrograms: List<String> = emptyList(),
    val weidianMerchantNames: List<String> = emptyList(),
    /** 微店「推送消息」(`channel_push`) 为候选渠道，默认关闭，需用户显式开启。 */
    val weidianPushChannelEnabled: Boolean = false,
)
