package com.campuseats.reminder

import com.campuseats.core.Clock
import com.campuseats.notify.LocalSummaryNotification
import com.campuseats.notify.NotificationGateway
import com.campuseats.storage.PantryFreshness
import com.campuseats.storage.PantryItem
import com.campuseats.storage.PantryStockSource
import com.campuseats.storage.UserPreferencesRepository
import kotlinx.coroutines.flow.first

/**
 * 每日临期汇总编排：纯 Kotlin，只依赖 Clock、现货读端口、偏好与通知网关。
 * 当日有 1..N 条临期 / 已过期现货时合并发出最多 1 条汇总；
 * 无临期 / 过期项、总开关关闭、仅有「无到期日」条目时静默不发。
 */
class ExpirySummaryService(
    private val pantry: PantryStockSource,
    private val preferences: UserPreferencesRepository,
    private val notificationGateway: NotificationGateway,
    private val clock: Clock,
) {
    sealed interface Result {
        /** 总开关关闭：不排闹钟也不发通知。 */
        data object Disabled : Result
        /** 同一天已发过汇总：重复触发静默去重，只发当天第一条。 */
        data object AlreadyNotifiedToday : Result
        /** 无临期 / 过期现货（含仅有无到期日条目）：不发通知。 */
        data object NoUrgentItems : Result
        data class Notified(val items: List<PantryItem>) : Result
    }

    suspend fun onDailyAlarm(): Result {
        val prefs = preferences.observePreferences().first()
        if (!prefs.expirySummaryEnabled) return Result.Disabled

        val today = clock.today().toEpochDay().toInt()
        if (prefs.lastExpirySummaryEpochDay == today) return Result.AlreadyNotifiedToday

        val urgent = pantry.urgentStock().filter { item ->
            !item.isDepleted && item.freshness(today) in URGENT_FRESHNESS
        }
        if (urgent.isEmpty()) return Result.NoUrgentItems

        val sorted = urgent.sortedWith(
            compareBy(
                { it.expiresOnEpochDay ?: Int.MAX_VALUE },
                { it.createdAtEpochMillis },
            )
        )
        val nearest = sorted.first()
        notificationGateway.postSummaryNotification(
            LocalSummaryNotification(
                id = summaryId(today),
                title = "临期食材提醒",
                body = buildBody(sorted.size, nearest, today),
            )
        )
        preferences.markExpirySummaryNotified(today)
        return Result.Notified(sorted)
    }

    private fun buildBody(count: Int, nearest: PantryItem, today: Int): String {
        val countLabel = if (count == 1) "这条" else "${count} 条"
        return "${countLabel}囤货临期或已过期：最紧急「${nearest.itemName}」（${nearestExpiryLabel(nearest, today)}）。记得优先消耗。"
    }

    private fun nearestExpiryLabel(item: PantryItem, today: Int): String {
        val expires = item.expiresOnEpochDay ?: return "无到期日"
        val days = expires - today
        return when {
            days < 0 -> "已过期 ${-days} 天"
            days == 0 -> "今天到期"
            else -> "${days} 天后到期"
        }
    }

    private fun summaryId(today: Int) = "expiry-summary-$today"

    companion object {
        private val URGENT_FRESHNESS = setOf(PantryFreshness.EXPIRED, PantryFreshness.EXPIRING)
    }
}
