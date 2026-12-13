package com.campuseats.ui.groupbuy

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import com.campuseats.capture.BookingWindowSuggestion
import com.campuseats.capture.BookingWindowSuggestionEvaluator
import com.campuseats.capture.WindowSuggestionKind
import com.campuseats.storage.BookingRepeat
import com.campuseats.storage.BookingWindowRule
import com.campuseats.storage.CampusMealSlot
import com.campuseats.testutil.setThemedContent
import com.google.common.truth.Truth.assertThat
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class BookingWindowSuggestion241UiTest {

    @get:Rule
    val composeRule = createComposeRule()

    private fun sampleSuggestion(kind: WindowSuggestionKind = WindowSuggestionKind.NEW_WINDOW) =
        BookingWindowSuggestion(
            merchantId = "m-1",
            merchantName = "幸福小院",
            slot = CampusMealSlot.LUNCH,
            proposedRule = BookingWindowRule(
                id = "suggested-m-1-lunch",
                slot = CampusMealSlot.LUNCH,
                repeat = BookingRepeat.DAILY,
                openMinuteOfDay = 20 * 60,
                cutoffMinuteOfDay = 11 * 60,
                openDayOffset = 1,
            ),
            kind = kind,
            message = "检测到「幸福小院」常在前一天 20:00–次日 11:00 预订午餐，保存为预订窗口？",
        )

    @Test
    fun suggestionBar_oneTapApply_writesRuleAndDismisses() {
        var appliedRules = emptyList<BookingWindowRule>()
        val suggestion = sampleSuggestion(WindowSuggestionKind.NEW_WINDOW)

        composeRule.setThemedContent {
            var current by remember { mutableStateOf<BookingWindowSuggestion?>(suggestion) }
            current?.let { active ->
                BookingWindowSuggestionBar(
                    suggestion = active,
                    onApply = {
                        appliedRules = BookingWindowSuggestionEvaluator.applySuggestion(appliedRules, it)
                        current = null
                    },
                    onDismiss = { current = null },
                )
            }
        }

        composeRule.onNodeWithTag("booking_window_suggestion_bar").assertIsDisplayed()
        composeRule.onNodeWithTag("booking_window_suggestion_apply").performClick()

        composeRule.onNodeWithTag("booking_window_suggestion_bar").assertDoesNotExist()
        assertThat(appliedRules).hasSize(1)
        assertThat(appliedRules.single().openMinuteOfDay).isEqualTo(20 * 60)
        assertThat(appliedRules.single().cutoffMinuteOfDay).isEqualTo(11 * 60)
        assertThat(appliedRules.single().openDayOffset).isEqualTo(1)
    }

    @Test
    fun suggestionBar_dismiss_leavesExistingRulesUntouched() {
        val originalRule = BookingWindowRule(
            id = "orig-1",
            slot = CampusMealSlot.LUNCH,
            repeat = BookingRepeat.DAILY,
            openMinuteOfDay = 9 * 60,
            cutoffMinuteOfDay = 11 * 60,
            openDayOffset = 0,
        )
        var currentRules = listOf(originalRule)
        val suggestion = sampleSuggestion(WindowSuggestionKind.UPDATE_WINDOW)

        composeRule.setThemedContent {
            var current by remember { mutableStateOf<BookingWindowSuggestion?>(suggestion) }
            current?.let { active ->
                BookingWindowSuggestionBar(
                    suggestion = active,
                    onApply = {
                        currentRules = BookingWindowSuggestionEvaluator.applySuggestion(currentRules, it)
                        current = null
                    },
                    onDismiss = { current = null },
                )
            }
        }

        composeRule.onNodeWithTag("booking_window_suggestion_dismiss").performClick()

        composeRule.onNodeWithTag("booking_window_suggestion_bar").assertDoesNotExist()
        assertThat(currentRules).containsExactly(originalRule)
    }
}
