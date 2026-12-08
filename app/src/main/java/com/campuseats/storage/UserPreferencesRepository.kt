package com.campuseats.storage

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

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
    /** 用户自定义的开团触发词（与内置默认词叠加）。 */
    val customOpenKeywords: List<String> = emptyList(),
    /** 用户自定义的屏蔽词（命中的消息即使含开团词也丢弃）。 */
    val customIgnoreKeywords: List<String> = emptyList(),
    /** 跟团订单离线时效推演使用的默认收货省份（手动选择或一次性定位回填）。 */
    val defaultProvince: String? = null,
    /** 捕获到新活动 / 新线索时是否弹高优先级横幅（默认开启）。 */
    val captureAlertsEnabled: Boolean = true,
    /** 「多模态直传识图」总开关：开启后手动识图直接发压缩图片，不再每次弹脱敏确认。 */
    val orderVisionDirectEnabled: Boolean = false,
    /** 首次开启多模态时的隐私提示是否已确认（只弹一次）。 */
    val orderVisionPrivacyAcknowledged: Boolean = false,
)

class UserPreferencesRepository(
    private val dataStore: DataStore<Preferences>,
) {
    fun observePreferences(): Flow<UserPreferences> = dataStore.data.map { prefs ->
        UserPreferences(
            defaultReminderLeadMinutes = prefs[KEY_REMINDER_LEAD_MINUTES] ?: 10,
            calendarSyncEnabled = prefs[KEY_CALENDAR_SYNC_ENABLED] ?: false,
            dndEnabled = prefs[KEY_DND_ENABLED] ?: false,
            l2BaseUrl = prefs[KEY_L2_BASE_URL] ?: "",
            l2ModelName = prefs[KEY_L2_MODEL_NAME] ?: "",
            ignoredSources = prefs[KEY_IGNORED_SOURCES].orEmpty().toList(),
            customOpenKeywords = prefs[KEY_CUSTOM_OPEN_KEYWORDS].orEmpty().toList(),
            customIgnoreKeywords = prefs[KEY_CUSTOM_IGNORE_KEYWORDS].orEmpty().toList(),
            defaultProvince = prefs[KEY_DEFAULT_PROVINCE]?.takeIf { it.isNotBlank() },
            captureAlertsEnabled = prefs[KEY_CAPTURE_ALERTS] ?: true,
            orderVisionDirectEnabled = prefs[KEY_ORDER_VISION_ENABLED] ?: false,
            orderVisionPrivacyAcknowledged = prefs[KEY_ORDER_VISION_ACK] ?: false,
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

    suspend fun addCustomOpenKeyword(keyword: String) {
        addKeyword(KEY_CUSTOM_OPEN_KEYWORDS, keyword)
    }

    suspend fun removeCustomOpenKeyword(keyword: String) {
        removeKeyword(KEY_CUSTOM_OPEN_KEYWORDS, keyword)
    }

    suspend fun addCustomIgnoreKeyword(keyword: String) {
        addKeyword(KEY_CUSTOM_IGNORE_KEYWORDS, keyword)
    }

    suspend fun removeCustomIgnoreKeyword(keyword: String) {
        removeKeyword(KEY_CUSTOM_IGNORE_KEYWORDS, keyword)
    }

    /** 一键重置：清空自定义触发词与屏蔽词，内置默认词不受影响。 */
    suspend fun resetCustomKeywords() {
        dataStore.edit { prefs ->
            prefs.remove(KEY_CUSTOM_OPEN_KEYWORDS)
            prefs.remove(KEY_CUSTOM_IGNORE_KEYWORDS)
        }
    }

    private suspend fun addKeyword(key: Preferences.Key<Set<String>>, keyword: String) {
        val cleaned = keyword.trim()
        if (cleaned.isEmpty()) return
        dataStore.edit { prefs -> prefs[key] = prefs[key].orEmpty() + cleaned }
    }

    private suspend fun removeKeyword(key: Preferences.Key<Set<String>>, keyword: String) {
        val cleaned = keyword.trim()
        if (cleaned.isEmpty()) return
        dataStore.edit { prefs -> prefs[key] = prefs[key].orEmpty() - cleaned }
    }

    private fun normalizedSet(names: List<String>): Set<String> =
        names.map { it.trim() }.filter { it.isNotEmpty() }.toSet()

    companion object {
        private val KEY_REMINDER_LEAD_MINUTES = intPreferencesKey("default_reminder_lead_minutes")
        private val KEY_CALENDAR_SYNC_ENABLED = booleanPreferencesKey("calendar_sync_enabled")
        private val KEY_DND_ENABLED = booleanPreferencesKey("dnd_enabled")
        private val KEY_L2_BASE_URL = stringPreferencesKey("l2_base_url")
        private val KEY_L2_MODEL_NAME = stringPreferencesKey("l2_model_name")
        private val KEY_IGNORED_SOURCES = stringSetPreferencesKey("ignored_notification_sources")
        private val KEY_CUSTOM_OPEN_KEYWORDS = stringSetPreferencesKey("custom_open_keywords")
        private val KEY_CUSTOM_IGNORE_KEYWORDS = stringSetPreferencesKey("custom_ignore_keywords")
        private val KEY_DEFAULT_PROVINCE = stringPreferencesKey("default_province")
        private val KEY_CAPTURE_ALERTS = booleanPreferencesKey("capture_alerts_enabled")
        private val KEY_ORDER_VISION_ENABLED = booleanPreferencesKey("order_vision_direct_enabled")
        private val KEY_ORDER_VISION_ACK = booleanPreferencesKey("order_vision_privacy_acknowledged")

        fun create(context: Context): UserPreferencesRepository {
            return UserPreferencesRepository(context.applicationContext.userPreferencesDataStore)
        }
    }
}
