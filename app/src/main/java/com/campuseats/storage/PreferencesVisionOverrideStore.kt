package com.campuseats.storage

import com.campuseats.core.VisionOverrideStore
import com.campuseats.core.VisionSupport

/**
 * 识图能力手改标记的 DataStore 适配：只存非敏感的配置键与能力枚举，
 * API Key 不经由此端口，也不落 DataStore。
 */
class PreferencesVisionOverrideStore(
    private val preferences: UserPreferencesRepository,
) : VisionOverrideStore {

    override suspend fun get(key: String): VisionSupport? =
        preferences.readVisionOverrides()[key]

    override suspend fun set(key: String, support: VisionSupport?) {
        preferences.writeVisionOverrideEntry(key, support)
    }
}
