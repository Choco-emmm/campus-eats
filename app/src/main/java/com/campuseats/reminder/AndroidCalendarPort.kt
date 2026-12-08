package com.campuseats.reminder

import android.content.ContentResolver
import android.content.ContentValues
import android.content.Context
import android.provider.CalendarContract
import com.campuseats.core.Clock

/**
 * 生产实现：经 `CalendarContract` 把「已关注且时间明确」的开团活动写入系统日历。
 * 事件不插入 Reminders 表（[CalendarEventSync.noReminder]），响铃只走 App 闹钟，避免双重响铃；
 * 未授予日历权限或无可用日历账号时写入失败并返回 null，由编排层不落库事件 id。
 */
class AndroidCalendarPort(
    private val context: Context,
    private val clock: Clock,
) : CalendarPort {

    override fun writeEvent(event: CalendarEventSync): String? {
        val resolver = context.contentResolver
        val calendarId = firstWritableCalendarId(resolver) ?: return null
        val values = ContentValues().apply {
            put(CalendarContract.Events.CALENDAR_ID, calendarId)
            put(CalendarContract.Events.TITLE, event.title)
            put(CalendarContract.Events.DESCRIPTION, event.description)
            put(CalendarContract.Events.DTSTART, event.startEpochMillis)
            put(CalendarContract.Events.DTEND, event.endEpochMillis)
            put(
                CalendarContract.Events.EVENT_TIMEZONE,
                if (event.allDay) "UTC" else clock.zoneId().id,
            )
            put(CalendarContract.Events.ALL_DAY, if (event.allDay) 1 else 0)
            // 显式不挂系统日历弹窗提醒：noReminder 语义，与 App 闹钟二选一。
            put(CalendarContract.Events.HAS_ALARM, 0)
        }
        return runCatching {
            val uri = resolver.insert(CalendarContract.Events.CONTENT_URI, values) ?: return null
            uri.lastPathSegment
        }.getOrNull()
    }

    override fun deleteEvent(eventId: String) {
        runCatching {
            context.contentResolver.delete(
                CalendarContract.Events.CONTENT_URI,
                "${CalendarContract.Events._ID} = ?",
                arrayOf(eventId),
            )
        }
    }

    private fun firstWritableCalendarId(resolver: ContentResolver): Long? {
        val projection = arrayOf(CalendarContract.Calendars._ID)
        return runCatching {
            resolver.query(
                CalendarContract.Calendars.CONTENT_URI,
                projection,
                "${CalendarContract.Calendars.VISIBLE} = 1",
                null,
                null,
            )?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getLong(0) else null
            }
        }.getOrNull()
    }

    companion object {
        /** 预留：后续按账号类型筛选可写日历时使用。 */
        @Suppress("unused")
        private const val ACCOUNT_TYPE_LOCAL = "LOCAL"
    }
}
