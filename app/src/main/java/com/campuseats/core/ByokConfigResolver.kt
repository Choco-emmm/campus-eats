package com.campuseats.core

import com.campuseats.parser.ByokConfig
import com.campuseats.parser.SecretStore
import com.campuseats.storage.UserPreferencesRepository
import kotlinx.coroutines.flow.first

/**
 * BYOK 配置解析：从非敏感偏好读取端点与模型名，API Key 仅经 [SecretStore] 读取，
 * 供画像提炼与每日推荐两侧复用，避免装配逻辑重复。
 */
class ByokConfigResolver(
    private val preferences: UserPreferencesRepository,
    private val secretStore: SecretStore,
) {
    suspend fun resolve(): ByokConfig {
        val prefs = preferences.observePreferences().first()
        return ByokConfig(
            baseUrl = prefs.l2BaseUrl.trim(),
            modelName = prefs.l2ModelName.trim(),
            apiKey = secretStore.read(),
        )
    }
}
