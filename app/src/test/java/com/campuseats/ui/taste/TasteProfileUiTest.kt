package com.campuseats.ui.taste

import android.content.Context
import androidx.datastore.core.DataStoreFactory
import androidx.datastore.core.okio.OkioStorage
import androidx.datastore.preferences.core.PreferencesSerializer
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.campuseats.core.AppContainer
import com.campuseats.storage.ExplorationLevel
import com.campuseats.storage.TasteProfile
import com.campuseats.storage.UserPreferencesRepository
import com.campuseats.storage.db.CampusEatsDatabase
import com.campuseats.testutil.FakeClock
import com.campuseats.testutil.FakeExternalLaunchPort
import com.campuseats.testutil.UiResourceLifecycleRule
import com.campuseats.testutil.uiTestRuleChain
import com.campuseats.ui.CampusEatsApp
import com.google.common.truth.Truth.assertThat
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import okio.FileSystem
import okio.Path.Companion.toOkioPath
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class TasteProfileUiTest {

    private val composeRule = androidx.compose.ui.test.junit4.createComposeRule()
    private val resourceRule = UiResourceLifecycleRule()
    private val tempFolder = TemporaryFolder()

    @get:Rule
    val ruleChain = uiTestRuleChain(resourceRule, composeRule, tempFolder)

    private lateinit var database: CampusEatsDatabase
    private lateinit var clock: FakeClock
    private lateinit var container: AppContainer
    private lateinit var prefsScope: CoroutineScope

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        database = Room.inMemoryDatabaseBuilder(context, CampusEatsDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        clock = FakeClock(1_760_000_000_000L)
        prefsScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val prefsDir = tempFolder.newFolder("taste_prefs")
        val dataStore = DataStoreFactory.create(
            storage = OkioStorage(
                fileSystem = FileSystem.SYSTEM,
                serializer = PreferencesSerializer,
                producePath = { File(prefsDir, "prefs.preferences_pb").toOkioPath() },
            ),
            scope = prefsScope,
        )
        container = AppContainer(
            clock = clock,
            database = database,
            preferencesRepository = UserPreferencesRepository(dataStore),
            externalLaunchPort = FakeExternalLaunchPort(),
        )
        resourceRule.database = database
        resourceRule.prefsScope = prefsScope
    }

    private suspend fun awaitProfile(cond: (TasteProfile) -> Boolean): TasteProfile {
        repeat(30) {
            val profile = container.tasteProfileRepository.profile()
            if (cond(profile)) return profile
            delay(50)
        }
        error("口味画像条件未满足")
    }

    @Test
    fun entryCard_emptyState_navigatesToProfileAndPersistsManualPreferences() = runBlocking {
        composeRule.setContent { CampusEatsApp(container = container) }

        composeRule.onNodeWithTag("tab_PROFILE").performClick()
        composeRule.onNodeWithTag("taste_profile_entry").assertIsDisplayed()
        composeRule.onNodeWithText(
            "还没维护长期饮食偏好，点这里记录忌口、偏好与阶段性状态。",
        ).assertIsDisplayed()

        composeRule.onNodeWithTag("taste_profile_entry").performClick()
        composeRule.onNodeWithTag("taste_profile_screen").assertIsDisplayed()
        composeRule.onNodeWithTag("taste_ai_coldstart").performScrollTo().assertIsDisplayed()

        composeRule.onNodeWithTag("taste_tabloo_input").performScrollTo().performTextInput("香菜")
        composeRule.onNodeWithTag("taste_tabloo_add").performScrollTo().performClick()

        composeRule.onNodeWithTag("taste_expiry_3").performScrollTo().performClick()
        composeRule.onNodeWithTag("taste_preset_最近减脂").performScrollTo().performClick()

        composeRule.onNodeWithTag("taste_exploration_ADVENTUROUS").performScrollTo().performClick()
        composeRule.onNodeWithTag("taste_note_input").performScrollTo().performTextInput("不要太咸")

        val profile = awaitProfile {
            "香菜" in it.userLocked.hardTaboos &&
                it.userLocked.temporaryStatuses.any { s -> s.label == "最近减脂" } &&
                it.userLocked.explorationLevel == ExplorationLevel.ADVENTUROUS &&
                it.userLocked.note == "不要太咸"
        }
        assertThat(profile.userLocked.hardTaboos).contains("香菜")
        assertThat(profile.userLocked.temporaryStatuses.map { it.label }).contains("最近减脂")
        assertThat(profile.userLocked.explorationLevel).isEqualTo(ExplorationLevel.ADVENTUROUS)
        assertThat(profile.userLocked.note).isEqualTo("不要太咸")

        composeRule.onNodeWithTag("taste_clear_user").performScrollTo().performClick()
        composeRule.onNodeWithTag("taste_clear_confirm_button").performClick()

        val afterClear = awaitProfile {
            it.userLocked.hardTaboos.isEmpty() &&
                it.userLocked.temporaryStatuses.isEmpty() &&
                it.userLocked.note.isEmpty()
        }
        assertThat(afterClear.userLocked.hardTaboos).isEmpty()
        assertThat(afterClear.userLocked.temporaryStatuses).isEmpty()
        assertThat(afterClear.userLocked.note).isEmpty()
    }
}
