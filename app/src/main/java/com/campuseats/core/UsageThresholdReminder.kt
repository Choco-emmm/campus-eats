package com.campuseats.core

import com.campuseats.parser.TokenUsage
import com.campuseats.storage.UserPreferencesRepository

/**
 * 月度用量 / 花销阈值提醒编排：
 * - 超阈时只在端侧提醒一次，不阻断用户继续操作；
 * - 「只提醒一次」的标记持久化在 DataStore：同一阈值、同一自然月内重复评估不再提醒；
 *   阈值改动或进入新自然月后可再提醒一次。
 */
class UsageThresholdReminder(
    private val preferences: UserPreferencesRepository,
    private val clock: Clock,
) {

    /**
     * 评估本月用量是否超阈。超阈且本周期本阈值尚未提醒过 → 落持久化标记并返回 true；
     * 否则返回 false。未超阈不清空既有标记，避免跨月重复口径问题。
     */
    suspend fun evaluate(
        monthUsage: TokenUsage,
        pricing: UsagePricing,
        threshold: UsageThresholdConfig,
    ): Boolean {
        if (!UsageThresholdEvaluator.exceedsThreshold(monthUsage, pricing, threshold)) return false

        val marker = reminderMarker(threshold)
        if (preferences.readUsageThresholdReminderMarker() == marker) return false
        preferences.writeUsageThresholdReminderMarker(marker)
        return true
    }

    private fun reminderMarker(threshold: UsageThresholdConfig): String {
        val today = clock.today()
        val periodKey = "${today.year}-${today.monthValue}"
        return "${threshold.type.name}|${threshold.value.trim()}|$periodKey"
    }
}
