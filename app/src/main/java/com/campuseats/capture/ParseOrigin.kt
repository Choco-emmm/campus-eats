package com.campuseats.capture

/** 解析结果的真实来源：AI 直出结构化字段，还是本地规则识别。 */
enum class ParseOriginKind {
    /** 模型直出结构化字段。 */
    AI,

    /** 本地规则 / 离线 OCR 识别。 */
    LOCAL_RULE,
}

/**
 * 一次主动导入解析的来源标注。
 *
 * @property kind 解析来源。
 * @property degradedReason 降级原因：AI 不可用回落本地规则时记录用户可见原因；
 *   AI 直出时为 null。不允许静默降级——本地规则结果必须带得上溯到的原因或显式标注。
 */
data class ParseOrigin(
    val kind: ParseOriginKind,
    val degradedReason: String? = null,
) {
    /** 结果卡片上的来源文案：AI 解析 / 本地规则（附降级原因）。 */
    val label: String
        get() = when (kind) {
            ParseOriginKind.AI -> "AI 解析"
            ParseOriginKind.LOCAL_RULE -> degradedReason
                ?.let { "本地规则（降级原因：$it）" }
                ?: "本地规则"
        }

    companion object {
        /** AI 直出结构化字段。 */
        fun ai(): ParseOrigin = ParseOrigin(ParseOriginKind.AI)

        /** 本地规则结果；[reason] 为 AI 不可用等降级原因，可空。 */
        fun local(reason: String? = null): ParseOrigin =
            ParseOrigin(ParseOriginKind.LOCAL_RULE, reason)
    }
}
