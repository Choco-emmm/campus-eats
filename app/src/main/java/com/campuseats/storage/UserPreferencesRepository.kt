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
    // #18 通知监听白名单与防误清开关（DataStore，不入库 Room 敏感字段）。
    val wechatGroupWhitelist: List<String> = emptyList(),
    val wecomServiceWhitelist: List<String> = emptyList(),
    val wechatServiceNoticeWhitelist: List<String> = emptyList(),
    val weidianMerchantWhitelist: List<String> = emptyList(),
    val weidianPushChannelEnabled: Boolean = false,
    val autoCleanWechatGroup: Boolean = false,
    val autoCleanWecomService: Boolean = false,
    val autoCleanServiceNotice: Boolean = false,
    val autoCleanWeidian: Boolean = false,
    val forceCleanFoldedGroups: Set<String> = emptySet(),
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
            wechatGroupWhitelist = prefs[KEY_WECHAT_GROUP_WHITELIST].orEmpty().toList(),
            wecomServiceWhitelist = prefs[KEY_WECOM_SERVICE_WHITELIST].orEmpty().toList(),
            wechatServiceNoticeWhitelist = prefs[KEY_SERVICE_NOTICE_WHITELIST].orEmpty().toList(),
            weidianMerchantWhitelist = prefs[KEY_WEIDIAN_MERCHANT_WHITELIST].orEmpty().toList(),
            weidianPushChannelEnabled = prefs[KEY_WEIDIAN_PUSH_ENABLED] ?: false,
            autoCleanWechatGroup = prefs[KEY_AUTO_CLEAN_WECHAT_GROUP] ?: false,
            autoCleanWecomService = prefs[KEY_AUTO_CLEAN_WECOM_SERVICE] ?: false,
            autoCleanServiceNotice = prefs[KEY_AUTO_CLEAN_SERVICE_NOTICE] ?: false,
            autoCleanWeidian = prefs[KEY_AUTO_CLEAN_WEIDIAN] ?: false,
            forceCleanFoldedGroups = prefs[KEY_FORCE_CLEAN_FOLDED_GROUPS].orEmpty(),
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

    suspend fun updateL2Config(baseUrl: String, modelName: String) {
        dataStore.edit {
            it[KEY_L2_BASE_URL] = baseUrl.trim()
            it[KEY_L2_MODEL_NAME] = modelName.trim()
        }
    }

    // ------------------------------------------------------------------
    // #18 通知监听白名单 / 自动清理 / 折叠强制清理开关
    // ------------------------------------------------------------------

    suspend fun setWechatGroupWhitelist(names: List<String>) {
        dataStore.edit { it[KEY_WECHAT_GROUP_WHITELIST] = normalizedSet(names) }
    }

    suspend fun setWecomServiceWhitelist(names: List<String>) {
        dataStore.edit { it[KEY_WECOM_SERVICE_WHITELIST] = normalizedSet(names) }
    }

    suspend fun setWechatServiceNoticeWhitelist(names: List<String>) {
        dataStore.edit { it[KEY_SERVICE_NOTICE_WHITELIST] = normalizedSet(names) }
    }

    suspend fun setWeidianMerchantWhitelist(names: List<String>) {
        dataStore.edit { it[KEY_WEIDIAN_MERCHANT_WHITELIST] = normalizedSet(names) }
    }

    suspend fun setWeidianPushChannelEnabled(enabled: Boolean) {
        dataStore.edit { it[KEY_WEIDIAN_PUSH_ENABLED] = enabled }
    }

    suspend fun setAutoCleanWechatGroup(enabled: Boolean) {
        dataStore.edit { it[KEY_AUTO_CLEAN_WECHAT_GROUP] = enabled }
    }

    suspend fun setAutoCleanWecomService(enabled: Boolean) {
        dataStore.edit { it[KEY_AUTO_CLEAN_WECOM_SERVICE] = enabled }
    }

    suspend fun setAutoCleanServiceNotice(enabled: Boolean) {
        dataStore.edit { it[KEY_AUTO_CLEAN_SERVICE_NOTICE] = enabled }
    }

    suspend fun setAutoCleanWeidian(enabled: Boolean) {
        dataStore.edit { it[KEY_AUTO_CLEAN_WEIDIAN] = enabled }
    }

    /** 单群显式开启「强制清理折叠通知」；关闭时把该群移出集合。 */
    suspend fun setForceCleanFoldedGroup(groupName: String, enabled: Boolean) {
        dataStore.edit { prefs ->
            val current = prefs[KEY_FORCE_CLEAN_FOLDED_GROUPS].orEmpty()
            val next = if (enabled) current + groupName.trim() else current - groupName.trim()
            prefs[KEY_FORCE_CLEAN_FOLDED_GROUPS] = next
        }
    }

    private fun normalizedSet(names: List<String>): Set<String> =
        names.map { it.trim() }.filter { it.isNotEmpty() }.toSet()

    companion object {
        private val KEY_REMINDER_LEAD_MINUTES = intPreferencesKey("default_reminder_lead_minutes")
        private val KEY_CALENDAR_SYNC_ENABLED = booleanPreferencesKey("calendar_sync_enabled")
        private val KEY_DND_ENABLED = booleanPreferencesKey("dnd_enabled")
        private val KEY_L2_BASE_URL = stringPreferencesKey("l2_base_url")
        private val KEY_L2_MODEL_NAME = stringPreferencesKey("l2_model_name")

        private val KEY_WECHAT_GROUP_WHITELIST = stringSetPreferencesKey("wechat_group_whitelist")
        private val KEY_WECOM_SERVICE_WHITELIST = stringSetPreferencesKey("wecom_service_whitelist")
        private val KEY_SERVICE_NOTICE_WHITELIST = stringSetPreferencesKey("service_notice_whitelist")
        private val KEY_WEIDIAN_MERCHANT_WHITELIST = stringSetPreferencesKey("weidian_merchant_whitelist")
        private val KEY_WEIDIAN_PUSH_ENABLED = booleanPreferencesKey("weidian_push_channel_enabled")
        private val KEY_AUTO_CLEAN_WECHAT_GROUP = booleanPreferencesKey("auto_clean_wechat_group")
        private val KEY_AUTO_CLEAN_WECOM_SERVICE = booleanPreferencesKey("auto_clean_wecom_service")
        private val KEY_AUTO_CLEAN_SERVICE_NOTICE = booleanPreferencesKey("auto_clean_service_notice")
        private val KEY_AUTO_CLEAN_WEIDIAN = booleanPreferencesKey("auto_clean_weidian")
        private val KEY_FORCE_CLEAN_FOLDED_GROUPS = stringSetPreferencesKey("force_clean_folded_groups")

        fun create(context: Context): UserPreferencesRepository {
            return UserPreferencesRepository(context.applicationContext.userPreferencesDataStore)
        }
    }
}
