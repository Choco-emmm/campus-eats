package com.campuseats.storage

import androidx.datastore.core.DataStoreFactory
import androidx.datastore.core.okio.OkioStorage
import androidx.datastore.preferences.core.PreferencesSerializer
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import okio.FileSystem
import okio.Path.Companion.toOkioPath
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

@OptIn(ExperimentalCoroutinesApi::class)
class UserPreferencesRepositoryTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun preferences_provideSafeDefaultsAndPersistUpdates() = runTest {
        val prefsDir = tempFolder.newFolder("prefs")
        val dataStoreScope = TestScope(UnconfinedTestDispatcher(testScheduler))
        val dataStore = DataStoreFactory.create(
            storage = OkioStorage(
                fileSystem = FileSystem.SYSTEM,
                serializer = PreferencesSerializer,
                producePath = { File(prefsDir, "campus_eats.preferences_pb").toOkioPath() },
            ),
            scope = dataStoreScope,
        )
        val repository = UserPreferencesRepository(dataStore)

        val defaults = repository.observePreferences().first()
        assertThat(defaults.defaultReminderLeadMinutes).isEqualTo(10)
        assertThat(defaults.calendarSyncEnabled).isFalse()
        assertThat(defaults.dndEnabled).isFalse()
        assertThat(defaults.l2BaseUrl).isEmpty()
        assertThat(defaults.l2ModelName).isEmpty()

        repository.updateDefaultReminderLeadMinutes(15)
        repository.setCalendarSyncEnabled(true)
        repository.setDndEnabled(true)
        repository.updateL2Config(baseUrl = "https://api.example.com/v1", modelName = "demo-model")

        val updated = repository.observePreferences().first()
        assertThat(updated.defaultReminderLeadMinutes).isEqualTo(15)
        assertThat(updated.calendarSyncEnabled).isTrue()
        assertThat(updated.dndEnabled).isTrue()
        assertThat(updated.l2BaseUrl).isEqualTo("https://api.example.com/v1")
        assertThat(updated.l2ModelName).isEqualTo("demo-model")

        dataStoreScope.cancel()
    }
}
