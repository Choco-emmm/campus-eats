package com.campuseats.ui

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import com.campuseats.capture.GroupBuyCaptureOutcome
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
}
