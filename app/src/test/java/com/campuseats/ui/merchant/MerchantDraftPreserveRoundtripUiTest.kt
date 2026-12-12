package com.campuseats.ui.merchant

import android.content.Context
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.campuseats.core.AppContainer
import com.campuseats.storage.MerchantDraft
import com.campuseats.storage.MerchantFilter
import com.campuseats.storage.MerchantProfile
import com.campuseats.storage.MerchantRepository
import com.campuseats.storage.MerchantStance
import com.campuseats.storage.PantryItem
import com.campuseats.storage.PantryRepository
import com.campuseats.storage.SupplyMode
import com.campuseats.storage.UserPreferencesRepository
import com.campuseats.storage.backup.BackupService
import com.campuseats.storage.backup.DirectoryBackupFileStore
import com.campuseats.storage.backup.FullImportMode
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
import java.io.File
import java.time.LocalDate
import java.time.format.DateTimeFormatter

/**
 * 囤货入库快建商家往返草稿保留（#177）：
 * - 快建返回后品名 / 数量 / 单位 / 存放方式 / 生产日期 / 到期日逐字段保留，新商家自动选中；
 * - 取消快建、选回已有商家、切到私人来源三条分支草稿均不丢；
 * - 恢复逻辑不覆盖面板内新选择，也不擅自改存放方式；
 * - 快建商家保留供给形态，后续可编辑印象 / 别名 / 预订窗口，条目归属正确且备份往返保持。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class MerchantDraftPreserveRoundtripUiTest {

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

    private companion object {
        val DATE_FORMATTER: DateTimeFormatter = DateTimeFormatter.ofPattern("M月d日")
    }

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        database = Room.inMemoryDatabaseBuilder(context, CampusEatsDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        clock = FakeClock(1_760_000_000_000L)
        prefsScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val dataStore = TestFixtures.newTestDataStore(tempFolder.newFolder("draft_preserve_prefs"), prefsScope)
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

    private fun openPantryEditor() {
        composeRule.setContent { CampusEatsApp(container = container) }
        composeRule.onNodeWithTag("tab_GROUP_BUYS").performClick()
        composeRule.onNodeWithTag("group_subtab_PANTRY").performClick()
        composeRule.onNodeWithTag("pantry_add_button").performClick()
        composeRule.waitForIdle()
    }

    private fun openMerchantSheet() {
        composeRule.onNodeWithTag("pantry_merchant_open").performScrollTo().performClick()
        composeRule.waitForIdle()
    }

    private fun startQuickCreateDialog() {
        openMerchantSheet()
        composeRule.onNodeWithTag("pantry_merchant_quick_create").performClick()
        composeRule.waitForIdle()
    }

    private fun stock(): List<PantryItem> =
        runBlocking { container.pantryRepository.observeStock().first() }

    private fun merchantByName(name: String): MerchantProfile = runBlocking {
        container.merchantRepository
            .observeMerchants(MerchantFilter(includeArchived = true))
            .first()
            .first { it.merchant.name == name }
    }

    private fun formattedDate(epochDay: Int): String =
        LocalDate.ofEpochDay(epochDay.toLong()).format(DATE_FORMATTER)

    private fun setProducedDate() {
        composeRule.onNodeWithTag("pantry_produced_button").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("pantry_date_picker_confirm").performClick()
        composeRule.waitForIdle()
    }

    private fun setExpiresDate() {
        composeRule.onNodeWithTag("pantry_expires_button").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("pantry_date_picker_confirm").performClick()
        composeRule.waitForIdle()
    }

    private fun typeField(tag: String, value: String) {
        composeRule.onNodeWithTag(tag).performTextClearance()
        composeRule.onNodeWithTag(tag).performTextInput(value)
    }

    @Test
    fun quickCreate_success_keepsEveryDraftField_andSelectsNewMerchant() {
        openPantryEditor()

        composeRule.onNodeWithTag("pantry_name_input").performTextInput("冷冻贝果")
        typeField("pantry_quantity_input", "3")
        typeField("pantry_unit_input", "盒")
        composeRule.onNodeWithTag("pantry_storage_FREEZER").performScrollTo().performClick()
        setProducedDate()
        setExpiresDate()
        composeRule.waitForIdle()

        startQuickCreateDialog()
        composeRule.onNodeWithTag("pantry_merchant_new_name").performTextInput("快建品牌")
        composeRule.onNodeWithTag("pantry_merchant_new_mode_RETAIL_BRAND").performClick()
        composeRule.onNodeWithTag("pantry_merchant_new_confirm").performClick()

        // 新商家自动选中；先等标题回显新商家名，避免读到 Flow 未刷新的旧快照。
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithTag("pantry_merchant_selected").fetchSemanticsNodes().any { node ->
                node.config.contains(SemanticsProperties.Text) &&
                    node.config[SemanticsProperties.Text].any { it.text.contains("快建品牌") }
            }
        }
        composeRule.onNodeWithTag("pantry_merchant_selected").assert(hasText("快建品牌"))

        // 逐字段核对草稿未被覆盖：品名 / 数量 / 单位 / 存放方式 / 生产日期 / 到期日。
        composeRule.onNodeWithTag("pantry_name_input").assert(hasText("冷冻贝果"))
        composeRule.onNodeWithTag("pantry_quantity_input").assert(hasText("3"))
        composeRule.onNodeWithTag("pantry_unit_input").assert(hasText("盒"))
        composeRule.onNodeWithTag("pantry_storage_FREEZER").assertIsSelected()
        composeRule.onNodeWithTag("pantry_storage_FRIDGE").assertIsNotSelected()

        val today = clock.today().toEpochDay().toInt()
        composeRule.onNodeWithTag("pantry_produced_button").assert(hasText(formattedDate(today)))
        composeRule.onNodeWithTag("pantry_expires_button").assert(hasText(formattedDate(today)))

        composeRule.onNodeWithTag("pantry_save_button").performClick()
        composeRule.waitForIdle()

        val item = stock().single()
        val newMerchant = merchantByName("快建品牌")
        assertThat(item.itemName).isEqualTo("冷冻贝果")
        assertThat(item.quantity).isEqualTo(3)
        assertThat(item.unit).isEqualTo("盒")
        assertThat(item.storageType).isEqualTo(com.campuseats.storage.PantryStorageType.FREEZER)
        assertThat(item.producedOnEpochDay).isEqualTo(today)
        assertThat(item.expiresOnEpochDay).isEqualTo(today)
        assertThat(item.merchantId).isEqualTo(newMerchant.merchant.id)
    }

    @Test
    fun quickCreate_cancel_keepsOriginalMerchant_andDraft() {
        openPantryEditor()

        composeRule.onNodeWithTag("pantry_name_input").performTextInput("囤货木耳")
        // 先在面板快捷芯片选回已有商家，作为快建取消前的原选中项。
        composeRule.onNodeWithTag("pantry_merchant_chip_$existingMerchantId").performClick()
        composeRule.waitForIdle()

        startQuickCreateDialog()
        composeRule.onNodeWithTag("pantry_merchant_new_name").performTextInput("未建成品牌")
        composeRule.onNodeWithTag("pantry_merchant_new_cancel").performClick()
        composeRule.waitForIdle()

        // 取消后快建弹窗关闭，原选中商家与品名草稿都保留。
        assertThat(composeRule.onAllNodesWithTag("pantry_merchant_new_name").fetchSemanticsNodes()).isEmpty()
        composeRule.onNodeWithTag("pantry_merchant_selected").assert(hasText("面包房"))
        composeRule.onNodeWithTag("pantry_name_input").assert(hasText("囤货木耳"))

        composeRule.onNodeWithTag("pantry_save_button").performClick()
        composeRule.waitForIdle()

        val item = stock().single()
        assertThat(item.merchantId).isEqualTo(existingMerchantId)
        assertThat(item.itemName).isEqualTo("囤货木耳")
    }

    @Test
    fun selectingExistingMerchant_keepsDraftFields() {
        openPantryEditor()

        composeRule.onNodeWithTag("pantry_name_input").performTextInput("冷藏酸奶")
        typeField("pantry_quantity_input", "2")
        typeField("pantry_unit_input", "瓶")
        composeRule.onNodeWithTag("pantry_storage_FRIDGE").performScrollTo().performClick()
        composeRule.waitForIdle()

        openMerchantSheet()
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithTag("pantry_merchant_row_$existingMerchantId").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("pantry_merchant_row_$existingMerchantId").performScrollTo().performClick()
        composeRule.waitForIdle()

        // 选回已有商家后草稿不丢，选择不被快建空态覆盖。
        composeRule.onNodeWithTag("pantry_name_input").assert(hasText("冷藏酸奶"))
        composeRule.onNodeWithTag("pantry_quantity_input").assert(hasText("2"))
        composeRule.onNodeWithTag("pantry_unit_input").assert(hasText("瓶"))
        composeRule.onNodeWithTag("pantry_storage_FRIDGE").assertIsSelected()
        composeRule.onNodeWithTag("pantry_merchant_selected").assert(hasText("面包房"))

        composeRule.onNodeWithTag("pantry_save_button").performClick()
        composeRule.waitForIdle()

        val item = stock().single()
        assertThat(item.merchantId).isEqualTo(existingMerchantId)
        assertThat(item.itemName).isEqualTo("冷藏酸奶")
        assertThat(item.storageType).isEqualTo(com.campuseats.storage.PantryStorageType.FRIDGE)
    }

    @Test
    fun switchingToPrivateSource_keepsDraft() {
        openPantryEditor()

        composeRule.onNodeWithTag("pantry_name_input").performTextInput("家里木耳")
        typeField("pantry_quantity_input", "1")
        typeField("pantry_unit_input", "份")
        composeRule.onNodeWithTag("pantry_private_source_chip").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("pantry_source_label_input").performTextInput("老妈寄的")

        // 切到无商家私人来源：品名 / 数量 / 单位草稿保留，来源说明随私人来源保存。
        composeRule.onNodeWithTag("pantry_name_input").assert(hasText("家里木耳"))
        composeRule.onNodeWithTag("pantry_quantity_input").assert(hasText("1"))
        composeRule.onNodeWithTag("pantry_unit_input").assert(hasText("份"))

        composeRule.onNodeWithTag("pantry_save_button").performClick()
        composeRule.waitForIdle()

        val item = stock().single()
        assertThat(item.merchantId).isNull()
        assertThat(item.sourceLabel).isEqualTo("老妈寄的")
        assertThat(item.itemName).isEqualTo("家里木耳")
    }

    @Test
    fun quickCreatedMerchant_preservesSupplyMode_isEditable_andRoundTripsBackup() {
        openPantryEditor()

        startQuickCreateDialog()
        composeRule.onNodeWithTag("pantry_merchant_new_name").performTextInput("快建面馆")
        composeRule.onNodeWithTag("pantry_merchant_new_mode_DELIVERY").performClick()
        composeRule.onNodeWithTag("pantry_merchant_new_confirm").performClick()

        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithTag("pantry_merchant_selected").fetchSemanticsNodes().isNotEmpty()
        }
        val merchant = merchantByName("快建面馆")

        // 快建建档：供给形态保留，印象默认待探，别名 / 备注 / 预订窗口为空壳可后续补。
        assertThat(merchant.merchant.supplyMode).isEqualTo(SupplyMode.DELIVERY)
        assertThat(merchant.merchant.stance).isEqualTo(MerchantStance.TO_EXPLORE)
        assertThat(merchant.merchant.aliases).isEmpty()
        assertThat(merchant.merchant.notes).isNull()
        assertThat(merchant.merchant.lunchBookingWindow.isConfigured).isFalse()
        assertThat(merchant.merchant.dinnerBookingWindow.isConfigured).isFalse()

        // 后续可编辑：印象、别名、备注、预订窗口写入后回读持久化。
        val updated = runBlocking {
            container.merchantRepository.updateMerchant(
                MerchantDraft(
                    id = merchant.merchant.id,
                    name = "快建面馆",
                    aliases = listOf("老面馆"),
                    supplyMode = SupplyMode.DELIVERY,
                    stance = MerchantStance.FAVORITE,
                    notes = "量大实惠",
                    lunchBookingWindow = com.campuseats.storage.MealBookingWindow(
                        openMinuteOfDay = 600,
                        cutoffMinuteOfDay = 720,
                    ),
                    channels = emptyList(),
                ),
            )
        }
        assertThat(updated.merchant.stance).isEqualTo(MerchantStance.FAVORITE)
        assertThat(updated.merchant.aliases).containsExactly("老面馆")
        assertThat(updated.merchant.notes).isEqualTo("量大实惠")
        assertThat(updated.merchant.lunchBookingWindow.openMinuteOfDay).isEqualTo(600)

        composeRule.onNodeWithTag("pantry_name_input").performTextInput("面条")
        composeRule.onNodeWithTag("pantry_save_button").performClick()
        composeRule.waitForIdle()

        val item = stock().single()
        assertThat(item.merchantId).isEqualTo(merchant.merchant.id)

        // 备份往返：全量导出再导入独立内存库，商家与归属囤货条目都存活。
        val backupService = BackupService(
            database,
            clock,
            MerchantRepository(database, clock),
        )
        val text = runBlocking {
            val file = backupService.exportFull()
            backupService.encode(file)
        }

        val targetDb = Room.inMemoryDatabaseBuilder(
            ApplicationProvider.getApplicationContext<Context>(),
            CampusEatsDatabase::class.java,
        ).allowMainThreadQueries().build()
        val targetService = BackupService(targetDb, clock, MerchantRepository(targetDb, clock))
        val targetStore = DirectoryBackupFileStore(File(tempFolder.root, "draft-target"))
        runBlocking {
            targetService.importFull(targetService.decode(text), FullImportMode.RESTORE, targetStore)
        }

        val targetMerchants = runBlocking {
            MerchantRepository(targetDb, clock)
                .observeMerchants(MerchantFilter(includeArchived = true))
                .first()
        }
        assertThat(targetMerchants.map { it.merchant.id }).contains(merchant.merchant.id)
        val targetMerchant = targetMerchants.first { it.merchant.id == merchant.merchant.id }
        assertThat(targetMerchant.merchant.supplyMode).isEqualTo(SupplyMode.DELIVERY)
        assertThat(targetMerchant.merchant.stance).isEqualTo(MerchantStance.FAVORITE)

        val targetStock = runBlocking { PantryRepository(targetDb, clock).observeStock().first() }
        assertThat(targetStock.single().merchantId).isEqualTo(merchant.merchant.id)
        targetDb.close()
    }
}
