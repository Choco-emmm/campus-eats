package com.campuseats.ui.merchant

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import com.campuseats.storage.BookingRepeat
import com.campuseats.storage.BookingWindowRule
import com.campuseats.storage.CampusMealSlot
import com.campuseats.storage.MerchantStance
import com.campuseats.testutil.TestFixtures
import com.campuseats.testutil.setThemedContent
import com.campuseats.testutil.waitForTag
import com.google.common.truth.Truth.assertThat
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class MerchantDetailBookingWindowUiTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun breakfastCutoffOffsetCanBeEditedIndependently() {
        val base = TestFixtures.merchantProfile(id = "m-1", name = "家常小馆", stance = MerchantStance.TO_EXPLORE)
        val saved = mutableListOf<List<BookingWindowRule>>()

        composeRule.setThemedContent {
            MerchantDetailScreen(
                profile = base,
                onBack = {},
                onEdit = {},
                onUpdateStance = {},
                onToggleArchive = {},
                onSoftDelete = {},
                onUpdateBookingWindowRules = { saved += it },
                onLaunchChannel = {},
                onLaunchNoteUrl = {},
            )
        }

        composeRule.onNodeWithTag("detail_booking_rules_add").performScrollTo().performClick()
        composeRule.onNodeWithTag("rule_dialog_slot_breakfast").performScrollTo().performClick()
        composeRule.onNodeWithTag("rule_dialog_offset_prev_day").performScrollTo().performClick()
        composeRule.onNodeWithTag("rule_dialog_cutoff_offset_inc").performScrollTo().performClick()
        composeRule.onNodeWithTag("rule_dialog_preview")
            .assertTextContains("每天：前一天 09:00 开订 → 前一天 11:00 截单")
        composeRule.onNodeWithTag("rule_dialog_save").performClick()
        val rule = saved.single().single()
        assertThat(rule.slot).isEqualTo(CampusMealSlot.BREAKFAST)
        assertThat(rule.openDayOffset).isEqualTo(1)
        assertThat(rule.cutoffDayOffset).isEqualTo(1)
    }

    @Test
    fun presetChip_fillsTimesAndCrossDayOffsetInOneTap_andUpdatesPreview() {
        val base = TestFixtures.merchantProfile(id = "m-1", name = "家常小馆", stance = MerchantStance.TO_EXPLORE)
        val saved = mutableListOf<List<BookingWindowRule>>()

        composeRule.setThemedContent {
            MerchantDetailScreen(
                profile = base,
                onBack = {},
                onEdit = {},
                onUpdateStance = {},
                onToggleArchive = {},
                onSoftDelete = {},
                onUpdateBookingWindowRules = { saved += it },
                onLaunchChannel = {},
                onLaunchNoteUrl = {},
            )
        }

        composeRule.onNodeWithTag("detail_booking_rules_add").performScrollTo().performClick()
        // No hand-typed HH:mm or 0/1 text inputs in the dialog.
        composeRule.onNodeWithTag("rule_dialog_open_input").assertDoesNotExist()
        composeRule.onNodeWithTag("rule_dialog_cutoff_input").assertDoesNotExist()
        composeRule.onNodeWithTag("rule_dialog_offset_input").assertDoesNotExist()

        composeRule.onNodeWithTag("rule_dialog_preset_lunch_prev_evening").performClick()
        composeRule.waitForTag("rule_dialog_offset_prev_day").assertIsSelected()
        composeRule.onNodeWithTag("rule_dialog_preview")
            .assertTextContains("每天：前一天 20:00 开订 → 当天 11:00 截单")

        composeRule.onNodeWithTag("rule_dialog_save").performClick()

        assertThat(saved).hasSize(1)
        val rule = saved.single().single()
        assertThat(rule.slot).isEqualTo(CampusMealSlot.LUNCH)
        assertThat(rule.repeat).isEqualTo(BookingRepeat.DAILY)
        assertThat(rule.openMinuteOfDay).isEqualTo(20 * 60)
        assertThat(rule.cutoffMinuteOfDay).isEqualTo(11 * 60)
        assertThat(rule.openDayOffset).isEqualTo(1)
    }

    @Test
    fun timePicker_selecting2000OpenAnd1100Cutoff_autoSwitchesToPreviousDay() {
        val base = TestFixtures.merchantProfile(id = "m-1", name = "家常小馆", stance = MerchantStance.TO_EXPLORE)
        val saved = mutableListOf<List<BookingWindowRule>>()

        composeRule.setThemedContent {
            MerchantDetailScreen(
                profile = base,
                onBack = {},
                onEdit = {},
                onUpdateStance = {},
                onToggleArchive = {},
                onSoftDelete = {},
                onUpdateBookingWindowRules = { saved += it },
                onLaunchChannel = {},
                onLaunchNoteUrl = {},
            )
        }

        composeRule.onNodeWithTag("detail_booking_rules_add").performScrollTo().performClick()
        // Default is 09:00 -> 11:00 same day.
        composeRule.waitForTag("rule_dialog_offset_same_day").assertIsSelected()

        // Open time picker -> switch to keyboard TimeInput -> set 20:00 -> confirm.
        composeRule.onNodeWithTag("rule_dialog_open_time").performScrollTo().performClick()
        composeRule.waitForTag("rule_dialog_time_picker").assertIsDisplayed()
        composeRule.onNodeWithTag("rule_dialog_time_picker_toggle_input").performClick()
        composeRule.waitForIdle()
        val timeInputs = composeRule.onAllNodes(hasSetTextAction(), useUnmergedTree = true)
        timeInputs[0].performTextReplacement("20")
        timeInputs[1].performTextReplacement("00")
        composeRule.onNodeWithTag("rule_dialog_time_picker_confirm").performClick()

        // Automatically switched to 前一天开订 (offset = 1) because 20:00 > 11:00.
        composeRule.waitForTag("rule_dialog_offset_prev_day").assertIsSelected()
        composeRule.onNodeWithTag("rule_dialog_preview")
            .assertTextContains("每天：前一天 20:00 开订 → 当天 11:00 截单")

        composeRule.onNodeWithTag("rule_dialog_save").performClick()

        assertThat(saved).hasSize(1)
        val rule = saved.single().single()
        assertThat(rule.openMinuteOfDay).isEqualTo(20 * 60)
        assertThat(rule.cutoffMinuteOfDay).isEqualTo(11 * 60)
        assertThat(rule.openDayOffset).isEqualTo(1)
    }

    @Test
    fun weeklyRuleWithCustomOffset_updatesPreviewAndPersists() {
        val base = TestFixtures.merchantProfile(id = "m-1", name = "家常小馆", stance = MerchantStance.TO_EXPLORE)
        val saved = mutableListOf<List<BookingWindowRule>>()

        composeRule.setThemedContent {
            MerchantDetailScreen(
                profile = base,
                onBack = {},
                onEdit = {},
                onUpdateStance = {},
                onToggleArchive = {},
                onSoftDelete = {},
                onUpdateBookingWindowRules = { saved += it },
                onLaunchChannel = {},
                onLaunchNoteUrl = {},
            )
        }

        composeRule.onNodeWithTag("detail_booking_rules_add").performScrollTo().performClick()
        composeRule.onNodeWithTag("rule_dialog_repeat_weekly").performClick()
        composeRule.onNodeWithTag("rule_dialog_weekday_1").performClick()
        composeRule.onNodeWithTag("rule_dialog_weekday_3").performClick()
        composeRule.onNodeWithTag("rule_dialog_weekday_5").performClick()
        composeRule.onNodeWithTag("rule_dialog_offset_custom").performScrollTo().performClick()
        composeRule.onNodeWithTag("rule_dialog_offset_inc").performScrollTo().performClick()

        composeRule.onNodeWithTag("rule_dialog_preview")
            .performScrollTo()
            .assertTextContains("每周一、三、五：提前 3 天 09:00 开订 → 当天 11:00 截单")

        composeRule.onNodeWithTag("rule_dialog_save").performClick()

        assertThat(saved).hasSize(1)
        val rule = saved.single().single()
        assertThat(rule.repeat).isEqualTo(BookingRepeat.WEEKLY)
        assertThat(rule.weekDays).containsExactly(1, 3, 5).inOrder()
        assertThat(rule.openDayOffset).isEqualTo(3)
    }

    @Test
    fun removeRule_firesEmptyListCallback() {
        val seedRule = BookingWindowRule(
            id = "rule-seed",
            slot = CampusMealSlot.DINNER,
            repeat = BookingRepeat.DAILY,
            openMinuteOfDay = 17 * 60 + 30,
            cutoffMinuteOfDay = 19 * 60,
        )
        val base = TestFixtures.merchantProfile(id = "m-1", name = "家常小馆", stance = MerchantStance.TO_EXPLORE)
        val profile = base.copy(
            merchant = base.merchant.copy(bookingWindowRules = listOf(seedRule)),
        )
        val saved = mutableListOf<List<BookingWindowRule>>()

        composeRule.setThemedContent {
            MerchantDetailScreen(
                profile = profile,
                onBack = {},
                onEdit = {},
                onUpdateStance = {},
                onToggleArchive = {},
                onSoftDelete = {},
                onUpdateBookingWindowRules = { saved += it },
                onLaunchChannel = {},
                onLaunchNoteUrl = {},
            )
        }

        composeRule.onNodeWithTag("detail_booking_rule_rule-seed_remove").performScrollTo().performClick()

        assertThat(saved).hasSize(1)
        assertThat(saved.single()).isEmpty()
    }

    @Test
    fun standalonePickupTime_clearsOpenAndCutoffWithClearButtonsAndSaves() {
        val base = TestFixtures.merchantProfile(id = "m-1", name = "家常小馆", stance = MerchantStance.TO_EXPLORE)
        val saved = mutableListOf<List<BookingWindowRule>>()

        composeRule.setThemedContent {
            MerchantDetailScreen(
                profile = base,
                onBack = {},
                onEdit = {},
                onUpdateStance = {},
                onToggleArchive = {},
                onSoftDelete = {},
                onUpdateBookingWindowRules = { saved += it },
                onLaunchChannel = {},
                onLaunchNoteUrl = {},
            )
        }

        composeRule.onNodeWithTag("detail_booking_rules_add").performScrollTo().performClick()
        composeRule.onNodeWithTag("rule_dialog_open_clear").performScrollTo().performClick()
        composeRule.onNodeWithTag("rule_dialog_cutoff_clear").performScrollTo().performClick()

        composeRule.onNodeWithTag("booking_rule_pickup_time").performScrollTo().performClick()
        composeRule.waitForTag("rule_dialog_time_picker").assertIsDisplayed()
        composeRule.onNodeWithTag("rule_dialog_time_picker_toggle_input").performClick()
        composeRule.waitForIdle()
        val timeInputs = composeRule.onAllNodes(hasSetTextAction(), useUnmergedTree = true)
        timeInputs[0].performTextReplacement("12")
        timeInputs[1].performTextReplacement("15")
        composeRule.onNodeWithTag("rule_dialog_time_picker_confirm").performClick()

        composeRule.onNodeWithTag("rule_dialog_preview")
            .performScrollTo()
            .assertTextContains("每天：取餐 12:15")

        composeRule.onNodeWithTag("rule_dialog_save").performClick()

        assertThat(saved).hasSize(1)
        val rule = saved.single().single()
        assertThat(rule.openMinuteOfDay).isNull()
        assertThat(rule.cutoffMinuteOfDay).isNull()
        assertThat(rule.pickupMinuteOfDay).isEqualTo(12 * 60 + 15)
    }

    @Test
    fun pickupTimeBeforeCutoff_showsValidationErrorAndBlocksSave() {
        val base = TestFixtures.merchantProfile(id = "m-1", name = "家常小馆", stance = MerchantStance.TO_EXPLORE)
        val saved = mutableListOf<List<BookingWindowRule>>()

        composeRule.setThemedContent {
            MerchantDetailScreen(
                profile = base,
                onBack = {},
                onEdit = {},
                onUpdateStance = {},
                onToggleArchive = {},
                onSoftDelete = {},
                onUpdateBookingWindowRules = { saved += it },
                onLaunchChannel = {},
                onLaunchNoteUrl = {},
            )
        }

        composeRule.onNodeWithTag("detail_booking_rules_add").performScrollTo().performClick()
        composeRule.onNodeWithTag("booking_rule_pickup_time").performScrollTo().performClick()
        composeRule.onNodeWithTag("rule_dialog_time_picker_toggle_input").performClick()
        composeRule.waitForIdle()
        var timeInputs = composeRule.onAllNodes(hasSetTextAction(), useUnmergedTree = true)
        timeInputs[0].performTextReplacement("10")
        timeInputs[1].performTextReplacement("30")
        composeRule.onNodeWithTag("rule_dialog_time_picker_confirm").performClick()

        composeRule.onNodeWithTag("rule_dialog_save").performClick()
        assertThat(saved).isEmpty()
        composeRule.onNodeWithTag("rule_dialog_error")
            .performScrollTo()
            .assertTextContains("常规取餐时刻不能早于截单时刻")

        composeRule.onNodeWithTag("booking_rule_pickup_time").performScrollTo().performClick()
        composeRule.onNodeWithTag("rule_dialog_time_picker_toggle_input").performClick()
        composeRule.waitForIdle()
        timeInputs = composeRule.onAllNodes(hasSetTextAction(), useUnmergedTree = true)
        timeInputs[0].performTextReplacement("11")
        timeInputs[1].performTextReplacement("30")
        composeRule.onNodeWithTag("rule_dialog_time_picker_confirm").performClick()

        composeRule.onNodeWithTag("rule_dialog_preview")
            .performScrollTo()
            .assertTextContains("每天：当天 09:00 开订 → 当天 11:00 截单 · 取餐 11:30")
        composeRule.onNodeWithTag("rule_dialog_save").performClick()

        assertThat(saved).hasSize(1)
        val rule = saved.single().single()
        assertThat(rule.openMinuteOfDay).isEqualTo(9 * 60)
        assertThat(rule.cutoffMinuteOfDay).isEqualTo(11 * 60)
        assertThat(rule.pickupMinuteOfDay).isEqualTo(11 * 60 + 30)
    }

    @Test
    fun editingStandalonePickupRule_preservesNullOpenAndCutoff_andRendersCardAndSummary() {
        val seedRule = BookingWindowRule(
            id = "r-pickup",
            slot = CampusMealSlot.LUNCH,
            repeat = BookingRepeat.DAILY,
            openMinuteOfDay = null,
            cutoffMinuteOfDay = null,
            pickupMinuteOfDay = 12 * 60 + 15,
        )
        val base = TestFixtures.merchantProfile(id = "m-1", name = "家常小馆", stance = MerchantStance.TO_EXPLORE)
        val profile = base.copy(
            merchant = base.merchant.copy(bookingWindowRules = listOf(seedRule)),
        )
        val saved = mutableListOf<List<BookingWindowRule>>()

        composeRule.setThemedContent {
            MerchantDetailScreen(
                profile = profile,
                onBack = {},
                onEdit = {},
                onUpdateStance = {},
                onToggleArchive = {},
                onSoftDelete = {},
                onUpdateBookingWindowRules = { saved += it },
                onLaunchChannel = {},
                onLaunchNoteUrl = {},
            )
        }

        composeRule.onNodeWithTag("detail_locked_rules_section").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("午餐 · 取餐 12:15", substring = true)
            .performScrollTo()
            .assertIsDisplayed()
        composeRule.onNode(
            hasTestTag("detail_booking_rule_r-pickup_card") and
                hasAnyDescendant(hasText("取餐 12:15", substring = true)),
        ).performScrollTo().assertIsDisplayed()

        composeRule.onNodeWithTag("detail_booking_rule_r-pickup_edit").performScrollTo().performClick()
        composeRule.onNodeWithTag("rule_dialog_preview")
            .performScrollTo()
            .assertTextContains("每天：取餐 12:15")
        composeRule.onNodeWithTag("rule_dialog_save").performClick()

        assertThat(saved).hasSize(1)
        val rule = saved.single().single()
        assertThat(rule.openMinuteOfDay).isNull()
        assertThat(rule.cutoffMinuteOfDay).isNull()
        assertThat(rule.pickupMinuteOfDay).isEqualTo(12 * 60 + 15)
    }
}
