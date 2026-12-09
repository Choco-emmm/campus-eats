package com.campuseats.storage

import com.google.common.truth.Truth.assertThat
import org.junit.Test

/**
 * 单餐参考预算有效值解析：餐段覆盖优先，缺省回落默认；餐段未指定时只用默认。
 */
class TasteBudgetResolutionTest {

    private val budget = TasteBudget(
        globalMaxCents = 3000L,
        slotOverrides = mapOf(MealSlot.LUNCH to 2500L, MealSlot.DINNER to 4000L),
    )

    @Test
    fun overrideWinsForCurrentSlot() {
        assertThat(budget.effectiveFor(MealSlot.LUNCH)).isEqualTo(2500L)
    }

    @Test
    fun missingOverrideFallsBackToDefault() {
        assertThat(budget.effectiveFor(MealSlot.BREAKFAST)).isEqualTo(3000L)
    }

    @Test
    fun nullSlotUsesDefaultOnly() {
        assertThat(budget.effectiveFor(null)).isEqualTo(3000L)
    }

    @Test
    fun emptyBudgetResolvesToNull() {
        assertThat(TasteBudget().effectiveFor(MealSlot.LUNCH)).isNull()
    }
}
