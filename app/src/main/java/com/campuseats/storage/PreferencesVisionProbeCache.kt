package com.campuseats.storage

import com.campuseats.core.VisionProbeCache
import com.campuseats.core.VisionSupport

/**
 * 识图探测缓存的 DataStore 适配：只存非敏感的配置键与能力枚举，
 * API Key 不经由此端口，也不落 DataStore。
 */
class PreferencesVisionProbeCache(
    private val preferences: UserPreferencesRepository,
) : VisionProbeCache {

    override suspend fun get(key: String): VisionSupport? =
        preferences.readVisionProbeCache()[key]

    override suspend fun put(key: String, support: VisionSupport) {
        preferences.writeVisionProbeCacheEntry(key, support)
    }
}
