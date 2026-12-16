package com.campuseats.reminder

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
interface CalendarPermissionPort {
    @Composable
    fun rememberRequest(): ((Boolean) -> Unit) -> Unit
}

object NoCalendarPermission : CalendarPermissionPort {
    @Composable
    override fun rememberRequest(): ((Boolean) -> Unit) -> Unit = { it(false) }
}

object AndroidCalendarPermission : CalendarPermissionPort {
    private val permissions = arrayOf(Manifest.permission.READ_CALENDAR, Manifest.permission.WRITE_CALENDAR)

    @Composable
    override fun rememberRequest(): ((Boolean) -> Unit) -> Unit {
        val context = LocalContext.current
        var pending by remember { mutableStateOf<((Boolean) -> Unit)?>(null) }
        val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
            val complete = pending
            pending = null
            complete?.invoke(permissions.all { result[it] == true })
        }
        return { complete ->
            if (permissions.all { ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED }) {
                complete(true)
            } else if (pending == null) {
                pending = complete
                try {
                    launcher.launch(permissions)
                } catch (_: RuntimeException) {
                    pending = null
                    complete(false)
                }
            } else {
                complete(false)
            }
        }
    }
}
