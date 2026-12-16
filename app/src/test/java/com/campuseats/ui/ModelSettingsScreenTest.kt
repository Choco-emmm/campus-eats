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
import com.campuseats.core.BalanceRefreshState
import com.campuseats.core.AccountBalance
import com.campuseats.core.ConnectionFailureReason
import com.campuseats.core.ConnectionTestResult
import com.campuseats.core.ModelServicePresets
import com.campuseats.core.UsagePricing
import com.campuseats.core.UsageThresholdConfig
import com.campuseats.core.UsageThresholdType
import com.campuseats.core.VisionMode
import com.campuseats.core.VisionProbeOutcome
import com.campuseats.core.VisionSupport
import com.campuseats.parser.AiModule
import com.campuseats.parser.TokenUsage
import com.campuseats.testutil.waitForTag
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
        onSave: (url: String, model: String, key: String, done: (Boolean) -> Unit) -> Unit =
            { _, _, _, done -> done(true) },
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
        todayUsage: Map<AiModule, TokenUsage> = emptyMap(),
        monthUsage: Map<AiModule, TokenUsage> = emptyMap(),
        pricing: UsagePricing = UsagePricing("", ""),
        threshold: UsageThresholdConfig = UsageThresholdConfig(UsageThresholdType.NONE, ""),
        balanceState: BalanceRefreshState = BalanceRefreshState.Idle,
        thresholdExceeded: Boolean = false,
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
                todayUsage = todayUsage,
                monthUsage = monthUsage,
                pricing = pricing,
                threshold = threshold,
                balanceState = balanceState,
                thresholdExceeded = thresholdExceeded,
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
        render(onSave = { url, model, key, _ -> saved = Triple(url, model, key) })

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
    fun successfulConnection_promptsUntilSaved_andEditingInvalidatesResult() {
        render(
            initialBaseUrl = "https://example.com/v1",
            initialModelName = "demo",
            onTestConnection = { _, _, _, done -> done(ConnectionTestResult.Success(494L)) },
        )
        composeRule.onNodeWithTag("model_key").performTextInput("test-key")
        composeRule.onNodeWithTag("model_test_connection").performScrollTo().performClick()
        val prompt = composeRule.onNodeWithText("连接成功，请点击保存配置")
        val saved = composeRule.onNodeWithText("配置已保存")
        prompt.performScrollTo().assertIsDisplayed()
        saved.assertDoesNotExist()

        composeRule.onNodeWithTag("model_save").performScrollTo().performClick()
        saved.performScrollTo().assertIsDisplayed()
        prompt.assertDoesNotExist()

        composeRule.onNodeWithTag("model_model").performScrollTo().performTextInput("-new")
        saved.assertDoesNotExist()
        composeRule.onNodeWithTag("model_connection_result").assertDoesNotExist()
    }

    @Test
    fun delayedCallbacks_doNotConfirmNewerEdits_orFailedSaves() {
        lateinit var finishTest: (ConnectionTestResult) -> Unit
        lateinit var finishSave: (Boolean) -> Unit
        render(
            initialBaseUrl = "https://example.com/v1",
            initialModelName = "demo",
            initialKeyConfigured = true,
            onTestConnection = { _, _, _, done -> finishTest = done },
            onSave = { _, _, _, done -> finishSave = done },
        )
        val saved = composeRule.onNodeWithText("配置已保存")
        saved.assertExists()
        composeRule.onNodeWithTag("model_test_connection").performScrollTo().performClick()
        composeRule.onNodeWithTag("model_model").performScrollTo().performTextInput("-new")
        composeRule.runOnIdle { finishTest(ConnectionTestResult.Success(494L)) }
        composeRule.onNodeWithTag("model_connection_result").assertDoesNotExist()

        val save = composeRule.onNodeWithTag("model_save")
        save.performScrollTo().performClick()
        saved.assertDoesNotExist()
        composeRule.runOnIdle { finishSave(false) }
        composeRule.onNodeWithTag("model_error").assertExists()
        saved.assertDoesNotExist()

        save.performScrollTo().performClick()
        composeRule.onNodeWithTag("model_key").performScrollTo().performTextInput("replacement")
        composeRule.runOnIdle { finishSave(true) }
        saved.assertDoesNotExist()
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
        render(onSave = { url, model, key, _ -> saved = Triple(url, model, key) })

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
        render(onSave = { url, model, key, _ -> saved = Triple(url, model, key) })

        composeRule.onNodeWithTag("model_save").performScrollTo().performClick()
        composeRule.waitForTag("model_error").assertIsDisplayed()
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
        composeRule.waitForTag("vision_privacy_confirm").assertIsDisplayed()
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
        composeRule.waitForTag("vision_privacy_confirm").assertIsDisplayed()
        assertThat(modes).isEmpty()
    }

    @Test
    fun usageCard_showsTodayMonthTotalsAndPerModuleSplit() {
        render(
            todayUsage = mapOf(
                AiModule.NOTIFY_HOSTED to TokenUsage(10, 5, 15),
                AiModule.VISION to TokenUsage(20, 10, 30),
            ),
            monthUsage = mapOf(
                AiModule.NOTIFY_HOSTED to TokenUsage(100, 50, 150),
                AiModule.DAILY_RECOMMENDATION to TokenUsage(200, 100, 300),
            ),
            balanceState = BalanceRefreshState.Unsupported,
        )

        composeRule.onNodeWithText("今日合计 45 · 本月合计 450").assertIsDisplayed()
        composeRule.onNodeWithText("通知托管：今日 15 · 本月 150").assertIsDisplayed()
        composeRule.onNodeWithText("识图：今日 30 · 本月 0").assertIsDisplayed()
        composeRule.onNodeWithText("每日推荐：今日 0 · 本月 300").assertIsDisplayed()
    }

    @Test
    fun usageCard_enteredPrices_showEstimatedCostMatchingFormula() {
        render(
            monthUsage = mapOf(
                AiModule.DAILY_RECOMMENDATION to TokenUsage(1_000_000, 500_000, 1_500_000),
            ),
            pricing = UsagePricing("2", "8"),
            balanceState = BalanceRefreshState.Unsupported,
        )

        // 1,000,000 输入 @ 2 元/百万 + 500,000 输出 @ 8 元/百万 = 6.00 元。
        assertThat(tagText("usage_month_cost")).contains("¥6.00")
    }

    @Test
    fun thresholdWarning_showsWithoutBlockingSave() {
        render(thresholdExceeded = true, balanceState = BalanceRefreshState.Unsupported)

        composeRule.onNodeWithTag("usage_threshold_warning").assertIsDisplayed()
        composeRule.onNodeWithTag("model_save").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun unsupportedProvider_hidesBalanceColumnWithoutError() {
        render(balanceState = BalanceRefreshState.Unsupported)

        composeRule.onNodeWithTag("balance_refresh").assertDoesNotExist()
        composeRule.onNodeWithTag("balance_value").assertDoesNotExist()
        composeRule.onNodeWithTag("balance_failure").assertDoesNotExist()
    }

    @Test
    fun balanceFailure_showsFallbackHint_keepsLocalUsageData() {
        render(
            todayUsage = mapOf(AiModule.VISION to TokenUsage(30, 10, 40)),
            monthUsage = mapOf(AiModule.VISION to TokenUsage(300, 100, 400)),
            balanceState = BalanceRefreshState.Failure("网络不可达，余额暂不可用"),
        )

        composeRule.onNodeWithTag("balance_failure").assertIsDisplayed()
        assertThat(tagText("balance_failure")).contains("网络不可达")
        composeRule.onNodeWithText("今日合计 40 · 本月合计 400").assertIsDisplayed()
    }

    @Test
    fun balanceSuccess_showsAccountBalance() {
        render(balanceState = BalanceRefreshState.Success(AccountBalance("CNY", "110.00")))

        composeRule.onNodeWithTag("balance_value").assertIsDisplayed()
        assertThat(tagText("balance_value")).contains("110.00")
    }

    @Test
    fun balanceCooldown_showsHintWithoutRefresh() {
        render(balanceState = BalanceRefreshState.Cooldown)

        composeRule.onNodeWithTag("balance_cooldown").assertIsDisplayed()
    }

    private fun tagText(tag: String): String =
        composeRule.onNodeWithTag(tag).fetchSemanticsNode()
            .config[SemanticsProperties.Text].joinToString("") { it.text }
}
