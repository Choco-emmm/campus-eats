package com.campuseats.ui

import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import com.campuseats.core.ConnectionFailureReason
import com.campuseats.core.ConnectionTestResult
import com.campuseats.core.ModelServicePresets
import com.campuseats.core.VisionMode
import com.campuseats.core.VisionProbeOutcome
import com.campuseats.core.VisionSupport
import com.campuseats.ui.settings.ModelSettingsScreen
import com.google.common.truth.Truth.assertThat
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ModelSettingsScreenTest {

    @get:Rule
    val composeRule = createComposeRule()

    private fun render(
        initialBaseUrl: String = "",
        initialModelName: String = "",
        initialKeyConfigured: Boolean = false,
        initialVisionSupport: VisionSupport? = null,
        initialVisionOverride: VisionSupport? = null,
        initialVisionMode: VisionMode = VisionMode.AUTO,
        visionPrivacyAcknowledged: Boolean = true,
        onSave: (url: String, model: String, key: String) -> Unit = { _, _, _ -> },
        onClearKey: () -> Unit = {},
        onSetVisionMode: (VisionMode) -> Unit = {},
        onAcknowledgePrivacy: () -> Unit = {},
        onTestConnection: (
            url: String, model: String, key: String?,
            onResult: (ConnectionTestResult) -> Unit,
        ) -> Unit = { _, _, _, _ -> },
        onTestVision: (
            url: String, model: String, key: String?,
            onResult: (VisionProbeOutcome) -> Unit,
        ) -> Unit = { _, _, _, _ -> },
        onSetVisionOverride: (
            url: String, model: String, key: String?, support: VisionSupport?,
        ) -> Unit = { _, _, _, _ -> },
    ) {
        composeRule.setContent {
            ModelSettingsScreen(
                initialBaseUrl = initialBaseUrl,
                initialModelName = initialModelName,
                initialKeyConfigured = initialKeyConfigured,
                initialVisionSupport = initialVisionSupport,
                initialVisionOverride = initialVisionOverride,
                initialVisionMode = initialVisionMode,
                visionPrivacyAcknowledged = visionPrivacyAcknowledged,
                onSetVisionMode = onSetVisionMode,
                onAcknowledgePrivacy = onAcknowledgePrivacy,
                onBack = {},
                onSave = onSave,
                onClearKey = onClearKey,
                onTestConnection = onTestConnection,
                onTestVision = onTestVision,
                onSetVisionOverride = onSetVisionOverride,
            )
        }
    }

    @Test
    fun titleIsAiModelSettings_withoutLegacyOrInternalCopy() {
        render()

        composeRule.onNodeWithText("AI 模型设置").assertIsDisplayed()
        composeRule.onNodeWithText("AI 辅助解析").assertDoesNotExist()
        assertThat(composeRule.onAllNodes(hasText("BYOK", substring = true, ignoreCase = true)).fetchSemanticsNodes()).isEmpty()
        assertThat(composeRule.onAllNodes(hasText("L1", substring = true, ignoreCase = true)).fetchSemanticsNodes()).isEmpty()
        assertThat(composeRule.onAllNodes(hasText("L2", substring = true, ignoreCase = true)).fetchSemanticsNodes()).isEmpty()
    }

    @Test
    fun presetSelectionFillsUrlAndModel_withoutPrefillingKey() {
        var saved: Triple<String, String, String>? = null
        render(onSave = { url, model, key -> saved = Triple(url, model, key) })

        val deepseek = ModelServicePresets.ALL.first { it.id == "deepseek" }
        composeRule.onNodeWithTag("model_preset_${deepseek.id}").performScrollTo().performClick()
        composeRule.onNodeWithTag("model_key").performTextInput("sk-typed-key")
        composeRule.onNodeWithTag("model_save").performScrollTo().performClick()

        assertThat(saved).isEqualTo(Triple(deepseek.baseUrl, deepseek.defaultModel, "sk-typed-key"))
    }

    @Test
    fun testConnection_submitsCurrentUnsavedFormFields() {
        val submitted = mutableListOf<Triple<String, String, String?>>()
        render(
            initialBaseUrl = "https://saved.example/v1",
            initialModelName = "saved-model",
            initialKeyConfigured = true,
            onTestConnection = { url, model, key, onResult ->
                submitted += Triple(url, model, key)
                onResult(ConnectionTestResult.Success(0L))
            },
        )

        composeRule.onNodeWithTag("model_url").performTextClearance()
        composeRule.onNodeWithTag("model_url").performTextInput("https://unsaved.example/v1")
        composeRule.onNodeWithTag("model_model").performTextClearance()
        composeRule.onNodeWithTag("model_model").performTextInput("unsaved-model")
        composeRule.onNodeWithTag("model_key").performTextInput("sk-unsaved")
        composeRule.onNodeWithTag("model_test_connection").performScrollTo().performClick()

        assertThat(submitted).containsExactly(
            Triple("https://unsaved.example/v1", "unsaved-model", "sk-unsaved"),
        )
        composeRule.onNodeWithTag("model_connection_result").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun testConnection_failureShowsReasonWithoutEchoingKey() {
        val typedKey = "sk-secret-xyz"
        render(
            onTestConnection = { _, _, _, onResult ->
                onResult(ConnectionTestResult.Failure(ConnectionFailureReason.AUTH_FAILED, "鉴权失败：API Key 无效或已过期", 0L))
            },
        )

        composeRule.onNodeWithTag("model_url").performTextInput("https://api.example.com/v1")
        composeRule.onNodeWithTag("model_model").performTextInput("demo-model")
        composeRule.onNodeWithTag("model_key").performTextInput(typedKey)
        composeRule.onNodeWithTag("model_test_connection").performScrollTo().performClick()

        val resultNode = composeRule.onNodeWithTag("model_connection_result").performScrollTo().fetchSemanticsNode()
        val resultText = resultNode.config[SemanticsProperties.Text].joinToString("") { it.text }
        assertThat(resultText).contains("鉴权失败")
        assertThat(resultText).doesNotContain(typedKey)
    }

    @Test
    fun testVision_supportedShowsLabel() = assertVisionLabel(VisionSupport.SUPPORTED, "支持识图")

    @Test
    fun testVision_notSupportedShowsLabel() = assertVisionLabel(VisionSupport.NOT_SUPPORTED, "不支持识图")

    @Test
    fun testVision_unknownShowsLabel() = assertVisionLabel(VisionSupport.UNKNOWN, "识图能力未知")

    @Test
    fun overrideNotSupportedChip_firesCallbackWithMarker() {
        val submitted = mutableListOf<Triple<String, String, VisionSupport?>>()
        render(
            onSetVisionOverride = { url, model, _, support ->
                submitted += Triple(url, model, support)
            },
        )

        composeRule.onNodeWithTag("model_url").performTextInput("https://api.example.com/v1")
        composeRule.onNodeWithTag("model_model").performTextInput("demo-model")
        composeRule.onNodeWithTag("model_key").performTextInput("sk-typed")
        composeRule.onNodeWithTag("model_vision_override_not_supported").performScrollTo().performClick()

        assertThat(submitted).containsExactly(
            Triple("https://api.example.com/v1", "demo-model", VisionSupport.NOT_SUPPORTED),
        )
    }

    @Test
    fun overrideClearChip_firesNullCallback() {
        val submitted = mutableListOf<Triple<String, String, VisionSupport?>>()
        render(
            initialVisionOverride = VisionSupport.SUPPORTED,
            onSetVisionOverride = { url, model, _, support ->
                submitted += Triple(url, model, support)
            },
        )

        composeRule.onNodeWithTag("model_url").performTextInput("https://api.example.com/v1")
        composeRule.onNodeWithTag("model_model").performTextInput("demo-model")
        composeRule.onNodeWithTag("model_vision_override_clear").performScrollTo().performClick()

        assertThat(submitted).containsExactly(
            Triple("https://api.example.com/v1", "demo-model", null),
        )
    }

    private fun assertVisionLabel(support: VisionSupport, expectedLabel: String) {
        render(
            onTestVision = { _, _, _, onResult ->
                onResult(VisionProbeOutcome(support = support, cached = false))
            },
        )

        composeRule.onNodeWithTag("model_url").performTextInput("https://api.example.com/v1")
        composeRule.onNodeWithTag("model_model").performTextInput("demo-model")
        composeRule.onNodeWithTag("model_test_vision").performScrollTo().performClick()

        val resultNode = composeRule.onNodeWithTag("model_vision_result").performScrollTo().fetchSemanticsNode()
        val resultText = resultNode.config[SemanticsProperties.Text].joinToString("") { it.text }
        assertThat(resultText).isEqualTo(expectedLabel)
    }

    @Test
    fun save_collectsUrlModelAndKey() {
        var saved: Triple<String, String, String>? = null
        render(onSave = { url, model, key -> saved = Triple(url, model, key) })

        composeRule.onNodeWithTag("model_url").performTextInput("https://api.example.com/v1")
        composeRule.onNodeWithTag("model_model").performTextInput("demo-model")
        composeRule.onNodeWithTag("model_key").performTextInput("sk-secret")
        composeRule.onNodeWithTag("model_save").performScrollTo().performClick()

        assertThat(saved).isEqualTo(Triple("https://api.example.com/v1", "demo-model", "sk-secret"))
    }

    @Test
    fun clearKey_firesClearCallback() {
        var cleared = false
        render(
            initialBaseUrl = "https://api.example.com/v1",
            initialModelName = "demo-model",
            initialKeyConfigured = true,
            onClearKey = { cleared = true },
        )

        composeRule.onNodeWithTag("model_clear_key").performScrollTo().performClick()
        assertThat(cleared).isTrue()
    }

    @Test
    fun blankUrlOrModel_showsErrorAndDoesNotSave() {
        var saved: Triple<String, String, String>? = null
        render(onSave = { url, model, key -> saved = Triple(url, model, key) })

        composeRule.onNodeWithTag("model_save").performScrollTo().performClick()
        composeRule.onNodeWithTag("model_error").assertIsDisplayed()
        assertThat(saved).isNull()
    }

    @Test
    fun aiOnlyTierAsksPrivacyConfirmationBeforeApplying() {
        val modes = mutableListOf<VisionMode>()
        var acknowledgements = 0
        render(
            initialBaseUrl = "https://api.example.com/v1",
            initialModelName = "demo-model",
            initialKeyConfigured = true,
            initialVisionMode = VisionMode.AUTO,
            visionPrivacyAcknowledged = false,
            onSetVisionMode = { modes += it },
            onAcknowledgePrivacy = { acknowledgements += 1 },
        )

        composeRule.onNodeWithTag("vision_mode_AI_ONLY").performScrollTo().performClick()
        composeRule.onNodeWithTag("vision_privacy_confirm").assertIsDisplayed()
        assertThat(modes).isEmpty()

        composeRule.onNodeWithTag("vision_privacy_confirm").performClick()
        assertThat(modes).containsExactly(VisionMode.AI_ONLY)
        assertThat(acknowledgements).isEqualTo(1)
    }

    @Test
    fun aiOnlyTierSkipsDialogOnceAcknowledged() {
        val modes = mutableListOf<VisionMode>()
        render(
            initialBaseUrl = "https://api.example.com/v1",
            initialModelName = "demo-model",
            initialKeyConfigured = true,
            initialVisionMode = VisionMode.AUTO,
            visionPrivacyAcknowledged = true,
            onSetVisionMode = { modes += it },
        )

        composeRule.onNodeWithTag("vision_mode_AI_ONLY").performScrollTo().performClick()

        assertThat(modes).containsExactly(VisionMode.AI_ONLY)
    }

    @Test
    fun offlineTierNeverRequiresPrivacyConfirmation() {
        val modes = mutableListOf<VisionMode>()
        var acknowledgements = 0
        render(
            initialVisionMode = VisionMode.AUTO,
            visionPrivacyAcknowledged = false,
            onSetVisionMode = { modes += it },
            onAcknowledgePrivacy = { acknowledgements += 1 },
        )

        composeRule.onNodeWithTag("vision_mode_OFFLINE_ONLY").performScrollTo().performClick()

        assertThat(modes).containsExactly(VisionMode.OFFLINE_ONLY)
        assertThat(acknowledgements).isEqualTo(0)
        composeRule.onNodeWithTag("vision_privacy_confirm").assertDoesNotExist()
    }

    @Test
    fun autoTierAsksConfirmationBeforeApplyingWhenNotAcknowledged() {
        val modes = mutableListOf<VisionMode>()
        render(
            initialVisionMode = VisionMode.OFFLINE_ONLY,
            visionPrivacyAcknowledged = false,
            onSetVisionMode = { modes += it },
        )

        composeRule.onNodeWithTag("vision_mode_AUTO").performScrollTo().performClick()
        composeRule.onNodeWithTag("vision_privacy_confirm").assertIsDisplayed()
        assertThat(modes).isEmpty()
    }
}
