package com.campuseats.ui

import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.datastore.core.DataStoreFactory
import androidx.datastore.core.okio.OkioStorage
import androidx.datastore.preferences.core.PreferencesSerializer
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.campuseats.core.AppContainer
import com.campuseats.storage.ChannelEntryDraft
import com.campuseats.storage.ChannelPlatform
import com.campuseats.storage.MerchantDraft
import com.campuseats.storage.PantryItemDraft
import com.campuseats.storage.PantryStorageType
import com.campuseats.storage.SupplyMode
import com.campuseats.storage.TrackedItem
import com.campuseats.storage.TrackedItemDraft
import com.campuseats.storage.TrackedItemTag
import com.campuseats.storage.UserPreferencesRepository
import com.campuseats.storage.db.CampusEatsDatabase
import com.campuseats.testutil.FakeClock
import com.campuseats.testutil.FakeExternalLaunchPort
import com.campuseats.testutil.UiResourceLifecycleRule
import com.campuseats.testutil.uiTestRuleChain
import com.campuseats.testutil.waitForTag
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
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
class TrackedItemsUiTest {

    private val composeRule = createComposeRule()
    private val resourceRule = UiResourceLifecycleRule()
    private val tempFolder = TemporaryFolder()

    @get:Rule
    val ruleChain = uiTestRuleChain(resourceRule, composeRule, tempFolder)

    private lateinit var database: CampusEatsDatabase
    private lateinit var clock: FakeClock
    private lateinit var launchPort: FakeExternalLaunchPort
    private lateinit var prefsScope: CoroutineScope
    private lateinit var container: AppContainer
    private var merchantId: String = ""

    private companion object {
        const val PANTRY_ID = "pantry-1"
        const val PANTRY_NAME = "现货面包"
        const val WISH_NAME = "想尝薯片"
        const val BRAND_URL = "https://example.com/brand"
    }

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        database = Room.inMemoryDatabaseBuilder(context, CampusEatsDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        clock = FakeClock(1_760_000_000_000L)
        launchPort = FakeExternalLaunchPort()
        prefsScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val prefsDir = tempFolder.newFolder("tracked_prefs")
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
            externalLaunchPort = launchPort,
        )
        resourceRule.database = database
        resourceRule.prefsScope = prefsScope

        runBlocking {
            val profile = container.merchantRepository.createMerchant(
                MerchantDraft(
                    name = "辛拉面品牌",
                    supplyMode = SupplyMode.RETAIL_BRAND,
                    channels = listOf(
                        ChannelEntryDraft(
                            platform = ChannelPlatform.OFFLINE_MARKET,
                            label = "线下超市",
                            rawTarget = BRAND_URL,
                            isPreferred = true,
                        ),
                    ),
                ),
            )
            merchantId = profile.merchant.id
            val today = clock.today().toEpochDay().toInt()
            container.pantryRepository.upsert(
                PantryItemDraft(
                    id = PANTRY_ID,
                    merchantId = merchantId,
                    itemName = PANTRY_NAME,
                    quantity = 1,
                    unit = "袋",
                    storageType = PantryStorageType.FREEZER,
                    producedOnEpochDay = today - 3,
                    expiresOnEpochDay = today + 1,
                ),
            )
            container.trackedItemRepository.upsert(
                TrackedItemDraft(
                    merchantId = merchantId,
                    itemName = WISH_NAME,
                    tag = TrackedItemTag.WANT_TO_TRY,
                ),
            )
        }
    }

    @Test
    fun replenishment_wishlistClick_launchesMerchantPreferredChannel() {
        composeRule.setContent { CampusEatsApp(container = container) }

        composeRule.onNodeWithTag("tab_GROUP_BUYS").performClick()
        composeRule.onNodeWithTag("group_subtab_PANTRY").performClick()

        // 囤货子页的待补货卡片来自 Room Flow 首帧，慢机上晚于点击渲染：
        // 等真实终态出现再断言，避免把「还没渲染」读成「没显示」。
        composeRule.waitUntil(timeoutMillis = 10_000L) {
            composeRule.onAllNodes(hasTestTag("replenishment_header")).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("replenishment_header").assertIsDisplayed()
        composeRule.waitUntil(timeoutMillis = 10_000L) {
            composeRule.onAllNodesWithText(WISH_NAME).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText(WISH_NAME).performScrollTo().assertIsDisplayed()

        composeRule.onAllNodesWithText("去购买").onFirst().performClick()

        assertThat(launchPort.openedUris.map { it.uri }).contains(BRAND_URL)
    }

    @Test
    fun detailSection_addsTrackedItem_withTagAndPriceNote() {
        composeRule.setContent { CampusEatsApp(container = container) }

        composeRule.onNodeWithTag("tab_MERCHANTS").performClick()
        composeRule.onNodeWithText("辛拉面品牌").performScrollTo().performClick()

        // 商家详情与关注单品区块同样依赖异步加载：等区块真实出现再滚动断言。
        composeRule.waitUntil(timeoutMillis = 10_000L) {
            composeRule.onAllNodes(hasTestTag("detail_tracked_section")).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("detail_tracked_section").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("detail_tracked_add").performScrollTo().performClick()
        composeRule.waitForTag("tracked_name_input")

        composeRule.onNodeWithTag("tracked_name_input").performTextInput("常回购年糕")
        composeRule.onNodeWithTag("tracked_tag_STAPLE").performClick()
        composeRule.onNodeWithTag("tracked_note_input").performTextInput("8 元以内")
        composeRule.onNodeWithTag("tracked_save_button").performClick()

        // 等待新增单品落库：轮询仓储直到出现常回购且备注齐全的记录。
        var saved: TrackedItem? = null
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            saved = runBlocking {
                container.trackedItemRepository.observeForMerchant(merchantId).first()
                    .firstOrNull { it.itemName == "常回购年糕" }
            }
            saved?.tag == TrackedItemTag.STAPLE && saved?.targetPriceNote == "8 元以内"
        }
        assertThat(saved?.tag).isEqualTo(TrackedItemTag.STAPLE)
        assertThat(saved?.targetPriceNote).isEqualTo("8 元以内")
    }
}

