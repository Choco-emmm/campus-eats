package com.campuseats.parser

/**
 * 取餐点别名归一化（ADR-0013）：大小写、空格、全半角与「楼下 / 门口 / 自提」等常见后缀统一，
 * 供别名与团购原文比对使用。纯函数，零 Android 依赖。
 */
object PickupPointNormalizer {

    /**
     * 常见取餐后缀；命中后从归一化串尾部剥除，循环到不再变化，避免「楼下门口自提」这类叠加写法残留尾缀。
     */
    private val commonSuffixes = listOf(
        "楼下门口", "楼下", "门口", "门边",
        "自提点", "自提柜", "自提",
        "自取点", "自取",
        "取餐点", "取餐处", "取餐柜",
        "餐点", "食堂", "饭堂",
    )

    /**
     * 归一化一段取餐点描述：去空白、全角转半角、转小写、剥离标点与常见后缀。
     * 空输入返回空串；调用方据此判断「无有效标签」。
     */
    fun normalize(raw: String?): String {
        if (raw.isNullOrBlank()) return ""
        val halfWidth = raw.trim().map { ch ->
            when {
                ch.code in FULL_WIDTH_RANGE -> ch - FULL_WIDTH_OFFSET
                ch == FULL_WIDTH_SPACE -> ' '
                else -> ch
            }
        }.joinToString("")
        var current = halfWidth.lowercase()
            .filter { it.isLetterOrDigit() }
        var changed = true
        while (changed) {
            changed = false
            for (suffix in commonSuffixes) {
                if (current.length > suffix.length && current.endsWith(suffix)) {
                    current = current.substring(0, current.length - suffix.length)
                    changed = true
                }
            }
        }
        return current
    }

    private const val FULL_WIDTH_OFFSET = 0xFEE0
    private const val FULL_WIDTH_SPACE = '\u3000'
    private val FULL_WIDTH_RANGE = 0xFF01..0xFF5E
}
