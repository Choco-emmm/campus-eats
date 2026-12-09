package com.campuseats.core

import com.campuseats.parser.ByokConfig
import com.campuseats.parser.SecretStore
import com.campuseats.storage.UserPreferencesRepository
import kotlinx.coroutines.flow.first

/**
 * 把偏好、密钥、能力探测与联网状态解析成一份 [VisionEnvironment]，供四条链路统一喂给
 * [VisionRecognitionPolicy]。能力判定复用探测编排的优先级：手改标记 > 预设提示 > 实测缓存。
 */
class VisionEnvironmentResolver(
    private val preferences: UserPreferencesRepository,
    private val secretStore: SecretStore,
    private val probe: ModelSettingsProbeService,
    private val online: NetworkAvailabilityPort,
) {

    suspend fun current(): VisionEnvironment {
        val prefs = preferences.observePreferences().first()
        val apiKey = secretStore.read()
        val config = ByokConfig(
            baseUrl = prefs.l2BaseUrl.trim(),
            modelName = prefs.l2ModelName.trim(),
            apiKey = apiKey,
        )
        val support = probe.effectiveVision(prefs.l2BaseUrl, prefs.l2ModelName, apiKey)
        return VisionEnvironment(
            mode = prefs.visionMode,
            configured = config.isConfigured,
            support = support,
            isOnline = online.isOnline(),
        )
    }
}
