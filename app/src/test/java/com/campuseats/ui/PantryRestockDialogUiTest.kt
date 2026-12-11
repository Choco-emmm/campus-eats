package com.campuseats.ui

import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.campuseats.core.AppContainer
import com.campuseats.storage.MerchantDraft
import com.campuseats.storage.PantryItem
import com.campuseats.storage.PantryItemDraft
import com.campuseats.storage.PantryStorageType
import com.campuseats.storage.SupplyMode
import com.campuseats.storage.UserPreferencesRepository
import com.campuseats.storage.db.CampusEatsDatabase
import com.campuseats.testutil.FakeClock
import com.campuseats.testutil.FakeExternalLaunchPort
import com.campuseats.testutil.TestFixtures
import com.campuseats.testutil.UiResourceLifecycleRule
import com.campuseats.testutil.setThemedContent
import com.campuseats.testutil.uiTestRuleChain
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
class PantryRestockDialogUiTest {

    private val composeRule = createComposeRule()
    private val resourceRule = UiResourceLifecycleRule()
    private val tempFolder = TemporaryFolder()

    @get:Rule
    val ruleChain = uiTestRuleChain(resourceRule, composeRule, tempFolder)

    private lateinit var database: CampusEatsDatabase
    private lateinit var container: AppContainer
    private lateinit var merchants: List<com.campuseats.storage.MerchantProfile>
    private lateinit var source: PantryItem
    private var prefsScope: CoroutineScope? = null

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        database = Room.inMemoryDatabaseBuilder(context, CampusEatsDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        prefsScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val dataStore = TestFixtures.newTestDataStore(tempFolder.newFolder("restock_prefs"), prefsScope!!)
        container = AppContainer(
            clock = FakeClock(1_760_000_000_000L),
            database = database,
            preferencesRepository = UserPreferencesRepository(dataStore),
            externalLaunchPort = FakeExternalLaunchPort(),
        )
        resourceRule.database = database
        resourceRule.prefsScope = prefsScope
        runBlocking {
            val profile = container.merchantRepository.createMerchant(
                MerchantDraft(name = "面包房", supplyMode = SupplyMode.ONLINE_BAKERY, channels = emptyList()),
            )
            val today = FakeClock(1_760_000_000_000L).today().toEpochDay().toInt()
            container.pantryRepository.upsert(
                PantryItemDraft(
                    id = "pantry-1",
                    merchantId = profile.merchant.id,
                    itemName = "冷冻贝果",
                    quantity = 1,
                    unit = "袋",
                    storageType = PantryStorageType.FREEZER,
                    producedOnEpochDay = today - 3,
                    expiresOnEpochDay = today + 1,
                    referencePriceCents = 1200,
                    sourceOrderId = "order-1",
                    sourceLabel = "老妈寄的",
                ),
            )
            merchants = container.merchantRepository.observeMerchants().first()
            source = container.pantryRepository.observeStock().first().single()
        }
    }

    @Test
    fun restock_prefillsProfile_omitsDatesOrderSourceAndNote() {
        var saved: PantryItemDraft? = null
        composeRule.setThemedContent {
            PantryEditorDialog(
                existing = null,
                merchants = merchants,
                todayEpochDay = 20_000,
                onDismiss = {},
                onSave = { draft -> saved = draft },
                onQuickCreateMerchant = { _, _ -> "m-new" },
                restockSource = source,
            )
        }
        composeRule.waitForIdle()

        // 带出原商家、品名、单位、温区。
        composeRule.onNodeWithTag("pantry_name_input").assertIsDisplayed()
        composeRule.onNodeWithTag("pantry_unit_input").assertExists()
        composeRule.onNodeWithTag("pantry_storage_FREEZER").assertExists()

        // 生产 / 到期日留待重新确认，参考价、备注、私人来源说明不复制。
        composeRule.onNodeWithTag("pantry_produced_button").assertExists()
        composeRule.onNodeWithTag("pantry_expires_button").assertExists()

        composeRule.onNodeWithTag("pantry_save_button").performClick()
        composeRule.waitForIdle()

        val draft = requireNotNull(saved)
        // 新批次独立：不带旧批次 ID，不带旧跟团订单来源引用。
        assertThat(draft.id).isNull()
        assertThat(draft.sourceOrderId).isNull()
        // 仅沿用商家 / 品名 / 单位 / 温区。
        assertThat(draft.merchantId).isEqualTo(source.merchantId)
        assertThat(draft.itemName).isEqualTo(source.itemName)
        assertThat(draft.unit).isEqualTo(source.unit)
        assertThat(draft.storageType).isEqualTo(source.storageType)
        // 日期、参考价、备注、私人来源说明均留空待重新确认。
        assertThat(draft.producedOnEpochDay).isNull()
        assertThat(draft.expiresOnEpochDay).isNull()
        assertThat(draft.referencePriceCents).isNull()
        assertThat(draft.note).isNull()
        assertThat(draft.sourceLabel).isNull()
    }
}
