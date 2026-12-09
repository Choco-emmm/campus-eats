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
import com.campuseats.core.ModelServicePresets
import com.campuseats.core.VisionProbeOutcome
import com.campuseats.core.VisionSupport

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
    visionDirectEnabled: Boolean = false,
    visionPrivacyAcknowledged: Boolean = true,
    onSetVisionDirect: (Boolean) -> Unit = {},
    onBack: () -> Unit,
    onSave: (baseUrl: String, modelName: String, apiKey: String) -> Unit,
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
) {
    var baseUrl by remember { mutableStateOf(initialBaseUrl) }
    var modelName by remember { mutableStateOf(initialModelName) }
    var apiKey by remember { mutableStateOf("") }
    var keyConfigured by remember { mutableStateOf(initialKeyConfigured) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var connectionResult by remember { mutableStateOf<ConnectionTestResult?>(null) }
    var visionOutcome by remember { mutableStateOf<VisionProbeOutcome?>(null) }
    var visionOverride by remember { mutableStateOf(initialVisionOverride) }
    var showVisionPrivacy by remember { mutableStateOf(false) }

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
                                    errorMessage = null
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
                        "多模态直传识图",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        "开启后，在跟团订单里手动点「从截图识别订单」会直接把压缩后的截图发给所配模型，不再每次弹脱敏确认；关闭时默认先本地 OCR、脱敏并由你确认文案后才会外发。任何模式都不会后台静默请求。模型不支持图片时请求会报错，可改用手填或脱敏文本模式。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            if (visionDirectEnabled) "已开启：直传压缩图片" else "未开启：默认脱敏确认",
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.weight(1f),
                        )
                        Switch(
                            checked = visionDirectEnabled,
                            onCheckedChange = { enabled ->
                                if (enabled && !visionPrivacyAcknowledged) {
                                    showVisionPrivacy = true
                                } else {
                                    onSetVisionDirect(enabled)
                                }
                            },
                            modifier = Modifier.testTag("vision_direct_switch"),
                        )
                    }
                }
            }

            if (showVisionPrivacy) {
                AlertDialog(
                    onDismissRequest = { showVisionPrivacy = false },
                    title = { Text("开启多模态直传？") },
                    text = {
                        Text(
                            "开启后，你每次手动点「从截图识别订单」都会把压缩后的订单截图直接发送给当前配置的 AI 模型，" +
                                "不再展示脱敏确认。截图里可能有姓名、电话、地址等信息，请确认你信任该模型服务后再开启。",
                        )
                    },
                    confirmButton = {
                        TextButton(
                            onClick = {
                                showVisionPrivacy = false
                                onSetVisionDirect(true)
                            },
                            modifier = Modifier.testTag("vision_privacy_confirm"),
                        ) { Text("确认开启") }
                    },
                    dismissButton = {
                        TextButton(onClick = { showVisionPrivacy = false }) { Text("取消") }
                    },
                )
            }

            OutlinedTextField(
                value = baseUrl,
                onValueChange = {
                    baseUrl = it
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
                onValueChange = { apiKey = it },
                label = { Text(if (keyConfigured) "API Key（已保存，留空则不覆盖）" else "API Key") },
                placeholder = { Text("sk-…，仅本次填写，不预填真实 Key") },
                singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("model_key"),
            )

            errorMessage?.let { message ->
                Text(
                    text = message,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.testTag("model_error"),
                )
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = {
                        if (baseUrl.isBlank() || modelName.isBlank()) {
                            errorMessage = "请填写接口地址与模型名"
                            return@OutlinedButton
                        }
                        errorMessage = null
                        connectionResult = null
                        onTestConnection(
                            baseUrl.trim(),
                            modelName.trim(),
                            apiKey.trim().ifBlank { null },
                        ) { result -> connectionResult = result }
                    },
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
                    onSave(baseUrl.trim(), modelName.trim(), apiKey.trim())
                    if (apiKey.isNotBlank()) keyConfigured = true
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("model_save"),
            ) {
                Icon(Icons.Default.Key, contentDescription = null, modifier = Modifier.height(18.dp))
                Spacer(Modifier.height(0.dp))
                Text("保存配置")
            }

            if (keyConfigured) {
                OutlinedButton(
                    onClick = {
                        onClearKey()
                        keyConfigured = false
                        apiKey = ""
                    },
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
