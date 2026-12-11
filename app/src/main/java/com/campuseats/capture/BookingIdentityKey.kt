package com.campuseats.capture

/**
 * 预订标识（接龙 / 团链接）归一：同一条预订的链接、小程序 token、口令归一为同一稳定键；
 * 正文没有可辨认预订标识时返回 null，归场降级为「同商家同日」口径，不据此承认同日多场。
 *
 * 标识只取平台内可复现的跳转目标（链接 / token / 口令片段），不把商家名、商品名等文案纳入键。
 */
internal object BookingIdentityKey {

    /** 从分享文本提取预订标识；无链接 / 口令 / 小程序 token 时返回 null。 */
    fun fromText(text: String?): String? {
        val candidate = ShareTextParser.parse(text.orEmpty()).firstOrNull() ?: return null
        val target = normalizeTarget(candidate.rawTarget) ?: return null
        return "${candidate.platform.name}:$target"
    }

    private fun normalizeTarget(rawTarget: String): String? {
        val target = rawTarget.trim().lowercase().replace(Regex("\\s+"), " ")
        return target.ifBlank { null }
    }
}
