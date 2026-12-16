package com.campuseats.ui.groupbuy

import androidx.compose.runtime.*
import com.campuseats.core.AppContainer
import com.campuseats.reminder.CalendarPermissionPort
import com.campuseats.reminder.NoCalendarPermission
import com.campuseats.storage.GroupBuyOrder
import com.campuseats.storage.GroupBuyOrderDraft
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal val LocalCalendarPermission = staticCompositionLocalOf<CalendarPermissionPort> { NoCalendarPermission }

internal const val CALENDAR_FAILURE = "未授予日历权限或写入失败，未能同步到系统日历"

internal fun GroupBuyOrder.saveMessage(): String = when {
    !calendarSyncEnabled || calendarEventId != null -> "已保存跟团订单"
    etaStartEpochDay == null -> "已保存跟团订单，未设置预计收货日，未能同步到系统日历"
    else -> "已保存跟团订单。$CALENDAR_FAILURE"
}

@Composable
internal fun rememberCalendarCoordinator(app: AppContainer, message: (String) -> Unit): CalendarCoordinator =
    CalendarCoordinator(app, rememberCoroutineScope(), app.calendarPermissionPort.rememberRequest(), message)

internal class CalendarCoordinator(
    private val app: AppContainer,
    private val scope: CoroutineScope,
    private val request: ((Boolean) -> Unit) -> Unit,
    private val message: (String) -> Unit,
) {
    fun saveOrder(
        draft: GroupBuyOrderDraft,
        merchantName: String,
        merchantId: String? = null,
        afterSave: () -> Unit = {},
    ) {
        withPermission(draft.calendarSyncEnabled) { granted ->
            scope.launch {
                val order = if (granted) draft else draft.copy(calendarSyncEnabled = false)
                val saved = try {
                    app.groupBuyOrderFulfillmentService.save(order, merchantName, merchantId)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    message(e.message ?: "保存跟团订单失败")
                    return@launch
                }
                withContext(Dispatchers.Main.immediate) { afterSave() }
                message(if (granted) saved.saveMessage() else "已保存跟团订单。$CALENDAR_FAILURE")
            }
        }
    }

    fun toggle(enabled: Boolean) {
        withPermission(enabled) { granted ->
            if (!granted) return@withPermission message(CALENDAR_FAILURE)
            scope.launch {
                try {
                    app.preferencesRepository.setCalendarSyncEnabled(enabled)
                    if (!app.groupBuyReminderScheduler.onCalendarSyncToggled(enabled)) message(CALENDAR_FAILURE)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    message(CALENDAR_FAILURE)
                }
            }
        }
    }

    private fun withPermission(required: Boolean, complete: (Boolean) -> Unit) {
        if (required) request(complete) else complete(true)
    }
}
