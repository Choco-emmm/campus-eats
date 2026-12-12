package com.campuseats.core

import com.campuseats.parser.TokenUsage
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import java.math.BigDecimal

/**
 * 单价口径为「元 / 百万 Token」：成本 = Token 量 ÷ 1_000_000 × 单价，
 * 不能按每千 Token 折算。
 */
class UsagePricingTest {

    @Test
    fun estimateCostYuan_pricesPerMillionTokens_matchTokenCounts() {
        // 1,000,000 输入 @ 2 元/百万 = 2.00 元；500,000 输出 @ 8 元/百万 = 4.00 元；合计 6.00 元。
        val usage = TokenUsage(promptTokens = 1_000_000, completionTokens = 500_000, totalTokens = 1_500_000)
        val pricing = UsagePricing(inputPricePerMillionTokens = "2", outputPricePerMillionTokens = "8")

        val cost = UsagePricingCalculator.estimateCostYuan(usage, pricing)

        assertThat(cost).isEqualTo(BigDecimal("6.00"))
    }

    @Test
    fun estimateCostYuan_partialPrice_usesOnlyKnownSide() {
        // 只填输入价：输出侧不计价；500,000 输入 @ 4 元/百万 = 2.00 元。
        val usage = TokenUsage(promptTokens = 500_000, completionTokens = 120_000, totalTokens = 620_000)
        val pricing = UsagePricing(inputPricePerMillionTokens = "4", outputPricePerMillionTokens = "")

        val cost = UsagePricingCalculator.estimateCostYuan(usage, pricing)

        assertThat(cost).isEqualTo(BigDecimal("2.00"))
    }

    @Test
    fun estimateCostYuan_blankOrInvalidPrice_returnsNull() {
        val usage = TokenUsage(1_000, 1_000, 2_000)

        assertThat(
            UsagePricingCalculator.estimateCostYuan(
                usage,
                UsagePricing(inputPricePerMillionTokens = "", outputPricePerMillionTokens = ""),
            ),
        ).isNull()
        assertThat(
            UsagePricingCalculator.estimateCostYuan(
                usage,
                UsagePricing(inputPricePerMillionTokens = "abc", outputPricePerMillionTokens = "8"),
            ),
        ).isNull()
    }

    @Test
    fun exceedsThreshold_monthlyTokens_overLimitIsTrue_equalOrBelowFalse() {
        val usage = TokenUsage(0, 0, 12_000)
        val pricing = UsagePricing("2", "8")

        assertThat(
            UsageThresholdEvaluator.exceedsThreshold(
                usage, pricing, UsageThresholdConfig(UsageThresholdType.MONTHLY_TOKENS, "10000"),
            ),
        ).isTrue()
        assertThat(
            UsageThresholdEvaluator.exceedsThreshold(
                usage, pricing, UsageThresholdConfig(UsageThresholdType.MONTHLY_TOKENS, "12000"),
            ),
        ).isFalse()
        assertThat(
            UsageThresholdEvaluator.exceedsThreshold(
                usage, pricing, UsageThresholdConfig(UsageThresholdType.MONTHLY_TOKENS, "20000"),
            ),
        ).isFalse()
    }

    @Test
    fun exceedsThreshold_monthlyAmount_overLimitIsTrue() {
        // 1,000,000 输入 @ 2 元/百万 + 500,000 输出 @ 8 元/百万 = 6.00 元。
        val usage = TokenUsage(1_000_000, 500_000, 1_500_000)
        val pricing = UsagePricing("2", "8")

        assertThat(
            UsageThresholdEvaluator.exceedsThreshold(
                usage, pricing, UsageThresholdConfig(UsageThresholdType.MONTHLY_AMOUNT, "5"),
            ),
        ).isTrue()
        assertThat(
            UsageThresholdEvaluator.exceedsThreshold(
                usage, pricing, UsageThresholdConfig(UsageThresholdType.MONTHLY_AMOUNT, "6"),
            ),
        ).isFalse()
    }

    @Test
    fun exceedsThreshold_none_neverExceeds() {
        val usage = TokenUsage(9_999_999, 9_999_999, 19_999_998)

        assertThat(
            UsageThresholdEvaluator.exceedsThreshold(
                usage,
                UsagePricing("2", "8"),
                UsageThresholdConfig(UsageThresholdType.NONE, ""),
            ),
        ).isFalse()
    }
}
