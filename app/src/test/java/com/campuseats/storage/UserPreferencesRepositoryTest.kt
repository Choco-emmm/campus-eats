package com.campuseats.storage

import androidx.datastore.core.DataStoreFactory
import androidx.datastore.core.okio.OkioStorage
import androidx.datastore.preferences.core.PreferencesSerializer
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import com.campuseats.core.VisionSupport
import com.campuseats.parser.LocalKeywordCategory
import com.campuseats.storage.CampusPickupWindow
import com.campuseats.storage.RecommendationPoolPolicy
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

    @Test
    fun poolPolicy_providesDefaultsPersistsAllFieldsAndToleratesUnknownWindow() = runTest {
        val (repository, scope) = buildRepository()

        val defaults = repository.observePoolPolicy().first()
        assertThat(defaults.includeDelivery).isTrue()
        assertThat(defaults.includeActiveCampusGroupMeal).isTrue()
        assertThat(defaults.includePermanentCampusGroupMealWithoutActivity).isFalse()
        assertThat(defaults.includePantryStock).isFalse()
        assertThat(defaults.campusPickupWindow).isEqualTo(CampusPickupWindow.TODAY_AND_TOMORROW)
        assertThat(defaults.tomorrowBreakfast).isTrue()
        assertThat(defaults.tomorrowLunch).isTrue()
        assertThat(defaults.tomorrowDinner).isTrue()

        val updated = RecommendationPoolPolicy(
            includeDelivery = false,
            includeActiveCampusGroupMeal = false,
            includePermanentCampusGroupMealWithoutActivity = true,
            includePantryStock = true,
            campusPickupWindow = CampusPickupWindow.TODAY_ONLY,
            tomorrowBreakfast = false,
            tomorrowLunch = false,
            tomorrowDinner = true,
        )
        repository.updatePoolPolicy(updated)

        val persisted = repository.observePoolPolicy().first()
        assertThat(persisted).isEqualTo(updated)

        // 旧库 / 非法窗口编码回落默认档，不抛错。
        assertThat(CampusPickupWindow.fromCode(null)).isEqualTo(CampusPickupWindow.TODAY_AND_TOMORROW)
        assertThat(CampusPickupWindow.fromCode("NO_SUCH_WINDOW"))
            .isEqualTo(CampusPickupWindow.TODAY_AND_TOMORROW)

        scope.cancel()
    }

    @Test
    fun mealPlanningPreferences_defaultSafelyAndPersistWithoutChangingPoolPolicy() = runTest {
        val (repository, scope) = buildRepository()
        val defaults = repository.observePreferences().first()
        assertThat(defaults.mealPlanning.usualMealSlots)
            .containsExactly(MealSlot.BREAKFAST, MealSlot.LUNCH, MealSlot.DINNER)
        assertThat(defaults.mealPlanning.onboardingCompleted).isFalse()

        val updated = MealPlanningPreferences(
            enabledScenes = setOf(MealPlanningScene.GROUP_BUYS),
            homeSections = setOf(MealHomeSection.GROUP_OVERVIEW),
            usualMealSlots = setOf(MealSlot.LUNCH, MealSlot.DINNER),
            decisionTimes = mapOf(MealSlot.LUNCH to "08:30", MealSlot.DINNER to "17:00"),
            preferredSources = setOf(MealPlanningSource.CAMPUS_GROUP_MEAL, MealPlanningSource.PANTRY),
            onboardingCompleted = false,
        )
        repository.updateMealPlanningPreferences(updated)

        val persisted = repository.observePreferences().first()
        assertThat(persisted.mealPlanning).isEqualTo(updated)
        assertThat(persisted.poolPolicy).isEqualTo(defaults.poolPolicy)

        val emptyChoices = updated.copy(enabledScenes = emptySet(), homeSections = emptySet())
        repository.updateMealPlanningPreferences(emptyChoices)
        assertThat(repository.observePreferences().first().mealPlanning).isEqualTo(emptyChoices)
        scope.cancel()
    }

    @Test
    fun existingPreferencesSilentlySkipMealPlanningOnboarding() = runTest {
        val prefsDir = tempFolder.newFolder("legacy_meal_prefs")
        val dataStoreScope = TestScope(UnconfinedTestDispatcher(testScheduler))
        val dataStore = DataStoreFactory.create(
            storage = OkioStorage(
                fileSystem = FileSystem.SYSTEM,
                serializer = PreferencesSerializer,
                producePath = { File(prefsDir, "campus_eats.preferences_pb").toOkioPath() },
            ),
            scope = dataStoreScope,
        )
        dataStore.edit { it[booleanPreferencesKey("calendar_sync_enabled")] = true }
        val repository = UserPreferencesRepository(dataStore)

        assertThat(repository.observePreferences().first().mealPlanning.onboardingCompleted).isTrue()
        dataStoreScope.cancel()
    }

    @Test
    fun mealPlanningPreferences_rejectInvalidDecisionTime() = runTest {
        val (repository, scope) = buildRepository()
        val invalid = MealPlanningPreferences(decisionTimes = mapOf(MealSlot.LUNCH to "8:30"))
        assertThat(runCatching { repository.updateMealPlanningPreferences(invalid) }.isFailure).isTrue()
        scope.cancel()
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
    fun globalKeywords_tracksAddRemoveAndDedup() = runTest {
        val (repository, scope) = buildRepository()

        repository.addGlobalKeyword(LocalKeywordCategory.OPEN, " 出炉 ")
        repository.addGlobalKeyword(LocalKeywordCategory.STOP, "关团")
        repository.addGlobalKeyword(LocalKeywordCategory.BLOCK, "广告")

        val prefs = repository.observePreferences().first()
        assertThat(prefs.globalKeywords.open).containsExactly(
            *com.campuseats.parser.GroupBuyKeywords.builtInOpenActions.toTypedArray(), "出炉"
        )
        assertThat(prefs.globalKeywords.stop).containsExactly(
            *com.campuseats.parser.GroupBuyKeywords.builtInStopActions.toTypedArray(), "关团"
        )
        assertThat(prefs.globalKeywords.block).containsExactly(
            *com.campuseats.parser.GroupBuyKeywords.builtInNoiseActions.toTypedArray(), "广告"
        )

        // 空白词与重复词不落库
        repository.addGlobalKeyword(LocalKeywordCategory.OPEN, "   ")
        repository.addGlobalKeyword(LocalKeywordCategory.OPEN, "出炉")
        assertThat(repository.observePreferences().first().globalKeywords.open).containsExactly(
            *com.campuseats.parser.GroupBuyKeywords.builtInOpenActions.toTypedArray(), "出炉"
        )

        repository.removeGlobalKeyword(LocalKeywordCategory.OPEN, "出炉")
        val restoredOne = repository.observePreferences().first()
        assertThat(restoredOne.globalKeywords.open).isEqualTo(
            com.campuseats.parser.GroupBuyKeywords.builtInOpenActions
        )
        assertThat(restoredOne.globalKeywords.stop).containsExactly(
            *com.campuseats.parser.GroupBuyKeywords.builtInStopActions.toTypedArray(), "关团"
        )

        scope.cancel()
    }

    @Test
    fun restoreDefaultGlobalKeywords_resetsToSeed() = runTest {
        val (repository, scope) = buildRepository()

        repository.addGlobalKeyword(LocalKeywordCategory.OPEN, "出炉")
        repository.addGlobalKeyword(LocalKeywordCategory.STOP, "关团")
        repository.addGlobalKeyword(LocalKeywordCategory.BLOCK, "广告")
        repository.removeGlobalKeyword(LocalKeywordCategory.OPEN, "开团")

        repository.restoreDefaultGlobalKeywords()

        val prefs = repository.observePreferences().first()
        assertThat(prefs.globalKeywords.open).isEqualTo(com.campuseats.parser.GroupBuyKeywords.builtInOpenActions)
        assertThat(prefs.globalKeywords.stop).isEqualTo(com.campuseats.parser.GroupBuyKeywords.builtInStopActions)
        assertThat(prefs.globalKeywords.block).isEqualTo(com.campuseats.parser.GroupBuyKeywords.builtInNoiseActions)

        scope.cancel()
    }

    @Test
    fun keywordLexiconBackupPort_roundTripsThroughDataStore() = runTest {
        val (repository, scope) = buildRepository()

        repository.writeKeywords(
            LocalKeywordDto(
                open = listOf("出炉", "补货"),
                stop = listOf("关团"),
                block = listOf("广告"),
            )
        )

        val prefs = repository.observePreferences().first()
        assertThat(prefs.globalKeywords.open).containsExactly("出炉", "补货")
        assertThat(prefs.globalKeywords.block).containsExactly("广告")

        assertThat(repository.readKeywords()).isEqualTo(
            LocalKeywordDto(
                open = listOf("出炉", "补货"),
                stop = listOf("关团"),
                block = listOf("广告"),
            )
        )

        scope.cancel()
    }

    @Test
    fun newDefaultKeywordHint_showsOnceAndNeverWritesSeedWords() = runTest {
        val (repository, scope) = buildRepository()

        // 全新安装未记录指纹：需要提示一次。
        assertThat(repository.shouldShowNewDefaultKeywordHint()).isTrue()

        repository.markNewDefaultKeywordHintShown()
        assertThat(repository.shouldShowNewDefaultKeywordHint()).isFalse()

        // 提示标记不回写任何种子词；全局词表保持种子初始值。
        val prefs = repository.observePreferences().first()
        assertThat(prefs.globalKeywords.open).isEqualTo(com.campuseats.parser.GroupBuyKeywords.builtInOpenActions)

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
