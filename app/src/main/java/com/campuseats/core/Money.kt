package com.campuseats.core

import java.math.BigDecimal
import java.math.RoundingMode

/**
 * 金额统一以「分」为整数单位落库，避免浮点误差；展示时再格式化为两位小数。
 */
object Money {

    fun formatYuan(cents: Long?): String {
        if (cents == null) return "—"
        val sign = if (cents < 0) "-" else ""
        val abs = kotlin.math.abs(cents)
        return "$sign¥${abs / 100}.${(abs % 100).toString().padStart(2, '0')}"
    }

    fun formatYuanPlain(cents: Long?): String {
        if (cents == null) return ""
        val abs = kotlin.math.abs(cents)
        return "${abs / 100}.${(abs % 100).toString().padStart(2, '0')}"
    }

    /**
     * 解析用户输入或 OCR 文本中的元金额（如 "12" / "12.3" / "¥12.30"）为分。
     * 无法解析时返回 null，绝不抛异常打断录入。
     */
    fun parseYuanToCents(raw: String?): Long? {
        if (raw.isNullOrBlank()) return null
        val cleaned = raw.trim()
            .replace("¥", "")
            .replace("￥", "")
            .replace("元", "")
            .replace(",", "")
            .trim()
        if (cleaned.isEmpty()) return null
        return runCatching {
            BigDecimal(cleaned)
                .setScale(2, RoundingMode.HALF_UP)
                .movePointRight(2)
                .longValueExact()
        }.getOrNull()
    }
}
