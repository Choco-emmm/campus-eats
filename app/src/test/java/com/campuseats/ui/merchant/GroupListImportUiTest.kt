package com.campuseats.ui.merchant

import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.campuseats.capture.GroupListDecision
import com.campuseats.capture.GroupListImportService
import com.campuseats.capture.MealPhotoPort
import com.campuseats.core.AppContainer
import com.campuseats.core.VisionEnvironment
import com.campuseats.core.VisionMode
import com.campuseats.core.VisionSupport
import com.campuseats.parser.StoredKeywordList
import com.campuseats.storage.MerchantDraft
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
class GroupListImportUiTest {

    private val composeRule = createComposeRule()
    private val resourceRule = UiResourceLifecycleRule()
    private val tempFolder = TemporaryFolder()

    @get:Rule
    val ruleChain = uiTestRuleChain(resourceRule, composeRule, tempFolder)

    private lateinit var database: CampusEatsDatabase
    private lateinit var container: AppContainer
    private lateinit var ocr: FakeOcrEngine
    private lateinit var service: GroupListImportService
    private var merchantId: String = ""

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        database = Room.inMemoryDatabaseBuilder(context, CampusEatsDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val prefsScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val dataStore = TestFixtures.newTestDataStore(tempFolder.newFolder("group_list_prefs"), prefsScope)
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
                    name = "三饭栗子泥面包团",
                    supplyMode = SupplyMode.DELIVERY,
                    channels = emptyList(),
                ),
            ).merchant.id
        }

        ocr = FakeOcrEngine()
        service = GroupListImportService(
            ocrEngine = ocr,
            merchants = container.merchantRepository,
            watchSources = container.watchSourceRepository,
            l2Client = FakeL2ParserClient(),
            resolveVision = {
                VisionEnvironment(VisionMode.OFFLINE_ONLY, configured = true, VisionSupport.SUPPORTED, isOnline = true)
            },
        )
    }

    private class RecordingPhotoPort : MealPhotoPort {
        val requestedUris = mutableListOf<String>()
        override suspend fun importCompressed(imageUri: String): String {
            requestedUris += imageUri
            return "/private/${imageUri.hashCode()}.jpg"
        }
    }

    private fun mount(onConfirm: (List<GroupListDecision>) -> Unit, photoPort: MealPhotoPort) {
        val merchants = runBlocking { container.merchantRepository.observeMerchants().first() }
        composeRule.setThemedContent {
            GroupListImportDialog(
                merchants = merchants,
                recognition = service,
                photoPort = photoPort,
                visionDecision = null,
                onOpenAiSettings = {},
                onDismiss = {},
                onConfirm = onConfirm,
                onQuickCreateMerchant = null,
                initialImageUri = "content://demo/group-list.png",
            )
        }
    }

    private fun sources() = runBlocking { container.watchSourceRepository.observeAll().first() }

    private fun typeField(tag: String, value: String) {
        composeRule.onNodeWithTag(tag).performTextClearance()
        composeRule.onNodeWithTag(tag).performTextInput(value)
    }

    @Test
    fun sharedImageRecognizesGroups_assignsSameMerchant_independentBindAndIdempotent() {
        ocr.text = "三饭栗子泥面包团\n北门手作吐司群"
        val photoPort = RecordingPhotoPort()
        var saved: List<GroupListDecision>? = null

        mount(
            onConfirm = { decisions ->
                saved = decisions
                runBlocking { service.save(decisions, StoredKeywordList()) }
            },
            photoPort = photoPort,
        )

        // 带入图片直接识别，不要求二次选图。
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodes(hasTestTag("group_list_row_0")).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("group_list_name_0").assertIsDisplayed()
        composeRule.onAllNodesWithTag("group_list_row_1").fetchSemanticsNodes().isNotEmpty()
        assertThat(photoPort.requestedUris).containsExactly("content://demo/group-list.png")

        // 修正第一行会话名。
        typeField("group_list_name_0", "三饭栗子泥面包团·改")

        // 两个群归同一家商家。
        composeRule.onNodeWithTag("group_list_merchant_0_chip_$merchantId").performScrollTo().performClick()
        composeRule.onNodeWithTag("group_list_merchant_1_chip_$merchantId").performScrollTo().performClick()

        // 第二行取消绑定为发团来源，与第一行分别确认。
        composeRule.onNodeWithTag("group_list_bind_1").performScrollTo().performClick()

        composeRule.onNodeWithTag("group_list_confirm").performClick()
        composeRule.waitForIdle()

        assertThat(saved).hasSize(2)
        val first = saved!![0]
        val second = saved!![1]
        assertThat(first.selected).isTrue()
        assertThat(first.merchantId).isEqualTo(merchantId)
        assertThat(first.bindAsSource).isTrue()
        assertThat(first.name).isEqualTo("三饭栗子泥面包团·改")
        assertThat(second.selected).isTrue()
        assertThat(second.merchantId).isEqualTo(merchantId)
        assertThat(second.bindAsSource).isFalse()

        // 只有第一行产生发团来源。
        assertThat(sources()).hasSize(1)
        assertThat(sources().single().sourceName).isEqualTo("三饭栗子泥面包团·改")

        // 重复导入同一会话归属：不产生重复来源。
        runBlocking { service.save(saved!!, StoredKeywordList()) }
        assertThat(sources()).hasSize(1)
    }

    @Test
    fun cancelWritesNothing() {
        ocr.text = "三饭栗子泥面包团\n北门手作吐司群"
        var saved: List<GroupListDecision>? = null

        mount(onConfirm = { saved = it }, photoPort = RecordingPhotoPort())

        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodes(hasTestTag("group_list_row_0")).fetchSemanticsNodes().isNotEmpty()
        }

        composeRule.onNodeWithTag("group_list_cancel").performClick()
        composeRule.waitForIdle()

        assertThat(saved).isNull()
        assertThat(sources()).isEmpty()
    }
}
