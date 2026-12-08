package com.campuseats.notify

import androidx.datastore.core.DataStoreFactory
import androidx.datastore.core.okio.OkioStorage
import androidx.datastore.preferences.core.PreferencesSerializer
import com.campuseats.storage.UserPreferencesRepository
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
class NotificationPreferencesTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private fun buildRepository(): Pair<UserPreferencesRepository, TestScope> {
        val prefsDir = tempFolder.newFolder("prefs")
        val scope = TestScope(UnconfinedTestDispatcher())
        val dataStore = DataStoreFactory.create(
            storage = OkioStorage(
                fileSystem = FileSystem.SYSTEM,
                serializer = PreferencesSerializer,
                producePath = { File(prefsDir, "campus_eats.preferences_pb").toOkioPath() },
            ),
            scope = scope,
        )
        return UserPreferencesRepository(dataStore) to scope
    }

    @Test
    fun ignoredSources_addRemoveAndPersist() = runTest {
        val (repository, scope) = buildRepository()

        repository.addIgnoredSource("  甜品团 ")
        repository.addIgnoredSource("面包客服")
        repository.addIgnoredSource("   ")

        assertThat(repository.observePreferences().first().ignoredSources)
            .containsExactly("甜品团", "面包客服")

        repository.removeIgnoredSource("甜品团")
        assertThat(repository.observePreferences().first().ignoredSources)
            .containsExactly("面包客服")

        scope.cancel()
    }

    @Test
    fun ignoredSources_feedNotificationPolicy() = runTest {
        val (repository, scope) = buildRepository()

        repository.setIgnoredSources(listOf(" 甜品团 ", "面包客服"))

        val policy = repository.observePreferences().first().toNotificationPolicy()
        assertThat(policy.ignoredSources).containsExactly("甜品团", "面包客服")

        scope.cancel()
    }
}
