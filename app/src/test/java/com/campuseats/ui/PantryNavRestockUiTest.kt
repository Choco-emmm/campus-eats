package com.campuseats.ui

import android.content.Context
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.datastore.core.DataStoreFactory
import androidx.datastore.core.okio.OkioStorage
import androidx.datastore.preferences.core.PreferencesSerializer
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.campuseats.core.AppContainer
import com.campuseats.storage.MerchantDraft
import com.campuseats.storage.PantryItemDraft
import com.campuseats.storage.PantryStorageType
import com.campuseats.storage.SupplyMode
import com.campuseats.storage.UserPreferencesRepository
import com.campuseats.storage.db.CampusEatsDatabase
import com.campuseats.testutil.FakeClock
import com.campuseats.testutil.FakeExternalLaunchPort
import com.campuseats.testutil.UiResourceLifecycleRule
import com.campuseats.testutil.uiTestRuleChain
import com.campuseats.testutil.waitForNode
import com.campuseats.testutil.waitForTag
import com.campuseats.testutil.waitForText
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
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
@Config(sdk = [35], qualifiers = "w411dp-h1900dp")
class PantryNavRestockUiTest {

    private val composeRule = createComposeRule()
    private val resourceRule = UiResourceLifecycleRule()
    private val tempFolder = TemporaryFolder()

    @get:Rule
    val ruleChain = uiTestRuleChain(resourceRule, composeRule, tempFolder)

    private lateinit var database: CampusEatsDatabase
    private lateinit var clock: FakeClock
    private lateinit var prefsScope: CoroutineScope
    private lateinit var container: AppContainer

    private companion object {
        const val ITEM_ID = "pantry-1"
        const val ITEM_NAME = "冷冻贝果"
    }

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        database = Room.inMemoryDatabaseBuilder(context, CampusEatsDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        clock = FakeClock(1_760_000_000_000L)
        prefsScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val prefsDir = tempFolder.newFolder("pantry_prefs")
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

        runBlocking {
            val profile = container.merchantRepository.createMerchant(
                MerchantDraft(
                    name = "面包房",
                    supplyMode = SupplyMode.ONLINE_BAKERY,
                    channels = emptyList(),
                ),
            )
            val today = clock.today().toEpochDay().toInt()
            container.pantryRepository.upsert(
                PantryItemDraft(
                    id = ITEM_ID,
                    merchantId = profile.merchant.id,
                    itemName = ITEM_NAME,
                    quantity = 1,
                    unit = "袋",
                    storageType = PantryStorageType.FREEZER,
                    producedOnEpochDay = today - 3,
                    expiresOnEpochDay = today + 1,
                    reminderDaysBefore = 7,
                    referencePriceCents = 1200,
                    sourceOrderId = "order-1",
                ),
            )
        }
    }

    @Test
    fun secondTab_labelRendersTitleAndOpenPantrySubtabs() {
        composeRule.setContent { CampusEatsApp(container = container) }

        composeRule.onNodeWithTag("tab_GROUP_BUYS").performClick()

        composeRule.waitForNode(hasTestTag("home_top_bar_title") and hasText("开团·囤货"))
        composeRule.onNodeWithTag("home_top_bar_title").assert(hasText("开团·囤货"))
        // 页内两个切换项：开团 / 囤货。
        composeRule.onNodeWithTag("group_subtab_GROUP").assertIsDisplayed()
        composeRule.onNodeWithTag("group_subtab_PANTRY").assertIsDisplayed()
        composeRule.onNodeWithText("开团").assertIsDisplayed()
        composeRule.onNodeWithText("囤货").assertIsDisplayed()
    }

    @Test
    fun depletedBatch_shownInHistory_withStapleAndRestockEntries() {
        composeRule.setContent { CampusEatsApp(container = container) }

        composeRule.onNodeWithTag("tab_GROUP_BUYS").performClick()
        composeRule.waitForTag("group_subtab_PANTRY").performClick()

        // 默认展示现货。
        composeRule.waitForTag("pantry_card_$ITEM_ID").assertIsDisplayed()

        // 消耗至耗尽：耗尽信号保留，批次进入历史。
        composeRule.waitForTag("pantry_consume_$ITEM_ID").performClick()
        composeRule.waitForText("历史批次 1")

        composeRule.onNodeWithTag("pantry_toggle_depleted").performClick()
        composeRule.waitForTag("pantry_card_$ITEM_ID").assertIsDisplayed()
        // 历史批次可加入常回购，也可发起补货。
        composeRule.waitForTag("pantry_staple_$ITEM_ID").assertIsDisplayed()
        composeRule.onNodeWithTag("pantry_restock_$ITEM_ID").assertIsDisplayed()
    }
}
