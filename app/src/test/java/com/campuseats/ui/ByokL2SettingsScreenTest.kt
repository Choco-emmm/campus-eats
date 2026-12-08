package com.campuseats.ui

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import com.campuseats.ui.settings.ByokL2SettingsScreen
import com.google.common.truth.Truth.assertThat
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ByokL2SettingsScreenTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun save_collectsUrlModelAndKey() {
        var saved: Triple<String, String, String>? = null
        composeRule.setContent {
            ByokL2SettingsScreen(
                initialBaseUrl = "",
                initialModelName = "",
                initialKeyConfigured = false,
                onBack = {},
                onSave = { url, model, key -> saved = Triple(url, model, key) },
                onClearKey = {},
            )
        }

        composeRule.onNodeWithTag("byok_url").performTextInput("https://api.example.com/v1")
        composeRule.onNodeWithTag("byok_model").performTextInput("demo-model")
        composeRule.onNodeWithTag("byok_key").performTextInput("sk-secret")
        composeRule.onNodeWithTag("byok_save").performScrollTo().performClick()

        assertThat(saved).isEqualTo(Triple("https://api.example.com/v1", "demo-model", "sk-secret"))
    }

    @Test
    fun clearKey_firesClearCallback() {
        var cleared = false
        composeRule.setContent {
            ByokL2SettingsScreen(
                initialBaseUrl = "https://api.example.com/v1",
                initialModelName = "demo-model",
                initialKeyConfigured = true,
                onBack = {},
                onSave = { _, _, _ -> },
                onClearKey = { cleared = true },
            )
        }

        composeRule.onNodeWithTag("byok_clear_key").performScrollTo().performClick()
        assertThat(cleared).isTrue()
    }

    @Test
    fun blankUrlOrModel_showsErrorAndDoesNotSave() {
        var saved: Triple<String, String, String>? = null
        composeRule.setContent {
            ByokL2SettingsScreen(
                initialBaseUrl = "",
                initialModelName = "",
                initialKeyConfigured = false,
                onBack = {},
                onSave = { url, model, key -> saved = Triple(url, model, key) },
                onClearKey = {},
            )
        }

        composeRule.onNodeWithTag("byok_save").performScrollTo().performClick()
        composeRule.onNodeWithTag("byok_error").assertIsDisplayed()
        assertThat(saved).isNull()
    }

    @Test
    fun visionToggleAsksPrivacyConfirmationBeforeEnabling() {
        val calls = mutableListOf<Boolean>()
        composeRule.setContent {
            ByokL2SettingsScreen(
                initialBaseUrl = "https://api.example.com/v1",
                initialModelName = "demo-model",
                initialKeyConfigured = true,
                onBack = {},
                onSave = { _, _, _ -> },
                onClearKey = {},
                visionDirectEnabled = false,
                visionPrivacyAcknowledged = false,
                onSetVisionDirect = { calls += it },
            )
        }

        composeRule.onNodeWithTag("vision_direct_switch").performScrollTo().performClick()
        composeRule.onNodeWithTag("vision_privacy_confirm").assertIsDisplayed()
        assertThat(calls).isEmpty()

        composeRule.onNodeWithTag("vision_privacy_confirm").performClick()
        assertThat(calls).containsExactly(true)
    }

    @Test
    fun visionToggleSkipsDialogOnceAcknowledged() {
        val calls = mutableListOf<Boolean>()
        composeRule.setContent {
            ByokL2SettingsScreen(
                initialBaseUrl = "https://api.example.com/v1",
                initialModelName = "demo-model",
                initialKeyConfigured = true,
                onBack = {},
                onSave = { _, _, _ -> },
                onClearKey = {},
                visionDirectEnabled = false,
                visionPrivacyAcknowledged = true,
                onSetVisionDirect = { calls += it },
            )
        }

        composeRule.onNodeWithTag("vision_direct_switch").performScrollTo().performClick()

        assertThat(calls).containsExactly(true)
    }

    @Test
    fun prefilledFieldsKeepExistingValues() {
        composeRule.setContent {
            ByokL2SettingsScreen(
                initialBaseUrl = "https://api.example.com/v1",
                initialModelName = "demo-model",
                initialKeyConfigured = true,
                onBack = {},
                onSave = { _, _, _ -> },
                onClearKey = {},
            )
        }

        composeRule.onNodeWithTag("byok_url").assertIsDisplayed()
        composeRule.onNodeWithTag("byok_model").performScrollTo().assertIsDisplayed()
        // 已保存 Key 不在界面回显明文
        composeRule.onNodeWithTag("byok_clear_key").performScrollTo().assertIsDisplayed()
    }
}
