package com.campuseats.ui

import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.datastore.core.DataStoreFactory
import androidx.datastore.core.okio.OkioStorage
import androidx.datastore.preferences.core.PreferencesSerializer
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.campuseats.core.AppContainer
import com.campuseats.parser.GroupBuyKeywords
import com.campuseats.parser.LocalCaptureRules
import com.campuseats.parser.LocalKeywordCategory
import com.campuseats.storage.UserPreferencesRepository
import com.campuseats.storage.db.CampusEatsDatabase
import com.campuseats.testutil.FakeClock
import com.campuseats.testutil.FakeExternalLaunchPort
import com.campuseats.testutil.FakeNotificationGateway
import com.campuseats.testutil.UiResourceLifecycleRule
import com.campuseats.testutil.uiTestRuleChain
import com.campuseats.ui.settings.KeywordLexiconScreen
import com.campuseats.ui.settings.keywordLexiconSummary
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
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
class KeywordLexiconUiTest {

    private val composeRule = createComposeRule()
    private val resourceRule = UiResourceLifecycleRule()
    private val tempFolder = TemporaryFolder()

    @get:Rule
    val ruleChain = uiTestRuleChain(resourceRule, composeRule, tempFolder)

    private lateinit var database: CampusEatsDatabase
    private lateinit var prefsScope: CoroutineScope
    private lateinit var container: AppContainer

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        database = Room.inMemoryDatabaseBuilder(context, CampusEatsDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        prefsScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val prefsDir = tempFolder.newFolder("keyword_ui_prefs")
        val dataStore = DataStoreFactory.create(
            storage = OkioStorage(
                fileSystem = FileSystem.SYSTEM,
                serializer = PreferencesSerializer,
                producePath = { File(prefsDir, "prefs.preferences_pb").toOkioPath() },
            ),
            scope = prefsScope,
        )
        container = AppContainer(
            clock = FakeClock(1_760_000_000_000L),
            database = database,
            preferencesRepository = UserPreferencesRepository(dataStore),
            externalLaunchPort = FakeExternalLaunchPort(),
            notificationGateway = FakeNotificationGateway(),
        )
        resourceRule.database = database
        resourceRule.prefsScope = prefsScope
    }

    private fun render(
        rules: LocalCaptureRules,
        onAdd: (LocalKeywordCategory, String) -> Unit = { _, _ -> },
        onRemoveCustom: (LocalKeywordCategory, String) -> Unit = { _, _ -> },
        onDisableBuiltIn: (LocalKeywordCategory, String) -> Unit = { _, _ -> },
        onRestoreBuiltIn: (LocalKeywordCategory, String) -> Unit = { _, _ -> },
        onRestoreAll: () -> Unit = {},
    ) {
        composeRule.setContent {
            KeywordLexiconScreen(
                rules = rules,
                onBack = {},
                onAddKeyword = onAdd,
                onRemoveCustomKeyword = onRemoveCustom,
                onDisableBuiltInKeyword = onDisableBuiltIn,
                onRestoreBuiltInKeyword = onRestoreBuiltIn,
                onRestoreAllDefaults = onRestoreAll,
            )
        }
    }

    @Test
    fun threeTabs_switchEffectiveWordListPerCategory() {
        val rules = LocalCaptureRules(
            extraOpenKeywords = listOf("出炉"),
            disabledBuiltInStop = listOf("满员"),
        )
        render(rules)

        composeRule.onNodeWithTag("lexicon_summary")
            .assertIsDisplayed()
        composeRule.onNodeWithText(keywordLexiconSummary(rules)).assertIsDisplayed()

        // 开团词页：自定义词以标签形式出现
        composeRule.onNodeWithTag("lexicon_chip_OPEN_${"出炉".hashCode()}")
            .performScrollTo()
            .assertIsDisplayed()

        // 停接词页：被停用的内置词不再出现在生效标签里
        composeRule.onNodeWithTag("lexicon_tab_STOP").performScrollTo().performClick()
        composeRule.onNodeWithTag("lexicon_chip_STOP_${"截单".hashCode()}")
            .performScrollTo()
            .assertIsDisplayed()
        composeRule.onNodeWithTag("lexicon_chip_STOP_${"满员".hashCode()}").assertDoesNotExist()

        // 屏蔽词页：内置噪声词同样作为可停用标签展示
        composeRule.onNodeWithTag("lexicon_tab_BLOCK").performScrollTo().performClick()
        composeRule.onNodeWithTag("lexicon_chip_BLOCK_${"[转账]".hashCode()}")
            .performScrollTo()
            .assertIsDisplayed()
        composeRule.onNodeWithTag("lexicon_chip_OPEN_${"出炉".hashCode()}").assertDoesNotExist()
    }

    @Test
    fun removingCustomWord_disablingBuiltIn_andAddingNewWordDispatchPerCategory() {
        var addedCategory: LocalKeywordCategory? = null
        var addedWord: String? = null
        var removedCustom: Pair<LocalKeywordCategory, String>? = null
        var disabledBuiltIn: Pair<LocalKeywordCategory, String>? = null
        render(
            rules = LocalCaptureRules(extraOpenKeywords = listOf("出炉")),
            onAdd = { category, word ->
                addedCategory = category
                addedWord = word
            },
            onRemoveCustom = { category, word -> removedCustom = category to word },
            onDisableBuiltIn = { category, word -> disabledBuiltIn = category to word },
        )

        // 自定义词点 × 删除
        composeRule.onNodeWithTag("lexicon_chip_OPEN_${"出炉".hashCode()}_remove")
            .performScrollTo()
            .performClick()
        assertThat(removedCustom).isEqualTo(LocalKeywordCategory.OPEN to "出炉")

        // 内置词点 × 停用
        composeRule.onNodeWithTag("lexicon_chip_OPEN_${"开团".hashCode()}_remove")
            .performScrollTo()
            .performClick()
        assertThat(disabledBuiltIn).isEqualTo(LocalKeywordCategory.OPEN to "开团")

        // 输入添加新词，自动去空白
        composeRule.onNodeWithTag("lexicon_input").performScrollTo().performTextInput("  补货 ")
        composeRule.onNodeWithTag("lexicon_add").performClick()
        assertThat(addedCategory).isEqualTo(LocalKeywordCategory.OPEN)
        assertThat(addedWord).isEqualTo("补货")
    }

    @Test
    fun disabledBuiltInsSection_restoresSingleWord() {
        var restored: Pair<LocalKeywordCategory, String>? = null
        render(
            rules = LocalCaptureRules(
                disabledBuiltInOpen = listOf("开团"),
                disabledBuiltInStop = listOf("截单"),
            ),
            onRestoreBuiltIn = { category, word -> restored = category to word },
        )

        composeRule.onNodeWithTag("lexicon_disabled_toggle").performScrollTo().performClick()
        composeRule.onNodeWithText("已停用的内置词（1）").assertIsDisplayed()

        composeRule.onNodeWithTag("lexicon_restore_${"开团".hashCode()}")
            .performScrollTo()
            .performClick()
        assertThat(restored).isEqualTo(LocalKeywordCategory.OPEN to "开团")

        // 切到停接词，各自的停用记录互不串台
        composeRule.onNodeWithTag("lexicon_tab_STOP").performScrollTo().performClick()
        composeRule.onNodeWithTag("lexicon_disabled_toggle").performScrollTo().performClick()
        composeRule.onNodeWithTag("lexicon_restore_${"截单".hashCode()}")
            .performScrollTo()
            .performClick()
        assertThat(restored).isEqualTo(LocalKeywordCategory.STOP to "截单")
    }

    @Test
    fun emptyOpenLexicon_showsGentleHintAndRestoreAll() {
        var restoredAll = 0
        render(
            rules = LocalCaptureRules(disabledBuiltInOpen = GroupBuyKeywords.builtInOpenActions),
            onRestoreAll = { restoredAll++ },
        )

        composeRule.onNodeWithText("当前无生效开团词，普通群将不会触发捕获")
            .performScrollTo()
            .assertIsDisplayed()
        composeRule.onNodeWithTag("lexicon_empty_open_restore").performScrollTo().performClick()
        assertThat(restoredAll).isEqualTo(1)

        composeRule.onNodeWithTag("lexicon_restore_all").performScrollTo().performClick()
        assertThat(restoredAll).isEqualTo(2)

        // 停接词页不显示开团词为空提示
        composeRule.onNodeWithTag("lexicon_tab_STOP").performScrollTo().performClick()
        composeRule.onNodeWithTag("lexicon_empty_open_notice").assertDoesNotExist()
    }

    @Test
    fun appPage_entryCardOpensLexicon_andAddsWordIntoPreferences() {
        composeRule.setContent { CampusEatsApp(container = container) }
        composeRule.onNodeWithTag("tab_PROFILE").performClick()
        composeRule.onNodeWithTag("profile_notify").performScrollTo().performClick()
        composeRule.onNodeWithTag("keyword_lexicon_entry").performScrollTo().performClick()

        composeRule.onNodeWithText("识别词表").assertIsDisplayed()
        composeRule.onNodeWithTag("lexicon_input").performScrollTo().performTextInput("出炉")
        composeRule.onNodeWithTag("lexicon_add").performClick()

        val added = runBlocking {
            repeat(30) {
                val words = container.preferencesRepository.observePreferences().first().customOpenKeywords
                if (words.contains("出炉")) return@runBlocking true
                delay(100)
            }
            false
        }
        assertThat(added).isTrue()
        composeRule.onNodeWithTag("lexicon_chip_OPEN_${"出炉".hashCode()}")
            .performScrollTo()
            .assertIsDisplayed()
    }
}

