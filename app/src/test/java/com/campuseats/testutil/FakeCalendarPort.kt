package com.campuseats.testutil

import com.campuseats.reminder.CalendarEventSync
import com.campuseats.reminder.CalendarPort

class FakeCalendarPort : CalendarPort {

    val written = mutableListOf<CalendarEventSync>()
    val deleted = mutableListOf<String>()
    private var nextEventId = 0

    override fun writeEvent(event: CalendarEventSync): String? {
        written += event
        return "fake-calendar-event-${nextEventId++}"
    }

    override fun deleteEvent(eventId: String) {
        deleted += eventId
    }
}
