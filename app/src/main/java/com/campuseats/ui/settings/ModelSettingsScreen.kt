package com.campuseats.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Key
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.campuseats.core.ConnectionTestResult
import com.campuseats.core.BalanceRefreshState
import com.campuseats.core.ModelServicePresets
import com.campuseats.core.UsagePricing
import com.campuseats.core.UsagePricingCalculator
import com.campuseats.core.UsageThresholdConfig
import com.campuseats.core.UsageThresholdType
import com.campuseats.core.VisionMode
import com.campuseats.core.VisionProbeOutcome
import com.campuseats.core.VisionSupport
import com.campuseats.parser.AiModule
import com.campuseats.parser.TokenUsage
import com.campuseats.storage.db.AiEgressAuditLog
import com.campuseats.storage.db.AiEgressOutcome
import java.time.Instant
import java.time.ZoneId

/**
 * AI 模型设置页：选择服务商预设、填写接口地址 / 模型名 / API Key，
 * 并可在保存前用当前表单字段测试连接与识图能力。
 *
 * 接口地址与模型名存非敏感偏好；API Key 只经 Keystore 端口加密落本机，
 * 本页不回显已保存明文 Key，测试结果与日志也不包含 Key。
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ModelSettingsScreen(
    initialBaseUrl: String,
    initialModelName: String,
    initialKeyConfigured: Boolean,
    initialVisionSupport: VisionSupport? = null,
    initialVisionOverride: VisionSupport? = null,
    initialVisionMode: VisionMode = VisionMode.AUTO,
    visionPrivacyAcknowledged: Boolean = true,
    onSetVisionMode: (VisionMode) -> Unit = {},
    onAcknowledgePrivacy: () -> Unit = {},
    onBack: () -> Unit,
    onSave: (baseUrl: String, modelName: String, apiKey: String, onResult: (Boolean) -> Unit) -> Unit,
    onClearKey: () -> Unit,
    onTestConnection: (
        baseUrl: String,
        modelName: String,
        apiKey: String?,
        onResult: (ConnectionTestResult) -> Unit,
    ) -> Unit = { _, _, _, _ -> },
    onTestVision: (
        baseUrl: String,
        modelName: String,
        apiKey: String?,
        onResult: (VisionProbeOutcome) -> Unit,
    ) -> Unit = { _, _, _, _ -> },
    onSetVisionOverride: (
        baseUrl: String,
        modelName: String,
        apiKey: String?,
        support: VisionSupport?,
    ) -> Unit = { _, _, _, _ -> },
    initialAiRedactBeforeSend: Boolean = true,
    onSetAiRedactBeforeSend: (Boolean) -> Unit = {},
    initialAiIncludeMerchantNotes: Boolean = true,
    onSetAiIncludeMerchantNotes: (Boolean) -> Unit = {},
    aiAuditLogs: List<AiEgressAuditLog> = emptyList(),
    onClearAiAudit: () -> Unit = {},
    todayUsage: Map<AiModule, TokenUsage> = emptyMap(),
    monthUsage: Map<AiModule, TokenUsage> = emptyMap(),
    pricing: UsagePricing = UsagePricing("", ""),
    threshold: UsageThresholdConfig = UsageThresholdConfig(UsageThresholdType.NONE, ""),
    balanceState: BalanceRefreshState = BalanceRefreshState.Idle,
    thresholdExceeded: Boolean = false,
    onSavePricing: (inputPrice: String, outputPrice: String) -> Unit = { _, _ -> },
    onSaveThreshold: (type: UsageThresholdType, value: String) -> Unit = { _, _ -> },
    onRefreshBalance: () -> Unit = {},
) {
    var baseUrl by remember { mutableStateOf(initialBaseUrl) }
    var modelName by remember { mutableStateOf(initialModelName) }
    var apiKey by remember { mutableStateOf("") }
    var keyConfigured by remember { mutableStateOf(initialKeyConfigured) }
    var savedUrl by remember { mutableStateOf<String?>(initialBaseUrl) }
    var savedModel by remember { mutableStateOf(initialModelName) }
    var saving by remember { mutableStateOf(false) }
    val isSaved = keyConfigured && apiKey.isBlank() && baseUrl.isNotBlank() && modelName.isNotBlank() &&
        baseUrl.trim() == savedUrl && modelName.trim() == savedModel
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var connectionResult by remember { mutableStateOf<ConnectionTestResult?>(null) }
    var connectionRequest by remember { mutableStateOf(0) }

    fun resetConnection() {
        connectionRequest++
        connectionResult = null
        errorMessage = null
    }

    var visionOutcome by remember { mutableStateOf<VisionProbeOutcome?>(null) }
    var visionOverride by remember { mutableStateOf(initialVisionOverride) }
    var visionMode by remember { mutableStateOf(initialVisionMode) }
    var pendingMode by remember { mutableStateOf<VisionMode?>(null) }
    var showVisionPrivacy by remember { mutableStateOf(false) }
    var aiRedactBeforeSend by remember { mutableStateOf(initialAiRedactBeforeSend) }
    var aiIncludeMerchantNotes by remember { mutableStateOf(initialAiIncludeMerchantNotes) }
    var inputPrice by remember { mutableStateOf(pricing.inputPricePerMillionTokens) }
    var outputPrice by remember { mutableStateOf(pricing.outputPricePerMillionTokens) }
    var thresholdType by remember { mutableStateOf(threshold.type) }
    var thresholdValue by remember { mutableStateOf(threshold.value) }

    var selectedPresetId by remember { mutableStateOf(ModelServicePresets.CUSTOM_ID) }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background,
                ),
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                    }
                },
                title = {
                    Column {
                        Text(
                            text = "AI 模型设置",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                        )
                        Text(
                            text = "配置大模型接口与 Key，仅手动点击时调用，不填也可离线使用",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                },
            )
        },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(16.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            UsageBalanceCard(
                todayUsage = todayUsage,
                monthUsage = monthUsage,
                inputPrice = inputPrice,
                outputPrice = outputPrice,
                thresholdType = thresholdType,
                thresholdValue = thresholdValue,
                thresholdExceeded = thresholdExceeded,
                balanceState = balanceState,
                onInputPriceChange = {
                    inputPrice = it
                    onSavePricing(it, outputPrice)
                },
                onOutputPriceChange = {
                    outputPrice = it
                    onSavePricing(inputPrice, it)
                },
                onThresholdTypeChange = {
                    thresholdType = it
                    onSaveThreshold(it, if (it == UsageThresholdType.NONE) "" else thresholdValue)
                },
                onThresholdValueChange = {
                    thresholdValue = it
                    onSaveThreshold(thresholdType, it)
                },
                onRefreshBalance = onRefreshBalance,
            )

            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        "隐私与离线说明",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        "未配置、或未在捕获页面手动点击 AI 识别时，App 全程不发起任何外网请求。" +
                            "外发文本会先在本机做正则脱敏（手机号、订单号、楼栋宿舍号等），可在发送前展开预览。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        "API Key 仅经本机 Android Keystore 加密存储：不写入数据库、不进入备份 JSON、不打印日志。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        "发往 AI 前本地脱敏",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Switch(
                            checked = aiRedactBeforeSend,
                            onCheckedChange = {
                                aiRedactBeforeSend = it
                                onSetAiRedactBeforeSend(it)
                            },
                            modifier = Modifier.testTag("ai_redact_switch"),
                        )
                        Spacer(Modifier.height(8.dp))
                        Text(
                            if (aiRedactBeforeSend) {
                                "已开启：手机号、12 位以上长订单号、房间号/门牌在本机隐藏后再外发；" +
                                    "校园楼栋取餐点（如 3 号楼、A 栋）原样保留。"
                            } else {
                                "已关闭：将直发原文，请自行确认隐私边界。"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        "允许将商家备注用于 AI 推荐与采购",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Switch(
                            checked = aiIncludeMerchantNotes,
                            onCheckedChange = {
                                aiIncludeMerchantNotes = it
                                onSetAiIncludeMerchantNotes(it)
                            },
                            modifier = Modifier.testTag("ai_include_merchant_notes_switch"),
                        )
                        Spacer(Modifier.height(8.dp))
                        Text(
                            if (aiIncludeMerchantNotes) {
                                "已开启：商家备注将随上下文参与 AI 每日推荐、AI 采购建议与饮食偏好提炼；" +
                                    "后台 AI 托管在任何情况下都不会发送商家备注。"
                            } else {
                                "已关闭：商家备注仅保存在本机，不会进入推荐、采购、偏好或后台托管。"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        "服务商预设",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        "预设只提示接口地址与默认模型；是否支持识图以实测结果为准，手改字段后按自定义处理。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ModelServicePresets.ALL.forEach { preset ->
                            FilterChip(
                                selected = selectedPresetId == preset.id,
                                onClick = {
                                    selectedPresetId = preset.id
                                    baseUrl = preset.baseUrl
                                    modelName = preset.defaultModel
                                    resetConnection()
                                },
                                label = { Text(preset.label) },
                                modifier = Modifier.testTag("model_preset_${preset.id}"),
                            )
                        }
                    }
                }
            }

            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        "解析偏好（识图 / 文本导入）",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        "主动识图与主动文本导入共用这套偏好：自动——联网且模型支持图片时直传 AI，失败 / 离线 / 不支持回退本地规则；" +
                            "仅本地——只走离线 OCR 与本地规则，不发起 AI 请求；" +
                            "仅 AI——不走本地规则，能力未知仍尝试直传，未配置或模型明确不支持时入口禁用并引导去配置。" +
                            "任何模式都不会后台静默请求。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        VisionMode.entries.forEach { mode ->
                            FilterChip(
                                selected = visionMode == mode,
                                onClick = {
                                    if (mode == VisionMode.OFFLINE_ONLY || visionPrivacyAcknowledged) {
                                        visionMode = mode
                                        onSetVisionMode(mode)
                                    } else {
                                        pendingMode = mode
                                        showVisionPrivacy = true
                                    }
                                },
                                label = { Text(mode.label) },
                                modifier = Modifier.testTag("vision_mode_${mode.name}"),
                            )
                        }
                    }
                }
            }

            if (showVisionPrivacy) {
                AlertDialog(
                    onDismissRequest = {
                        showVisionPrivacy = false
                        pendingMode = null
                    },
                    title = { Text("允许 AI 识图发送图片？") },
                    text = {
                        Text(
                            "切到该档位后，你手动触发的订单 / 记一餐 / 识团 / 收藏导入会把压缩后的截图直接发给当前配置的 AI 模型。" +
                                "截图里可能有姓名、电话、地址等信息，请确认你信任该模型服务后再继续。确认后不再重复询问。",
                        )
                    },
                    confirmButton = {
                        TextButton(
                            onClick = {
                                showVisionPrivacy = false
                                onAcknowledgePrivacy()
                                pendingMode?.let { mode ->
                                    visionMode = mode
                                    onSetVisionMode(mode)
                                }
                                pendingMode = null
                            },
                            modifier = Modifier.testTag("vision_privacy_confirm"),
                        ) { Text("确认") }
                    },
                    dismissButton = {
                        TextButton(onClick = {
                            showVisionPrivacy = false
                            pendingMode = null
                        }) { Text("取消") }
                    },
                )
            }

            OutlinedTextField(
                value = baseUrl,
                onValueChange = {
                    baseUrl = it
                    resetConnection()
                    selectedPresetId = ModelServicePresets.CUSTOM_ID
                },
                label = { Text("接口地址 URL") },
                placeholder = { Text("https://api.example.com/v1") },
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("model_url"),
            )

            OutlinedTextField(
                value = modelName,
                onValueChange = {
                    modelName = it
                    resetConnection()
                    selectedPresetId = ModelServicePresets.CUSTOM_ID
                },
                label = { Text("模型名") },
                placeholder = { Text("例如 demo-model") },
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("model_model"),
            )

            OutlinedTextField(
                value = apiKey,
                onValueChange = {
                    apiKey = it
                    resetConnection()
                },
                label = { Text(if (keyConfigured) "API Key（已保存，留空则不覆盖）" else "API Key") },
                placeholder = { Text("sk-…，仅本次填写，不预填真实 Key") },
                singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("model_key"),
            )

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = {
                        if (baseUrl.isBlank() || modelName.isBlank()) {
                            errorMessage = "请填写接口地址与模型名"
                            return@OutlinedButton
                        }
                        resetConnection()
                        val request = connectionRequest
                        onTestConnection(
                            baseUrl.trim(),
                            modelName.trim(),
                            apiKey.trim().ifBlank { null },
                        ) { result ->
                            if (request == connectionRequest) connectionResult = result
                        }
                    },
                    enabled = !saving,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("model_test_connection"),
                ) { Text("测试连接") }

                OutlinedButton(
                    onClick = {
                        if (baseUrl.isBlank() || modelName.isBlank()) {
                            errorMessage = "请填写接口地址与模型名"
                            return@OutlinedButton
                        }
                        errorMessage = null
                        visionOutcome = null
                        onTestVision(
                            baseUrl.trim(),
                            modelName.trim(),
                            apiKey.trim().ifBlank { null },
                        ) { outcome -> visionOutcome = outcome }
                    },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("model_test_vision"),
                ) { Text("测试识图") }
            }

            connectionResult?.let { result ->
                val message = when (result) {
                    is ConnectionTestResult.Success -> "连接成功（${result.elapsedMillis} ms）"
                    is ConnectionTestResult.Failure -> "${result.message}（${result.elapsedMillis} ms）"
                }
                Text(
                    text = message,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (result is ConnectionTestResult.Success) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.error
                    },
                    modifier = Modifier.testTag("model_connection_result"),
                )
                if (result is ConnectionTestResult.Success && !isSaved && !saving) {
                    Text("连接成功，请点击保存配置", color = MaterialTheme.colorScheme.primary)
                }
            }

            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        "识图能力手改标记",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        "手改标记优先于预设提示与实测结果；清除标记后结论按实测缓存判定。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(
                            selected = visionOverride == VisionSupport.SUPPORTED,
                            onClick = {
                                visionOverride = VisionSupport.SUPPORTED
                                onSetVisionOverride(
                                    baseUrl.trim(),
                                    modelName.trim(),
                                    apiKey.trim().ifBlank { null },
                                    VisionSupport.SUPPORTED,
                                )
                            },
                            label = { Text("支持识图") },
                            modifier = Modifier.testTag("model_vision_override_supported"),
                        )
                        FilterChip(
                            selected = visionOverride == VisionSupport.NOT_SUPPORTED,
                            onClick = {
                                visionOverride = VisionSupport.NOT_SUPPORTED
                                onSetVisionOverride(
                                    baseUrl.trim(),
                                    modelName.trim(),
                                    apiKey.trim().ifBlank { null },
                                    VisionSupport.NOT_SUPPORTED,
                                )
                            },
                            label = { Text("不支持识图") },
                            modifier = Modifier.testTag("model_vision_override_not_supported"),
                        )
                        FilterChip(
                            selected = visionOverride == null,
                            onClick = {
                                visionOverride = null
                                onSetVisionOverride(
                                    baseUrl.trim(),
                                    modelName.trim(),
                                    apiKey.trim().ifBlank { null },
                                    null,
                                )
                            },
                            label = { Text("清除标记") },
                            modifier = Modifier.testTag("model_vision_override_clear"),
                        )
                    }
                }
            }

            visionOutcome?.let { outcome ->
                Text(
                    text = visionLabel(outcome.support),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.testTag("model_vision_result"),
                )
            } ?: initialVisionSupport?.let { support ->
                Text(
                    text = visionLabel(support),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.testTag("model_vision_result"),
                )
            }

            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        "AI 外发审计（近 7 天）",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                    if (aiAuditLogs.isEmpty()) {
                        Text(
                            "暂无外发记录",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    } else {
                        aiAuditLogs.take(20).forEach { log ->
                            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(
                                    "${log.module.label} · ${if (log.redacted) "已脱敏" else "直发原文"} · ${outcomeLabel(log.outcome)}",
                                    style = MaterialTheme.typography.bodySmall,
                                    fontWeight = FontWeight.SemiBold,
                                )
                                Text(
                                    log.summary ?: "（无摘要）",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                Text(
                                    "Token ${log.usage.totalTokens} · ${formatAuditTime(log.createdAtEpochMillis)}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                    OutlinedButton(
                        onClick = onClearAiAudit,
                        modifier = Modifier.testTag("ai_audit_clear"),
                    ) { Text("一键清空审计记录") }
                }
            }

            if (isSaved && !saving) {
                Text("配置已保存", color = MaterialTheme.colorScheme.primary)
            }
            errorMessage?.let { message ->
                Text(
                    text = message,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.testTag("model_error"),
                )
            }

            Button(
                onClick = {
                    if (baseUrl.isBlank() || modelName.isBlank()) {
                        errorMessage = "请填写接口地址与模型名"
                        return@Button
                    }
                    if (!keyConfigured && apiKey.isBlank()) {
                        errorMessage = "请填写 API Key，或先保存后再补填"
                        return@Button
                    }
                    errorMessage = null
                    saving = true
                    val url = baseUrl.trim()
                    val model = modelName.trim()
                    val key = apiKey.trim()
                    onSave(url, model, key) { success ->
                        saving = false
                        if (success) {
                            savedUrl = url
                            savedModel = model
                            keyConfigured = true
                            if (apiKey.trim() == key) apiKey = ""
                        } else {
                            // Preferences may already have changed before the key write failed.
                            savedUrl = null
                            errorMessage = "配置保存失败，请重试"
                        }
                    }
                },
                enabled = !saving,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("model_save"),
            ) {
                Icon(Icons.Default.Key, contentDescription = null, modifier = Modifier.height(18.dp))
                Spacer(Modifier.height(0.dp))
                Text(if (saving) "保存中…" else "保存配置")
            }

            if (keyConfigured) {
                OutlinedButton(
                    onClick = {
                        onClearKey()
                        resetConnection()
                        keyConfigured = false
                        apiKey = ""
                    },
                    enabled = !saving,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("model_clear_key"),
                ) {
                    Text("清除本机 API Key")
                }
            }
        }
    }
}

private fun visionLabel(support: VisionSupport): String = when (support) {
    VisionSupport.SUPPORTED -> "支持识图"
    VisionSupport.NOT_SUPPORTED -> "不支持识图"
    VisionSupport.UNKNOWN -> "识图能力未知"
}

private fun outcomeLabel(outcome: AiEgressOutcome): String = when (outcome) {
    AiEgressOutcome.SUCCESS -> "成功"
    AiEgressOutcome.FAILURE -> "失败"
}

private fun formatAuditTime(epochMillis: Long): String {
    val dt = Instant.ofEpochMilli(epochMillis).atZone(ZoneId.systemDefault()).toLocalDateTime()
    val minute = String.format("%02d", dt.minute)
    return "${dt.monthValue}-${dt.dayOfMonth} ${dt.hour}:$minute"
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun UsageBalanceCard(
    todayUsage: Map<AiModule, TokenUsage>,
    monthUsage: Map<AiModule, TokenUsage>,
    inputPrice: String,
    outputPrice: String,
    thresholdType: UsageThresholdType,
    thresholdValue: String,
    thresholdExceeded: Boolean,
    balanceState: BalanceRefreshState,
    onInputPriceChange: (String) -> Unit,
    onOutputPriceChange: (String) -> Unit,
    onThresholdTypeChange: (UsageThresholdType) -> Unit,
    onThresholdValueChange: (String) -> Unit,
    onRefreshBalance: () -> Unit,
) {
    val monthAggregated = aggregateUsage(monthUsage)
    val pricing = UsagePricing(inputPrice, outputPrice)
    val monthCost = UsagePricingCalculator.estimateCostYuan(monthAggregated, pricing)

    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                "AI 用量与余额",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                "今日合计 ${todayUsage.values.sumOf { it.totalTokens }} · 本月合计 ${monthUsage.values.sumOf { it.totalTokens }}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            AiModule.entries.forEach { module ->
                val today = todayUsage[module]
                val month = monthUsage[module]
                if (today != null || month != null) {
                    Text(
                        "${module.label}：今日 ${today?.totalTokens ?: 0} · 本月 ${month?.totalTokens ?: 0}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = inputPrice,
                    onValueChange = onInputPriceChange,
                    label = { Text("输入单价（元/百万 Token）") },
                    placeholder = { Text("如 2.00") },
                    singleLine = true,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("usage_input_price"),
                )
                OutlinedTextField(
                    value = outputPrice,
                    onValueChange = onOutputPriceChange,
                    label = { Text("输出单价（元/百万 Token）") },
                    placeholder = { Text("如 8.00") },
                    singleLine = true,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("usage_output_price"),
                )
            }
            Text(
                if (monthCost != null) "本月预估花销：¥${monthCost.toPlainString()}" else "填写输入 / 输出单价后估算本月花销",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.testTag("usage_month_cost"),
            )

            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                UsageThresholdType.entries.forEach { type ->
                    FilterChip(
                        selected = thresholdType == type,
                        onClick = { onThresholdTypeChange(type) },
                        label = { Text(thresholdTypeLabel(type)) },
                        modifier = Modifier.testTag("usage_threshold_${type.name}"),
                    )
                }
            }
            if (thresholdType != UsageThresholdType.NONE) {
                OutlinedTextField(
                    value = thresholdValue,
                    onValueChange = onThresholdValueChange,
                    label = {
                        Text(
                            if (thresholdType == UsageThresholdType.MONTHLY_TOKENS) {
                                "月度 Token 阈值"
                            } else {
                                "月度金额阈值（元）"
                            },
                        )
                    },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("usage_threshold_value"),
                )
            }
            if (thresholdExceeded) {
                Text(
                    "本月用量 / 花销已超过所设阈值，请注意控制；不影响继续操作。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.testTag("usage_threshold_warning"),
                )
            }

            when (balanceState) {
                BalanceRefreshState.Unsupported -> Unit
                BalanceRefreshState.Idle -> Text(
                    "已配置推理 Key 后可查询官方账户余额",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.testTag("balance_hint"),
                )
                BalanceRefreshState.Loading -> Text(
                    "余额查询中…",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.testTag("balance_loading"),
                )
                is BalanceRefreshState.Success -> Text(
                    "账户余额：¥${balanceState.balance.totalBalance}（${balanceState.balance.currency}）",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.testTag("balance_value"),
                )
                is BalanceRefreshState.Failure -> Text(
                    balanceState.message,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.testTag("balance_failure"),
                )
                BalanceRefreshState.Cooldown -> Text(
                    "60 秒内已刷新过，请稍后再试",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.testTag("balance_cooldown"),
                )
            }
            if (balanceState != BalanceRefreshState.Unsupported) {
                OutlinedButton(
                    onClick = onRefreshBalance,
                    modifier = Modifier.testTag("balance_refresh"),
                ) { Text("刷新余额") }
            }
        }
    }
}

private fun aggregateUsage(usage: Map<AiModule, TokenUsage>): TokenUsage {
    val prompt = usage.values.sumOf { it.promptTokens }
    val completion = usage.values.sumOf { it.completionTokens }
    return TokenUsage(
        promptTokens = prompt,
        completionTokens = completion,
        totalTokens = prompt + completion,
    )
}

private fun thresholdTypeLabel(type: UsageThresholdType): String = when (type) {
    UsageThresholdType.NONE -> "不提醒"
    UsageThresholdType.MONTHLY_TOKENS -> "月度 Token"
    UsageThresholdType.MONTHLY_AMOUNT -> "月度金额"
}
