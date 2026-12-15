package com.campuseats.ui.groupbuy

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
import com.campuseats.storage.GroupBuyOrder

internal const val CALENDAR_FAILURE = "未授予日历权限或写入失败，未能同步到系统日历"

private val permissions = arrayOf(Manifest.permission.READ_CALENDAR, Manifest.permission.WRITE_CALENDAR)

@Composable
internal fun rememberCalendarPermission(): ((Boolean) -> Unit) -> Unit {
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
            launcher.launch(permissions)
        }
    }
}

internal fun GroupBuyOrder.saveMessage(): String = when {
    !calendarSyncEnabled || calendarEventId != null -> "已保存跟团订单"
    etaStartEpochDay == null -> "已保存跟团订单，未设置预计收货日，未能同步到系统日历"
    else -> "已保存跟团订单。$CALENDAR_FAILURE"
}
