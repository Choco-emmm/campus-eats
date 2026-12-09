package com.campuseats.recommend

import com.google.common.truth.Truth.assertThat
import org.junit.Test

/**
 * 预算软参考纯判定真值表：容忍上限为 min(10 元, 20%)，按分计。
 * 覆盖恰好等于容忍上限、超出 1 分、远低于上限三种边界。
 */
class BudgetPolicyTest {

    @Test
    fun noBudgetOrMissingPrice_isUnrestricted() {
        assertThat(BudgetPolicy.verdict(budgetCents = null, priceCents = 1800))
            .isEqualTo(BudgetVerdict.NO_BUDGET)
        assertThat(BudgetPolicy.verdict(budgetCents = 3000, priceCents = null))
            .isEqualTo(BudgetVerdict.NO_BUDGET)
    }

    @Test
    fun priceWithinBudget_isWithinBudget() {
        assertThat(BudgetPolicy.verdict(3000, 2800)).isEqualTo(BudgetVerdict.WITHIN_BUDGET)
        // 恰好等于预算也不算超支。
        assertThat(BudgetPolicy.verdict(3000, 3000)).isEqualTo(BudgetVerdict.WITHIN_BUDGET)
    }

    @Test
    fun twentyPercentBranch_toleranceIsTwentyPercentWhenUnderTenYuan() {
        // 30 元预算：20% = 6 元（600 分），低于 10 元封顶，容忍 600 分。
        assertThat(BudgetPolicy.verdict(3000, 3100)).isEqualTo(BudgetVerdict.SLIGHTLY_OVER) // 超 1 元，远低于上限
        assertThat(BudgetPolicy.verdict(3000, 3600)).isEqualTo(BudgetVerdict.SLIGHTLY_OVER) // 恰好超 20%
        assertThat(BudgetPolicy.verdict(3000, 3601)).isEqualTo(BudgetVerdict.OVER_BUDGET) // 超出 1 分
    }

    @Test
    fun flatCapBranch_toleranceIsTenYuanWhenTwentyPercentExceedsIt() {
        // 80 元预算：20% = 16 元（1600 分），高于 10 元封顶，容忍 1000 分。
        assertThat(BudgetPolicy.verdict(8000, 8500)).isEqualTo(BudgetVerdict.SLIGHTLY_OVER) // 超 5 元，远低于上限
        assertThat(BudgetPolicy.verdict(8000, 9000)).isEqualTo(BudgetVerdict.SLIGHTLY_OVER) // 恰好超 10 元
        assertThat(BudgetPolicy.verdict(8000, 9001)).isEqualTo(BudgetVerdict.OVER_BUDGET) // 超出 1 分
    }
}
