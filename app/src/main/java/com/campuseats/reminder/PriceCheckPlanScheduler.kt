package com.campuseats.reminder

import com.campuseats.core.Clock
import com.campuseats.storage.MealRecordRepository
import com.campuseats.storage.MealPeriod
import com.campuseats.storage.MealWindows
import com.campuseats.storage.MerchantProfile
import com.campuseats.storage.MerchantRepository
import com.campuseats.storage.PriceCheckPlan
import com.campuseats.storage.PriceCheckPlanRepository
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * 查价计划调度：把「启用的计划」换算成下一次触发时刻并交给 [ReminderPort]。
 * 所有计划变更（保存 / 启停 / 删除 / 重启）都必须经过这里，避免闹钟与数据漂移。
 */
class PriceCheckPlanScheduler(
    private val plans: PriceCheckPlanRepository,
    private val reminderPort: ReminderPort,
    private val clock: Clock,
) {
    private val mutex = Mutex()

    /** 重启或应用更新后全量重注册。 */
    suspend fun rescheduleAll() = mutex.withLock {
        reminderPort.cancelAll()
        plans.enabledPlans().forEach { plan -> scheduleLocked(plan) }
    }

    suspend fun schedule(plan: PriceCheckPlan) = mutex.withLock {
        reminderPort.cancel(plan.id)
        scheduleLocked(plan)
    }

    suspend fun onPlanSaved(planId: String) = mutex.withLock {
        val plan = plans.getPlan(planId) ?: return@withLock
        reminderPort.cancel(planId)
        if (plan.enabled) scheduleLocked(plan)
    }

    suspend fun onPlanDeleted(planId: String) = mutex.withLock {
        reminderPort.cancel(planId)
    }

    private fun scheduleLocked(plan: PriceCheckPlan) {
        if (!plan.enabled) return
        val next = plan.nextTriggerAt(clock.nowEpochMillis(), clock.zoneId())
        reminderPort.schedule(
            triggerAtEpochMillis = next,
            message = ReminderMessage(
                id = plan.id,
                title = "查价时间到",
                body = "「${plan.name}」${plan.triggerText} 该比价了 · ${plan.scopeLabel}",
            ),
        )
    }
}

/**
 * 到点触发：当餐已打卡且计划开启静默时不发通知，只把下一次触发排好。
 */
class PriceCheckTrigger(
    private val plans: PriceCheckPlanRepository,
    private val meals: MealRecordRepository,
    private val merchants: MerchantRepository,
    private val reminderPort: ReminderPort,
    private val scheduler: PriceCheckPlanScheduler,
    private val clock: Clock,
) {
    sealed interface Result {
        data object PlanMissing : Result
        data object Disabled : Result
        data class Silenced(val plan: PriceCheckPlan, val period: MealPeriod) : Result
        data class Notified(
            val plan: PriceCheckPlan,
            val targets: List<MerchantProfile>,
            val period: MealPeriod,
        ) : Result
    }

    suspend fun onAlarm(planId: String): Result {
        val plan = plans.getPlan(planId) ?: return Result.PlanMissing
        if (!plan.enabled) return Result.Disabled

        val now = clock.nowEpochMillis()
        val window = MealWindows.around(now, clock.zoneId())

        if (plan.silentWhenLogged && meals.hasRecordInWindow(window.startMillis, now)) {
            scheduler.schedule(plan)
            return Result.Silenced(plan, window.period)
        }

        val targets = resolveTargets(plan)
        reminderPort.notifyNow(
            ReminderMessage(
                id = plan.id,
                title = "查价时间到",
                body = if (targets.isEmpty()) {
                    "「${plan.name}」该比价了 · 还没有可查价的商家"
                } else {
                    "「${plan.name}」${targets.size} 家商家待比价 · ${window.period.displayName}还没打卡吧？"
                },
            )
        )
        scheduler.schedule(plan)
        return Result.Notified(plan, targets, window.period)
    }

    private suspend fun resolveTargets(plan: PriceCheckPlan): List<MerchantProfile> =
        merchants.observeMerchants().first().filter { plan.includes(it) }
}
