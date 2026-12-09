package com.campuseats.storage

import com.campuseats.core.VisionMode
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
class UserPreferencesVisionModeTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private fun build(): Pair<UserPreferencesRepository, TestScope> {
        val scope = TestScope(UnconfinedTestDispatcher())
        val dataStore = TestFixtures.newTestDataStore(
            directory = tempFolder.newFolder("vision_prefs"),
            scope = scope,
        )
        return UserPreferencesRepository(dataStore) to scope
    }

    @Test
    fun default_isAuto_andPrivacyNotAcknowledged() = runTest {
        val (repository, scope) = build()

        val prefs = repository.observePreferences().first()

        assertThat(prefs.visionMode).isEqualTo(VisionMode.AUTO)
        assertThat(prefs.visionPrivacyAcknowledged).isFalse()
        scope.cancel()
    }

    @Test
    fun setVisionMode_persistsAndReadBack() = runTest {
        val (repository, scope) = build()

        repository.setVisionMode(VisionMode.AI_ONLY)
        assertThat(repository.observePreferences().first().visionMode).isEqualTo(VisionMode.AI_ONLY)

        repository.setVisionMode(VisionMode.OFFLINE_ONLY)
        assertThat(repository.observePreferences().first().visionMode).isEqualTo(VisionMode.OFFLINE_ONLY)
        scope.cancel()
    }

    @Test
    fun markPrivacyAcknowledged_isOneTimeAndIdempotent() = runTest {
        val (repository, scope) = build()

        assertThat(repository.observePreferences().first().visionPrivacyAcknowledged).isFalse()
        repository.markVisionPrivacyAcknowledged()
        assertThat(repository.observePreferences().first().visionPrivacyAcknowledged).isTrue()

        // 再次标记不产生额外状态，确认后重进 / 再切档位都不再弹确认。
        repository.markVisionPrivacyAcknowledged()
        assertThat(repository.observePreferences().first().visionPrivacyAcknowledged).isTrue()
        scope.cancel()
    }

    @Test
    fun legacyDirectTrue_migratesToAuto() = runTest {
        val (repository, scope) = build()

        repository.setOrderVisionDirect(enabled = true, acknowledged = false)

        assertThat(repository.observePreferences().first().visionMode).isEqualTo(VisionMode.AUTO)
        scope.cancel()
    }

    @Test
    fun legacyDirectFalse_migratesToOfflineOnly() = runTest {
        val (repository, scope) = build()

        repository.setOrderVisionDirect(enabled = false, acknowledged = false)

        assertThat(repository.observePreferences().first().visionMode).isEqualTo(VisionMode.OFFLINE_ONLY)
        scope.cancel()
    }

    @Test
    fun legacyAck_migratesToNewConsentFlag() = runTest {
        val (repository, scope) = build()

        repository.setOrderVisionDirect(enabled = true, acknowledged = true)

        assertThat(repository.observePreferences().first().visionPrivacyAcknowledged).isTrue()
        scope.cancel()
    }
}
