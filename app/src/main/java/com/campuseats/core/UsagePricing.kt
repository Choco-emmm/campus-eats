package com.campuseats.core

import com.campuseats.parser.TokenUsage
import java.math.BigDecimal
import java.math.RoundingMode

/**
 * 用户手填的模型单价（元 / 百万 Token）；空串表示未填，不参与计价。
 * 口径固定为每百万 Token，禁止按每千 Token 折算。
 */
data class UsagePricing(
    val inputPricePerMillionTokens: String,
    val outputPricePerMillionTokens: String,
)

object UsagePricingCalculator {
    private val MILLION = BigDecimal("1000000")

    /**
     * 折算预估花销（元，两位小数）。单价口径为元 / 百万 Token：
     * 输入成本 = promptTokens ÷ 1_000_000 × 输入单价；输出成本同理。
     * 两侧单价都缺失 / 非法时返回 null，界面不展示预估花销。
     */
    fun estimateCostYuan(usage: TokenUsage, pricing: UsagePricing): BigDecimal? {
        // 非空但非法 / 负数的单价视为整组单价不可用，放弃计价；空串侧跳过不计价。
        if (pricing.inputPricePerMillionTokens.isNotBlank() && parsePrice(pricing.inputPricePerMillionTokens) == null) {
            return null
        }
        if (pricing.outputPricePerMillionTokens.isNotBlank() && parsePrice(pricing.outputPricePerMillionTokens) == null) {
            return null
        }
        val inputPrice = parsePrice(pricing.inputPricePerMillionTokens)
        val outputPrice = parsePrice(pricing.outputPricePerMillionTokens)
        if (inputPrice == null && outputPrice == null) return null

        var total = BigDecimal.ZERO
        if (inputPrice != null) {
            total += BigDecimal(usage.promptTokens)
                .multiply(inputPrice)
                .divide(MILLION, INTERNAL_SCALE, RoundingMode.HALF_UP)
        }
        if (outputPrice != null) {
            total += BigDecimal(usage.completionTokens)
                .multiply(outputPrice)
                .divide(MILLION, INTERNAL_SCALE, RoundingMode.HALF_UP)
        }
        return total.setScale(DISPLAY_SCALE, RoundingMode.HALF_UP)
    }

    private fun parsePrice(raw: String?): BigDecimal? {
        if (raw.isNullOrBlank()) return null
        return runCatching { BigDecimal(raw.trim()) }
            .getOrNull()
            ?.takeIf { it >= BigDecimal.ZERO }
    }

    private const val INTERNAL_SCALE = 10
    private const val DISPLAY_SCALE = 2
}

/** 月度提醒阈值类型：不提醒 / 按月度 Token 量 / 按月度预估花销金额。 */
enum class UsageThresholdType {
    NONE,
    MONTHLY_TOKENS,
    MONTHLY_AMOUNT,
}

/** 月度提醒阈值配置；[value] 为数值字符串（Token 为整数，金额为元）。 */
data class UsageThresholdConfig(
    val type: UsageThresholdType,
    val value: String,
)

object UsageThresholdEvaluator {

    /** 本月用量是否已超阈；阈值未填 / 非法时不判超阈。 */
    fun exceedsThreshold(
        monthUsage: TokenUsage,
        pricing: UsagePricing,
        threshold: UsageThresholdConfig,
    ): Boolean = when (threshold.type) {
        UsageThresholdType.NONE -> false
        UsageThresholdType.MONTHLY_TOKENS -> {
            val limit = runCatching { threshold.value.trim().toLong() }.getOrNull() ?: return false
            monthUsage.totalTokens > limit
        }
        UsageThresholdType.MONTHLY_AMOUNT -> {
            val cost = UsagePricingCalculator.estimateCostYuan(monthUsage, pricing) ?: return false
            val limit = runCatching { BigDecimal(threshold.value.trim()) }.getOrNull() ?: return false
            cost > limit
        }
    }
}
