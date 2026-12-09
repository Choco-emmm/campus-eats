package com.campuseats.core

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities

/** 联网状态接缝：真机读系统连接状态，测试注入 fake；离线判定只影响 AI 直传，不阻断离线 OCR。 */
interface NetworkAvailabilityPort {
    fun isOnline(): Boolean
}

object NoOpNetworkAvailabilityPort : NetworkAvailabilityPort {
    override fun isOnline(): Boolean = false
}

class AndroidNetworkAvailabilityPort(
    private val context: Context,
) : NetworkAvailabilityPort {

    override fun isOnline(): Boolean {
        val connectivityManager =
            context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return false
        val network = connectivityManager.activeNetwork ?: return false
        val capabilities = connectivityManager.getNetworkCapabilities(network) ?: return false
        return capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
            capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
    }
}
