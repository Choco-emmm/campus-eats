package com.campuseats.ui.taste

import android.content.Context
import androidx.datastore.core.DataStoreFactory
import androidx.datastore.core.okio.OkioStorage
import androidx.datastore.preferences.core.PreferencesSerializer
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.campuseats.core.AppContainer
import com.campuseats.core.DAY_MILLIS
import com.campuseats.storage.ExplorationLevel
import com.campuseats.storage.TasteBudget
import com.campuseats.storage.TasteProfile
import com.campuseats.storage.TemporaryStatus
import com.campuseats.storage.UserLockedProfile
import com.campuseats.storage.UserPreferencesRepository
import com.campuseats.storage.db.CampusEatsDatabase
import com.campuseats.testutil.FakeClock
import com.campuseats.testutil.FakeExternalLaunchPort
import com.campuseats.testutil.UiResourceLifecycleRule
import com.campuseats.testutil.uiTestRuleChain
import com.campuseats.testutil.waitForTag
import com.campuseats.testutil.waitForText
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
        error("饮食偏好条件未满足")
    }

    private suspend fun seedLockedProfile() {
        container.tasteProfileRepository.updateUserLocked(
            UserLockedProfile(
                hardTaboos = listOf("香菜"),
                lockedLikes = listOf("清淡"),
                temporaryStatuses = listOf(
                    TemporaryStatus(
                        id = "t-seed",
                        label = "最近减脂",
                        expiresAtEpochMillis = clock.nowEpochMillis() + 7 * DAY_MILLIS,
                    ),
                ),
                budget = TasteBudget(globalMaxCents = 1500L),
                note = "不要太咸",
            ),
        )
    }

    @Test
    fun entryCard_emptyState_navigatesToProfileAndPersistsManualPreferences() = runBlocking {
        composeRule.setContent { CampusEatsApp(container = container) }

        composeRule.onNodeWithTag("tab_PROFILE").performClick()
        composeRule.waitForTag("taste_profile_entry")
        composeRule.onNodeWithTag("taste_profile_entry").assertIsDisplayed()
        composeRule.waitForText(
            "还没维护长期饮食偏好，点这里记录忌口、偏好与阶段性状态。",
        )
        composeRule.onNodeWithText(
            "还没维护长期饮食偏好，点这里记录忌口、偏好与阶段性状态。",
        ).assertIsDisplayed()

        composeRule.onNodeWithTag("taste_profile_entry").performClick()
        composeRule.waitForTag("taste_profile_screen")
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

    @Test
    fun terminologyRendersNewLabels() {
        runBlocking {
            composeRule.setContent { CampusEatsApp(container = container) }

            composeRule.onNodeWithTag("tab_PROFILE").performClick()
            composeRule.onNodeWithText("我的饮食偏好").performScrollTo().assertIsDisplayed()
            composeRule.onNodeWithTag("taste_profile_entry").performClick()
            composeRule.onNodeWithTag("taste_profile_screen").assertIsDisplayed()

            composeRule.onNodeWithText("饮食偏好").assertIsDisplayed()
            composeRule.onNodeWithText("我的固定偏好").performScrollTo().assertIsDisplayed()
            composeRule
                .onNodeWithText("默认单餐参考预算（元，可留空）")
                .performScrollTo()
                .assertIsDisplayed()
        }
    }

    @Test
    fun clearUserArea_cancelDialog_keepsOriginalData() {
        runBlocking {
            seedLockedProfile()
            composeRule.setContent { CampusEatsApp(container = container) }

            composeRule.onNodeWithTag("tab_PROFILE").performClick()
            composeRule.onNodeWithTag("taste_profile_entry").performClick()
            composeRule.onNodeWithTag("taste_profile_screen").assertIsDisplayed()

            composeRule.onNodeWithTag("taste_clear_user").performScrollTo().performClick()
            composeRule.onNodeWithText("清空我的固定偏好？").assertIsDisplayed()
            composeRule.onNodeWithText("取消").performClick()

            val profile = container.tasteProfileRepository.profile()
            assertThat(profile.userLocked.hardTaboos).containsExactly("香菜")
            assertThat(profile.userLocked.lockedLikes).containsExactly("清淡")
            assertThat(profile.userLocked.note).isEqualTo("不要太咸")
            assertThat(profile.userLocked.budget.globalMaxCents).isEqualTo(1500L)
        }
    }

    @Test
    fun clearUserArea_confirmThenUndo_restoresOriginalData() {
        runBlocking {
            seedLockedProfile()
            composeRule.setContent { CampusEatsApp(container = container) }

            composeRule.onNodeWithTag("tab_PROFILE").performClick()
            composeRule.onNodeWithTag("taste_profile_entry").performClick()
            composeRule.onNodeWithTag("taste_profile_screen").assertIsDisplayed()

            composeRule.onNodeWithTag("taste_clear_user").performScrollTo().performClick()
            composeRule.onNodeWithTag("taste_clear_confirm_button").performClick()

            val afterClear = awaitProfile {
                it.userLocked.hardTaboos.isEmpty() &&
                    it.userLocked.lockedLikes.isEmpty() &&
                    it.userLocked.note.isEmpty() &&
                    it.userLocked.budget.globalMaxCents == null &&
                    it.userLocked.temporaryStatuses.isEmpty()
            }
            assertThat(afterClear.userLocked.hardTaboos).isEmpty()

            composeRule.onNodeWithTag("taste_clear_undo_bar").performScrollTo().assertIsDisplayed()
            composeRule.onNodeWithTag("taste_clear_undo").performScrollTo().performClick()

            val restored = awaitProfile {
                it.userLocked.hardTaboos.contains("香菜") &&
                    it.userLocked.lockedLikes.contains("清淡") &&
                    it.userLocked.note == "不要太咸" &&
                    it.userLocked.budget.globalMaxCents == 1500L &&
                    it.userLocked.temporaryStatuses.any { s -> s.label == "最近减脂" }
            }
            assertThat(restored.userLocked.hardTaboos).containsExactly("香菜")
            assertThat(restored.userLocked.lockedLikes).containsExactly("清淡")
            assertThat(restored.userLocked.note).isEqualTo("不要太咸")
            assertThat(restored.userLocked.budget.globalMaxCents).isEqualTo(1500L)
            assertThat(restored.userLocked.temporaryStatuses.map { it.label }).containsExactly("最近减脂")
        }
    }
}
