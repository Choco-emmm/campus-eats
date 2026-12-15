package com.campuseats.testutil

import com.campuseats.reminder.CalendarEventSync
import com.campuseats.reminder.CalendarPort

class FakeCalendarPort : CalendarPort {

    val written = mutableListOf<CalendarEventSync>()
    val deleted = mutableListOf<String>()
    private var nextEventId = 0

    var failWrites = false

    override fun writeEvent(event: CalendarEventSync): String? {
        if (failWrites) return null
        written += event
        return "fake-calendar-event-${nextEventId++}"
    }

    override fun deleteEvent(eventId: String) {
        deleted += eventId
    }
}
