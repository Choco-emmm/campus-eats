package com.campuseats.core

object PlatformPackages {
    const val MEITUAN = "com.sankuai.meituan"
    const val TAOBAO = "com.taobao.taobao"
    const val WECHAT = "com.tencent.mm"
    const val WEWORK = "com.tencent.wework"
    const val WEIDIAN = "com.koudai.weidian.buyer"
}

object PlatformSchemes {
    const val HTTP = "http://"
    const val HTTPS = "https://"
    const val SEPARATOR = "://"

    val MEITUAN_DIRECT_PREFIXES = listOf("imeituan://", "meituanwaimai://")
    const val TAOBAO_DIRECT_PREFIX = "tbopen://"
    const val TAOBAO_H5_BRIDGE_PREFIX =
        "tbopen://m.taobao.com/tbopen/index.html?action=ali.open.nav&module=h5&url="
    const val WEIDIAN_DIRECT_PREFIX = "weidian://"

    fun isHttpUrl(value: String): Boolean =
        value.startsWith(HTTPS, ignoreCase = true) || value.startsWith(HTTP, ignoreCase = true)

    fun hasAnyScheme(value: String): Boolean = isHttpUrl(value) || value.contains(SEPARATOR)

    fun isMeituanDirectUri(value: String): Boolean =
        MEITUAN_DIRECT_PREFIXES.any { value.startsWith(it, ignoreCase = true) }

    fun isTaobaoDirectUri(value: String): Boolean =
        value.startsWith(TAOBAO_DIRECT_PREFIX, ignoreCase = true)

    fun isWeidianDirectUri(value: String): Boolean =
        value.startsWith(WEIDIAN_DIRECT_PREFIX, ignoreCase = true)

    fun buildTaobaoH5BridgeUri(encodedUrl: String): String = "$TAOBAO_H5_BRIDGE_PREFIX$encodedUrl"
}

object LaunchCopy {
    const val MISSING_PREFERRED_CHANNEL = "该商家尚未配置渠道入口"
    const val EMPTY_NOTE_URL = "备注外链为空"
    const val EMPTY_CHANNEL_TARGET = "渠道入口内容为空"

    const val NOTE_URL_LABEL = "备注外链"
    const val FALLBACK_CUSTOM_LABEL = "备注入口"
    const val WECHAT_GROUP_LABEL = "微信群名"
    const val WECHAT_APP_NAME = "微信"
    const val MEITUAN_CODE_LABEL = "美团口令"
    const val MEITUAN_LINK_LABEL = "美团链接"
    const val TAOBAO_APP_NAME = "淘宝"
    const val TAOBAO_CODE_LABEL = "淘宝闪购口令"
    const val TAOBAO_LINK_LABEL = "淘宝链接"
    const val WEIDIAN_ENTRY_LABEL = "微店入口"

    fun shareCodeLabel(platformName: String): String = "${platformName}口令"
    fun opening(label: String): String = "正在打开$label"
    fun copiedToClipboard(label: String): String = "已复制「$label」到剪贴板"
    fun directOpenFallback(label: String): String = "无法直接打开，已复制$label"
    fun copiedAndOpening(label: String, appName: String): String = "已复制$label，正在打开$appName"
    fun copiedMissingApp(label: String, appName: String): String = "已复制$label，未检测到$appName"
    fun copiedManualOpen(label: String, appName: String): String = "已复制$label，请手动打开$appName"
}
