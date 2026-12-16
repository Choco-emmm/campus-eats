package com.campuseats.ui

import android.content.Context
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.campuseats.core.AppContainer
import com.campuseats.storage.MerchantDraft
import com.campuseats.storage.MerchantFilter
import com.campuseats.storage.MerchantProfile
import com.campuseats.storage.SupplyMode
import com.campuseats.storage.UserPreferencesRepository
import com.campuseats.storage.db.CampusEatsDatabase
import com.campuseats.testutil.FakeClock
import com.campuseats.testutil.FakeExternalLaunchPort
import com.campuseats.testutil.TestFixtures
import com.campuseats.testutil.UiResourceLifecycleRule
import com.campuseats.testutil.setThemedContent
import com.campuseats.testutil.uiTestRuleChain
import com.campuseats.testutil.waitForTag
import com.campuseats.ui.merchant.MerchantListScreen
import com.campuseats.ui.pantry.PantryEditorDialog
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

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class PantryMerchantQuickCreateUiTest {

    private val composeRule = createComposeRule()
    private val resourceRule = UiResourceLifecycleRule()
    private val tempFolder = TemporaryFolder()

    @get:Rule
    val ruleChain = uiTestRuleChain(resourceRule, composeRule, tempFolder)

    private lateinit var database: CampusEatsDatabase
    private lateinit var clock: FakeClock
    private lateinit var prefsScope: CoroutineScope
    private lateinit var container: AppContainer
    private lateinit var merchants: List<MerchantProfile>
    private var existingMerchantId: String = ""

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        database = Room.inMemoryDatabaseBuilder(context, CampusEatsDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        clock = FakeClock(1_760_000_000_000L)
        prefsScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val dataStore = TestFixtures.newTestDataStore(tempFolder.newFolder("quick_prefs"), prefsScope)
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
        merchants = runBlocking { container.merchantRepository.observeMerchants().first() }
    }

    private fun openPantryEditor() {
        composeRule.setContent { CampusEatsApp(container = container) }
        composeRule.onNodeWithTag("tab_GROUP_BUYS").performClick()
        composeRule.waitForTag("group_subtab_PANTRY").performClick()
        composeRule.waitForTag("pantry_add_button").performClick()
        composeRule.waitForIdle()
    }

    @Test
    fun editor_quickCreate_success_selectsNewMerchant_andKeepsDraft() {
        var savedName: String? = null
        var savedMerchantId: String? = null
        composeRule.setThemedContent {
            PantryEditorDialog(
                existing = null,
                merchants = merchants,
                todayEpochDay = 20_000,
                onDismiss = {},
                onSave = { draft ->
                    savedName = draft.itemName
                    savedMerchantId = draft.merchantId
                },
                onQuickCreateMerchant = { _, _ -> "m-new" },
            )
        }

        // 先填品名，验证快建返回后草稿不丢。
        composeRule.waitForTag("pantry_name_input").performTextInput("囤货贝果")

        composeRule.waitForTag("pantry_merchant_open").performClick()
        composeRule.waitForIdle()
        composeRule.waitForTag("pantry_merchant_quick_create").performClick()
        composeRule.waitForTag("pantry_merchant_new_name").performTextInput("快建品牌")
        composeRule.onNodeWithTag("pantry_merchant_new_mode_RETAIL_BRAND").performClick()
        composeRule.onNodeWithTag("pantry_merchant_new_confirm").performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("pantry_save_button").performClick()
        composeRule.waitForIdle()

        assertThat(savedName).isEqualTo("囤货贝果")
        assertThat(savedMerchantId).isEqualTo("m-new")
    }

    @Test
    fun editor_quickCreate_cancel_keepsOriginalSelection_andDraft() {
        var savedName: String? = null
        var savedMerchantId: String? = null
        composeRule.setThemedContent {
            PantryEditorDialog(
                existing = null,
                merchants = merchants,
                todayEpochDay = 20_000,
                onDismiss = {},
                onSave = { draft ->
                    savedName = draft.itemName
                    savedMerchantId = draft.merchantId
                },
                initialMerchantId = existingMerchantId,
                onQuickCreateMerchant = { _, _ -> "m-new" },
            )
        }

        composeRule.waitForTag("pantry_name_input").performTextInput("囤货木耳")

        composeRule.waitForTag("pantry_merchant_open").performClick()
        composeRule.waitForIdle()
        composeRule.waitForTag("pantry_merchant_quick_create").performClick()
        composeRule.waitForTag("pantry_merchant_new_name").performTextInput("未建成品牌")
        composeRule.onNodeWithTag("pantry_merchant_new_cancel").performClick()
        composeRule.waitForIdle()

        // 取消后：快建弹窗关闭，原选中商家与品名草稿都保留。
        composeRule.onNodeWithTag("pantry_merchant_new_name").assertDoesNotExist()

        composeRule.onNodeWithTag("pantry_save_button").performClick()
        composeRule.waitForIdle()

        assertThat(savedMerchantId).isEqualTo(existingMerchantId)
        assertThat(savedName).isEqualTo("囤货木耳")
    }

    @Test
    fun merchantTab_entryStaysVisible_withExistingMerchants_opensSharedEditor() {
        var onCreateMerchantCalled = false
        val filterState = mutableStateOf(MerchantFilter())

        composeRule.setThemedContent {
            MerchantListScreen(
                merchants = merchants,
                groups = emptyList(),
                filter = filterState.value,
                onFilterChange = { filterState.value = it },
                onCreateMerchant = { onCreateMerchantCalled = true },
                onOpenDetail = {},
                onLaunchPreferred = {},
                onEditMerchant = {},
                onCreateGroup = {},
                onDeleteGroup = {},
            )
        }

        composeRule.onNodeWithTag("merchant_card_$existingMerchantId").assertIsDisplayed()
        composeRule.onNodeWithTag("fab_create_merchant").assertIsDisplayed()

        composeRule.onNodeWithTag("fab_create_merchant").performClick()
        assertThat(onCreateMerchantCalled).isTrue()
    }

    @Test
    fun pantrySave_existingMerchant_persistsBoundItem() {
        openPantryEditor()

        composeRule.waitForTag("pantry_merchant_chip_$existingMerchantId").performClick()
        composeRule.waitForTag("pantry_name_input").performTextInput("贝果")
        composeRule.onNodeWithTag("pantry_save_button").performClick()
        composeRule.waitForIdle()

        val stock = runBlocking { container.pantryRepository.observeStock().first() }
        assertThat(stock).hasSize(1)
        val item = stock.single()
        assertThat(item.merchantId).isEqualTo(existingMerchantId)
        assertThat(item.itemName).isEqualTo("贝果")
    }

    @Test
    fun pantrySave_privateSource_withLabel_persistsWithoutMerchant() {
        openPantryEditor()

        composeRule.onNodeWithTag("pantry_source_label_input").performTextInput("老妈寄的")
        composeRule.waitForTag("pantry_name_input").performTextInput("木耳")
        composeRule.onNodeWithTag("pantry_save_button").performClick()
        composeRule.waitForIdle()

        val stock = runBlocking { container.pantryRepository.observeStock().first() }
        assertThat(stock).hasSize(1)
        val item = stock.single()
        assertThat(item.merchantId).isNull()
        assertThat(item.sourceLabel).isEqualTo("老妈寄的")
    }
}
