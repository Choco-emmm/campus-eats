package com.campuseats.ui.taste

import android.content.Context
import androidx.datastore.core.DataStoreFactory
import androidx.datastore.core.okio.OkioStorage
import androidx.datastore.preferences.core.PreferencesSerializer
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.campuseats.core.AppContainer
import com.campuseats.storage.AiInferredProfile
import com.campuseats.storage.AiInferredTag
import com.campuseats.storage.MealRecordDraft
import com.campuseats.storage.MealSentiment
import com.campuseats.storage.MealSlot
import com.campuseats.storage.SupplyMode
import com.campuseats.storage.TasteProfile
import com.campuseats.storage.UserLockedProfile
import com.campuseats.storage.UserPreferencesRepository
import com.campuseats.storage.db.CampusEatsDatabase
import com.campuseats.testutil.FakeClock
import com.campuseats.testutil.FakeExternalLaunchPort
import com.campuseats.testutil.FakeL2ParserClient
import com.campuseats.testutil.FakeSecretStore
import com.campuseats.testutil.UiResourceLifecycleRule
import com.campuseats.testutil.uiTestRuleChain
import com.campuseats.testutil.waitForTag
import com.campuseats.ui.CampusEatsApp
import com.google.common.truth.Truth.assertThat
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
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
class TasteProfileAiZoneUiTest {

    private val composeRule = androidx.compose.ui.test.junit4.createComposeRule()
    private val resourceRule = UiResourceLifecycleRule()
    private val tempFolder = TemporaryFolder()

    @get:Rule
    val ruleChain = uiTestRuleChain(resourceRule, composeRule, tempFolder)

    private lateinit var database: CampusEatsDatabase
    private lateinit var clock: FakeClock
    private lateinit var secretStore: FakeSecretStore
    private lateinit var l2Client: FakeL2ParserClient
    private lateinit var prefsScope: CoroutineScope
    private lateinit var container: AppContainer

    private val now = 1_760_000_000_000L

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        database = Room.inMemoryDatabaseBuilder(context, CampusEatsDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        clock = FakeClock(now)
        secretStore = FakeSecretStore()
        l2Client = FakeL2ParserClient()
        prefsScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val prefsDir = tempFolder.newFolder("taste_prefs")
        val dataStore = DataStoreFactory.create(
            storage = OkioStorage(
                fileSystem = FileSystem.SYSTEM,
                serializer = PreferencesSerializer,
                producePath = { File(prefsDir, "prefs.pb").toOkioPath() },
            ),
            scope = prefsScope,
        )
        container = AppContainer(
            clock = clock,
            database = database,
            preferencesRepository = UserPreferencesRepository(dataStore),
            externalLaunchPort = FakeExternalLaunchPort(),
            secretStoreOverride = secretStore,
            l2ClientOverride = l2Client,
        )
        resourceRule.database = database
        resourceRule.prefsScope = prefsScope
    }

    private suspend fun seedRecords(count: Int) {
        val merchant = container.merchantRepository.createQuickMerchant("家常小馆", SupplyMode.DELIVERY)
        repeat(count) { i ->
            container.mealRecordRepository.upsert(
                MealRecordDraft(
                    merchantId = merchant.merchant.id,
                    mealSlot = MealSlot.LUNCH,
                    itemNames = listOf("米饭"),
                    paidPriceCents = 1500L,
                    sentiment = MealSentiment.GOOD,
                    eatenAtEpochMillis = now - i * 60_000L,
                ),
            )
        }
    }

    private suspend fun awaitProfile(cond: (TasteProfile) -> Boolean) {
        repeat(30) {
            val profile = container.tasteProfileRepository.profile()
            if (cond(profile)) return
            delay(50)
        }
        error("饮食偏好条件未满足")
    }

    private fun openProfileScreen() {
        composeRule.onNodeWithTag("tab_PROFILE").performClick()
        composeRule.waitForTag("taste_profile_entry").performClick()
        composeRule.waitForTag("taste_profile_screen").assertIsDisplayed()
    }

    @Test
    fun aiZoneLabelsUseNewTerminology() {
        runBlocking {
            seedRecords(10)
            composeRule.setContent { CampusEatsApp(container = container) }
            openProfileScreen()

            composeRule.onNodeWithText("AI 推测 · 随时可改").performScrollTo().assertIsDisplayed()
            composeRule.onNodeWithText("重置 AI 推测").performScrollTo().assertIsDisplayed()
        }
    }

    @Test
    fun coldStart_showsProgressCard() {
        runBlocking {
            composeRule.setContent { CampusEatsApp(container = container) }
            openProfileScreen()
            composeRule.onNodeWithTag("taste_ai_coldstart").performScrollTo().assertIsDisplayed()
        }
    }

    @Test
    fun dismissMovesTagToSuppressedAndRestoreBringsItBack() {
        runBlocking {
            seedRecords(10)
            container.tasteProfileRepository.replaceAiInferred(
                AiInferredProfile(softDislikes = listOf(AiInferredTag("油腻", 2, now))),
            )
            composeRule.setContent { CampusEatsApp(container = container) }
            openProfileScreen()

            composeRule.onNodeWithContentDescription("忽略 油腻").performScrollTo().performClick()
            awaitProfile { "油腻" in it.suppressedTags }

            composeRule.onNodeWithTag("taste_ai_suppressed_toggle").performScrollTo().performClick()
            composeRule.onNodeWithText("恢复").performScrollTo().performClick()
            awaitProfile { it.suppressedTags.isEmpty() }
        }
    }

    @Test
    fun promoteMovesAiTagIntoLockedLikes() {
        runBlocking {
            seedRecords(10)
            container.tasteProfileRepository.replaceAiInferred(
                AiInferredProfile(inferredLikes = listOf(AiInferredTag("清汤", 2, now))),
            )
            composeRule.setContent { CampusEatsApp(container = container) }
            openProfileScreen()

            composeRule.onNodeWithContentDescription("锁定 清汤").performScrollTo().performClick()
            awaitProfile { "清汤" in it.userLocked.lockedLikes }

            val profile = container.tasteProfileRepository.profile()
            assertThat(profile.aiInferred.inferredLikes).isEmpty()
        }
    }

    @Test
    fun resetAiZoneClearsAiContentButKeepsUserLocked() {
        runBlocking {
            seedRecords(10)
            container.tasteProfileRepository.updateUserLocked(
                UserLockedProfile(hardTaboos = listOf("香菜")),
            )
            container.tasteProfileRepository.replaceAiInferred(
                AiInferredProfile(summary = "旧画像", inferredLikes = listOf(AiInferredTag("清淡", 2, now))),
            )
            composeRule.setContent { CampusEatsApp(container = container) }
            openProfileScreen()

            composeRule.onNodeWithTag("taste_ai_reset").performScrollTo().performClick()
            composeRule.onNodeWithTag("taste_ai_reset_confirm_button").performClick()
            awaitProfile { it.aiInferred.inferredLikes.isEmpty() && it.aiInferred.summary.isEmpty() }

            val profile = container.tasteProfileRepository.profile()
            assertThat(profile.userLocked.hardTaboos).containsExactly("香菜")
        }
    }

    @Test
    fun refreshSuccess_rendersCandidateAndUndoBar() {
        runBlocking {
            seedRecords(10)
            container.preferencesRepository.updateL2Config(
                baseUrl = "https://api.example.com/v1",
                modelName = "demo-model",
            )
            secretStore.write("sk-test-key")
            l2Client.response = Result.success(
                """{"inferredLikes":[{"tag":"清淡","evidenceCount":2}],"summary":"偏好清淡"}""",
            )
            composeRule.setContent { CampusEatsApp(container = container) }
            openProfileScreen()

            composeRule.onNodeWithTag("taste_ai_refresh").performScrollTo().performClick()
            awaitProfile { it.aiInferred.inferredLikes.any { tag -> tag.tag == "清淡" } }

            composeRule.onNodeWithText("清淡").performScrollTo().assertIsDisplayed()
            composeRule.onNodeWithTag("taste_ai_change_bar").performScrollTo().assertIsDisplayed()

            composeRule.onNodeWithTag("taste_ai_undo").performScrollTo().performClick()
            awaitProfile { it.previousAiSnapshot == null }
        }
    }
}
