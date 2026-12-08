package com.campuseats.core

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.PowerManager
import android.provider.Settings

/**
 * 后台防杀保活的系统边界：查询电池优化白名单、发起加入白名单、打开应用详情页。
 * 测试注入 fake，UI 只读状态并分发动作。
 */
interface BatteryOptimizationPort {
    fun isIgnoringBatteryOptimizations(): Boolean

    /** 拉起系统「不限制电池」确认页；不可用时退回应用详情页。 */
    fun requestIgnoreBatteryOptimizations(): Boolean

    fun openAppDetailsSettings(): Boolean
}

object NoOpBatteryOptimizationPort : BatteryOptimizationPort {
    override fun isIgnoringBatteryOptimizations(): Boolean = false
    override fun requestIgnoreBatteryOptimizations(): Boolean = false
    override fun openAppDetailsSettings(): Boolean = false
}

class AndroidBatteryOptimizationPort(
    private val context: Context,
) : BatteryOptimizationPort {

    override fun isIgnoringBatteryOptimizations(): Boolean {
        val powerManager = context.getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return false
        return powerManager.isIgnoringBatteryOptimizations(context.packageName)
    }

    override fun requestIgnoreBatteryOptimizations(): Boolean {
        val launched = runCatching {
            val intent = Intent(
                Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                Uri.parse("package:${context.packageName}"),
            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
        }.isSuccess
        return launched || openAppDetailsSettings()
    }

    override fun openAppDetailsSettings(): Boolean = runCatching {
        val intent = Intent(
            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
            Uri.parse("package:${context.packageName}"),
        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
    }.isSuccess
}
