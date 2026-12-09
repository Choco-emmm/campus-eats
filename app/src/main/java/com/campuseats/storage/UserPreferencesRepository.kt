package com.campuseats.storage

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.campuseats.core.VisionMode
import com.campuseats.core.VisionSupport
import com.campuseats.parser.LocalKeywordCategory
import com.campuseats.storage.backup.LocalKeywordDto
import com.campuseats.storage.backup.LocalKeywordStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

private val Context.userPreferencesDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "campus_eats_user_preferences",
)

/**
 * Non-secret local preferences stored in Jetpack DataStore (ADR-0002).
 * API keys are NEVER stored here or in Room; they belong strictly to Android Keystore.
 */
data class UserPreferences(
    val defaultReminderLeadMinutes: Int = 10,
    val calendarSyncEnabled: Boolean = false,
    val dndEnabled: Boolean = false,
    val l2BaseUrl: String = "",
    val l2ModelName: String = "",
    /** 用户一键「忽略此来源」的通知群 / 客服 / 小程序名（本地屏蔽列表）。 */
    val ignoredSources: List<String> = emptyList(),
    /** 用户自定义的开团触发词（与生效的内置开团词叠加）。 */
    val customOpenKeywords: List<String> = emptyList(),
    /** 用户自定义的停接 / 截单词。 */
    val customStopKeywords: List<String> = emptyList(),
    /** 用户自定义的屏蔽词（命中的消息即使含开团词也丢弃）。 */
    val customIgnoreKeywords: List<String> = emptyList(),
    /** 被用户停用的内置开团词。 */
    val disabledBuiltInOpenKeywords: List<String> = emptyList(),
    /** 被用户停用的内置停接词。 */
    val disabledBuiltInStopKeywords: List<String> = emptyList(),
    /** 被用户停用的内置屏蔽（噪声）词。 */
    val disabledBuiltInNoiseKeywords: List<String> = emptyList(),
    /** 跟团订单离线时效推演使用的默认收货省份（手动选择或一次性定位回填）。 */
    val defaultProvince: String? = null,
    /** 捕获到新活动 / 新线索时是否弹高优先级横幅（默认开启）。 */
    val captureAlertsEnabled: Boolean = true,
    /** 「多模态直传识图」总开关：开启后手动识图直接发压缩图片，不再每次弹脱敏确认。 */
    val orderVisionDirectEnabled: Boolean = false,
    /** 首次开启多模态时的隐私提示是否已确认（只弹一次）。 */
    val orderVisionPrivacyAcknowledged: Boolean = false,
    /** 全局 AI 识图三档；旧布尔开关按兼容规则迁移，默认自动。 */
    val visionMode: VisionMode = VisionMode.AUTO,
    /** 首次切到会发图的档位后的一次性隐私确认标记；确认后不再弹。 */
    val visionPrivacyAcknowledged: Boolean = false,
    /** 复制跳转引导：开启后需手动粘贴 / 搜索的渠道不再弹引导窗，直接复制并跳转（默认关闭）。 */
    val copyGuideDirectJump: Boolean = false,
    /** 上次成功检查更新的时间戳（毫秒），用于 24 小时静默冷却。 */
    val lastUpdateCheckEpochMillis: Long? = null,
    /** 用户已忽略提示的远端 versionCode，只对该版本生效。 */
    val dismissedUpdateVersionCode: Int? = null,
    /** 最近一次成功拉取的更新清单原文，离线时用于回看历史更新日志。 */
    val cachedUpdateManifestJson: String? = null,
    /** 每日临期汇总通知总开关；关闭后不排每日闹钟也不发汇总。 */
    val expirySummaryEnabled: Boolean = false,
    /** 每日临期汇总通知触发时刻（24 小时制，默认 10:00）。 */
    val expirySummaryHour: Int = 10,
    val expirySummaryMinute: Int = 0,
    /** 最近一次已发临期汇总的自然日（epoch day），用于同一天重复触发时去重。 */
    val lastExpirySummaryEpochDay: Int? = null,
    /** 三温区空间配置：默认全部未设置、无上限、无备注，不打扰用户。 */
    val pantrySpace: Map<PantryStorageType, PantrySpaceConfig> = emptyMap(),
    /** 通知设置三步引导是否已看过（只展示一次）。 */
    val notifyGuideSeen: Boolean = false,
    /** 是否显示后台常驻保活通知（默认关闭）。 */
    val keepAliveNotificationEnabled: Boolean = false,
    /** 最近一次监听断连重绑的时间戳（毫秒），未重绑过为 null。 */
    val lastNotifyRebindEpochMillis: Long? = null,
    /** 最近一次通知到达时间（毫秒），健康卡空态为 null；只存元数据，不存标题 / 正文 / 群名。 */
    val lastNotifyHealthEpochMillis: Long? = null,
    /** 最近一次通知的来源 App 包名标识；不记录群名 / 客服名 / 小程序名。 */
    val lastNotifyHealthSourceApp: String? = null,
    /** 最近一次通知的正文长度（去首尾空白后字符数），无正文为 0。 */
    val lastNotifyHealthBodyLength: Int = 0,
    /** 最近一次通知标题是否存在（非空白）；只存标志，不存标题文本。 */
    val lastNotifyHealthTitlePresent: Boolean = false,
    /** 最近一次通知正文是否存在（非空白）；只存标志，不存正文文本。 */
    val lastNotifyHealthBodyPresent: Boolean = false,
)

class UserPreferencesRepository(
    private val dataStore: DataStore<Preferences>,
) : LocalKeywordStore {
    fun observePreferences(): Flow<UserPreferences> = dataStore.data.map { prefs ->
        UserPreferences(
            defaultReminderLeadMinutes = prefs[KEY_REMINDER_LEAD_MINUTES] ?: 10,
            calendarSyncEnabled = prefs[KEY_CALENDAR_SYNC_ENABLED] ?: false,
            dndEnabled = prefs[KEY_DND_ENABLED] ?: false,
            l2BaseUrl = prefs[KEY_L2_BASE_URL] ?: "",
            l2ModelName = prefs[KEY_L2_MODEL_NAME] ?: "",
            ignoredSources = prefs[KEY_IGNORED_SOURCES].orEmpty().toList(),
            customOpenKeywords = prefs[KEY_CUSTOM_OPEN_KEYWORDS].orEmpty().toList(),
            customStopKeywords = prefs[KEY_CUSTOM_STOP_KEYWORDS].orEmpty().toList(),
            customIgnoreKeywords = prefs[KEY_CUSTOM_IGNORE_KEYWORDS].orEmpty().toList(),
            disabledBuiltInOpenKeywords = prefs[KEY_DISABLED_BUILTIN_OPEN].orEmpty().toList(),
            disabledBuiltInStopKeywords = prefs[KEY_DISABLED_BUILTIN_STOP].orEmpty().toList(),
            disabledBuiltInNoiseKeywords = prefs[KEY_DISABLED_BUILTIN_NOISE].orEmpty().toList(),
            defaultProvince = prefs[KEY_DEFAULT_PROVINCE]?.takeIf { it.isNotBlank() },
            captureAlertsEnabled = prefs[KEY_CAPTURE_ALERTS] ?: true,
            orderVisionDirectEnabled = prefs[KEY_ORDER_VISION_ENABLED] ?: false,
            orderVisionPrivacyAcknowledged = prefs[KEY_ORDER_VISION_ACK] ?: false,
            visionMode = prefs[KEY_VISION_MODE]
                ?.let { runCatching { VisionMode.valueOf(it) }.getOrNull() }
                ?: when (prefs[KEY_ORDER_VISION_ENABLED]) {
                    true -> VisionMode.AUTO
                    false -> VisionMode.OFFLINE_ONLY
                    null -> VisionMode.AUTO
                },
            visionPrivacyAcknowledged = prefs[KEY_VISION_ACK] ?: (prefs[KEY_ORDER_VISION_ACK] ?: false),
            copyGuideDirectJump = prefs[KEY_COPY_GUIDE_DIRECT_JUMP] ?: false,
            lastUpdateCheckEpochMillis = prefs[KEY_LAST_UPDATE_CHECK],
            dismissedUpdateVersionCode = prefs[KEY_DISMISSED_UPDATE_VERSION_CODE],
            cachedUpdateManifestJson = prefs[KEY_CACHED_UPDATE_MANIFEST]?.takeIf { it.isNotBlank() },
            expirySummaryEnabled = prefs[KEY_EXPIRY_SUMMARY_ENABLED] ?: false,
            expirySummaryHour = prefs[KEY_EXPIRY_SUMMARY_HOUR] ?: DEFAULT_EXPIRY_SUMMARY_HOUR,
            expirySummaryMinute = prefs[KEY_EXPIRY_SUMMARY_MINUTE] ?: DEFAULT_EXPIRY_SUMMARY_MINUTE,
            lastExpirySummaryEpochDay = prefs[KEY_LAST_EXPIRY_SUMMARY_EPOCH_DAY],
            pantrySpace = PantryStorageType.entries.associateWith { type ->
                val status = prefs[spaceStatusKey(type)]
                    ?.let { runCatching { PantrySpaceStatus.valueOf(it) }.getOrNull() }
                    ?: PantrySpaceStatus.UNSET
                PantrySpaceConfig(
                    status = status,
                    softItemCap = prefs[spaceCapKey(type)],
                    capacityNote = prefs[spaceNoteKey(type)]?.takeIf { it.isNotBlank() },
                )
            },
            notifyGuideSeen = prefs[KEY_NOTIFY_GUIDE_SEEN] ?: false,
            keepAliveNotificationEnabled = prefs[KEY_KEEP_ALIVE_NOTIFICATION_ENABLED] ?: false,
            lastNotifyRebindEpochMillis = prefs[KEY_LAST_NOTIFY_REBIND_EPOCH_MILLIS],
            lastNotifyHealthEpochMillis = prefs[KEY_LAST_NOTIFY_HEALTH_EPOCH_MILLIS],
            lastNotifyHealthSourceApp = prefs[KEY_LAST_NOTIFY_HEALTH_SOURCE_APP],
            lastNotifyHealthBodyLength = prefs[KEY_LAST_NOTIFY_HEALTH_BODY_LENGTH] ?: 0,
            lastNotifyHealthTitlePresent = prefs[KEY_LAST_NOTIFY_HEALTH_TITLE_PRESENT] ?: false,
            lastNotifyHealthBodyPresent = prefs[KEY_LAST_NOTIFY_HEALTH_BODY_PRESENT] ?: false,
        )
    }

    suspend fun updateDefaultReminderLeadMinutes(minutes: Int) {
        require(minutes in 0..120) { "提前提醒分钟数需在 0 到 120 之间" }
        dataStore.edit { it[KEY_REMINDER_LEAD_MINUTES] = minutes }
    }

    suspend fun setCalendarSyncEnabled(enabled: Boolean) {
        dataStore.edit { it[KEY_CALENDAR_SYNC_ENABLED] = enabled }
    }

    suspend fun setDndEnabled(enabled: Boolean) {
        dataStore.edit { it[KEY_DND_ENABLED] = enabled }
    }

    /** 捕获横幅开关：关闭后仍正常写入活动 / 线索，只是不弹通知。 */
    suspend fun setCaptureAlertsEnabled(enabled: Boolean) {
        dataStore.edit { it[KEY_CAPTURE_ALERTS] = enabled }
    }

    /** 多模态直传开关 + 首次隐私确认标记。 */
    suspend fun setOrderVisionDirect(enabled: Boolean, acknowledged: Boolean = true) {
        dataStore.edit {
            it[KEY_ORDER_VISION_ENABLED] = enabled
            if (acknowledged) it[KEY_ORDER_VISION_ACK] = true
        }
    }

    /** 写入全局 AI 识图三档；旧布尔 key 名保留不改，兼容映射在读取侧完成。 */
    suspend fun setVisionMode(mode: VisionMode) {
        dataStore.edit { it[KEY_VISION_MODE] = mode.name }
    }

    /** 标记一次性隐私确认已完成；重复调用幂等，确认后不再弹确认。 */
    suspend fun markVisionPrivacyAcknowledged() {
        dataStore.edit { it[KEY_VISION_ACK] = true }
    }

    /** 复制跳转引导直跳开关：开启后跳过引导确认窗直接跳转；设置页可还原为每次引导。 */
    suspend fun setCopyGuideDirectJump(enabled: Boolean) {
        dataStore.edit { it[KEY_COPY_GUIDE_DIRECT_JUMP] = enabled }
    }

    /** 手动选择或定位回填默认收货省份；传 null 清空。 */
    suspend fun setDefaultProvince(province: String?) {        dataStore.edit { prefs ->
            if (province.isNullOrBlank()) prefs.remove(KEY_DEFAULT_PROVINCE)
            else prefs[KEY_DEFAULT_PROVINCE] = province.trim()
        }
    }

    suspend fun updateL2Config(baseUrl: String, modelName: String) {
        dataStore.edit {
            it[KEY_L2_BASE_URL] = baseUrl.trim()
            it[KEY_L2_MODEL_NAME] = modelName.trim()
        }
    }

    /** 读取识图探测缓存：键为归一化「接口地址|模型名」，值为实测能力标记。 */
    suspend fun readVisionProbeCache(): Map<String, VisionSupport> {
        return runCatching {
            val raw = dataStore.data.first()[KEY_VISION_PROBE_CACHE] ?: return emptyMap()
            Json.decodeFromString<Map<String, String>>(raw)
                .mapNotNull { (key, value) ->
                    runCatching { VisionSupport.valueOf(value) }.getOrNull()?.let { key to it }
                }
                .toMap()
        }.getOrDefault(emptyMap())
    }

    /** 写入一条识图实测缓存；仅缓存确定的支持 / 不支持结论。 */
    suspend fun writeVisionProbeCacheEntry(key: String, support: VisionSupport) {
        dataStore.edit { prefs ->
            val current = runCatching {
                val raw = prefs[KEY_VISION_PROBE_CACHE] ?: return@runCatching emptyMap<String, String>()
                Json.decodeFromString<Map<String, String>>(raw)
            }.getOrDefault(emptyMap()).toMutableMap()
            current[key] = support.name
            prefs[KEY_VISION_PROBE_CACHE] = Json.encodeToString(current)
        }
    }

    /** 读取识图能力手改标记：键与实测缓存同构，值为用户手动判定的能力标记。 */
    suspend fun readVisionOverrides(): Map<String, VisionSupport> {
        return runCatching {
            val raw = dataStore.data.first()[KEY_VISION_OVERRIDE] ?: return emptyMap()
            Json.decodeFromString<Map<String, String>>(raw)
                .mapNotNull { (key, value) ->
                    runCatching { VisionSupport.valueOf(value) }.getOrNull()?.let { key to it }
                }
                .toMap()
        }.getOrDefault(emptyMap())
    }

    /** 写入或清除一条手改标记；[support] 传 null 删除该键，结论回落到实测缓存。 */
    suspend fun writeVisionOverrideEntry(key: String, support: VisionSupport?) {
        dataStore.edit { prefs ->
            val current = runCatching {
                val raw = prefs[KEY_VISION_OVERRIDE] ?: return@runCatching emptyMap<String, String>()
                Json.decodeFromString<Map<String, String>>(raw)
            }.getOrDefault(emptyMap()).toMutableMap()
            if (support == null) {
                current.remove(key)
            } else {
                current[key] = support.name
            }
            if (current.isEmpty()) {
                prefs.remove(KEY_VISION_OVERRIDE)
            } else {
                prefs[KEY_VISION_OVERRIDE] = Json.encodeToString(current)
            }
        }
    }

    /** 用整份名单覆盖屏蔽来源（测试与「恢复全部」场景）。 */
    suspend fun setIgnoredSources(names: List<String>) {
        dataStore.edit { it[KEY_IGNORED_SOURCES] = normalizedSet(names) }
    }

    /** 一键忽略某来源：同名（忽略首尾空白）已存在时不重复写入。 */
    suspend fun addIgnoredSource(name: String) {
        val cleaned = name.trim()
        if (cleaned.isEmpty()) return
        dataStore.edit { prefs ->
            prefs[KEY_IGNORED_SOURCES] = prefs[KEY_IGNORED_SOURCES].orEmpty() + cleaned
        }
    }

    /** 恢复监听某来源。 */
    suspend fun removeIgnoredSource(name: String) {
        val cleaned = name.trim()
        if (cleaned.isEmpty()) return
        dataStore.edit { prefs ->
            prefs[KEY_IGNORED_SOURCES] = prefs[KEY_IGNORED_SOURCES].orEmpty() - cleaned
        }
    }

    /** 追加一条自定义词；已存在同名（去首尾空白）时忽略。 */
    suspend fun addCustomKeyword(category: LocalKeywordCategory, keyword: String) {
        val cleaned = keyword.trim()
        if (cleaned.isEmpty()) return
        val key = customKey(category)
        dataStore.edit { prefs -> prefs[key] = prefs[key].orEmpty() + cleaned }
    }

    /** 删除一条自定义词。 */
    suspend fun removeCustomKeyword(category: LocalKeywordCategory, keyword: String) {
        val cleaned = keyword.trim()
        if (cleaned.isEmpty()) return
        val key = customKey(category)
        dataStore.edit { prefs -> prefs[key] = prefs[key].orEmpty() - cleaned }
    }

    /** 停用一条内置词：后续版本升级新增的内置词仍默认生效。 */
    suspend fun disableBuiltInKeyword(category: LocalKeywordCategory, keyword: String) {
        val cleaned = keyword.trim()
        if (cleaned.isEmpty()) return
        val key = disabledKey(category)
        dataStore.edit { prefs -> prefs[key] = prefs[key].orEmpty() + cleaned }
    }

    /** 恢复一条被停用的内置词。 */
    suspend fun restoreBuiltInKeyword(category: LocalKeywordCategory, keyword: String) {
        val cleaned = keyword.trim()
        if (cleaned.isEmpty()) return
        val key = disabledKey(category)
        dataStore.edit { prefs -> prefs[key] = prefs[key].orEmpty() - cleaned }
    }

    /** 一键恢复默认：清空三类自定义词，并恢复所有被停用的内置词。 */
    suspend fun restoreAllDefaultKeywords() {
        dataStore.edit { prefs ->
            prefs.remove(KEY_CUSTOM_OPEN_KEYWORDS)
            prefs.remove(KEY_CUSTOM_STOP_KEYWORDS)
            prefs.remove(KEY_CUSTOM_IGNORE_KEYWORDS)
            prefs.remove(KEY_DISABLED_BUILTIN_OPEN)
            prefs.remove(KEY_DISABLED_BUILTIN_STOP)
            prefs.remove(KEY_DISABLED_BUILTIN_NOISE)
        }
    }

    override suspend fun readKeywords(): LocalKeywordDto {
        val prefs = observePreferences().first()
        return LocalKeywordDto(
            customOpen = prefs.customOpenKeywords.sorted(),
            customStop = prefs.customStopKeywords.sorted(),
            customBlock = prefs.customIgnoreKeywords.sorted(),
            disabledBuiltInOpen = prefs.disabledBuiltInOpenKeywords.sorted(),
            disabledBuiltInStop = prefs.disabledBuiltInStopKeywords.sorted(),
            disabledBuiltInNoise = prefs.disabledBuiltInNoiseKeywords.sorted(),
        )
    }

    override suspend fun writeKeywords(keywords: LocalKeywordDto) {
        dataStore.edit { prefs ->
            prefs[KEY_CUSTOM_OPEN_KEYWORDS] = normalizedSet(keywords.customOpen)
            prefs[KEY_CUSTOM_STOP_KEYWORDS] = normalizedSet(keywords.customStop)
            prefs[KEY_CUSTOM_IGNORE_KEYWORDS] = normalizedSet(keywords.customBlock)
            prefs[KEY_DISABLED_BUILTIN_OPEN] = normalizedSet(keywords.disabledBuiltInOpen)
            prefs[KEY_DISABLED_BUILTIN_STOP] = normalizedSet(keywords.disabledBuiltInStop)
            prefs[KEY_DISABLED_BUILTIN_NOISE] = normalizedSet(keywords.disabledBuiltInNoise)
        }
    }

    /** 记录一次成功的更新检查时间，冷却窗口从这一刻重新计时。 */
    suspend fun setLastUpdateCheckEpochMillis(epochMillis: Long) {
        dataStore.edit { it[KEY_LAST_UPDATE_CHECK] = epochMillis }
    }

    /** 忽略某个远端 versionCode 的首页提示；传 null 清空忽略记录。 */
    suspend fun setDismissedUpdateVersionCode(versionCode: Int?) {
        dataStore.edit { prefs ->
            if (versionCode == null) prefs.remove(KEY_DISMISSED_UPDATE_VERSION_CODE)
            else prefs[KEY_DISMISSED_UPDATE_VERSION_CODE] = versionCode
        }
    }

    /** 缓存最近一次成功拉取的更新清单原文，供离线回看历史日志。 */
    suspend fun setCachedUpdateManifestJson(json: String?) {
        dataStore.edit { prefs ->
            if (json.isNullOrBlank()) prefs.remove(KEY_CACHED_UPDATE_MANIFEST)
            else prefs[KEY_CACHED_UPDATE_MANIFEST] = json
        }
    }

    /** 每日临期汇总通知总开关：关闭时调度器撤回每日闹钟。 */
    suspend fun setExpirySummaryEnabled(enabled: Boolean) {
        dataStore.edit { it[KEY_EXPIRY_SUMMARY_ENABLED] = enabled }
    }

    /** 设置每日临期汇总通知触发时刻（24 小时制）。 */
    suspend fun setExpirySummaryTime(hour: Int, minute: Int) {
        require(hour in 0..23) { "小时需在 0 到 23 之间" }
        require(minute in 0..59) { "分钟需在 0 到 59 之间" }
        dataStore.edit {
            it[KEY_EXPIRY_SUMMARY_HOUR] = hour
            it[KEY_EXPIRY_SUMMARY_MINUTE] = minute
        }
    }

    /** 记录临期汇总已在该自然日发出，供同一天重复触发时静默去重。 */
    suspend fun markExpirySummaryNotified(epochDay: Int) {
        dataStore.edit { it[KEY_LAST_EXPIRY_SUMMARY_EPOCH_DAY] = epochDay }
    }

    /** 切换某温区手动饱和度；回到「未设置」时清除手动标记，不影响上限与备注。 */
    suspend fun setPantrySpaceStatus(storage: PantryStorageType, status: PantrySpaceStatus) {
        dataStore.edit { prefs ->
            val key = spaceStatusKey(storage)
            if (status == PantrySpaceStatus.UNSET) prefs.remove(key) else prefs[key] = status.name
        }
    }

    /** 设置某温区建议件数上限；传 null 清除。仅接受正整数。 */
    suspend fun setPantrySoftItemCap(storage: PantryStorageType, cap: Int?) {
        require(cap == null || cap >= 1) { "件数上限需为正整数" }
        dataStore.edit { prefs ->
            val key = spaceCapKey(storage)
            if (cap == null) prefs.remove(key) else prefs[key] = cap
        }
    }

    /** 保存某温区一句话容积备注；空白传入时清除。 */
    suspend fun setPantryCapacityNote(storage: PantryStorageType, note: String?) {
        dataStore.edit { prefs ->
            val key = spaceNoteKey(storage)
            if (note.isNullOrBlank()) prefs.remove(key) else prefs[key] = note.trim()
        }
    }

    /** 标记通知设置三步引导已看过；之后不再展示。 */
    suspend fun markNotifyGuideSeen() {
        dataStore.edit { it[KEY_NOTIFY_GUIDE_SEEN] = true }
    }

    /** 后台常驻保活通知开关。 */
    suspend fun setKeepAliveNotificationEnabled(enabled: Boolean) {
        dataStore.edit { it[KEY_KEEP_ALIVE_NOTIFICATION_ENABLED] = enabled }
    }

    /** 记录最近一次监听断连重绑时间。 */
    suspend fun setLastNotifyRebindEpochMillis(epochMillis: Long) {
        dataStore.edit { it[KEY_LAST_NOTIFY_REBIND_EPOCH_MILLIS] = epochMillis }
    }

    /** 记录最近一条通知的健康元数据；不写入标题、正文或群名等消息内容。 */
    suspend fun recordNotificationHealth(
        epochMillis: Long,
        sourceAppPackage: String,
        bodyLength: Int,
        titlePresent: Boolean,
        bodyPresent: Boolean,
    ) {
        dataStore.edit {
            it[KEY_LAST_NOTIFY_HEALTH_EPOCH_MILLIS] = epochMillis
            it[KEY_LAST_NOTIFY_HEALTH_SOURCE_APP] = sourceAppPackage
            it[KEY_LAST_NOTIFY_HEALTH_BODY_LENGTH] = bodyLength
            it[KEY_LAST_NOTIFY_HEALTH_TITLE_PRESENT] = titlePresent
            it[KEY_LAST_NOTIFY_HEALTH_BODY_PRESENT] = bodyPresent
        }
    }

    /** 清空通知健康卡：移除最近一条通知的元数据，回到空态。 */
    suspend fun clearNotificationHealth() {
        dataStore.edit { prefs ->
            prefs.remove(KEY_LAST_NOTIFY_HEALTH_EPOCH_MILLIS)
            prefs.remove(KEY_LAST_NOTIFY_HEALTH_SOURCE_APP)
            prefs.remove(KEY_LAST_NOTIFY_HEALTH_BODY_LENGTH)
            prefs.remove(KEY_LAST_NOTIFY_HEALTH_TITLE_PRESENT)
            prefs.remove(KEY_LAST_NOTIFY_HEALTH_BODY_PRESENT)
        }
    }

    private fun spaceStatusKey(storage: PantryStorageType): Preferences.Key<String> =
        stringPreferencesKey("space_status_${storage.name}")

    private fun spaceCapKey(storage: PantryStorageType): Preferences.Key<Int> =
        intPreferencesKey("space_cap_${storage.name}")

    private fun spaceNoteKey(storage: PantryStorageType): Preferences.Key<String> =
        stringPreferencesKey("space_note_${storage.name}")

    private fun customKey(category: LocalKeywordCategory): Preferences.Key<Set<String>> = when (category) {
        LocalKeywordCategory.OPEN -> KEY_CUSTOM_OPEN_KEYWORDS
        LocalKeywordCategory.STOP -> KEY_CUSTOM_STOP_KEYWORDS
        LocalKeywordCategory.BLOCK -> KEY_CUSTOM_IGNORE_KEYWORDS
    }

    private fun disabledKey(category: LocalKeywordCategory): Preferences.Key<Set<String>> = when (category) {
        LocalKeywordCategory.OPEN -> KEY_DISABLED_BUILTIN_OPEN
        LocalKeywordCategory.STOP -> KEY_DISABLED_BUILTIN_STOP
        LocalKeywordCategory.BLOCK -> KEY_DISABLED_BUILTIN_NOISE
    }

    private fun normalizedSet(names: List<String>): Set<String> =
        names.map { it.trim() }.filter { it.isNotEmpty() }.toSet()

    companion object {
        private val KEY_REMINDER_LEAD_MINUTES = intPreferencesKey("default_reminder_lead_minutes")
        private val KEY_CALENDAR_SYNC_ENABLED = booleanPreferencesKey("calendar_sync_enabled")
        private val KEY_DND_ENABLED = booleanPreferencesKey("dnd_enabled")
        private val KEY_L2_BASE_URL = stringPreferencesKey("l2_base_url")
        private val KEY_L2_MODEL_NAME = stringPreferencesKey("l2_model_name")
        private val KEY_VISION_PROBE_CACHE = stringPreferencesKey("vision_probe_cache")
        private val KEY_VISION_OVERRIDE = stringPreferencesKey("vision_override")
        private val KEY_IGNORED_SOURCES = stringSetPreferencesKey("ignored_notification_sources")
        private val KEY_CUSTOM_OPEN_KEYWORDS = stringSetPreferencesKey("custom_open_keywords")
        private val KEY_CUSTOM_STOP_KEYWORDS = stringSetPreferencesKey("custom_stop_keywords")
        private val KEY_CUSTOM_IGNORE_KEYWORDS = stringSetPreferencesKey("custom_ignore_keywords")
        private val KEY_DISABLED_BUILTIN_OPEN = stringSetPreferencesKey("disabled_builtin_open_keywords")
        private val KEY_DISABLED_BUILTIN_STOP = stringSetPreferencesKey("disabled_builtin_stop_keywords")
        private val KEY_DISABLED_BUILTIN_NOISE = stringSetPreferencesKey("disabled_builtin_noise_keywords")
        private val KEY_DEFAULT_PROVINCE = stringPreferencesKey("default_province")
        private val KEY_CAPTURE_ALERTS = booleanPreferencesKey("capture_alerts_enabled")
        private val KEY_ORDER_VISION_ENABLED = booleanPreferencesKey("order_vision_direct_enabled")
        private val KEY_ORDER_VISION_ACK = booleanPreferencesKey("order_vision_privacy_acknowledged")
        private val KEY_VISION_MODE = stringPreferencesKey("vision_mode")
        private val KEY_VISION_ACK = booleanPreferencesKey("vision_privacy_acknowledged")
        private val KEY_COPY_GUIDE_DIRECT_JUMP = booleanPreferencesKey("copy_guide_direct_jump")
        private val KEY_LAST_UPDATE_CHECK = longPreferencesKey("last_update_check_epoch_millis")
        private val KEY_DISMISSED_UPDATE_VERSION_CODE = intPreferencesKey("dismissed_update_version_code")
        private val KEY_CACHED_UPDATE_MANIFEST = stringPreferencesKey("cached_update_manifest_json")
        private val KEY_EXPIRY_SUMMARY_ENABLED = booleanPreferencesKey("expiry_summary_enabled")
        private val KEY_EXPIRY_SUMMARY_HOUR = intPreferencesKey("expiry_summary_hour")
        private val KEY_EXPIRY_SUMMARY_MINUTE = intPreferencesKey("expiry_summary_minute")
        private val KEY_LAST_EXPIRY_SUMMARY_EPOCH_DAY = intPreferencesKey("last_expiry_summary_epoch_day")
        private val KEY_NOTIFY_GUIDE_SEEN = booleanPreferencesKey("notify_guide_seen")
        private val KEY_KEEP_ALIVE_NOTIFICATION_ENABLED = booleanPreferencesKey("keep_alive_notification_enabled")
        private val KEY_LAST_NOTIFY_REBIND_EPOCH_MILLIS = longPreferencesKey("last_notify_rebind_epoch_millis")
        private val KEY_LAST_NOTIFY_HEALTH_EPOCH_MILLIS = longPreferencesKey("last_notify_health_epoch_millis")
        private val KEY_LAST_NOTIFY_HEALTH_SOURCE_APP = stringPreferencesKey("last_notify_health_source_app")
        private val KEY_LAST_NOTIFY_HEALTH_BODY_LENGTH = intPreferencesKey("last_notify_health_body_length")
        private val KEY_LAST_NOTIFY_HEALTH_TITLE_PRESENT = booleanPreferencesKey("last_notify_health_title_present")
        private val KEY_LAST_NOTIFY_HEALTH_BODY_PRESENT = booleanPreferencesKey("last_notify_health_body_present")

        const val DEFAULT_EXPIRY_SUMMARY_HOUR = 10
        const val DEFAULT_EXPIRY_SUMMARY_MINUTE = 0

        fun create(context: Context): UserPreferencesRepository {
            return UserPreferencesRepository(context.applicationContext.userPreferencesDataStore)
        }
    }
}
