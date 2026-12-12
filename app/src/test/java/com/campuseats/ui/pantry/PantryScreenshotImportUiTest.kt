package com.campuseats.ui.pantry

import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.campuseats.core.AppContainer
import com.campuseats.core.VisionEnvironment
import com.campuseats.core.VisionMode
import com.campuseats.core.VisionSupport
import com.campuseats.capture.MealPhotoPort
import com.campuseats.order.OrderPrefill
import com.campuseats.order.OrderPrefillItem
import com.campuseats.order.OrderRecognitionService
import com.campuseats.storage.MerchantDraft
import com.campuseats.storage.PantryItemDraft
import com.campuseats.storage.PantryStorageType
import com.campuseats.storage.SupplyMode
import com.campuseats.storage.UserPreferencesRepository
import com.campuseats.storage.db.CampusEatsDatabase
import com.campuseats.testutil.FakeClock
import com.campuseats.testutil.FakeExternalLaunchPort
import com.campuseats.testutil.FakeL2ParserClient
import com.campuseats.testutil.FakeOcrEngine
import com.campuseats.testutil.TestFixtures
import com.campuseats.testutil.UiResourceLifecycleRule
import com.campuseats.testutil.setThemedContent
import com.campuseats.testutil.uiTestRuleChain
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
class PantryScreenshotImportUiTest {

    private val composeRule = createComposeRule()
    private val resourceRule = UiResourceLifecycleRule()
    private val tempFolder = TemporaryFolder()

    @get:Rule
    val ruleChain = uiTestRuleChain(resourceRule, composeRule, tempFolder)

    private lateinit var database: CampusEatsDatabase
    private lateinit var container: AppContainer
    private var merchantId: String = ""

    private companion object {
        const val TODAY = 20_000
    }

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        database = Room.inMemoryDatabaseBuilder(context, CampusEatsDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val prefsScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val dataStore = TestFixtures.newTestDataStore(tempFolder.newFolder("import_pantry_prefs"), prefsScope)
        container = AppContainer(
            clock = FakeClock(1_760_000_000_000L),
            database = database,
            preferencesRepository = UserPreferencesRepository(dataStore),
            externalLaunchPort = FakeExternalLaunchPort(),
        )
        resourceRule.database = database
        resourceRule.prefsScope = prefsScope

        runBlocking {
            merchantId = container.merchantRepository.createMerchant(
                MerchantDraft(
                    name = "面包房",
                    supplyMode = SupplyMode.ONLINE_BAKERY,
                    channels = emptyList(),
                ),
            ).merchant.id
        }
    }

    private fun allItems() = runBlocking { database.pantryItemDao().getAll() }

    private fun click(tag: String) {
        composeRule.onNodeWithTag(tag).performClick()
    }

    private fun typeField(tag: String, value: String) {
        composeRule.onNodeWithTag(tag).performTextClearance()
        composeRule.onNodeWithTag(tag).performTextInput(value)
    }

    private fun mount(
        prefill: OrderPrefill,
        onQuickCreate: (suspend (String, SupplyMode) -> String?)? = null,
        onConfirm: (List<PantryItemDraft>) -> Unit,
    ) {
        val merchants = runBlocking { container.merchantRepository.observeMerchants().first() }
        composeRule.setThemedContent {
            PantryScreenshotImportDialog(
                merchants = merchants,
                todayEpochDay = TODAY,
                recognition = null,
                photoPort = null,
                visionDecision = null,
                onOpenAiSettings = {},
                onDismiss = {},
                onConfirm = onConfirm,
                onQuickCreateMerchant = onQuickCreate,
                initialPrefill = prefill,
            )
        }
    }

    private fun prefill(vararg items: OrderPrefillItem) = OrderPrefill(items = items.toList())

    @Test
    fun prefillRenders_editAndConfirm_persistsEditedItemUnderMerchant() {
        var saved: List<PantryItemDraft>? = null
        mount(
            prefill(OrderPrefillItem("贝果", quantity = 2, unitPriceCents = 1200)),
        ) { drafts ->
            saved = drafts
            runBlocking { container.pantryRepository.importPantryItems(drafts) }
        }

        composeRule.onNodeWithTag("pantry_import_name_0").assertIsDisplayed()
        composeRule.onNodeWithTag("pantry_import_qty_0").assertIsDisplayed()
        composeRule.onNodeWithTag("pantry_import_price_0").assertIsDisplayed()

        typeField("pantry_import_name_0", "原味贝果")
        click("pantry_import_merchant_chip_$merchantId")
        click("pantry_import_confirm")
        composeRule.waitForIdle()

        assertThat(saved).hasSize(1)
        assertThat(saved!!.single().itemName).isEqualTo("原味贝果")
        assertThat(saved!!.single().quantity).isEqualTo(2)
        assertThat(saved!!.single().referencePriceCents).isEqualTo(1200)

        val persisted = allItems()
        assertThat(persisted).hasSize(1)
        assertThat(persisted.single().merchantId).isEqualTo(merchantId)
        assertThat(persisted.single().itemName).isEqualTo("原味贝果")
    }

    @Test
    fun quickCreateMerchantKeepsItemDraft() {
        var saved: List<PantryItemDraft>? = null
        var createdMerchantId = ""
        mount(
            prefill(OrderPrefillItem("贝果", quantity = 1, unitPriceCents = 1000)),
            onQuickCreate = { name, mode ->
                runBlocking {
                    container.merchantRepository.createMerchant(
                        MerchantDraft(name = name, supplyMode = mode, channels = emptyList()),
                    ).merchant.id.also { createdMerchantId = it }
                }
            },
        ) { drafts ->
            saved = drafts
            runBlocking { container.pantryRepository.importPantryItems(drafts) }
        }

        typeField("pantry_import_name_0", "囤货贝果")
        click("pantry_import_merchant_open")
        composeRule.waitForIdle()
        click("pantry_import_merchant_quick_create")
        composeRule.waitForIdle()
        typeField("pantry_import_merchant_new_name", "快建品牌")
        click("pantry_import_merchant_new_confirm")
        composeRule.waitForIdle()

        click("pantry_import_confirm")
        composeRule.waitForIdle()

        assertThat(saved).hasSize(1)
        assertThat(saved!!.single().itemName).isEqualTo("囤货贝果")
        assertThat(saved!!.single().merchantId).isEqualTo(createdMerchantId)
    }

    @Test
    fun batchStorageAppliesToCheckedRows_perRowOverrideKept() {
        var saved: List<PantryItemDraft>? = null
        mount(
            prefill(
                OrderPrefillItem("贝果", quantity = 1, unitPriceCents = 1000),
                OrderPrefillItem("吐司", quantity = 1, unitPriceCents = 800),
            ),
        ) { drafts ->
            saved = drafts
            runBlocking { container.pantryRepository.importPantryItems(drafts) }
        }

        click("pantry_import_merchant_chip_$merchantId")
        click("pantry_import_batch_storage_FRIDGE")
        // 逐件把第一行改成冷冻，第二行沿用批量冷藏。
        click("pantry_import_storage_0_FREEZER")

        click("pantry_import_confirm")
        composeRule.waitForIdle()

        assertThat(saved!![0].storageType).isEqualTo(PantryStorageType.FREEZER)
        assertThat(saved!![1].storageType).isEqualTo(PantryStorageType.FRIDGE)
    }

    @Test
    fun cancelWritesNothing() {
        var saved: List<PantryItemDraft>? = null
        mount(prefill(OrderPrefillItem("贝果", quantity = 1, unitPriceCents = 1000))) { drafts ->
            saved = drafts
        }

        click("pantry_import_merchant_chip_$merchantId")
        // 取消不触发 onConfirm，也不写入任何囤货条目。
        composeRule.onNodeWithTag("pantry_import_cancel")
            .assertIsDisplayed()
            .performClick()
        composeRule.waitForIdle()

        assertThat(saved).isNull()
        assertThat(allItems()).isEmpty()
    }

    @Test
    fun unknownPriceStaysBlankAndPersistsNullReferencePrice() {
        var saved: List<PantryItemDraft>? = null
        mount(prefill(OrderPrefillItem("面包", quantity = 1, unitPriceCents = 0))) { drafts ->
            saved = drafts
            runBlocking { container.pantryRepository.importPantryItems(drafts) }
        }

        composeRule.onNodeWithTag("pantry_import_price_0").assertIsDisplayed()
        click("pantry_import_merchant_chip_$merchantId")
        click("pantry_import_confirm")
        composeRule.waitForIdle()

        assertThat(saved!!.single().referencePriceCents).isNull()
        assertThat(allItems().single().referencePriceCents).isNull()
    }

    private class RecordingPhotoPort : MealPhotoPort {
        val requestedUris = mutableListOf<String>()
        override suspend fun importCompressed(imageUri: String): String {
            requestedUris += imageUri
            return "/private/${imageUri.hashCode()}.jpg"
        }
    }

    private fun offlineRecognition(ocr: FakeOcrEngine): OrderRecognitionService = OrderRecognitionService(
        ocrEngine = ocr,
        l2Client = FakeL2ParserClient(),
        clock = FakeClock(1_760_000_000_000L),
        resolveVision = {
            VisionEnvironment(VisionMode.OFFLINE_ONLY, configured = true, VisionSupport.SUPPORTED, isOnline = true)
        },
    )

    @Test
    fun sharedImageRecognitionPrefillsMultiItemOrder_andConfirmPersistsUnderMerchant() {
        val ocr = FakeOcrEngine("贝果 x2 ¥12.00\n吐司 x1 ¥8.00")
        val photoPort = RecordingPhotoPort()
        var saved: List<PantryItemDraft>? = null
        val merchants = runBlocking { container.merchantRepository.observeMerchants().first() }
        composeRule.setThemedContent {
            PantryScreenshotImportDialog(
                merchants = merchants,
                todayEpochDay = TODAY,
                recognition = offlineRecognition(ocr),
                photoPort = photoPort,
                visionDecision = null,
                onOpenAiSettings = {},
                onDismiss = {},
                onConfirm = { drafts ->
                    saved = drafts
                    runBlocking { container.pantryRepository.importPantryItems(drafts) }
                },
                initialImageUri = "content://demo/order-screenshot.png",
            )
        }

        // 分享带入的图片进入表单后直接识别，不要求再次选图。
        // 满负载下离线识别协程可能晚于 5s 才回填，等两条候选同时就位这一真实终态。
        composeRule.waitUntil(timeoutMillis = 30_000L) {
            composeRule.onAllNodes(hasTestTag("pantry_import_row_0")).fetchSemanticsNodes().isNotEmpty() &&
                composeRule.onAllNodes(hasTestTag("pantry_import_row_1")).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("pantry_import_name_0").assertIsDisplayed()
        composeRule.onNodeWithTag("pantry_import_qty_0").assertIsDisplayed()
        composeRule.onAllNodesWithTag("pantry_import_row_1").fetchSemanticsNodes().isNotEmpty()
        assertThat(photoPort.requestedUris).containsExactly("content://demo/order-screenshot.png")

        click("pantry_import_merchant_chip_$merchantId")
        // 批量温区与批量生产日期，与从囤货页发起走同一表单、同一写入链路。
        click("pantry_import_batch_storage_FRIDGE")
        composeRule.onNodeWithTag("pantry_import_batch_produced").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("pantry_import_date_confirm").performClick()
        click("pantry_import_confirm")
        composeRule.waitForIdle()

        assertThat(saved).hasSize(2)
        assertThat(saved!![0].itemName).isEqualTo("贝果")
        assertThat(saved!![0].quantity).isEqualTo(2)
        assertThat(saved!![0].storageType).isEqualTo(PantryStorageType.FRIDGE)
        assertThat(saved!![1].itemName).isEqualTo("吐司")
        assertThat(saved!![1].quantity).isEqualTo(1)
        assertThat(saved!![1].storageType).isEqualTo(PantryStorageType.FRIDGE)

        val persisted = allItems()
        assertThat(persisted).hasSize(2)
        persisted.forEach { assertThat(it.merchantId).isEqualTo(merchantId) }
        persisted.forEach { assertThat(it.producedOnEpochDay).isNotNull() }
    }

    @Test
    fun recognitionFailureKeepsFormAndWritesNothing() {
        val ocr = FakeOcrEngine(failWith = IllegalStateException("模拟 OCR 失败"))
        val photoPort = RecordingPhotoPort()
        var saved: List<PantryItemDraft>? = null
        val merchants = runBlocking { container.merchantRepository.observeMerchants().first() }
        composeRule.setThemedContent {
            PantryScreenshotImportDialog(
                merchants = merchants,
                todayEpochDay = TODAY,
                recognition = offlineRecognition(ocr),
                photoPort = photoPort,
                visionDecision = null,
                onOpenAiSettings = {},
                onDismiss = {},
                onConfirm = { saved = it },
                initialImageUri = "content://demo/order-failed.png",
            )
        }

        composeRule.waitUntil(timeoutMillis = 30_000L) {
            composeRule.onAllNodesWithText("模拟 OCR 失败").fetchSemanticsNodes().isNotEmpty()
        }
        assertThat(photoPort.requestedUris).containsExactly("content://demo/order-failed.png")

        // 取消不触发确认，也不写入任何囤货条目。
        composeRule.onNodeWithTag("pantry_import_cancel").performClick()
        composeRule.waitForIdle()
        assertThat(saved).isNull()
        assertThat(allItems()).isEmpty()
    }
}
