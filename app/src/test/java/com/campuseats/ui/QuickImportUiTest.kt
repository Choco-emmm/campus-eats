package com.campuseats.ui

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import com.campuseats.ui.capture.EatQuickCaptureBar
import com.campuseats.ui.capture.QuickImportDialog
import com.google.common.truth.Truth.assertThat
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class QuickImportUiTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun eatBarExposesQuickImportEntry() {
        var opened = false

        composeRule.setContent {
            EatQuickCaptureBar(onPickImage = {}, onQuickImport = { opened = true })
        }

        composeRule.onNodeWithTag("eat_quick_import").assertIsDisplayed().performClick()
        assertThat(opened).isTrue()
    }

    @Test
    fun dialogParsesPastedCommandReusingShareImport() {
        var parsed: String? = null
        var manual = false

        composeRule.setContent {
            QuickImportDialog(
                onDismiss = {},
                onParse = { parsed = it },
                onCreateManually = { manual = true },
            )
        }

        composeRule.onNodeWithTag("quick_import_input")
            .performTextInput("【微店】吐司店 周五 20:00 截单 https://weidian.com/?userid=toast")
        composeRule.onNodeWithTag("quick_import_parse").performClick()

        assertThat(parsed).contains("weidian.com/?userid=toast")
        assertThat(manual).isFalse()
    }

    @Test
    fun dialogFallsBackToManualMerchantCreation() {
        var manual = false

        composeRule.setContent {
            QuickImportDialog(
                onDismiss = {},
                onParse = {},
                onCreateManually = { manual = true },
            )
        }

        composeRule.onNodeWithTag("quick_import_manual").performClick()
        assertThat(manual).isTrue()
    }
}
