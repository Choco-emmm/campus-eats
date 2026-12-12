package com.campuseats.ui

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import com.campuseats.capture.GroupBuyActiveOutcome
import com.campuseats.capture.GroupBuyCaptureOutcome
import com.campuseats.capture.ParseOrigin
import com.campuseats.parser.GroupBuyActiveDraft
import com.campuseats.storage.SupplyMode
import com.campuseats.ui.groupbuy.GroupBuyCaptureScreen
import com.campuseats.ui.groupbuy.GroupBuyCaptureUiState
import com.google.common.truth.Truth.assertThat
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class GroupBuyCaptureScreenUiTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun disabledEntry_showsHintAndOpensSettings() {
        var opened = false
        composeRule.setContent {
            GroupBuyCaptureScreen(
                state = GroupBuyCaptureUiState.Disabled("尚未配置 AI 模型：当前档位不能直传，可去配置或切回离线识别。"),
                onBack = {},
                onRetry = {},
                onOpenAiSettings = { opened = true },
            )
        }

        composeRule.onNodeWithTag("group_capture_disabled_hint").assertIsDisplayed()
        composeRule.onNodeWithTag("group_capture_open_ai_settings").performClick()
        assertThat(opened).isTrue()
    }

    @Test
    fun fallbackHint_isShownWhenAiUnavailable() {
        composeRule.setContent {
            GroupBuyCaptureScreen(
                state = GroupBuyCaptureUiState.Ready(
                    outcome = GroupBuyCaptureOutcome.Ignored,
                    fallbackHint = "AI 不可用，已回退离线识别",
                ),
                onBack = {},
                onRetry = {},
            )
        }

        composeRule.onNodeWithTag("group_capture_fallback_hint").assertIsDisplayed()
    }

    @Test
    fun newMerchantPending_showsPrefilledConfirmCardAndConfirmsWithNewMerchant() {
        val draft = GroupBuyActiveDraft(
            merchantName = "酷奇KUQI",
            supplyMode = SupplyMode.ONLINE_BAKERY,
            openAtEpochMillis = null,
            cutoffAtEpochMillis = 1_765_713_600_000L,
            pickupAtEpochMillis = null,
            itemNames = listOf("栗子泥奶酪球"),
            summary = "栗子泥奶酪球 特价 9.9",
            priceCents = 990L,
        )
        val pending = GroupBuyActiveOutcome.NewMerchantPending(
            draft = draft,
            candidates = emptyList(),
            origin = ParseOrigin.ai(),
        )
        var confirmedFor: GroupBuyActiveOutcome.NewMerchantPending? = null
        var confirmedMerchantId: String? = "stale"

        composeRule.setContent {
            GroupBuyCaptureScreen(
                state = GroupBuyCaptureUiState.ActiveImport(pending),
                onBack = {},
                onRetry = {},
                onConfirmPending = { p, merchantId ->
                    confirmedFor = p
                    confirmedMerchantId = merchantId
                },
            )
        }

        composeRule.onNodeWithTag("active_import_origin").assertIsDisplayed()
        composeRule.onNodeWithTag("active_import_merchant_name").assertIsDisplayed()
        composeRule.onNodeWithTag("active_import_supply_mode").assertIsDisplayed()
        composeRule.onNodeWithTag("active_import_choice_new").assertIsDisplayed()
        composeRule.onNodeWithTag("active_import_confirm").assertIsDisplayed()

        composeRule.onNodeWithTag("active_import_confirm").performClick()

        assertThat(confirmedFor?.draft?.merchantName).isEqualTo("酷奇KUQI")
        assertThat(confirmedMerchantId).isNull()
    }
}
