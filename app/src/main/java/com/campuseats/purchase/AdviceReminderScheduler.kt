package com.campuseats.purchase

import com.campuseats.core.Clock
import com.campuseats.storage.UserPreferences
import com.campuseats.storage.UserPreferencesRepository
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.LocalTime

/**
 * 每日采购建议调度：按用户设定的固定时刻排下一次系统闹钟，
 * 所有计划变更（开关切换 / 时刻变更 / 重启对账 / 到点续排）都经过这里，避免闹钟与数据漂移。
 */
class AdviceReminderScheduler(
    private val preferences: UserPreferencesRepository,
    private val alarmPort: AdviceAlarmPort,
    private val clock: Clock,
) {
    private val mutex = Mutex()

    /** 重启 / 应用更新后全量对账：关闭撤回闹钟，开启排下一次每日闹钟。 */
    suspend fun rescheduleAll() = rescheduleInternal()

    /** 总开关切换：开启排闹钟，关闭撤回。 */
    suspend fun onEnabledToggled(enabled: Boolean) = rescheduleInternal(enabled)

    /** 触发时刻变更：重排下一次闹钟。 */
    suspend fun onTimeChanged() = rescheduleInternal()

    /**
     * 统一的「撤回既有闹钟 → 读偏好 → 按开关门控 → 排下一次每日闹钟」流程；
     * [overrideEnabled] 非空时以切换后的开关为准（总开关场景），否则读本机偏好。
     */
    private suspend fun rescheduleInternal(overrideEnabled: Boolean? = null) = mutex.withLock {
        alarmPort.cancelAll()
        val prefs = preferences.observePreferences().first()
        val enabled = overrideEnabled ?: prefs.adviceAutoGenerateEnabled
        if (!enabled) return@withLock
        alarmPort.scheduleDaily(nextTriggerAt(prefs))
    }

    /** 闹钟到点发完建议后，串排下一次每日闹钟。 */
    suspend fun scheduleNextAfterAlarm() = mutex.withLock {
        val prefs = preferences.observePreferences().first()
        if (!prefs.adviceAutoGenerateEnabled) return@withLock
        alarmPort.scheduleDaily(nextTriggerAt(prefs))
    }

    private fun nextTriggerAt(prefs: UserPreferences): Long {
        val zone = clock.zoneId()
        val nowZoned = clock.nowInstant().atZone(zone)
        val todayAt = nowZoned.toLocalDate()
            .atTime(LocalTime.of(prefs.adviceDailyHour, prefs.adviceDailyMinute))
            .atZone(zone)
        val next = if (todayAt.isAfter(nowZoned)) todayAt else todayAt.plusDays(1)
        return next.toInstant().toEpochMilli()
    }
}
