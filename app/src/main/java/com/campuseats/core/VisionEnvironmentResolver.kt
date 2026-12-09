package com.campuseats.core

import com.campuseats.parser.ByokConfig
import com.campuseats.parser.SecretStore
import com.campuseats.storage.UserPreferencesRepository
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

/**
 * 把偏好、密钥、能力探测与联网状态解析成一份 [VisionEnvironment]，供四条链路统一喂给
 * [VisionRecognitionPolicy]。能力判定复用探测编排的优先级：手改标记 > 预设提示 > 实测缓存。
 */
class VisionEnvironmentResolver(
    private val preferences: UserPreferencesRepository,
    private val secretStore: SecretStore,
    private val probe: ModelSettingsProbeService,
    private val online: NetworkAvailabilityPort,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) {

    /**
     * 偏好读取、密钥读取、能力探测与 [ConnectivityManager] 联网探测都在注入的 IO 调度器上执行，
     * 避免 binder IPC 跑在主线程；四条链路统一经此解析，入口一致。
     */
    suspend fun current(): VisionEnvironment = withContext(ioDispatcher) {
        val prefs = preferences.observePreferences().first()
        val apiKey = secretStore.read()
        val config = ByokConfig(
            baseUrl = prefs.l2BaseUrl.trim(),
            modelName = prefs.l2ModelName.trim(),
            apiKey = apiKey,
        )
        val support = probe.effectiveVision(prefs.l2BaseUrl, prefs.l2ModelName, apiKey)
        VisionEnvironment(
            mode = prefs.visionMode,
            configured = config.isConfigured,
            support = support,
            isOnline = online.isOnline(),
        )
    }
}
