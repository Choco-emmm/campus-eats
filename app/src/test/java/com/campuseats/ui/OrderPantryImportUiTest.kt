package com.campuseats.ui

import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.datastore.core.DataStoreFactory
import androidx.datastore.core.okio.OkioStorage
import androidx.datastore.preferences.core.PreferencesSerializer
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.campuseats.core.AppContainer
import com.campuseats.storage.GroupBuyActivityDraft
import com.campuseats.storage.GroupBuyDisposition
import com.campuseats.storage.GroupBuyOrderDraft
import com.campuseats.storage.GroupBuyOrderItem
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
import com.campuseats.testutil.waitForText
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
class OrderPantryImportUiTest {

    private val composeRule = createComposeRule()
    private val resourceRule = UiResourceLifecycleRule()
    private val tempFolder = TemporaryFolder()

    @get:Rule
    val ruleChain = uiTestRuleChain(resourceRule, composeRule, tempFolder)

    private lateinit var database: CampusEatsDatabase
    private lateinit var clock: FakeClock
    private lateinit var prefsScope: CoroutineScope
    private lateinit var container: AppContainer
    private var activityId: String = ""
    private var orderId: String = ""
    private var merchantId: String = ""

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        database = Room.inMemoryDatabaseBuilder(context, CampusEatsDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        clock = FakeClock(1_760_000_000_000L)
        prefsScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val prefsDir = tempFolder.newFolder("import_prefs")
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
                    name = "线上面包房",
                    supplyMode = SupplyMode.ONLINE_BAKERY,
                    channels = emptyList(),
                ),
            )
            merchantId = profile.merchant.id
            val activity = container.groupBuyRepository.upsert(
                GroupBuyActivityDraft(
                    merchantId = merchantId,
                    summary = "冷冻贝果团",
                    activityMode = com.campuseats.storage.GroupBuyActivityMode.ONLINE_GROUP_BUY,
                    disposition = GroupBuyDisposition.JOINED,
                    // 跟团即结束：与 setDisposition(JOINED) 落库口径一致，归入历史分区。
                    isClosed = true,
                )
            )
            activityId = activity.id
            val order = container.groupBuyOrderRepository.upsert(
                GroupBuyOrderDraft(
                    activityId = activity.id,
                    items = listOf(GroupBuyOrderItem("冷冻贝果", 2, 1200)),
                )
            )
            orderId = order.id
        }
    }

    private fun allPantryItems() = runBlocking { database.pantryItemDao().getAll() }

    @Test
    fun importedOrderShowsLinkedBadge_andPantryItemsCarrySourceOrderId() {
        runBlocking {
            val order = container.groupBuyOrderRepository.getOrder(orderId)!!
            val drafts = order.items.map { item ->
                PantryItemDraft(
                    merchantId = merchantId,
                    itemName = item.name,
                    quantity = item.quantity,
                    unit = "份",
                    storageType = PantryStorageType.FREEZER,
                    referencePriceCents = item.unitPriceCents,
                    sourceOrderId = orderId,
                )
            }
            container.pantryRepository.importOrderItems(orderId, drafts)
        }

        composeRule.setContent { CampusEatsApp(container = container) }

        composeRule.onNodeWithTag("tab_GROUP_BUYS").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("segment_HISTORY").performScrollTo().performClick()
        composeRule.waitForText("已跟团 · 1 笔 ¥24.00").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("order_summary_${activityId}_0").assertDoesNotExist()
        composeRule.onNodeWithTag("card_main_joined_$activityId").performScrollTo().performClick()
        composeRule.waitForText("开团活动详情").assertIsDisplayed()
        composeRule.onNodeWithText("已入库").assertIsDisplayed()

        val imported = allPantryItems().single { it.sourceOrderId == orderId }
        assertThat(imported.itemName).isEqualTo("冷冻贝果")
        assertThat(imported.quantity).isEqualTo(2)
        assertThat(imported.referencePriceCents).isEqualTo(1200)
        assertThat(imported.merchantId).isEqualTo(merchantId)

        // 原跟团订单记录不被入库流程反向修改。
        val order = runBlocking { container.groupBuyOrderRepository.getOrder(orderId)!! }
        assertThat(order.items.single().name).isEqualTo("冷冻贝果")
        assertThat(order.items.single().quantity).isEqualTo(2)
        assertThat(order.items.single().unitPriceCents).isEqualTo(1200)
    }
}
