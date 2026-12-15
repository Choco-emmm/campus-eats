package com.campuseats.ui.merchant

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ApplicationProvider
import com.campuseats.core.AppContainer
import com.campuseats.parser.ParseMode
import com.campuseats.parser.WatchSourceType
import com.campuseats.storage.MerchantDraft
import com.campuseats.storage.PickupPoint
import com.campuseats.storage.SupplyMode
import com.campuseats.storage.SuspectedRule
import com.campuseats.storage.SuspectedRuleCategory
import com.campuseats.storage.SuspectedRuleStatus
import com.campuseats.storage.UserPreferencesRepository
import com.campuseats.storage.WatchSource
import com.campuseats.testutil.FakeClock
import com.campuseats.testutil.FakeExternalLaunchPort
import com.campuseats.testutil.TestFixtures
import com.campuseats.testutil.UiResourceLifecycleRule
import com.campuseats.testutil.setThemedContent
import com.campuseats.testutil.uiTestRuleChain
import com.campuseats.testutil.waitForTag
import com.campuseats.ui.CampusEatsApp
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class MerchantDetailOperatingProfileUiTest {

    private val composeRule = createComposeRule()
    private val resourceRule = UiResourceLifecycleRule()
    private val tempFolder = TemporaryFolder()

    @get:Rule
    val ruleChain = uiTestRuleChain(resourceRule, composeRule, tempFolder)

    private val hosted = WatchSource(
        "ws", "m-1", "一群", WatchSourceType.GROUP_CHAT, enabled = true,
        parseMode = ParseMode.AI_HOSTED, createdAtEpochMillis = 1L,
    )

    private fun suspectedRule(
        id: String,
        category: SuspectedRuleCategory,
        text: String,
    ) = SuspectedRule(
        id = id,
        merchantId = "m-1",
        category = category,
        text = text,
        status = SuspectedRuleStatus.ACTIVE,
        watermarkEpochMillis = null,
        createdAtEpochMillis = 1_760_000_000_000L,
        updatedAtEpochMillis = 1_760_000_000_000L,
    )

    @Test
    fun dualZone_rendersLockedRulesAboveSuspectedWithPromoteAndIgnoreActions() {
        val base = TestFixtures.merchantProfile(id = "m-1", name = "家常小馆")
        val profile = base.copy(
            merchant = base.merchant.copy(ruleNote = "每天中午 12 点开团"),
        )
        val suspected = listOf(
            suspectedRule("r-1", SuspectedRuleCategory.OPEN_CUTOFF_PACE, "傍晚 6 点截单"),
            suspectedRule("r-2", SuspectedRuleCategory.WEEKDAY, "周三不出摊"),
        )
        val promoted = mutableListOf<String>()
        val ignored = mutableListOf<String>()

        composeRule.setThemedContent {
            MerchantDetailScreen(
                profile = profile,
                onBack = {},
                onEdit = {},
                onUpdateStance = {},
                onToggleArchive = {},
                onSoftDelete = {},
                onUpdateBookingWindowRules = {},
                onLaunchChannel = {},
                onLaunchNoteUrl = {},
                watchSources = listOf(hosted),
                suspectedRules = suspected,
                onPromoteSuspectedRule = { promoted += it },
                onIgnoreSuspectedRule = { ignored += it },
            )
        }

        // 锁定规则区在上：发团规律说明只读展示。
        composeRule.onNodeWithTag("detail_locked_rules_section").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("发团规律说明").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("每天中午 12 点开团").performScrollTo().assertIsDisplayed()

        // AI 推测规律区在下：类别标签 + 文本 + 两个动作入口。
        composeRule.onNodeWithTag("detail_suspected_rules_section").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("周三不出摊").assertDoesNotExist()
        composeRule.onNodeWithText("AI 托管 · 已记住 2 条修正 >").performScrollTo().performClick()
        composeRule.onNodeWithText("开截团节奏").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("傍晚 6 点截单").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("周三不出摊").performScrollTo().assertIsDisplayed()

        composeRule.onNodeWithTag("detail_suspected_promote_r-1").performScrollTo().performClick()
        assertThat(promoted).containsExactly("r-1")

        composeRule.onNodeWithTag("detail_suspected_ignore_r-2").performScrollTo().performClick()
        assertThat(ignored).containsExactly("r-2")
    }

    @Test
    fun clearAllSuspectedRules_opensConfirmDialogAndInvokesClearCallback() {
        val base = TestFixtures.merchantProfile(id = "m-1", name = "家常小馆")
        val suspected = listOf(
            suspectedRule("r-1", SuspectedRuleCategory.OPEN_CUTOFF_PACE, "傍晚 6 点截单"),
            suspectedRule("r-2", SuspectedRuleCategory.WEEKDAY, "周三不出摊"),
        )
        val cleared = mutableListOf<String>()

        composeRule.setThemedContent {
            MerchantDetailScreen(
                profile = base,
                onBack = {},
                onEdit = {},
                onUpdateStance = {},
                onToggleArchive = {},
                onSoftDelete = {},
                onUpdateBookingWindowRules = {},
                onLaunchChannel = {},
                onLaunchNoteUrl = {},
                watchSources = listOf(hosted),
                suspectedRules = suspected,
                onPromoteSuspectedRule = {},
                onIgnoreSuspectedRule = {},
                onClearActiveSuspectedRules = { cleared += "all" },
            )
        }

        composeRule.onNodeWithTag("detail_suspected_rules_section").performScrollTo().performClick()
        composeRule.onNodeWithTag("detail_suspected_clear_all").performScrollTo().performClick()
        composeRule.onNodeWithTag("detail_suspected_clear_confirm").performClick()

        assertThat(cleared).containsExactly("all")
    }

    @Test
    fun emptySuspectedZone_staysHidden() {
        val base = TestFixtures.merchantProfile(id = "m-1", name = "家常小馆")
        val profile = base.copy(
            merchant = base.merchant.copy(ruleNote = "常驻出摊"),
        )

        composeRule.setThemedContent {
            MerchantDetailScreen(
                profile = profile,
                onBack = {},
                onEdit = {},
                onUpdateStance = {},
                onToggleArchive = {},
                onSoftDelete = {},
                onUpdateBookingWindowRules = {},
                onLaunchChannel = {},
                onLaunchNoteUrl = {},
                watchSources = listOf(hosted),
                suspectedRules = emptyList(),
                onPromoteSuspectedRule = {},
                onIgnoreSuspectedRule = {},
            )
        }

        composeRule.onNodeWithTag("detail_suspected_rules_section").assertDoesNotExist()
    }

    private fun point(id: String, name: String) = PickupPoint(
        id = id,
        name = name,
        aliases = emptyList(),
        sortOrder = 0,
        createdAtEpochMillis = 1L,
        updatedAtEpochMillis = 1L,
    )

    @Test
    fun zeroSourceMerchant_showsDefaultPickupPointsInLockedRules_selectsAndAddsInline() {
        val base = TestFixtures.merchantProfile(id = "m-1", name = "家常小馆")
        val initialProfile = base.copy(
            merchant = base.merchant.copy(defaultPickupPointIds = listOf("pp-1")),
        )
        val savedDefaults = mutableListOf<List<String>>()
        val addedNames = mutableListOf<String>()

        composeRule.setThemedContent {
            var currentProfile by remember { mutableStateOf(initialProfile) }
            var currentPoints by remember { mutableStateOf(listOf(point("pp-1", "三饭"), point("pp-2", "南门"))) }

            MerchantDetailScreen(
                profile = currentProfile,
                onBack = {},
                onEdit = {},
                onUpdateStance = {},
                onToggleArchive = {},
                onSoftDelete = {},
                onUpdateBookingWindowRules = {},
                onLaunchChannel = {},
                onLaunchNoteUrl = {},
                watchSources = emptyList(),
                pickupPoints = currentPoints,
                onUpdateDefaultPickupPoints = { ids ->
                    savedDefaults += ids
                    currentProfile = currentProfile.copy(
                        merchant = currentProfile.merchant.copy(defaultPickupPointIds = ids),
                    )
                },
                onAddPickupPoint = { name ->
                    addedNames += name
                    val created = point("pp-new", name)
                    currentPoints = currentPoints + created
                    created
                },
            )
        }

        composeRule.onNodeWithTag("merchant_default_pickup_points").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("常用取餐点").performScrollTo().assertIsDisplayed()
        composeRule.onNode(
            hasTestTag("detail_locked_rules_section") and
                hasAnyDescendant(hasText("三饭", substring = true)),
        ).assertIsDisplayed()

        composeRule.onNodeWithTag("merchant_default_point_chip_pp-1").performScrollTo().assertIsSelected()
        composeRule.onNodeWithTag("merchant_default_point_chip_pp-2").performScrollTo().performClick()
        assertThat(savedDefaults.last()).containsExactly("pp-1", "pp-2").inOrder()

        composeRule.onNodeWithTag("merchant_default_point_new_trigger").performScrollTo().performClick()
        composeRule.onNodeWithTag("merchant_default_point_new_input").performScrollTo().performTextInput("东门")
        composeRule.onNodeWithTag("merchant_default_point_new_confirm").performScrollTo().performClick()
        composeRule.waitForIdle()

        assertThat(addedNames).containsExactly("东门")
        composeRule.onNodeWithTag("merchant_default_point_chip_pp-new").performScrollTo().assertIsSelected()
        assertThat(savedDefaults.last()).containsExactly("pp-1", "pp-2", "pp-new").inOrder()
    }

    @Test
    fun watchSourceSummary_showsInheritedVsOverriddenState() {
        val base = TestFixtures.merchantProfile(id = "m-1", name = "家常小馆")
        val profile = base.copy(
            merchant = base.merchant.copy(defaultPickupPointIds = listOf("pp-1")),
        )
        val sources = listOf(
            WatchSource(
                id = "ws-inherit",
                merchantId = "m-1",
                sourceName = "默认继承群",
                sourceType = WatchSourceType.GROUP_CHAT,
                enabled = true,
                pickupPointIds = emptyList(),
                createdAtEpochMillis = 1L,
            ),
            WatchSource(
                id = "ws-override",
                merchantId = "m-1",
                sourceName = "单独指定群",
                sourceType = WatchSourceType.GROUP_CHAT,
                enabled = true,
                pickupPointIds = listOf("pp-2"),
                createdAtEpochMillis = 2L,
            ),
        )

        composeRule.setThemedContent {
            MerchantDetailScreen(
                profile = profile,
                onBack = {},
                onEdit = {},
                onUpdateStance = {},
                onToggleArchive = {},
                onSoftDelete = {},
                onLaunchChannel = {},
                onLaunchNoteUrl = {},
                watchSources = sources,
                pickupPoints = listOf(point("pp-1", "三饭"), point("pp-2", "南门")),
            )
        }

        composeRule.onNodeWithText("取餐点（继承商家默认）：三饭").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("取餐点（本群单独指定）：南门").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun campusEatsApp_zeroSourceMerchantDetail_persistsDefaultPickupPointsInRoom() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val database = TestFixtures.newInMemoryDb(context)
        val clock = FakeClock(TestFixtures.DEFAULT_NOW_EPOCH_MILLIS)
        val prefsScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val dataStore = TestFixtures.newTestDataStore(tempFolder.newFolder("default_pp_prefs"), prefsScope)
        val container = AppContainer(
            clock = clock,
            database = database,
            preferencesRepository = UserPreferencesRepository(dataStore),
            externalLaunchPort = FakeExternalLaunchPort(),
        )
        resourceRule.database = database
        resourceRule.prefsScope = prefsScope

        val (merchantId, pp1, pp2) = runBlocking {
            val merchant = container.merchantRepository.createMerchant(
                MerchantDraft(
                    name = "零来源团餐",
                    supplyMode = SupplyMode.CAMPUS_GROUP_MEAL,
                    channels = emptyList(),
                ),
            ).merchant
            val p1 = container.pickupPointRepository.addFavoritePoint("三饭")
            val p2 = container.pickupPointRepository.addFavoritePoint("南门")
            Triple(merchant.id, p1, p2)
        }

        composeRule.setContent {
            CampusEatsApp(container = container)
        }

        composeRule.waitForTag("tab_MERCHANTS")
        composeRule.onNodeWithTag("tab_MERCHANTS").performClick()
        composeRule.waitForTag("merchant_card_$merchantId")
        composeRule.onNodeWithTag("merchant_card_$merchantId").performScrollTo().performClick()

        composeRule.waitForTag("merchant_default_pickup_points")
        composeRule.onNodeWithTag("merchant_default_point_chip_${pp1.id}").performScrollTo().performClick()

        composeRule.waitUntil(timeoutMillis = 5_000L) {
            runBlocking {
                container.merchantRepository.observeMerchant(merchantId).first()
                    ?.merchant?.defaultPickupPointIds == listOf(pp1.id)
            }
        }

        composeRule.onNodeWithTag("merchant_default_point_new_trigger").performScrollTo().performClick()
        composeRule.onNodeWithTag("merchant_default_point_new_input").performScrollTo().performTextInput("东门")
        composeRule.onNodeWithTag("merchant_default_point_new_confirm").performScrollTo().performClick()

        composeRule.waitUntil(timeoutMillis = 5_000L) {
            runBlocking {
                val points = container.pickupPointRepository.listAll()
                val created = points.firstOrNull { it.name == "东门" }
                val savedIds = container.merchantRepository.observeMerchant(merchantId).first()
                    ?.merchant?.defaultPickupPointIds.orEmpty()
                created != null && savedIds == listOf(pp1.id, created.id)
            }
        }

        val createdEastGate = runBlocking {
            container.pickupPointRepository.listAll().first { it.name == "东门" }
        }
        val persistedAfterEdit = runBlocking {
            container.merchantRepository.observeMerchant(merchantId).first()?.merchant?.defaultPickupPointIds
        }
        assertThat(persistedAfterEdit).containsExactly(pp1.id, createdEastGate.id).inOrder()

        // 退出再重新进入商家详情页，验证从 Room 重新加载后依然保持勾选状态。
        composeRule.onNodeWithContentDescription("返回").performClick()
        composeRule.waitForTag("merchant_card_$merchantId")
        composeRule.onNodeWithTag("merchant_card_$merchantId").performScrollTo().performClick()
        composeRule.waitForTag("merchant_default_pickup_points")

        composeRule.onNodeWithTag("merchant_default_point_chip_${pp1.id}").performScrollTo().assertIsSelected()
        composeRule.onNodeWithTag("merchant_default_point_chip_${createdEastGate.id}").performScrollTo().assertIsSelected()
        assertThat(pp2.id).isNotIn(persistedAfterEdit)
    }
}
