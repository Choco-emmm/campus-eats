package com.campuseats.groupbuy

import com.campuseats.core.Clock
import com.campuseats.core.Money
import com.campuseats.reminder.CalendarEventSync
import com.campuseats.reminder.CalendarPort
import com.campuseats.storage.GroupBuyOrder
import com.campuseats.storage.GroupBuyOrderDraft
import com.campuseats.storage.GroupBuyOrderRepository
import java.time.LocalDate
import java.time.ZoneOffset

/**
 * 跟团订单履约：保存 / 删除订单时同步「预计收货」全天日程。
 *
 * - 已同步过的事件先删后写（CalendarPort 无 update，删除可避免重复日程）；
 * - 关闭同步或清空预计收货日期时删除既有事件并把事件 id 置空；
 * - 事件不挂系统闹钟（HAS_ALARM = 0），响铃只走 App。
 */
class GroupBuyOrderFulfillmentService(
    private val orders: GroupBuyOrderRepository,
    private val calendarPort: CalendarPort,
    private val clock: Clock,
) {

    suspend fun save(draft: GroupBuyOrderDraft, merchantName: String): GroupBuyOrder {
        val saved = orders.upsert(draft)
        return syncCalendar(saved, merchantName)
    }

    suspend fun syncCalendar(order: GroupBuyOrder, merchantName: String): GroupBuyOrder {
        val startDay = order.etaStartEpochDay
        if (!order.calendarSyncEnabled || startDay == null) {
            order.calendarEventId?.let(calendarPort::deleteEvent)
            if (order.calendarEventId == null) return order
            return orders.updateCalendarEventId(order.id, null) ?: order
        }

        order.calendarEventId?.let(calendarPort::deleteEvent)
        val endDay = order.etaEndEpochDay ?: startDay
        val startMillis = LocalDate.ofEpochDay(startDay)
            .atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
        val endMillis = LocalDate.ofEpochDay(endDay)
            .plusDays(1)
            .atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
        val itemSummary = order.items.joinToString("、") { "${it.name}×${it.quantity}" }
        val eventId = calendarPort.writeEvent(
            CalendarEventSync(
                activityId = order.id,
                title = "$merchantName 预计收货",
                description = if (itemSummary.isBlank()) {
                    "实付 ${Money.formatYuan(order.effectiveTotalCents)}"
                } else {
                    "$itemSummary · 实付 ${Money.formatYuan(order.effectiveTotalCents)}"
                },
                startEpochMillis = startMillis,
                endEpochMillis = endMillis,
                noReminder = true,
                allDay = true,
            )
        )
        return orders.updateCalendarEventId(order.id, eventId) ?: order
    }

    suspend fun delete(order: GroupBuyOrder) {
        order.calendarEventId?.let(calendarPort::deleteEvent)
        orders.delete(order.id)
    }
}
