package com.campuseats.ui.settings

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.campuseats.core.AppContainer
import com.campuseats.core.BalanceProviders
import com.campuseats.core.BalanceRefreshState
import com.campuseats.core.ModelProbeForm
import com.campuseats.core.UsagePricing
import com.campuseats.core.UsageThresholdConfig
import com.campuseats.core.VisionSupport
import com.campuseats.parser.AiModule
import com.campuseats.parser.TokenUsage
import com.campuseats.storage.UserPreferences
import com.campuseats.storage.db.AiEgressAuditLog
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

@Composable
internal fun ModelSettingsHost(
    container: AppContainer,
    scope: CoroutineScope,
    preferences: UserPreferences,
    aiAuditLogs: List<AiEgressAuditLog>,
    todayUsage: Map<AiModule, TokenUsage>,
    monthUsage: Map<AiModule, TokenUsage>,
    onBack: () -> Unit,
    showMessage: (String) -> Unit,
) {
    var keyConfigured by remember { mutableStateOf(container.l2SecretStore.read() != null) }
    val savedKey = container.l2SecretStore.read()
    val initialVisionSupport by produceState<VisionSupport?>(
        initialValue = null,
        preferences.l2BaseUrl,
        preferences.l2ModelName,
        savedKey,
    ) {
        value = container.modelSettingsProbeService.effectiveVision(
            preferences.l2BaseUrl,
            preferences.l2ModelName,
            savedKey,
        )
    }
    val initialVisionOverride by produceState<VisionSupport?>(
        initialValue = null,
        preferences.l2BaseUrl,
        preferences.l2ModelName,
        savedKey,
    ) {
        value = container.modelSettingsProbeService.currentOverride(
            preferences.l2BaseUrl,
            preferences.l2ModelName,
            savedKey,
        )
    }
    val balanceProvider = BalanceProviders.forBaseUrl(preferences.l2BaseUrl)
    var balanceState by remember {
        mutableStateOf<BalanceRefreshState>(
            if (balanceProvider == null) BalanceRefreshState.Unsupported else BalanceRefreshState.Idle,
        )
    }
    var thresholdExceeded by remember { mutableStateOf(false) }

    LaunchedEffect(preferences.l2BaseUrl, keyConfigured) {
        val provider = balanceProvider
        if (provider == null) {
            balanceState = BalanceRefreshState.Unsupported
            return@LaunchedEffect
        }
        if (!keyConfigured) {
            balanceState = BalanceRefreshState.Idle
            return@LaunchedEffect
        }
        balanceState = BalanceRefreshState.Loading
        balanceState = container.accountBalanceService.refresh(
            provider,
            container.l2SecretStore.read(),
        )
    }

    LaunchedEffect(
        monthUsage,
        preferences.usageInputPricePerMillionTokens,
        preferences.usageOutputPricePerMillionTokens,
        preferences.usageThresholdType,
        preferences.usageThresholdValue,
    ) {
        val pricing = UsagePricing(
            preferences.usageInputPricePerMillionTokens,
            preferences.usageOutputPricePerMillionTokens,
        )
        val threshold = UsageThresholdConfig(
            preferences.usageThresholdType,
            preferences.usageThresholdValue,
        )
        val aggregated = TokenUsage(
            promptTokens = monthUsage.values.sumOf { it.promptTokens },
            completionTokens = monthUsage.values.sumOf { it.completionTokens },
            totalTokens = monthUsage.values.sumOf { it.totalTokens },
        )
        thresholdExceeded = container.usageThresholdReminder.evaluate(
            aggregated,
            pricing,
            threshold,
        )
    }
    ModelSettingsScreen(
        initialBaseUrl = preferences.l2BaseUrl,
        initialModelName = preferences.l2ModelName,
        initialKeyConfigured = keyConfigured,
        initialVisionSupport = initialVisionSupport,
        initialVisionOverride = initialVisionOverride,
        initialVisionMode = preferences.visionMode,
        visionPrivacyAcknowledged = preferences.visionPrivacyAcknowledged,
        onSetVisionMode = { mode ->
            scope.launch {
                container.preferencesRepository.setVisionMode(mode)
                showMessage("已切换到「${mode.label}」识图")
            }
        },
        onAcknowledgePrivacy = {
            scope.launch {
                container.preferencesRepository.markVisionPrivacyAcknowledged()
            }
        },
        onBack = onBack,
        onSave = { url, model, key, onResult ->
            scope.launch {
                val result = runCatching {
                    container.preferencesRepository.updateL2Config(url, model)
                    if (key.isNotBlank()) container.l2SecretStore.write(key)
                }.onSuccess {
                    keyConfigured = true
                    showMessage("AI 模型设置已保存")
                }
                onResult(result.isSuccess)
            }
        },
        onClearKey = {
            container.l2SecretStore.clear()
            keyConfigured = false
            showMessage("已清除本机 API Key")
        },
        onTestConnection = { url, model, key, onResult ->
            scope.launch {
                val resolvedKey = key ?: container.l2SecretStore.read()
                onResult(
                    container.modelSettingsProbeService.testConnection(
                        ModelProbeForm(url, model, resolvedKey),
                    ),
                )
            }
        },
        onTestVision = { url, model, key, onResult ->
            scope.launch {
                val resolvedKey = key ?: container.l2SecretStore.read()
                onResult(
                    container.modelSettingsProbeService.testVision(
                        ModelProbeForm(url, model, resolvedKey),
                    ),
                )
            }
        },
        onSetVisionOverride = { url, model, key, support ->
            scope.launch {
                val resolvedKey = key ?: container.l2SecretStore.read()
                container.modelSettingsProbeService.setVisionOverride(
                    url,
                    model,
                    resolvedKey,
                    support,
                )
            }
        },
        initialAiRedactBeforeSend = preferences.aiRedactBeforeSend,
        onSetAiRedactBeforeSend = { enabled ->
            scope.launch {
                container.preferencesRepository.setAiRedactBeforeSend(enabled)
            }
        },
        initialAiIncludeMerchantNotes = preferences.aiIncludeMerchantNotes,
        onSetAiIncludeMerchantNotes = { enabled ->
            scope.launch {
                container.preferencesRepository.setAiIncludeMerchantNotes(enabled)
            }
        },
        aiAuditLogs = aiAuditLogs,
        onClearAiAudit = {
            scope.launch {
                container.aiEgressAuditRepository.clearAll()
                showMessage("已清空 AI 外发审计记录")
            }
        },
        todayUsage = todayUsage,
        monthUsage = monthUsage,
        pricing = UsagePricing(
            preferences.usageInputPricePerMillionTokens,
            preferences.usageOutputPricePerMillionTokens,
        ),
        threshold = UsageThresholdConfig(
            preferences.usageThresholdType,
            preferences.usageThresholdValue,
        ),
        balanceState = balanceState,
        thresholdExceeded = thresholdExceeded,
        onSavePricing = { input, output ->
            scope.launch {
                container.preferencesRepository.setUsagePricing(input, output)
            }
        },
        onSaveThreshold = { type, value ->
            scope.launch {
                container.preferencesRepository.setUsageThreshold(type, value)
            }
        },
        onRefreshBalance = {
            scope.launch {
                balanceState = container.accountBalanceService.refresh(
                    balanceProvider,
                    container.l2SecretStore.read(),
                )
            }
        },
    )
}
