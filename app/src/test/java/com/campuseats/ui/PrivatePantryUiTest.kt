package com.campuseats.ui

import android.content.Context
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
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
import com.campuseats.testutil.setScrollableThemedContent
import com.campuseats.testutil.uiTestRuleChain
import com.campuseats.testutil.waitForTag
import com.campuseats.ui.pantry.PantryPrivateSourceSection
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
@Config(sdk = [35], qualifiers = "w411dp-h1900dp")
class PrivatePantryUiTest {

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
        const val LABELED_ID = "private-labeled"
        const val LABELED_NAME = "私寄核桃"
        const val PLAIN_ID = "private-plain"
        const val PLAIN_NAME = "私寄木耳"
    }

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        database = Room.inMemoryDatabaseBuilder(context, CampusEatsDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        clock = FakeClock(1_760_000_000_000L)
        prefsScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val prefsDir = tempFolder.newFolder("private_prefs")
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
            container.merchantRepository.createMerchant(
                MerchantDraft(
                    name = "面包房",
                    supplyMode = SupplyMode.ONLINE_BAKERY,
                    channels = emptyList(),
                ),
            )
            val today = clock.today().toEpochDay().toInt()
            container.pantryRepository.upsert(
                PantryItemDraft(
                    id = LABELED_ID,
                    merchantId = null,
                    itemName = LABELED_NAME,
                    quantity = 2,
                    unit = "袋",
                    storageType = PantryStorageType.FRIDGE,
                    expiresOnEpochDay = today + 1,
                    sourceLabel = "老妈寄的",
                ),
            )
            container.pantryRepository.upsert(
                PantryItemDraft(
                    id = PLAIN_ID,
                    merchantId = null,
                    itemName = PLAIN_NAME,
                    quantity = 1,
                    unit = "份",
                    storageType = PantryStorageType.ROOM_TEMP,
                    sourceLabel = null,
                ),
            )
        }
    }

    @Test
    fun pantryList_rendersPrivateItemsWithLabelOrFallback_andNoMerchantJump() {
        composeRule.setContent { CampusEatsApp(container = container) }

        composeRule.onNodeWithTag("tab_GROUP_BUYS").performClick()
        composeRule.waitForTag("group_subtab_PANTRY").performClick()

        composeRule.waitForTag("pantry_card_$LABELED_ID").assertIsDisplayed()
        composeRule.onNodeWithTag("pantry_merchant_$LABELED_ID")
            .assert(hasText("老妈寄的", substring = true))
        composeRule.onNodeWithTag("pantry_merchant_$LABELED_ID")
            .assert(!hasClickAction())

        composeRule.waitForTag("pantry_card_$PLAIN_ID").assertIsDisplayed()
        composeRule.onNodeWithTag("pantry_merchant_$PLAIN_ID")
            .assert(hasText("私人来源", substring = true))
        composeRule.onNodeWithTag("pantry_merchant_$PLAIN_ID")
            .assert(!hasClickAction())

        // 私人条目不向商家列表写入任何记录。
        val merchants = runBlocking { container.merchantRepository.observeMerchants().first() }
        assertThat(merchants).hasSize(1)
    }

    @Test
    fun privateSourceSection_unbound_showsLabelFieldAndCapturesInput() {
        var label = ""
        composeRule.setScrollableThemedContent {
            PantryPrivateSourceSection(
                merchantId = null,
                sourceLabel = label,
                onMerchantClear = {},
                onSourceLabelChange = { label = it },
            )
        }

        composeRule.onNodeWithTag("pantry_source_label_input").assertIsDisplayed()
        composeRule.onNodeWithTag("pantry_source_label_input").performTextInput("朋友送的")
        assertThat(label).isEqualTo("朋友送的")
    }

    @Test
    fun privateSourceSection_bound_hidesLabelField() {
        composeRule.setScrollableThemedContent {
            PantryPrivateSourceSection(
                merchantId = "m-1",
                sourceLabel = "应被忽略",
                onMerchantClear = {},
                onSourceLabelChange = {},
            )
        }

        composeRule.onNodeWithTag("pantry_source_label_input").assertDoesNotExist()
    }

    @Test
    fun privateSourceSection_clearChip_keepsPrivateSelectionAndField() {
        composeRule.setScrollableThemedContent {
            PantryPrivateSourceSection(
                merchantId = null,
                sourceLabel = "",
                onMerchantClear = {},
                onSourceLabelChange = {},
            )
        }

        composeRule.onNodeWithTag("pantry_private_source_chip").performClick()
        composeRule.waitForTag("pantry_source_label_input").assertIsDisplayed()
    }
}
