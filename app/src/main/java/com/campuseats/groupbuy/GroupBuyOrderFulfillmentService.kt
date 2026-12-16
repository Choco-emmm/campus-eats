package com.campuseats.groupbuy

import androidx.room.withTransaction
import com.campuseats.core.Clock
import com.campuseats.core.Money
import com.campuseats.reminder.CalendarEventSync
import com.campuseats.reminder.CalendarPort
import com.campuseats.storage.GroupBuyActivityDraft
import com.campuseats.storage.GroupBuyActivityMode
import com.campuseats.storage.GroupBuyDisposition
import com.campuseats.storage.GroupBuyOrder
import com.campuseats.storage.GroupBuyOrderDraft
import com.campuseats.storage.GroupBuyOrderRepository
import com.campuseats.storage.GroupBuyRepository
import com.campuseats.storage.db.CampusEatsDatabase
import java.time.LocalDate
import java.time.ZoneOffset

/**
 * 跟团订单履约：保存 / 删除订单时同步「预计收货」全天日程。
 *
 * - 已同步过的事件先删后写（CalendarPort 无 update，删除可避免重复日程）；
 * - 关闭同步或清空预计收货日期时删除既有事件并把事件 id 置空；
 * - 事件不挂系统闹钟（HAS_ALARM = 0），响铃只走 App。
 *
 * 保存口径（GLOSSARY「跟团订单」）：
 * - 绑定既有活动：订单挂到该活动，并把活动流转为「已跟团」；
 * - 未绑定活动（顶栏直录选商家）：在同一保存事务内按商家供给形态补建一场当日
 *   已跟团活动，再挂载这笔订单，保持「活动 → 订单 → 用餐记录」链路完整。
 */
class GroupBuyOrderFulfillmentService(
    private val database: CampusEatsDatabase,
    private val orders: GroupBuyOrderRepository,
    private val activities: GroupBuyRepository,
    private val calendarPort: CalendarPort,
    private val clock: Clock,
) {

    suspend fun save(
        draft: GroupBuyOrderDraft,
        merchantName: String,
        merchantId: String? = null,
    ): GroupBuyOrder {
        val saved = database.withTransaction {
            val activityId = resolveActivityId(draft, merchantId)
            require(activities.getActivity(activityId)?.activityMode == GroupBuyActivityMode.ONLINE_GROUP_BUY) {
                "仅线上团购可记录跟团订单"
            }
            // 既有活动记跟团后自动流转为「已跟团」，不再继续打扰。
            activities.setDisposition(activityId, GroupBuyDisposition.JOINED)
            orders.upsert(draft.copy(activityId = activityId))
        }
        return syncCalendar(saved, merchantName)
    }

    /** 直录无活动时按商家补建当日已跟团活动；形态默认继承商家供给形态。 */
    private suspend fun resolveActivityId(draft: GroupBuyOrderDraft, merchantId: String?): String {
        draft.activityId.trim().takeIf { it.isNotEmpty() }?.let { return it }
        val targetMerchant = merchantId?.trim()?.takeIf { it.isNotEmpty() }
            ?: error("缺少商家，无法补建开团活动")
        val created = activities.upsert(
            GroupBuyActivityDraft(
                merchantId = targetMerchant,
                summary = "",
                openAtEpochMillis = clock.nowEpochMillis(),
                disposition = GroupBuyDisposition.JOINED,
            )
        )
        return created.id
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
