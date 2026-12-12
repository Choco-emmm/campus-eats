package com.campuseats.ui.capture

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import com.campuseats.capture.CaptureKind
import com.campuseats.capture.CaptureRedirect
import com.campuseats.capture.ContextHint
import com.google.common.truth.Truth.assertThat
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class SmartCaptureBarsUiTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun redirectBannerIsVisibleAndSwitchBackIsClickable() {
        var switchedBack = false
        var dismissed = false
        val redirect = CaptureRedirect(
            target = CaptureKind.ORDER,
            originalHint = ContextHint.GROUP_BUY,
        )

        composeRule.setContent {
            CaptureRedirectBanner(
                redirect = redirect,
                onSwitchBack = { switchedBack = true },
                onDismiss = { dismissed = true },
            )
        }

        composeRule.onNodeWithTag("capture_redirect_banner").assertIsDisplayed()
        composeRule.onNodeWithTag("capture_redirect_switch").performClick()
        assertThat(switchedBack).isTrue()

        composeRule.onNodeWithTag("capture_redirect_dismiss").performClick()
        assertThat(dismissed).isTrue()
    }

    @Test
    fun kindPickerRowExposesAllFourCaptureKinds() {
        val picked = mutableStateOf<CaptureKind?>(null)

        composeRule.setContent {
            KindPickerRow(onPick = { picked.value = it })
        }

        composeRule.onNodeWithTag("capture_kind_picker").assertIsDisplayed()
        CaptureKind.entries.forEach { kind ->
            composeRule.onNodeWithTag("capture_kind_${kind.name.lowercase()}").assertIsDisplayed()
        }

        composeRule.onNodeWithTag("capture_kind_favorites").performClick()
        assertThat(picked.value).isEqualTo(CaptureKind.FAVORITES)
    }
}
