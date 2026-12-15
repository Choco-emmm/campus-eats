package com.campuseats.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.campuseats.parser.L2AssistOutcome
import com.campuseats.parser.L2Draft
import com.campuseats.parser.ParsedSlot
import com.campuseats.storage.CaptureLead
import com.campuseats.storage.CaptureLeadSource
import com.campuseats.storage.CaptureLeadStatus
import com.campuseats.storage.CampusMealSlot
import com.campuseats.storage.LeadSlot
import com.campuseats.storage.LeadSlotSelection
import com.campuseats.storage.SupplyMode
import com.campuseats.testutil.TestFixtures
import com.campuseats.testutil.waitForTag
import com.campuseats.ui.groupbuy.GroupBuysAndLeadsSection
import com.google.common.truth.Truth.assertThat
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class GroupBuyLeadL2UiTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val zone = ZoneId.of("Asia/Shanghai")
    private val now = 1_760_000_000_000L
    private val today: LocalDate = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()

    private fun lead(id: String) = CaptureLead(
        id = id,
        source = CaptureLeadSource.SHARE_TEXT,
        rawText = "甜品商家A 明天 11:30—11:45 双拼 13.8 元",
        imageUri = null,
        merchantId = null,
        candidateMerchantName = "甜品商家A",
        status = CaptureLeadStatus.PENDING,
        slots = listOf(LeadSlot(today.toEpochDay(), pickupMinuteOfDay = 11 * 60 + 45)),
        createdAtEpochMillis = now,
        updatedAtEpochMillis = now,
    )

    private fun render(
        outcomes: Map<String, L2AssistOutcome> = emptyMap(),
        errors: Map<String, String> = emptyMap(),
        needsConfig: Set<String> = emptySet(),
        onAssist: (CaptureLead) -> Unit = {},
        onOpenSettings: () -> Unit = {},
    ) {
        composeRule.setContent {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                GroupBuysAndLeadsSection(
                    activities = emptyList(),
                    leads = listOf(lead("l-1")),
                    merchants = emptyList(),
                    zoneId = zone,
                    nowEpochMillis = now,
                    onConvertLead = { _, _, _, _, _, _ -> },
                    onDiscardLead = {},
                    onOpenActivity = {},
                    onCreateActivity = {},
                    onSetDisposition = { _, _ -> },
                    onDeleteActivity = {},
                    onAssistLead = onAssist,
                    leadL2Outcomes = outcomes,
                    leadL2Errors = errors,
                    leadL2NeedsConfig = needsConfig,
                    onOpenByokSettings = onOpenSettings,
                )
            }
        }
    }

    @Test
    fun assistButton_firesAssistCallback() {
        var assistedId: String? = null
        render(onAssist = { assistedId = it.id })

        composeRule.onNodeWithTag("lead_l2_0").performScrollTo().performClick()
        assertThat(assistedId).isEqualTo("l-1")
    }

    @Test
    fun unparsedLead_showsPrimaryAssistButton() {
        render()

        composeRule.onNodeWithTag("lead_l2_0").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun parsedLead_hidesPrimaryAssistButtonButKeepsDraftAndActions() {
        val outcome = L2AssistOutcome(
            draft = L2Draft(
                merchantName = "甜品商家A",
                paidPriceCents = null,
                couponNote = null,
                itemNames = emptyList(),
                slots = listOf(ParsedSlot(dateEpochDay = today.toEpochDay(), pickupMinuteOfDay = 11 * 60 + 45)),
                summary = "周二下午团",
            ),
            redactedPreview = "甜品商家A 双拼 13.8 元",
            redactedFieldCount = 0,
        )

        render(outcomes = mapOf("l-1" to outcome))

        composeRule.onNodeWithTag("lead_l2_draft_0").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("lead_l2_0").assertDoesNotExist()
        // 既有绑定 / 转换操作不受影响。
        composeRule.onNodeWithTag("lead_convert_0").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun failedParseLead_keepsAssistEntryToRetry() {
        var assistedId: String? = null
        render(
            errors = mapOf("l-1" to "AI 辅助解析失败"),
            onAssist = { assistedId = it.id },
        )

        composeRule.onNodeWithTag("lead_l2_error_0").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("lead_l2_0").performScrollTo().performClick()
        assertThat(assistedId).isEqualTo("l-1")
    }

    @Test
    fun outcome_rendersDraftCandidateAndSlotWithoutPersisting() {
        val outcome = L2AssistOutcome(
            draft = L2Draft(
                merchantName = "甜品商家A",
                paidPriceCents = null,
                couponNote = null,
                itemNames = emptyList(),
                slots = listOf(ParsedSlot(dateEpochDay = today.toEpochDay(), pickupMinuteOfDay = 11 * 60 + 45)),
                summary = "周二下午团",
            ),
            redactedPreview = "甜品商家A 双拼 13.8 元",
            redactedFieldCount = 0,
        )

        render(outcomes = mapOf("l-1" to outcome))

        composeRule.onNodeWithTag("lead_l2_draft_0").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("候选商家：甜品商家A").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("周二下午团").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun leadSlotPill_showsPickupTimeInPreview() {
        val slotLead = lead("l-1").copy(
            slots = listOf(LeadSlot(today.toEpochDay(), pickupMinuteOfDay = 11 * 60 + 45)),
        )

        composeRule.setContent {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                GroupBuysAndLeadsSection(
                    activities = emptyList(),
                    leads = listOf(slotLead),
                    merchants = emptyList(),
                    zoneId = zone,
                    nowEpochMillis = now,
                    onConvertLead = { _, _, _, _, _, _ -> },
                    onDiscardLead = {},
                    onOpenActivity = {},
                    onCreateActivity = {},
                    onSetDisposition = { _, _ -> },
                    onDeleteActivity = {},
                )
            }
        }

        composeRule.onAllNodesWithText("取餐 11:45", substring = true)
            .onFirst()
            .performScrollTo()
            .assertIsDisplayed()
    }

    @Test
    fun slotPill_showsNormalizedSlotAlongsideRawSourceFragment() {
        val slotLead = lead("l-1").copy(
            slots = listOf(
                LeadSlot(
                    dateEpochDay = today.toEpochDay(),
                    pickupMinuteOfDay = 11 * 60 + 45,
                    mealSlot = CampusMealSlot.LUNCH,
                    rawText = "11:10-11:50 取餐",
                ),
            ),
        )

        composeRule.setContent {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                GroupBuysAndLeadsSection(
                    activities = emptyList(),
                    leads = listOf(slotLead),
                    merchants = emptyList(),
                    zoneId = zone,
                    nowEpochMillis = now,
                    onConvertLead = { _, _, _, _, _, _ -> },
                    onDiscardLead = {},
                    onOpenActivity = {},
                    onCreateActivity = {},
                    onSetDisposition = { _, _ -> },
                    onDeleteActivity = {},
                )
            }
        }

        // 归一化日期 / 餐段 / 时刻主标签与原文片段同时可见，可回溯来源分句。
        composeRule.onAllNodesWithText("午餐", substring = true).onFirst()
            .performScrollTo().assertIsDisplayed()
        composeRule.onAllNodesWithText("取餐 11:45", substring = true).onFirst()
            .performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("11:10-11:50 取餐", substring = true)
            .performScrollTo().assertIsDisplayed()
    }

    @Test
    fun batchConvertDialog_showsPickupTimeField() {
        val multiSlotLead = lead("l-1").copy(
            slots = listOf(
                LeadSlot(today.toEpochDay(), openMinuteOfDay = 9 * 60, pickupMinuteOfDay = 11 * 60 + 45),
                LeadSlot(today.plusDays(1).toEpochDay(), pickupMinuteOfDay = 12 * 60),
            ),
        )

        composeRule.setContent {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                GroupBuysAndLeadsSection(
                    activities = emptyList(),
                    leads = listOf(multiSlotLead),
                    merchants = emptyList(),
                    zoneId = zone,
                    nowEpochMillis = now,
                    onConvertLead = { _, _, _, _, _, _ -> },
                    onDiscardLead = {},
                    onOpenActivity = {},
                    onCreateActivity = {},
                    onSetDisposition = { _, _ -> },
                    onDeleteActivity = {},
                )
            }
        }

        composeRule.onNodeWithTag("lead_batch_0").performScrollTo().performClick()
        composeRule.waitForTag("lead_slot_pickup_0").assertIsDisplayed()
    }

    @Test
    fun bindingConversion_keepsL2DraftSlots() {
        val merchants = listOf(
            TestFixtures.merchantProfile(id = "m-2", name = "商家2", supplyMode = SupplyMode.CAMPUS_GROUP_MEAL),
        )
        val outcome = L2AssistOutcome(
            draft = L2Draft(
                merchantName = "甜品商家A",
                paidPriceCents = null,
                couponNote = null,
                itemNames = emptyList(),
                slots = listOf(ParsedSlot(dateEpochDay = today.toEpochDay(), pickupMinuteOfDay = 12 * 60)),
                summary = null,
            ),
            redactedPreview = "甜品商家A",
            redactedFieldCount = 0,
        )
        var convertedMerchantId: String? = null
        var convertedSelections: List<LeadSlotSelection> = emptyList()

        composeRule.setContent {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                GroupBuysAndLeadsSection(
                    activities = emptyList(),
                    leads = listOf(lead("l-1").copy(slots = emptyList())),
                    merchants = merchants,
                    zoneId = zone,
                    nowEpochMillis = now,
                    onConvertLead = { _, merchantId, selections, _, _, _ ->
                        convertedMerchantId = merchantId
                        convertedSelections = selections
                    },
                    onDiscardLead = {},
                    onOpenActivity = {},
                    onCreateActivity = {},
                    onSetDisposition = { _, _ -> },
                    onDeleteActivity = {},
                    leadL2Outcomes = mapOf("l-1" to outcome),
                )
            }
        }

        composeRule.onNodeWithTag("lead_convert_0").performScrollTo().performClick()
        composeRule.onNodeWithTag("lead_merchant_picker_row_m-2").performClick()

        assertThat(convertedMerchantId).isEqualTo("m-2")
        assertThat(convertedSelections).hasSize(1)
        assertThat(convertedSelections.first().slot.pickupMinuteOfDay).isEqualTo(12 * 60)
    }

    @Test
    fun needsConfig_showsSettingsGuidanceAndCallback() {
        var openedSettings = false
        render(needsConfig = setOf("l-1"), onOpenSettings = { openedSettings = true })

        composeRule.onNodeWithTag("lead_l2_settings_0").performScrollTo().performClick()
        assertThat(openedSettings).isTrue()
    }
}
