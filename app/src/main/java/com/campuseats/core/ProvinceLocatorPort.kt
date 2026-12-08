package com.campuseats.core

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.location.Geocoder
import android.location.LocationManager
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Locale

/**
 * 一次性获取当前省份的外部接缝（默认离线 Geocoder 逆地理）。
 * 仅在用户主动点击「定位获取当前省份」时调用；拒权 / 失败返回 null，由 UI 友好降级。
 */
interface ProvinceLocatorPort {
    suspend fun locateProvince(): String?
}

object NoOpProvinceLocatorPort : ProvinceLocatorPort {
    override suspend fun locateProvince(): String? = null
}

class AndroidProvinceLocatorPort(
    private val context: Context,
) : ProvinceLocatorPort {

    override suspend fun locateProvince(): String? = withContext(Dispatchers.IO) {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            return@withContext null
        }
        val manager = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager
            ?: return@withContext null
        val location = runCatching {
            manager.getLastKnownLocation(LocationManager.NETWORK_PROVIDER)
                ?: manager.getLastKnownLocation(LocationManager.GPS_PROVIDER)
        }.getOrNull() ?: return@withContext null

        runCatching {
            @Suppress("DEPRECATION")
            val addresses = Geocoder(context, Locale.CHINA)
                .getFromLocation(location.latitude, location.longitude, 1)
            addresses?.firstOrNull()?.adminArea?.removeSuffix("省")?.removeSuffix("市")
        }.getOrNull()?.takeIf { it.isNotBlank() }
    }
}
