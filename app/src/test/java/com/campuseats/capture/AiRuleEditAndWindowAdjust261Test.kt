package com.campuseats.capture

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.campuseats.parser.ParseMode
import com.campuseats.parser.WatchSourceType
import com.campuseats.storage.WatchSource
import com.campuseats.storage.BookingRepeat
import com.campuseats.storage.BookingWindowRule
import com.campuseats.storage.CampusMealSlot
import com.campuseats.storage.MerchantDraft
import com.campuseats.storage.MerchantRepository
import com.campuseats.storage.MerchantSuspectedRuleRepository
import com.campuseats.storage.PickupPoint
import com.campuseats.storage.PickupPointRepository
import com.campuseats.storage.SupplyMode
import com.campuseats.storage.SuspectedRule
import com.campuseats.storage.SuspectedRuleCandidate
import com.campuseats.storage.SuspectedRuleCategory
import com.campuseats.storage.SuspectedRuleStatus
import com.campuseats.storage.WatchSourceRepository
import com.campuseats.storage.db.CampusEatsDatabase
import com.campuseats.testutil.FakeClock
import com.campuseats.testutil.TestFixtures
import com.campuseats.testutil.setThemedContent
import com.campuseats.testutil.waitForTag
import com.campuseats.ui.groupbuy.GroupBuysAndLeadsSection
import com.campuseats.ui.merchant.MerchantDetailScreen
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.ZoneId

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class AiRuleEditAndWindowAdjust261Test {

    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var db: CampusEatsDatabase
    private lateinit var clock: FakeClock
    private lateinit var merchants: MerchantRepository
    private lateinit var watchSources: WatchSourceRepository
    private lateinit var suspectedRules: MerchantSuspectedRuleRepository
    private lateinit var pickupPoints: PickupPointRepository
    private lateinit var operatingProfile: MerchantOperatingProfileService

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, CampusEatsDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        clock = FakeClock(1_760_000_000_000L, ZoneId.of("Asia/Shanghai"))
        merchants = MerchantRepository(db, clock)
        watchSources = WatchSourceRepository(db, clock)
        suspectedRules = MerchantSuspectedRuleRepository(db, clock)
        pickupPoints = PickupPointRepository(db, clock)
        operatingProfile = MerchantOperatingProfileService(merchants, watchSources, suspectedRules, pickupPoints)
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun editAndPromoteRule_locksEditedText_andSuppressesOriginalFromResurfacing() = runTest {
        val profile = merchants.createMerchant(
            MerchantDraft(
                name = "幸福小院",
                supplyMode = SupplyMode.CAMPUS_GROUP_MEAL,
                channels = emptyList(),
            ),
        )
        val merchantId = profile.merchant.id
        val created = operatingProfile.mergeCandidates(
            merchantId,
            listOf(SuspectedRuleCandidate(SuspectedRuleCategory.OPEN_CUTOFF_PACE, "每天 18:00 开订、10:00 截单")),
        ).single()

        // 用户修改文案并保存升格锁定
        operatingProfile.editAndPromoteRule(
            merchantId = merchantId,
            ruleId = created.id,
            editedText = "前一天 19:00 开订、次日 08:00 截单",
        )

        val updated = operatingProfile.profile(merchantId)
        assertThat(updated.suspectedRules).isEmpty()
        assertThat(updated.merchant.ruleNote).contains("前一天 19:00 开订、次日 08:00 截单")
        assertThat(suspectedRules.isIgnored(merchantId, "每天 18:00 开订、10:00 截单")).isTrue()

        // 后续增量提炼再吐出原错误文案，不会复活
        val afterMerge = operatingProfile.mergeCandidates(
            merchantId,
            listOf(SuspectedRuleCandidate(SuspectedRuleCategory.OPEN_CUTOFF_PACE, "每天 18:00 开订、10:00 截单")),
        )
        assertThat(afterMerge).isEmpty()
    }

    @Test
    fun editAndPromoteRule_pickupPointChoice_inheritsMerchantDefaultAndSuppressesOriginal() = runTest {
        val profile = merchants.createMerchant(
            MerchantDraft(
                name = "小圆烘焙",
                supplyMode = SupplyMode.CAMPUS_GROUP_MEAL,
                channels = emptyList(),
            ),
        )
        val merchantId = profile.merchant.id
        watchSources.save(
            merchantId = merchantId,
            sourceType = WatchSourceType.GROUP_CHAT,
            sourceName = "小圆司康群",
        )
        val point = pickupPoints.addFavoritePoint(name = "广工三饭外卖柜", aliases = listOf("三饭"))
        val rule = operatingProfile.mergeCandidates(
            merchantId,
            listOf(SuspectedRuleCandidate(SuspectedRuleCategory.PICKUP_POINT, "西区外卖柜")),
        ).single()

        operatingProfile.editAndPromoteRule(
            merchantId = merchantId,
            ruleId = rule.id,
            editedText = point.name,
            pickupPointId = point.id,
        )

        val sources = watchSources.listForMerchant(merchantId)
        assertThat(sources.single().pickupPointIds).isEmpty()
        assertThat(watchSources.listSupportedPointIds(sources.single().id)).containsExactly(point.id)
        assertThat(suspectedRules.listActive(merchantId)).isEmpty()
        assertThat(suspectedRules.isIgnored(merchantId, "西区外卖柜")).isTrue()
    }

    @Test
    fun merchantDetail_editSuspectedRuleDialog_submitsEditedTextAndPickupPoint() {
        val base = TestFixtures.merchantProfile(id = "m-1", name = "小圆烘焙")
        val point = PickupPoint(
            id = "p-1",
            name = "三饭外卖柜",
            aliases = listOf("三饭"),
            sortOrder = 0,
            createdAtEpochMillis = 0L,
            updatedAtEpochMillis = 0L,
        )
        val rule = SuspectedRule(
            id = "sr-1",
            merchantId = "m-1",
            category = SuspectedRuleCategory.PICKUP_POINT,
            text = "西区外卖柜",
            status = SuspectedRuleStatus.ACTIVE,
            watermarkEpochMillis = 0L,
            createdAtEpochMillis = 0L,
            updatedAtEpochMillis = 0L,
        )
        var captured: Triple<String, String, String?>? = null

        composeRule.setThemedContent {
            MerchantDetailScreen(
                profile = base,
                onBack = {},
                onEdit = {},
                onUpdateStance = {},
                onToggleArchive = {},
                onSoftDelete = {},
                onLaunchChannel = {},
                onLaunchNoteUrl = {},
                pickupPoints = listOf(point),
                watchSources = listOf(
                    WatchSource(
                        "s", "m-1", "一群", WatchSourceType.GROUP_CHAT, enabled = true,
                        parseMode = ParseMode.AI_HOSTED, createdAtEpochMillis = 1L,
                    ),
                ),
                suspectedRules = listOf(rule),
                onEditAndPromoteSuspectedRule = { id, text, pointId ->
                    captured = Triple(id, text, pointId)
                },
            )
        }

        composeRule.onNodeWithTag("detail_suspected_rules_section").performScrollTo().performClick()
        composeRule.onNodeWithTag("detail_suspected_edit_sr-1").performScrollTo().performClick()
        composeRule.onNodeWithTag("suspected_rule_edit_input").performTextReplacement("二饭外卖柜")
        composeRule.onNodeWithTag("suspected_rule_pickup_chip_p-1").performClick()
        composeRule.onNodeWithTag("suspected_rule_edit_confirm").performClick()

        assertThat(captured).isEqualTo(Triple("sr-1", "三饭外卖柜", "p-1"))
    }

    @Test
    fun suggestionBar_adjustBeforeApply_opensPrefilledEditor_cancelPreservesBar_saveAppliesAdjustedRule() {
        val suggestion = BookingWindowSuggestion(
            merchantId = "m-1",
            merchantName = "幸福小院",
            slot = CampusMealSlot.LUNCH,
            proposedRule = BookingWindowRule(
                id = "s-1",
                slot = CampusMealSlot.LUNCH,
                repeat = BookingRepeat.DAILY,
                openMinuteOfDay = 20 * 60,
                cutoffMinuteOfDay = 11 * 60,
                openDayOffset = 1,
            ),
            kind = WindowSuggestionKind.NEW_WINDOW,
            message = "检测到「幸福小院」常在前一天 20:00–次日 11:00 预订午餐，保存为预订窗口？",
        )
        var applied: BookingWindowSuggestion? = null

        composeRule.setThemedContent {
            var active by remember { mutableStateOf<BookingWindowSuggestion?>(suggestion) }
            GroupBuysAndLeadsSection(
                activities = emptyList(),
                leads = emptyList(),
                merchants = emptyList(),
                zoneId = ZoneId.of("Asia/Shanghai"),
                nowEpochMillis = clock.nowEpochMillis(),
                onConvertLead = { _, _, _, _, _, _ -> },
                onDiscardLead = {},
                onOpenActivity = {},
                onCreateActivity = {},
                onSetDisposition = { _, _ -> },
                onDeleteActivity = {},
                windowSuggestion = active,
                onApplyWindowSuggestion = {
                    applied = it
                    active = null
                },
                onDismissWindowSuggestion = { active = null },
            )
        }

        // 1. 点击「调整后采纳」拉起预填编辑器；点取消后建议条仍在、未应用
        composeRule.onNodeWithTag("booking_window_suggestion_adjust").assertIsDisplayed().performClick()
        composeRule.waitForTag("rule_dialog_preview").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("取消").performClick()
        composeRule.waitForTag("booking_window_suggestion_bar").assertIsDisplayed()
        assertThat(applied).isNull()

        // 2. 再次点「调整后采纳」，改选「当天开订」并保存 -> 应用微调后的规则并消隐建议条
        composeRule.onNodeWithTag("booking_window_suggestion_adjust").performClick()
        composeRule.onNodeWithTag("rule_dialog_offset_same_day").performScrollTo().performClick()
        composeRule.onNodeWithTag("rule_dialog_save").performClick()

        composeRule.onNodeWithTag("booking_window_suggestion_bar").assertDoesNotExist()
        assertThat(applied).isNotNull()
        assertThat(applied!!.proposedRule.openDayOffset).isEqualTo(0)
        assertThat(applied!!.proposedRule.openMinuteOfDay).isEqualTo(20 * 60)
        assertThat(applied!!.proposedRule.cutoffMinuteOfDay).isEqualTo(11 * 60)
    }
}
