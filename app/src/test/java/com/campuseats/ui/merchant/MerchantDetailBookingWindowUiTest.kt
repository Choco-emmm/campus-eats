package com.campuseats.ui.merchant

import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import com.campuseats.storage.BookingRepeat
import com.campuseats.storage.BookingWindowRule
import com.campuseats.storage.CampusMealSlot
import com.campuseats.storage.MerchantStance
import com.campuseats.testutil.TestFixtures
import com.campuseats.testutil.setThemedContent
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
    fun addLunchDailyRule_firesRuleCallback() {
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
        composeRule.onNodeWithTag("rule_dialog_slot_lunch").performClick()
        composeRule.onNodeWithTag("rule_dialog_open_input").performTextInput("11:00")
        composeRule.onNodeWithTag("rule_dialog_cutoff_input").performTextInput("12:30")
        composeRule.onNodeWithTag("rule_dialog_save").performClick()

        assertThat(saved).hasSize(1)
        val rule = saved.single().single()
        assertThat(rule.slot).isEqualTo(CampusMealSlot.LUNCH)
        assertThat(rule.repeat).isEqualTo(BookingRepeat.DAILY)
        assertThat(rule.openMinuteOfDay).isEqualTo(11 * 60)
        assertThat(rule.cutoffMinuteOfDay).isEqualTo(12 * 60 + 30)
    }

    @Test
    fun weeklyRule_picksWeekdaysAndPersists() {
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
        composeRule.onNodeWithTag("rule_dialog_open_input").performTextInput("18:00")
        composeRule.onNodeWithTag("rule_dialog_cutoff_input").performTextInput("19:30")
        composeRule.onNodeWithTag("rule_dialog_save").performClick()

        assertThat(saved).hasSize(1)
        val rule = saved.single().single()
        assertThat(rule.repeat).isEqualTo(BookingRepeat.WEEKLY)
        assertThat(rule.weekDays).containsExactly(1)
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
}
