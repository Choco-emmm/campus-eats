package com.campuseats.testutil

import androidx.compose.runtime.Composable
import com.campuseats.reminder.CalendarPermissionPort

class FakeCalendarPermissionPort(var granted: Boolean = false) : CalendarPermissionPort {
    @Composable
    override fun rememberRequest(): ((Boolean) -> Unit) -> Unit = { it(granted) }
}
