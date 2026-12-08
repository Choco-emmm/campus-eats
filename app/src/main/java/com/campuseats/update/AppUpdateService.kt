package com.campuseats.update

import com.campuseats.core.Clock
import com.campuseats.storage.UserPreferencesRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update

/** 端内版本信息，来自单一版本配置。 */
data class AppVersion(
    val code: Int,
    val name: String,
)

/**
 * 单个设备应看到的更新状态。
 * `bannerVisible` 已合并「同版本可忽略」的忽略记录，界面不需要再判断冷却或忽略。
 */
data class AppUpdateState(
    val configured: Boolean,
    val currentVersionName: String,
    val latest: UpdateRelease? = null,
    val history: List<UpdateHistoryEntry> = emptyList(),
    val checking: Boolean = false,
    val updateAvailable: Boolean = false,
    val bannerVisible: Boolean = false,
    val message: String? = null,
)

/**
 * 版本追踪与更新日志：24 小时冷却的静默检查、手动检查、按版本忽略与离线历史缓存。
 * 任何网络失败都只影响本次检查结果，不会阻塞或弹错（自动检查完全静默）。
 */
class AppUpdateService(
    private val clock: Clock,
    private val preferences: UserPreferencesRepository,
    private val transport: AppUpdateTransport,
    private val manifestUrl: String,
    private val currentVersion: AppVersion,
    private val deviceSdk: Int,
) {
    private val _state = MutableStateFlow(
        AppUpdateState(
            configured = manifestUrl.isNotBlank(),
            currentVersionName = currentVersion.name,
        ),
    )
    val state: StateFlow<AppUpdateState> = _state.asStateFlow()

    /** 冷启动先回填上次成功拉取的清单，断网时也能翻完整历史更新日志。 */
    suspend fun restoreCachedManifest() {
        val cached = preferences.observePreferences().first().cachedUpdateManifestJson ?: return
        val manifest = runCatching {
            UpdateManifestParser.parse(cached, manifestUrl.takeIf { it.isNotBlank() })
        }.getOrNull() ?: return
        applyManifest(manifest, announceResult = false)
    }

    /**
     * 启动时的静默检查：24 小时内不重复请求，未配置更新源时零网络请求，失败不提示。
     */
    suspend fun checkOnLaunch() {
        if (!_state.value.configured) return
        restoreCachedManifest()
        val lastChecked = preferences.observePreferences().first().lastUpdateCheckEpochMillis
        val now = clock.nowEpochMillis()
        if (lastChecked != null && now - lastChecked < AUTO_CHECK_INTERVAL_MILLIS) return
        runCheck(manual = false)
    }

    /** 手动检查无视冷却，并给出「已是最新」「发现新版本」或网络失败的明确反馈。 */
    suspend fun checkManually() {
        if (!_state.value.configured) {
            _state.update { it.copy(message = "未配置更新源，暂时无法检查更新") }
            return
        }
        runCheck(manual = true)
    }

    /** 忽略当前版本的首页提示，直到出现更高的版本号。 */
    suspend fun dismissBanner() {
        val latest = _state.value.latest ?: return
        preferences.setDismissedUpdateVersionCode(latest.versionCode)
        _state.update { it.copy(bannerVisible = false) }
    }

    private suspend fun runCheck(manual: Boolean) {
        _state.update { it.copy(checking = true, message = if (manual) null else it.message) }
        try {
            val text = transport.fetchManifest(manifestUrl)
            val manifest = UpdateManifestParser.parse(text, manifestUrl)
            preferences.setCachedUpdateManifestJson(text)
            preferences.setLastUpdateCheckEpochMillis(clock.nowEpochMillis())
            applyManifest(manifest, announceResult = manual)
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (_: Exception) {
            if (manual) {
                _state.update { it.copy(message = "检查更新失败，请检查网络后重试") }
            }
        } finally {
            _state.update { it.copy(checking = false) }
        }
    }

    private suspend fun applyManifest(manifest: UpdateManifest, announceResult: Boolean) {
        val dismissedVersionCode = preferences.observePreferences().first().dismissedUpdateVersionCode
        _state.update { current ->
            val available = isUpdateAvailable(manifest.latest)
            current.copy(
                latest = manifest.latest,
                history = manifest.history,
                updateAvailable = available,
                bannerVisible = available && manifest.latest.versionCode != dismissedVersionCode,
                message = when {
                    !announceResult -> current.message
                    available -> "发现新版本 v${manifest.latest.versionName}"
                    else -> "已是最新版本"
                },
            )
        }
    }

    private fun isUpdateAvailable(release: UpdateRelease): Boolean =
        release.versionCode > currentVersion.code && deviceSdk >= release.minSdk

    companion object {
        const val AUTO_CHECK_INTERVAL_MILLIS: Long = 24L * 60 * 60 * 1000
    }
}
