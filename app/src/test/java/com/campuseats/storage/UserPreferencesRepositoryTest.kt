package com.campuseats.storage

import androidx.datastore.core.DataStoreFactory
import androidx.datastore.core.okio.OkioStorage
import androidx.datastore.preferences.core.PreferencesSerializer
import com.campuseats.core.VisionSupport
import com.campuseats.parser.LocalKeywordCategory
import com.campuseats.storage.backup.LocalKeywordDto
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
        assertThat(defaults.copyGuideDirectJump).isFalse()
        assertThat(defaults.l2BaseUrl).isEmpty()
        assertThat(defaults.l2ModelName).isEmpty()

        repository.updateDefaultReminderLeadMinutes(15)
        repository.setCalendarSyncEnabled(true)
        repository.setDndEnabled(true)
        repository.setCopyGuideDirectJump(true)
        repository.updateL2Config(baseUrl = "https://api.example.com/v1", modelName = "demo-model")

        val updated = repository.observePreferences().first()
        assertThat(updated.defaultReminderLeadMinutes).isEqualTo(15)
        assertThat(updated.calendarSyncEnabled).isTrue()
        assertThat(updated.dndEnabled).isTrue()
        assertThat(updated.copyGuideDirectJump).isTrue()
        assertThat(updated.l2BaseUrl).isEqualTo("https://api.example.com/v1")
        assertThat(updated.l2ModelName).isEqualTo("demo-model")

        dataStoreScope.cancel()
    }

    private fun buildRepository(): Pair<UserPreferencesRepository, TestScope> {
        val prefsDir = tempFolder.newFolder("keyword_prefs")
        val dataStoreScope = TestScope(UnconfinedTestDispatcher())
        val dataStore = DataStoreFactory.create(
            storage = OkioStorage(
                fileSystem = FileSystem.SYSTEM,
                serializer = PreferencesSerializer,
                producePath = { File(prefsDir, "campus_eats.preferences_pb").toOkioPath() },
            ),
            scope = dataStoreScope,
        )
        return UserPreferencesRepository(dataStore) to dataStoreScope
    }

    @Test
    fun suppressedAutoCaptureSession_isRecordedAndConsumedOnce() = runTest {
        val (repository, scope) = buildRepository()

        assertThat(repository.consumeAutoCaptureSession("m-1|123|LUNCH|")).isFalse()
        repository.suppressAutoCaptureSession("m-1|123|LUNCH|")
        assertThat(repository.consumeAutoCaptureSession("m-1|123|LUNCH|")).isTrue()
        assertThat(repository.consumeAutoCaptureSession("m-1|123|LUNCH|")).isFalse()

        scope.cancel()
    }

    @Test
    fun keywordLexicon_tracksCustomWordsAndDisabledBuiltInsSeparately() = runTest {
        val (repository, scope) = buildRepository()

        repository.addCustomKeyword(LocalKeywordCategory.OPEN, " 出炉 ")
        repository.addCustomKeyword(LocalKeywordCategory.STOP, "关团")
        repository.addCustomKeyword(LocalKeywordCategory.BLOCK, "广告")
        repository.disableBuiltInKeyword(LocalKeywordCategory.OPEN, "开团")
        repository.disableBuiltInKeyword(LocalKeywordCategory.STOP, "截单")
        repository.disableBuiltInKeyword(LocalKeywordCategory.BLOCK, "[转账]")

        val prefs = repository.observePreferences().first()
        assertThat(prefs.customOpenKeywords).containsExactly("出炉")
        assertThat(prefs.customStopKeywords).containsExactly("关团")
        assertThat(prefs.customIgnoreKeywords).containsExactly("广告")
        assertThat(prefs.disabledBuiltInOpenKeywords).containsExactly("开团")
        assertThat(prefs.disabledBuiltInStopKeywords).containsExactly("截单")
        assertThat(prefs.disabledBuiltInNoiseKeywords).containsExactly("[转账]")

        // 空白词与重复词不落库
        repository.addCustomKeyword(LocalKeywordCategory.OPEN, "   ")
        repository.addCustomKeyword(LocalKeywordCategory.OPEN, "出炉")
        assertThat(repository.observePreferences().first().customOpenKeywords).containsExactly("出炉")

        repository.removeCustomKeyword(LocalKeywordCategory.OPEN, "出炉")
        repository.restoreBuiltInKeyword(LocalKeywordCategory.OPEN, "开团")
        val restoredOne = repository.observePreferences().first()
        assertThat(restoredOne.customOpenKeywords).isEmpty()
        assertThat(restoredOne.disabledBuiltInOpenKeywords).isEmpty()
        assertThat(restoredOne.disabledBuiltInStopKeywords).containsExactly("截单")

        scope.cancel()
    }

    @Test
    fun restoreAllDefaultKeywords_clearsCustomWordsAndRestoresBuiltIns() = runTest {
        val (repository, scope) = buildRepository()

        repository.addCustomKeyword(LocalKeywordCategory.OPEN, "出炉")
        repository.addCustomKeyword(LocalKeywordCategory.STOP, "关团")
        repository.addCustomKeyword(LocalKeywordCategory.BLOCK, "广告")
        repository.disableBuiltInKeyword(LocalKeywordCategory.OPEN, "开团")
        repository.disableBuiltInKeyword(LocalKeywordCategory.STOP, "截单")
        repository.disableBuiltInKeyword(LocalKeywordCategory.BLOCK, "[转账]")

        repository.restoreAllDefaultKeywords()

        val prefs = repository.observePreferences().first()
        assertThat(prefs.customOpenKeywords).isEmpty()
        assertThat(prefs.customStopKeywords).isEmpty()
        assertThat(prefs.customIgnoreKeywords).isEmpty()
        assertThat(prefs.disabledBuiltInOpenKeywords).isEmpty()
        assertThat(prefs.disabledBuiltInStopKeywords).isEmpty()
        assertThat(prefs.disabledBuiltInNoiseKeywords).isEmpty()

        scope.cancel()
    }

    @Test
    fun keywordLexiconBackupPort_roundTripsThroughDataStore() = runTest {
        val (repository, scope) = buildRepository()

        repository.writeKeywords(
            LocalKeywordDto(
                customOpen = listOf("出炉", "补货"),
                customStop = listOf("关团"),
                customBlock = listOf("广告"),
                disabledBuiltInOpen = listOf("开团"),
                disabledBuiltInStop = listOf("截单"),
                disabledBuiltInNoise = listOf("[转账]"),
            )
        )

        val prefs = repository.observePreferences().first()
        assertThat(prefs.customOpenKeywords).containsExactly("出炉", "补货")
        assertThat(prefs.disabledBuiltInNoiseKeywords).containsExactly("[转账]")

        assertThat(repository.readKeywords()).isEqualTo(
            LocalKeywordDto(
                customOpen = listOf("出炉", "补货"),
                customStop = listOf("关团"),
                customBlock = listOf("广告"),
                disabledBuiltInOpen = listOf("开团"),
                disabledBuiltInStop = listOf("截单"),
                disabledBuiltInNoise = listOf("[转账]"),
            )
        )

        scope.cancel()
    }

    @Test
    fun visionProbeCache_persistsEntriesByConfigKey() = runTest {
        val (repository, scope) = buildRepository()

        repository.writeVisionProbeCacheEntry("https://api.a.com/v1|model-a", VisionSupport.SUPPORTED)
        repository.writeVisionProbeCacheEntry("https://api.b.com/v1|model-b", VisionSupport.NOT_SUPPORTED)

        val cached = repository.readVisionProbeCache()
        assertThat(cached["https://api.a.com/v1|model-a"]).isEqualTo(VisionSupport.SUPPORTED)
        assertThat(cached["https://api.b.com/v1|model-b"]).isEqualTo(VisionSupport.NOT_SUPPORTED)

        scope.cancel()
    }

    @Test
    fun visionOverride_persistsManualMarker_andClearFallsBack() = runTest {
        val (repository, scope) = buildRepository()

        repository.writeVisionOverrideEntry("https://api.a.com/v1|model-a", VisionSupport.SUPPORTED)
        assertThat(repository.readVisionOverrides()["https://api.a.com/v1|model-a"]).isEqualTo(VisionSupport.SUPPORTED)

        // 清除标记后该键不落库，结论回落到实测缓存。
        repository.writeVisionOverrideEntry("https://api.a.com/v1|model-a", null)
        assertThat(repository.readVisionOverrides()).isEmpty()

        scope.cancel()
    }
}
