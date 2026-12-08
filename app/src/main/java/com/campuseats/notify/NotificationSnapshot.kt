package com.campuseats.notify

/**
 * 通知来源：按平台与会话形态区分。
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
    /** 扩展长文本：`EXTRA_BIG_TEXT` 与 MessagingStyle 消息合并后的正文；基础摘要被折叠截断时兜底。 */
    val expandedText: String? = null,
) {
    /**
     * 标题 + 正文拼接的展示文本，供关键词 / 源渠道匹配使用；扩展长文本比基础摘要
     * 更完整（去空白后更长）时一并纳入匹配口径，避免折叠摘要漏匹配商家 / 关键词。
     */
    val displayText: String
        get() {
            val base = listOfNotNull(title?.trim(), text?.trim())
                .filter { it.isNotEmpty() }
                .joinToString(" ")
            val expanded = expandedText?.trim().orEmpty()
            return if (expanded.isNotEmpty() && expanded.length > base.length) expanded else base
        }

    /**
     * 解析入库使用的正文：扩展长文本比基础摘要更完整（去空白后更长）时优先采用，
     * 否则回退基础摘要；仍为空时用标题兜底。
     */
    val resolvableBody: String
        get() {
            val base = text?.trim().orEmpty().ifEmpty { title.orEmpty().trim() }
            val expanded = expandedText?.trim().orEmpty()
            return if (expanded.isNotEmpty() && expanded.length > base.length) expanded else base
        }
}

/**
 * 用户在 DataStore 中配置的本地捕获策略。
 *
 * 目标应用（微信 / 企业微信 / 微店）默认全部监听，无需预填白名单；
 * [ignoredSources] 保存用户一键「忽略此来源」的群 / 客服 / 小程序名（规范化后比较）。
 */
data class NotificationPolicy(
    val ignoredSources: List<String> = emptyList(),
)
