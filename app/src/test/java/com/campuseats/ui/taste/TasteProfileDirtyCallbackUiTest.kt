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
import com.campuseats.storage.UserPreferencesRepository
import com.campuseats.storage.db.CampusEatsDatabase
import com.campuseats.testutil.FakeClock
import com.campuseats.testutil.FakeExternalLaunchPort
import com.campuseats.testutil.UiResourceLifecycleRule
import com.campuseats.testutil.setThemedContent
import com.campuseats.testutil.uiTestRuleChain
import com.google.common.truth.Truth.assertThat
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
class TasteProfileDirtyCallbackUiTest {

    private val composeRule = androidx.compose.ui.test.junit4.createComposeRule()
    private val resourceRule = UiResourceLifecycleRule()
    private val tempFolder = TemporaryFolder()

    @get:Rule
    val ruleChain = uiTestRuleChain(resourceRule, composeRule, tempFolder)

    private lateinit var database: CampusEatsDatabase
    private lateinit var clock: FakeClock
    private lateinit var container: AppContainer
    private lateinit var prefsScope: CoroutineScope
    private var dirty = 0

    private val now = 1_760_000_000_000L

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        database = Room.inMemoryDatabaseBuilder(context, CampusEatsDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        clock = FakeClock(now)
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
        )
        resourceRule.database = database
        resourceRule.prefsScope = prefsScope
    }

    private suspend fun seed() {
        val merchant = container.merchantRepository.createQuickMerchant("家常小馆", SupplyMode.DELIVERY)
        repeat(10) { i ->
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
        container.tasteProfileRepository.replaceAiInferred(
            AiInferredProfile(
                inferredLikes = listOf(AiInferredTag("清汤", 3, now)),
                softDislikes = listOf(AiInferredTag("油腻", 2, now)),
            ),
        )
        container.tasteProfileRepository.replaceAiInferred(
            AiInferredProfile(
                inferredLikes = listOf(AiInferredTag("清汤", 3, now)),
                softDislikes = listOf(AiInferredTag("油腻", 2, now)),
                summary = "现行画像",
            ),
        )
    }

    private suspend fun await(cond: (com.campuseats.storage.TasteProfile) -> Boolean) {
        repeat(30) {
            if (cond(container.tasteProfileRepository.profile())) return
            delay(50)
        }
        error("口味画像条件未满足")
    }

    /**
     * 仓储状态落盘与 [TasteProfileScreen.onDirty] 回调不在同一帧内完成：
     * CI 负载高时回调会晚于仓储状态到达，直接断言计数会偶发失败。
     * 这里先把 Compose 主时钟推进到回调真正执行，再断言，避免依赖固定延时。
     */
    private fun awaitDirtyAtLeast(expected: Int) {
        composeRule.waitUntil(timeoutMillis = 5_000L) { dirty >= expected }
        assertThat(dirty).isAtLeast(expected)
    }

    @Test
    fun aiZoneMutationsMarkCacheDirty() = runBlocking {
        seed()
        composeRule.setThemedContent {
            TasteProfileScreen(
                repository = container.tasteProfileRepository,
                service = container.tasteProfileService,
                onBack = {},
                onDirty = { dirty++ },
            )
        }

        // 忽略 AI 标签 → 标脏。
        composeRule.onNodeWithContentDescription("忽略 油腻").performScrollTo().performClick()
        await { "油腻" in it.suppressedTags }
        awaitDirtyAtLeast(1)

        // 升格 AI 标签 → 标脏。
        composeRule.onNodeWithContentDescription("锁定 清汤").performScrollTo().performClick()
        await { "清汤" in it.userLocked.lockedLikes }
        awaitDirtyAtLeast(2)

        // 恢复已忽略标签 → 标脏。
        composeRule.onNodeWithTag("taste_ai_suppressed_toggle").performScrollTo().performClick()
        composeRule.onNodeWithText("恢复").performScrollTo().performClick()
        await { it.suppressedTags.isEmpty() }
        awaitDirtyAtLeast(3)

        // 撤销本次更新 → 标脏。
        composeRule.onNodeWithTag("taste_ai_undo").performScrollTo().performClick()
        await { it.previousAiSnapshot == null }
        awaitDirtyAtLeast(4)

        // 重置 AI 提炼区 → 标脏。
        composeRule.onNodeWithTag("taste_ai_reset").performScrollTo().performClick()
        composeRule.onNodeWithTag("taste_ai_reset_confirm_button").performClick()
        await { it.aiInferred.inferredLikes.isEmpty() && it.aiInferred.summary.isEmpty() }
        awaitDirtyAtLeast(5)
    }
}
