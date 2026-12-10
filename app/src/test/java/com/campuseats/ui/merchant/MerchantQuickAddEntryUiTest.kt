package com.campuseats.ui.merchant

import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.campuseats.core.AppContainer
import com.campuseats.storage.MerchantDraft
import com.campuseats.storage.MerchantFilter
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
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * 整壳回归：商家页首屏在已有商家列表时「新增商家」入口仍可见可用；
 * 囤货入库面板内快建成功后新商家自动选中，可直接保存入库。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class MerchantQuickAddEntryUiTest {

    private val composeRule = createComposeRule()
    private val resourceRule = UiResourceLifecycleRule()
    private val tempFolder = TemporaryFolder()

    @get:Rule
    val ruleChain = uiTestRuleChain(resourceRule, composeRule, tempFolder)

    private lateinit var database: CampusEatsDatabase
    private lateinit var clock: FakeClock
    private lateinit var prefsScope: CoroutineScope
    private lateinit var container: AppContainer
    private lateinit var existingMerchantId: String

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        database = Room.inMemoryDatabaseBuilder(context, CampusEatsDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        clock = FakeClock(1_760_000_000_000L)
        prefsScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val dataStore = TestFixtures.newTestDataStore(tempFolder.newFolder("quick_entry_prefs"), prefsScope)
        container = AppContainer(
            clock = clock,
            database = database,
            preferencesRepository = UserPreferencesRepository(dataStore),
            externalLaunchPort = FakeExternalLaunchPort(),
        )
        resourceRule.database = database
        resourceRule.prefsScope = prefsScope

        runBlocking {
            existingMerchantId = container.merchantRepository.createMerchant(
                MerchantDraft(
                    name = "面包房",
                    supplyMode = SupplyMode.ONLINE_BAKERY,
                    channels = emptyList(),
                ),
            ).merchant.id
        }
    }

    private fun newMerchantIdByName(name: String): String = runBlocking {
        container.merchantRepository
            .observeMerchants(MerchantFilter(includeArchived = true))
            .first()
            .first { it.merchant.name == name }
            .merchant.id
    }

    @Test
    fun merchantTab_entryStaysVisible_withExistingMerchants_opensNewMerchantEditor() {
        composeRule.setContent { CampusEatsApp(container = container) }

        composeRule.onNodeWithTag("tab_MERCHANTS").performClick()
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithTag("merchant_card_$existingMerchantId").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("merchant_card_$existingMerchantId").assertIsDisplayed()

        // 已有商家列表时「新增商家」入口仍可见可用：点击后打开同一建档表单。
        composeRule.onNodeWithTag("fab_create_merchant").assertIsDisplayed()
        composeRule.onNodeWithTag("fab_create_merchant").performClick()
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithTag("merchant_name_input").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("merchant_name_input").assertIsDisplayed()
        composeRule.onNodeWithTag("merchant_name_input").performTextInput("新开店")
    }

    @Test
    fun pantryPanel_quickCreate_success_selectsNewMerchant_andSavesBoundItem() {
        composeRule.setContent { CampusEatsApp(container = container) }

        composeRule.onNodeWithTag("tab_GROUP_BUYS").performClick()
        composeRule.onNodeWithTag("group_subtab_PANTRY").performClick()
        composeRule.onNodeWithTag("pantry_add_button").performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("pantry_name_input").performTextInput("囤货贝果")

        composeRule.onNodeWithTag("pantry_merchant_open").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("pantry_merchant_quick_create").performClick()
        composeRule.onNodeWithTag("pantry_merchant_new_name").performTextInput("快建品牌")
        composeRule.onNodeWithTag("pantry_merchant_new_confirm").performClick()
        composeRule.waitForIdle()

        // 快建成功后新商家被选中，选择器标题回显新商家名。
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodes(hasTestTag("pantry_merchant_selected").and(hasText("快建品牌")))
                .fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("pantry_merchant_selected").assertTextEquals("快建品牌")

        composeRule.onNodeWithTag("pantry_save_button").performClick()
        composeRule.waitForIdle()

        val stock = runBlocking { container.pantryRepository.observeStock().first() }
        assertThat(stock).hasSize(1)
        val newMerchantId = newMerchantIdByName("快建品牌")
        assertThat(stock.single().merchantId).isEqualTo(newMerchantId)
        assertThat(stock.single().itemName).isEqualTo("囤货贝果")
    }
}
