package com.campuseats.ui

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.campuseats.capture.MealCaptureCandidate
import com.campuseats.capture.MealCaptureResult
import com.campuseats.capture.ParsedBillOrder
import com.campuseats.parser.L2AssistOutcome
import com.campuseats.parser.L2Draft
import com.campuseats.storage.MerchantProfile
import com.campuseats.testutil.waitForTag
import com.campuseats.ui.capture.MealCaptureScreen
import com.campuseats.ui.capture.MealCaptureUiState
import com.campuseats.ui.capture.MealL2AssistUi
import com.google.common.truth.Truth.assertThat
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class MealCaptureL2UiTest {

    @get:Rule
    val composeRule = createComposeRule()

    private fun order() = ParsedBillOrder(
        merchantName = "甜品商家A",
        paidPriceCents = 1280,
        couponNote = "总优惠2.5",
        itemNames = listOf("招牌菜A"),
        cancelled = false,
        nonFood = false,
    )

    private fun readyResult() = MealCaptureResult(
        rawText = "原始截屏文本 13812345678",
        candidates = listOf(MealCaptureCandidate(order = order(), matchedMerchant = null)),
        warnings = emptyList(),
    )

    private fun render(
        l2State: MealL2AssistUi,
        onRequestL2: () -> Unit = {},
        onApplyDraft: (L2Draft) -> Unit = {},
        onOpenSettings: () -> Unit = {},
        onDismiss: () -> Unit = {},
    ) {
        composeRule.setContent {
            MealCaptureScreen(
                state = MealCaptureUiState.Ready(readyResult()),
                merchants = emptyList(),
                l2State = l2State,
                onBack = {},
                onRetry = {},
                onUseOrder = { _, _, _ -> },
                onCreateMerchant = { _, _, _ -> },
                onRequestL2 = onRequestL2,
                onApplyL2Draft = onApplyDraft,
                onOpenByokSettings = onOpenSettings,
                onDismissL2 = onDismiss,
            )
        }
    }

    @Test
    fun idle_showsAssistButtonAndClickFiresRequest() {
        var requested = 0
        render(MealL2AssistUi.Idle, onRequestL2 = { requested += 1 })

        composeRule.onNodeWithTag("capture_l2_assist").performScrollTo().performClick()
        assertThat(requested).isEqualTo(1)
    }

    @Test
    fun notConfigured_showsGuidanceAndSettingsCallback() {
        var openedSettings = 0
        render(MealL2AssistUi.NotConfigured, onOpenSettings = { openedSettings += 1 })

        composeRule.onNodeWithTag("capture_l2_settings").performScrollTo()
        composeRule.onNodeWithText("尚未配置 AI 辅助解析端点或 API Key").assertIsDisplayed()
        composeRule.onNodeWithTag("capture_l2_settings").performClick()
        assertThat(openedSettings).isEqualTo(1)
    }

    @Test
    fun ready_showsDraftFieldsPreviewToggleAndApplyCallback() {
        var applied: L2Draft? = null
        val outcome = L2AssistOutcome(
            draft = L2Draft(
                merchantName = "甜品商家A",
                paidPriceCents = 850,
                couponNote = "总优惠2.5",
                itemNames = listOf("招牌菜A", "番茄辣松"),
                slots = emptyList(),
                summary = null,
            ),
            redactedPreview = "甜品商家A 招牌菜A [手机号已隐藏]",
            redactedFieldCount = 1,
        )

        render(MealL2AssistUi.Ready(outcome), onApplyDraft = { applied = it })

        composeRule.onNodeWithTag("capture_l2_apply").performScrollTo()
        composeRule.onNodeWithText("商家：甜品商家A").assertIsDisplayed()
        composeRule.onNodeWithText("实付：¥8.50").assertIsDisplayed()
        composeRule.onNodeWithText("品名：招牌菜A、番茄辣松").assertIsDisplayed()

        composeRule.onNodeWithTag("capture_l2_preview").performScrollTo().performClick()
        composeRule.waitForTag("capture_l2_preview_text").assertIsDisplayed()

        composeRule.onNodeWithTag("capture_l2_apply").performScrollTo().performClick()
        assertThat(applied?.merchantName).isEqualTo("甜品商家A")
        assertThat(applied?.paidPriceCents).isEqualTo(850)
    }

    @Test
    fun failed_showsErrorAndDismissCallbackKeepsFormEditable() {
        var dismissed = 0
        render(MealL2AssistUi.Failed("L2 网关 500"), onDismiss = { dismissed += 1 })

        composeRule.onNodeWithTag("capture_l2_error").performScrollTo()
        composeRule.onNodeWithText("AI 辅助解析失败").assertIsDisplayed()
        composeRule.onNodeWithTag("capture_l2_error").assertIsDisplayed()
        composeRule.onNodeWithTag("capture_l2_dismiss").performScrollTo().performClick()
        assertThat(dismissed).isEqualTo(1)
        // 离线识别结果仍在表单里（未被 L2 失败清空或绕过写库）
        composeRule.onNodeWithText("招牌菜A").assertExists()
    }
}
