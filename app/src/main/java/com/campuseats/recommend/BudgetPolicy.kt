package com.campuseats.recommend

/**
 * 单餐参考预算软参考档位：未超支、略超预算（容忍上限内）、超支（降权或排除）、未设预算。
 */
enum class BudgetVerdict {
    WITHIN_BUDGET,
    SLIGHTLY_OVER,
    OVER_BUDGET,
    NO_BUDGET,
}

/**
 * 预算软参考纯判定：超支容忍上限为 min(10 元, 20%)，金额统一按分计。
 *
 * - 未设预算或参考价缺失：不做金额约束，候选照常参与推荐；
 * - 超支在容忍上限内：仍可推荐，界面标注「略超预算」；
 * - 超出容忍上限：降权或排除。
 *
 * 判定为纯函数，不触碰偏好档案、采购上下文与网络层。
 */
object BudgetPolicy {

    /** 10 元封顶，按分计。 */
    const val FLAT_TOLERANCE_CENTS = 1000L

    /** 20% 比例容忍上限。 */
    const val RATIO_TOLERANCE_PERCENT = 20

    fun verdict(budgetCents: Long?, priceCents: Long?): BudgetVerdict {
        if (budgetCents == null || priceCents == null) return BudgetVerdict.NO_BUDGET
        val overspend = priceCents - budgetCents
        if (overspend <= 0L) return BudgetVerdict.WITHIN_BUDGET
        val ratioTolerance = budgetCents * RATIO_TOLERANCE_PERCENT / 100L
        val tolerance = minOf(FLAT_TOLERANCE_CENTS, ratioTolerance)
        return if (overspend <= tolerance) BudgetVerdict.SLIGHTLY_OVER else BudgetVerdict.OVER_BUDGET
    }
}
