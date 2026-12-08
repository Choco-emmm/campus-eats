package com.campuseats.update

import com.campuseats.core.Clock
import com.campuseats.storage.UserPreferencesRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File

/** 端内版本信息，来自单一版本配置。 */
data class AppVersion(
    val code: Int,
    val name: String,
)

enum class UpdateDownloadPhase {
    IDLE,
    PREPARING,
    DOWNLOADING,
    VERIFYING,
    VERIFIED,
    FAILED,
    CANCELLED,
}

/** 下载进度与结果；`totalBytes` 未知时为 0，界面据此显示不确定进度。 */
data class UpdateDownloadState(
    val phase: UpdateDownloadPhase = UpdateDownloadPhase.IDLE,
    val downloadedBytes: Long = 0L,
    val totalBytes: Long = 0L,
    val errorMessage: String? = null,
) {
    val isActive: Boolean
        get() = phase == UpdateDownloadPhase.PREPARING ||
            phase == UpdateDownloadPhase.DOWNLOADING ||
            phase == UpdateDownloadPhase.VERIFYING

    val progressFraction: Float?
        get() = if (totalBytes > 0 && phase == UpdateDownloadPhase.DOWNLOADING) {
            (downloadedBytes.toFloat() / totalBytes).coerceIn(0f, 1f)
        } else {
            null
        }
}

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
    val download: UpdateDownloadState = UpdateDownloadState(),
)

/**
 * 版本追踪、更新日志与应用内下载：24 小时冷却的静默检查、手动检查、按版本忽略、
 * 离线历史缓存，以及流式下载 + SHA-256 强校验 + 取消/重试。
 * 任何网络失败都只影响本次检查或下载结果，不会阻塞或弹错（自动检查完全静默）。
 */
class AppUpdateService(
    private val clock: Clock,
    private val preferences: UserPreferencesRepository,
    private val transport: AppUpdateTransport,
    private val manifestUrl: String,
    private val currentVersion: AppVersion,
    private val deviceSdk: Int,
    private val updatesDir: File,
) {
    private val downloadScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var downloadJob: Job? = null
    private var verifiedApk: File? = null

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

    /** 在后台开始下载当前清单里的 APK；重复点击不会并发下载。 */
    fun startDownload() {
        if (downloadJob?.isActive == true) return
        val latest = _state.value.latest ?: return
        downloadJob = downloadScope.launch { runCatching { downloadAndVerify(latest) } }
    }

    /** 用户主动取消：保留已下载的百分比归零，并删除半截文件。 */
    fun cancelDownload() {
        downloadJob?.cancel()
    }

    /** 已校验通过的本地 APK，未校验通过时始终为 null。 */
    fun verifiedApkFile(): File? = verifiedApk

    /**
     * 下载 + 校验一次完整流程：先清理旧缓存包，流式写入后强制比对 SHA-256，
     * 不一致立即删除文件并标记失败，绝不把可疑包交给安装器。
     */
    suspend fun downloadUpdate(): Boolean {
        val latest = _state.value.latest ?: return false
        return downloadAndVerify(latest)
    }

    private suspend fun downloadAndVerify(release: UpdateRelease): Boolean {
        verifiedApk = null
        cleanStaleApks()
        val target = File(updatesDir, "jinchi-v${release.versionName}.apk")
        _state.update {
            it.copy(
                download = UpdateDownloadState(
                    phase = UpdateDownloadPhase.PREPARING,
                    totalBytes = release.apkSizeBytes,
                ),
            )
        }
        try {
            transport.downloadApk(release.apkUrl, target) { downloaded, total ->
                _state.update { current ->
                    current.copy(
                        download = current.download.copy(
                            phase = UpdateDownloadPhase.DOWNLOADING,
                            downloadedBytes = downloaded,
                            totalBytes = if (total > 0) total else release.apkSizeBytes,
                        ),
                    )
                }
            }
            _state.update { it.copy(download = it.download.copy(phase = UpdateDownloadPhase.VERIFYING)) }
            val actual = ApkDigest.sha256(target)
            if (!actual.equals(release.sha256, ignoreCase = true)) {
                target.delete()
                _state.update {
                    it.copy(
                        download = UpdateDownloadState(
                            phase = UpdateDownloadPhase.FAILED,
                            errorMessage = "安装包校验失败，已删除下载文件，请重新下载",
                        ),
                    )
                }
                return false
            }
            verifiedApk = target
            _state.update { it.copy(download = it.download.copy(phase = UpdateDownloadPhase.VERIFIED)) }
            return true
        } catch (cancellation: CancellationException) {
            target.delete()
            _state.update { it.copy(download = UpdateDownloadState(phase = UpdateDownloadPhase.CANCELLED)) }
            throw cancellation
        } catch (_: Exception) {
            target.delete()
            _state.update {
                it.copy(
                    download = UpdateDownloadState(
                        phase = UpdateDownloadPhase.FAILED,
                        errorMessage = "下载失败，请检查网络后重试",
                    ),
                )
            }
            return false
        }
    }

    /** 下载前清掉历史残留包，避免更新包在缓存目录里越积越多。 */
    private fun cleanStaleApks() {
        updatesDir.listFiles()
            ?.filter { it.isFile && it.name.endsWith(".apk", ignoreCase = true) }
            ?.forEach { it.delete() }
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
        val replacedVersion = _state.value.latest?.versionCode != manifest.latest.versionCode
        if (replacedVersion) verifiedApk = null
        _state.update { current ->
            val available = isUpdateAvailable(manifest.latest)
            current.copy(
                latest = manifest.latest,
                history = manifest.history,
                updateAvailable = available,
                bannerVisible = available && manifest.latest.versionCode != dismissedVersionCode,
                download = if (replacedVersion) UpdateDownloadState() else current.download,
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
