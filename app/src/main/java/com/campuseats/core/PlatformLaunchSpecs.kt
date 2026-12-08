package com.campuseats.core

object PlatformPackages {
    const val MEITUAN = "com.sankuai.meituan"
    const val TAOBAO = "com.taobao.taobao"
    const val WECHAT = "com.tencent.mm"
    const val WEWORK = "com.tencent.wework"
    const val WEIDIAN = "com.koudai.weidian.buyer"
    const val JD = "com.jd.mobile"
    const val PDD = "com.xunmeng.pinduoduo"
}

object PlatformSchemes {
    const val HTTP = "http://"
    const val HTTPS = "https://"
    const val SEPARATOR = "://"

    val MEITUAN_DIRECT_PREFIXES = listOf("imeituan://", "meituanwaimai://")
    /** 美团内嵌容器协议：把 HTTPS 短链交给美团 App 内的容器打开，避免掉进系统浏览器。 */
    const val MEITUAN_H5_BRIDGE_PREFIX = "imeituan://www.meituan.com/web?url="
    const val TAOBAO_DIRECT_PREFIX = "tbopen://"
    const val TAOBAO_H5_BRIDGE_PREFIX =
        "tbopen://m.taobao.com/tbopen/index.html?action=ali.open.nav&module=h5&url="
    const val WEIDIAN_DIRECT_PREFIX = "weidian://"
    const val WECHAT_SCHEME_PREFIX = "weixin://"
    /** 微信小程序口令：`#小程序://...`，只能在微信聊天框内粘贴后点击进入。 */
    const val WECHAT_MINI_PROGRAM_TOKEN_PREFIX = "#小程序://"
    /** 腾讯官方小程序外链中转域名：浏览器落地页会自动拉起微信。 */
    const val WECHAT_BRIDGE_HOST = "wxaurl.cn"

    /**
     * Android 11+ 包可见性声明：App 按这些 scheme 探测目标应用是否可唤端，
     * 缺失时 `resolveActivity` 会把已安装的 App 误判为未安装。
     */
    val QUERY_SCHEMES = listOf(
        "imeituan",
        "meituanwaimai",
        "tbopen",
        "taobao",
        "weidian",
        "weixin",
        "openapp.jdmobile",
        "pinduoduo",
    )

    fun isHttpUrl(value: String): Boolean =
        value.startsWith(HTTPS, ignoreCase = true) || value.startsWith(HTTP, ignoreCase = true)

    fun hasAnyScheme(value: String): Boolean = isHttpUrl(value) || value.contains(SEPARATOR)

    fun isMeituanDirectUri(value: String): Boolean =
        MEITUAN_DIRECT_PREFIXES.any { value.startsWith(it, ignoreCase = true) }

    fun isTaobaoDirectUri(value: String): Boolean =
        value.startsWith(TAOBAO_DIRECT_PREFIX, ignoreCase = true)

    fun isWeidianDirectUri(value: String): Boolean =
        value.startsWith(WEIDIAN_DIRECT_PREFIX, ignoreCase = true)

    fun isWeixinScheme(value: String): Boolean =
        value.startsWith(WECHAT_SCHEME_PREFIX, ignoreCase = true)

    fun isWechatMiniProgramToken(value: String): Boolean =
        value.startsWith(WECHAT_MINI_PROGRAM_TOKEN_PREFIX)

    fun isWechatBridgeUrl(value: String): Boolean =
        isHttpUrl(value) && value.contains(WECHAT_BRIDGE_HOST, ignoreCase = true)

    /** 微信群普通群名：非小程序口令、非任意 scheme / 网址口令。 */
    fun isPlainWechatGroupTarget(value: String): Boolean {
        val cleaned = value.trim()
        if (cleaned.isEmpty()) return false
        if (isWechatMiniProgramToken(cleaned)) return false
        if (hasAnyScheme(cleaned)) return false
        return true
    }

    fun buildTaobaoH5BridgeUri(encodedUrl: String): String = "$TAOBAO_H5_BRIDGE_PREFIX$encodedUrl"

    fun buildMeituanH5BridgeUri(encodedUrl: String): String = "$MEITUAN_H5_BRIDGE_PREFIX$encodedUrl"
}

object LaunchCopy {
    const val MISSING_PREFERRED_CHANNEL = "该商家尚未配置渠道入口"
    const val EMPTY_NOTE_URL = "备注外链为空"
    const val EMPTY_CHANNEL_TARGET = "渠道入口内容为空"

    const val NOTE_URL_LABEL = "备注外链"
    const val FALLBACK_CUSTOM_LABEL = "备注入口"
    const val WECHAT_GROUP_LABEL = "微信群名"
    const val WECHAT_APP_NAME = "微信"
    const val WECHAT_ENTRY_LABEL = "微信入口"
    const val MINI_PROGRAM_TOKEN_LABEL = "小程序口令"
    const val MEITUAN_CODE_LABEL = "美团口令"
    const val MEITUAN_LINK_LABEL = "美团链接"
    const val MEITUAN_STORE_LABEL = "美团商家店名"
    const val TAOBAO_APP_NAME = "淘宝"
    const val TAOBAO_CODE_LABEL = "淘宝闪购口令"
    const val TAOBAO_LINK_LABEL = "淘宝链接"
    const val WEIDIAN_ENTRY_LABEL = "微店入口"
    const val JD_APP_NAME = "京东"
    const val PDD_APP_NAME = "拼多多"
    const val ECOMMERCE_LINK_LABEL = "电商链接"
    const val ECOMMERCE_STORE_LABEL = "商品/店名"

    /** 引导弹窗确认按钮动作文案。 */
    const val ACTION_OPEN_MEITUAN = "前往美团"
    const val ACTION_OPEN_WECHAT = "前往微信"

    const val MINI_PROGRAM_TOKEN_COPIED = "已复制小程序口令，在微信聊天框粘贴发送即可点击进入"

    fun shareCodeLabel(platformName: String): String = "${platformName}口令"
    fun opening(label: String): String = "正在打开$label"
    fun copiedToClipboard(label: String): String = "已复制「$label」到剪贴板"
    fun directOpenFallback(label: String): String = "无法直接打开，已复制$label"
    fun copiedAndOpening(label: String, appName: String): String = "已复制$label，正在打开$appName"
    fun copiedMissingApp(label: String, appName: String): String = "已复制$label，未检测到$appName"
    fun copiedManualOpen(label: String, appName: String): String = "已复制$label，请手动打开$appName"
    fun awaitingConfirm(appName: String): String = "已复制，确认后前往$appName"
    fun copiedWechatSearchHint(name: String): String = "已复制「$name」，请在微信顶部搜索粘贴"
    fun copiedMeituanStoreHint(name: String): String = "已复制店名「$name」，正在打开美团，粘贴搜索即可直达"
    fun copiedTaobaoStoreHint(name: String): String = "已复制店名「$name」，正在打开淘宝，粘贴搜索即可直达"
    fun copiedTaobaoShareHint(label: String): String = "已复制$label，正在打开淘宝；未自动弹出时请粘贴到搜索框"
    fun copiedEcommerceStoreHint(name: String, appName: String): String =
        "已复制「$name」，正在打开$appName，粘贴搜索即可直达"
}
