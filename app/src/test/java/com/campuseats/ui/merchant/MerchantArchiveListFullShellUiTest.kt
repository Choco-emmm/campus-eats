package com.campuseats.ui.merchant

import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.campuseats.core.AppContainer
import com.campuseats.storage.MerchantDraft
import com.campuseats.storage.MerchantStance
import com.campuseats.storage.SupplyMode
import com.campuseats.storage.UserPreferencesRepository
import com.campuseats.storage.db.CampusEatsDatabase
import com.campuseats.testutil.FakeClock
import com.campuseats.testutil.FakeExternalLaunchPort
import com.campuseats.testutil.TestFixtures
import com.campuseats.testutil.UiResourceLifecycleRule
import com.campuseats.testutil.uiTestRuleChain
import com.campuseats.ui.CampusEatsApp
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.runBlocking
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * 整壳回归：在真实 Room + `CampusEatsApp(container)` 里走「详情归档 → 返回列表 →
 * 只切「含已归档」Chip（不输入搜索词）→ 归档商家带「已归档」徽标与「恢复」按钮出现」。
 *
 * 不直接挂 `MerchantListScreen`、不在测试里伪造过滤，以覆盖 `MerchantManagementTab`
 * 的 filter 状态、仓库 Flow 重订阅与详情归档写库后的整条链路。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w411dp-h1900dp")
class MerchantArchiveListFullShellUiTest {

    private val composeRule = createComposeRule()
    private val resourceRule = UiResourceLifecycleRule()
    private val tempFolder = TemporaryFolder()

    @get:Rule
    val ruleChain = uiTestRuleChain(resourceRule, composeRule, tempFolder)

    private lateinit var database: CampusEatsDatabase
    private lateinit var clock: FakeClock
    private lateinit var prefsScope: CoroutineScope
    private lateinit var container: AppContainer
    private lateinit var targetId: String
    private val targetName = "Arch Me"

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        database = Room.inMemoryDatabaseBuilder(context, CampusEatsDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        clock = FakeClock(1_760_000_000_000L)
        prefsScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val dataStore = TestFixtures.newTestDataStore(tempFolder.newFolder("archive_shell_prefs"), prefsScope)
        container = AppContainer(
            clock = clock,
            database = database,
            preferencesRepository = UserPreferencesRepository(dataStore),
            externalLaunchPort = FakeExternalLaunchPort(),
        )
        resourceRule.database = database
        resourceRule.prefsScope = prefsScope

        runBlocking {
            repeat(21) { index ->
                container.merchantRepository.createMerchant(
                    MerchantDraft(
                        name = "Active $index",
                        supplyMode = SupplyMode.DELIVERY,
                        stance = MerchantStance.TO_EXPLORE,
                        channels = emptyList(),
                    ),
                )
            }
            clock.advanceByMillis(60_000)
            val target = container.merchantRepository.createMerchant(
                MerchantDraft(
                    name = targetName,
                    supplyMode = SupplyMode.ONLINE_BAKERY,
                    stance = MerchantStance.TO_EXPLORE,
                    channels = emptyList(),
                ),
            )
            targetId = target.merchant.id
        }
    }

    @Test
    fun archivingFromDetail_thenIncludeArchivedChip_revealsBadgedCardWithRestore() {
        composeRule.setContent { CampusEatsApp(container = container) }

        composeRule.onNodeWithTag("tab_MERCHANTS").performClick()
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithText("Active 0").fetchSemanticsNodes().isNotEmpty()
        }

        // 从列表进入详情，归档并二次确认，再返回列表。
        composeRule.onNodeWithTag("merchant_card_$targetId").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("detail_archive_button").performClick()
        composeRule.onNodeWithTag("merchant_archive_confirm_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithContentDescription("返回").performClick()
        composeRule.waitForIdle()

        // 默认列表：归档商家被隐藏，也没有恢复入口。
        assertThat(
            composeRule.onAllNodesWithTag("merchant_card_$targetId").fetchSemanticsNodes()
        ).isEmpty()
        assertThat(
            composeRule.onAllNodesWithTag("merchant_restore_$targetId").fetchSemanticsNodes()
        ).isEmpty()

        // 只切「含已归档」Chip，不输入任何搜索词。
        composeRule.onNodeWithTag("merchant_filter_include_archived")
            .performScrollTo()
            .performClick()
        composeRule.waitForIdle()

        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithTag("merchant_card_$targetId").fetchSemanticsNodes().isNotEmpty()
        }
        // 不允许再用 performScrollTo() 兜底：只切 Chip 之后，被筛选进来的归档商家必须已经在视口内。
        // LazyColumn 会以「当前首个可见项」为锚点保持滚动位置，若筛选变化不回顶，归档项会插到
        // 视口上方，用户看到的就是「点了 Chip 但列表没变」（#178）。
        composeRule.onNodeWithTag("merchant_card_$targetId").assertIsDisplayed()
        composeRule.onAllNodesWithText("已归档").onFirst().assertExists()
        composeRule.onNodeWithTag("merchant_restore_$targetId").assertExists()
    }

    @Test
    fun includeArchivedChip_withQuery_keepsArchivedMerchantVisible() {
        composeRule.setContent { CampusEatsApp(container = container) }

        composeRule.onNodeWithTag("tab_MERCHANTS").performClick()
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithText("Active 0").fetchSemanticsNodes().isNotEmpty()
        }

        // 先在详情里归档目标商家并返回。
        composeRule.onNodeWithTag("merchant_card_$targetId").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("detail_archive_button").performClick()
        composeRule.onNodeWithTag("merchant_archive_confirm_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithContentDescription("返回").performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("merchant_filter_include_archived")
            .performScrollTo()
            .performClick()
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithTag("merchant_card_$targetId").fetchSemanticsNodes().isNotEmpty()
        }

        // 对照：Chip 打开后再输入商家名，归档商家仍可见、恢复入口仍在。
        composeRule.onNodeWithTag("merchant_search_input").performTextInput("Arch")
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithTag("merchant_card_$targetId").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText(targetName).assertIsDisplayed()
        composeRule.onNodeWithTag("merchant_restore_$targetId").assertExists()
    }
}
