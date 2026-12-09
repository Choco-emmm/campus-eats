package com.campuseats.ui.merchant

import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import com.campuseats.storage.CampusMealSlot
import com.campuseats.storage.MealBookingWindow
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
    fun lunchWindow_isShownAndClearFiresEmptyWindowCallback() {
        val base = TestFixtures.merchantProfile(id = "m-1", name = "家常小馆", stance = MerchantStance.TO_EXPLORE)
        val profile = base.copy(
            merchant = base.merchant.copy(
                lunchBookingWindow = MealBookingWindow(
                    openMinuteOfDay = 19 * 60,
                    cutoffMinuteOfDay = 10 * 60 + 30,
                    openDayOffset = 1,
                ),
            ),
        )
        val saved = mutableListOf<Pair<CampusMealSlot, MealBookingWindow>>()

        composeRule.setThemedContent {
            MerchantDetailScreen(
                profile = profile,
                onBack = {},
                onEdit = {},
                onUpdateStance = {},
                onToggleArchive = {},
                onSoftDelete = {},
                onUpdateBookingWindow = { slot, window -> saved += slot to window },
                onLaunchChannel = {},
                onLaunchNoteUrl = {},
            )
        }

        composeRule.onNodeWithText("午餐预订窗口").assertExists()
        composeRule.onNodeWithTag("detail_lunch_window_clear").performScrollTo().performClick()

        assertThat(saved).hasSize(1)
        assertThat(saved.first().first).isEqualTo(CampusMealSlot.LUNCH)
        assertThat(saved.first().second.isConfigured).isFalse()
    }

    @Test
    fun saveWindow_firesConfiguredCallbackForDinnerSlot() {
        val base = TestFixtures.merchantProfile(id = "m-1", name = "家常小馆", stance = MerchantStance.TO_EXPLORE)
        val saved = mutableListOf<Pair<CampusMealSlot, MealBookingWindow>>()

        composeRule.setThemedContent {
            MerchantDetailScreen(
                profile = base,
                onBack = {},
                onEdit = {},
                onUpdateStance = {},
                onToggleArchive = {},
                onSoftDelete = {},
                onUpdateBookingWindow = { slot, window -> saved += slot to window },
                onLaunchChannel = {},
                onLaunchNoteUrl = {},
            )
        }

        composeRule.onNodeWithTag("detail_dinner_window_open_input").performScrollTo().performTextInput("12:30")
        composeRule.onNodeWithTag("detail_dinner_window_cutoff_input").performScrollTo().performTextInput("14:30")
        composeRule.onNodeWithTag("detail_dinner_window_save").performScrollTo().performClick()

        assertThat(saved).hasSize(1)
        assertThat(saved.first().first).isEqualTo(CampusMealSlot.DINNER)
        assertThat(saved.first().second.openMinuteOfDay).isEqualTo(12 * 60 + 30)
        assertThat(saved.first().second.cutoffMinuteOfDay).isEqualTo(14 * 60 + 30)
    }
}
