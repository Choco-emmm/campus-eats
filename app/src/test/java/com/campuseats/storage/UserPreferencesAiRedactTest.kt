package com.campuseats.storage

import com.campuseats.testutil.TestFixtures
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

@OptIn(ExperimentalCoroutinesApi::class)
class UserPreferencesAiRedactTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private fun build(): Pair<UserPreferencesRepository, TestScope> {
        val scope = TestScope(UnconfinedTestDispatcher())
        val dataStore = TestFixtures.newTestDataStore(
            directory = tempFolder.newFolder("ai_redact_prefs"),
            scope = scope,
        )
        return UserPreferencesRepository(dataStore) to scope
    }

    @Test
    fun default_aiRedactBeforeSendIsEnabled() = runTest {
        val (repository, scope) = build()

        assertThat(repository.observePreferences().first().aiRedactBeforeSend).isTrue()
        scope.cancel()
    }

    @Test
    fun setAiRedactBeforeSend_persistsAndReadBack() = runTest {
        val (repository, scope) = build()

        repository.setAiRedactBeforeSend(false)
        assertThat(repository.observePreferences().first().aiRedactBeforeSend).isFalse()

        repository.setAiRedactBeforeSend(true)
        assertThat(repository.observePreferences().first().aiRedactBeforeSend).isTrue()
        scope.cancel()
    }
}
