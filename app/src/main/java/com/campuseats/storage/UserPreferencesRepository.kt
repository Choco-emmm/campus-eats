package com.campuseats.storage

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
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

    companion object {
        private val KEY_REMINDER_LEAD_MINUTES = intPreferencesKey("default_reminder_lead_minutes")
        private val KEY_CALENDAR_SYNC_ENABLED = booleanPreferencesKey("calendar_sync_enabled")
        private val KEY_DND_ENABLED = booleanPreferencesKey("dnd_enabled")
        private val KEY_L2_BASE_URL = stringPreferencesKey("l2_base_url")
        private val KEY_L2_MODEL_NAME = stringPreferencesKey("l2_model_name")

        fun create(context: Context): UserPreferencesRepository {
            return UserPreferencesRepository(context.applicationContext.userPreferencesDataStore)
        }
    }
}
