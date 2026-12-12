package com.campuseats.ui

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.campuseats.storage.PriceCheckPlan
import com.campuseats.ui.settings.ScheduleReminderSettingsScreen
import com.google.common.truth.Truth.assertThat
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ScheduleReminderSettingsScreenUiTest {

    @get:Rule
    val composeRule = createComposeRule()

    private fun samplePlan() = PriceCheckPlan(
        id = "plan-1",
        name = "晚饭前比价",
        triggerMinuteOfDay = 18 * 60,
        repeatDays = emptySet(),
        groupId = null,
        merchantIds = emptyList(),
        silentWhenLogged = false,
        enabled = true,
        couponUrl = null,
        createdAtEpochMillis = 1_760_000_000_000L,
        updatedAtEpochMillis = 1_760_000_000_000L,
    )

    @Test
    fun allThreeSectionsRender_andTogglesFireCallbacks() {
        var expiryToggled: Boolean? = null
        var adviceToggled: Boolean? = null
        var adviceNotifyToggled: Boolean? = null
        var planToggled: Pair<String, Boolean>? = null

        composeRule.setContent {
            ScheduleReminderSettingsScreen(
                expirySummaryEnabled = true,
                expirySummaryHour = 10,
                expirySummaryMinute = 0,
                onToggleExpirySummary = { expiryToggled = it },
                onSetExpirySummaryTime = { _, _ -> },
                adviceAutoGenerateEnabled = true,
                adviceDailyHour = 20,
                adviceDailyMinute = 0,
                adviceNotifyEnabled = true,
                onToggleAdviceAutoGenerate = { adviceToggled = it },
                onSetAdviceTime = { _, _ -> },
                onToggleAdviceNotify = { adviceNotifyToggled = it },
                plans = listOf(samplePlan()),
                onCreatePlan = {},
                onOpenPlan = {},
                onTogglePlan = { plan, enabled -> planToggled = plan.id to enabled },
                onBack = {},
            )
        }

        // 三类迁移过来的设置项都在新页可找到。
        composeRule.onNodeWithTag("expiry_summary_switch").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("expiry_summary_time_button").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("advice_auto_switch").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("advice_time_button").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("advice_notify_switch").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("plan_toggle_plan-1").performScrollTo().assertIsDisplayed()

        composeRule.onNodeWithTag("expiry_summary_switch").performScrollTo().performClick()
        assertThat(expiryToggled).isFalse()

        composeRule.onNodeWithTag("advice_auto_switch").performScrollTo().performClick()
        assertThat(adviceToggled).isFalse()

        composeRule.onNodeWithTag("advice_notify_switch").performScrollTo().performClick()
        assertThat(adviceNotifyToggled).isFalse()

        composeRule.onNodeWithTag("plan_toggle_plan-1").performScrollTo().performClick()
        assertThat(planToggled).isEqualTo("plan-1" to false)
    }

    @Test
    fun disabledSectionsHideTimeRows() {
        composeRule.setContent {
            ScheduleReminderSettingsScreen(
                expirySummaryEnabled = false,
                expirySummaryHour = 10,
                expirySummaryMinute = 0,
                onToggleExpirySummary = {},
                onSetExpirySummaryTime = { _, _ -> },
                adviceAutoGenerateEnabled = false,
                adviceDailyHour = 20,
                adviceDailyMinute = 0,
                adviceNotifyEnabled = false,
                onToggleAdviceAutoGenerate = {},
                onSetAdviceTime = { _, _ -> },
                onToggleAdviceNotify = {},
                plans = emptyList(),
                onCreatePlan = {},
                onOpenPlan = {},
                onTogglePlan = { _, _ -> },
                onBack = {},
            )
        }

        composeRule.onNodeWithTag("expiry_summary_switch").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("expiry_summary_time_button").assertDoesNotExist()
        composeRule.onNodeWithTag("advice_auto_switch").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("advice_time_button").assertDoesNotExist()
        composeRule.onNodeWithTag("advice_notify_switch").assertDoesNotExist()
    }
}
