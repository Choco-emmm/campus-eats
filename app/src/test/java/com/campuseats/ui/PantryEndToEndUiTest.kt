package com.campuseats.ui

import android.content.Context
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodes
import androidx.compose.ui.test.onAllNodesWithText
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
import com.google.common.truth.Truth.assertThat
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
class PantryEndToEndUiTest {

    private val composeRule = createComposeRule()
    private val resourceRule = UiResourceLifecycleRule()
    private val tempFolder = TemporaryFolder()

    @get:Rule
    val ruleChain = uiTestRuleChain(resourceRule, composeRule, tempFolder)

    private lateinit var database: CampusEatsDatabase
    private lateinit var clock: FakeClock
    private lateinit var prefsScope: CoroutineScope
    private lateinit var container: AppContainer
    private var merchantId: String = ""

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
            merchantId = profile.merchant.id
            val today = clock.today().toEpochDay().toInt()
            container.pantryRepository.upsert(
                PantryItemDraft(
                    id = ITEM_ID,
                    merchantId = merchantId,
                    itemName = ITEM_NAME,
                    quantity = 1,
                    unit = "袋",
                    storageType = PantryStorageType.FREEZER,
                    producedOnEpochDay = today - 3,
                    expiresOnEpochDay = today + 1,
                    reminderDaysBefore = 7,
                    referencePriceCents = 1200,
                ),
            )
        }
    }

    private fun currentEntity() = runBlocking {
        database.pantryItemDao().getById(ITEM_ID)!!
    }

    @Test
    fun homeCard_clickOpensPantrySubtabAndShowsBatch() {
        composeRule.setContent { CampusEatsApp(container = container) }

        // 首页囤货卡的数据来自 Room Flow 首帧，慢机上首帧晚于 setContent：
        // 等真实终态出现再断言，避免在负载高的 runner 上把「还没渲染」读成「没显示」。
        composeRule.waitUntil(timeoutMillis = 10_000L) {
            composeRule.onAllNodes(hasTestTag("home_pantry_card")).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("home_pantry_card").assertIsDisplayed()
        composeRule.onNodeWithTag("home_pantry_card").assert(hasText("现货 1"))

        composeRule.onNodeWithTag("home_pantry_card").performClick()

        composeRule.onNodeWithTag("group_subtab_PANTRY").assertIsDisplayed()
        composeRule.onNodeWithTag("pantry_card_$ITEM_ID").assertIsDisplayed()
    }

    @Test
    fun secondTab_keepsFiveBottomTabs_andDualSubtabsSwitch() {
        composeRule.setContent { CampusEatsApp(container = container) }

        // 仍是 5 个一级底部 Tab，未新增第 6 个。
        listOf("tab_HOME", "tab_GROUP_BUYS", "tab_MERCHANTS", "tab_MEALS", "tab_PROFILE")
            .forEach { composeRule.onNodeWithTag(it).assertIsDisplayed() }

        composeRule.onNodeWithTag("tab_GROUP_BUYS").performClick()

        // 顶部双页签：开团 / 囤货。
        composeRule.onNodeWithTag("group_subtab_GROUP").assertIsDisplayed()
        composeRule.onNodeWithTag("group_subtab_PANTRY").assertIsDisplayed()

        composeRule.onNodeWithTag("group_subtab_PANTRY").performClick()
        composeRule.onNodeWithTag("pantry_card_$ITEM_ID").assertIsDisplayed()

        composeRule.onNodeWithTag("group_subtab_GROUP").performClick()
        composeRule.onNodeWithTag("pantry_card_$ITEM_ID").assertDoesNotExist()
    }

    @Test
    fun merchantDetail_showsEmbeddedPantrySectionAndQuickAddEntry() {
        composeRule.setContent { CampusEatsApp(container = container) }

        composeRule.onNodeWithTag("tab_GROUP_BUYS").performClick()
        composeRule.onNodeWithTag("group_subtab_PANTRY").performClick()
        composeRule.onNodeWithTag("pantry_merchant_$ITEM_ID").performClick()

        composeRule.onNodeWithTag("detail_pantry_section").assertIsDisplayed()
        composeRule.onNodeWithTag("detail_pantry_card_$ITEM_ID").assertIsDisplayed()
        composeRule.onNodeWithTag("detail_pantry_add").assertIsDisplayed()
    }

    @Test
    fun consume_toZero_persistsDepletion_andUndoRestoresSnapshot() {
        composeRule.setContent { CampusEatsApp(container = container) }

        composeRule.onNodeWithTag("tab_GROUP_BUYS").performClick()
        composeRule.onNodeWithTag("group_subtab_PANTRY").performClick()

        composeRule.onNodeWithTag("pantry_consume_$ITEM_ID").performClick()
        composeRule.onNodeWithTag("pantry_consume_notice").assertIsDisplayed()

        // 持久化状态：归零并写入耗尽时间，移出现货。
        composeRule.waitForIdle()
        composeRule.waitUntil { currentEntity().quantity == 0 }
        assertThat(currentEntity().quantity).isEqualTo(0)
        assertThat(currentEntity().depletedAtEpochMillis).isNotNull()

        composeRule.onNodeWithTag("pantry_notice_undo").performClick()

        composeRule.waitForIdle()
        composeRule.waitUntil { currentEntity().quantity == 1 }
        val restored = currentEntity()
        assertThat(restored.quantity).isEqualTo(1)
        assertThat(restored.depletedAtEpochMillis).isNull()
    }

    @Test
    fun notice_logMeal_prefillsMerchantNameAndReferencePrice() {
        composeRule.setContent { CampusEatsApp(container = container) }

        composeRule.onNodeWithTag("tab_GROUP_BUYS").performClick()
        composeRule.onNodeWithTag("group_subtab_PANTRY").performClick()
        composeRule.onNodeWithTag("pantry_consume_$ITEM_ID").performClick()

        composeRule.onNodeWithTag("pantry_notice_log").performClick()

        // 记一餐页的品名来自跨页传参 + 草稿初始化，慢机上渲染晚于点击：
        // 先等品名节点出现，再断言预填结果。
        composeRule.waitUntil(timeoutMillis = 10_000L) {
            composeRule.onAllNodesWithText(ITEM_NAME).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText(ITEM_NAME).assertIsDisplayed()
        composeRule.onNodeWithTag("meal_price_input").assert(hasText("12.00"))
    }
}
