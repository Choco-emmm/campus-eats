package com.campuseats.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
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
import androidx.compose.material3.Button
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp

/**
 * 可选的 AI 辅助解析配置页（ADR-0002）：自填 OpenAI 兼容端点与模型，
 * 仅在用户手动点击时调用。
 *
 * 端点 URL 与模型名存非敏感 DataStore；API Key 只经 Keystore 端口加密落本机，
 * 本页不展示已保存的明文 Key，也不提供 Key 的导出入口。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ByokL2SettingsScreen(
    initialBaseUrl: String,
    initialModelName: String,
    initialKeyConfigured: Boolean,
    visionDirectEnabled: Boolean = false,
    visionPrivacyAcknowledged: Boolean = true,
    onSetVisionDirect: (Boolean) -> Unit = {},
    onBack: () -> Unit,
    onSave: (baseUrl: String, modelName: String, apiKey: String) -> Unit,
    onClearKey: () -> Unit,
) {
    var baseUrl by remember { mutableStateOf(initialBaseUrl) }
    var modelName by remember { mutableStateOf(initialModelName) }
    var apiKey by remember { mutableStateOf("") }
    var keyConfigured by remember { mutableStateOf(initialKeyConfigured) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var showVisionPrivacy by remember { mutableStateOf(false) }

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
                            text = "AI 辅助解析",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                        )
                        Text(
                            text = "自填大模型 API Key，仅手动点击时调用，不填也可离线使用",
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
                        "未配置、或未在捕获页面手动点击「用 AI 辅助解析」时，App 全程不发起任何外网请求。" +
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
                        "多模态直传识图",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        "开启后，在跟团订单里手动点「从截图识别订单」会直接把压缩后的截图发给所配模型，不再每次弹脱敏确认；关闭时默认先本地 OCR、脱敏并由你确认文案后才会外发。任何模式都不会后台静默请求。需要模型支持图片输入（如 glm-4v 系列）；不支持时请求会报错，可改用手填或脱敏文本模式。",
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
                onValueChange = { baseUrl = it },
                label = { Text("OpenAI 兼容端点 URL") },
                placeholder = { Text("https://api.example.com/v1") },
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("byok_url"),
            )

            OutlinedTextField(
                value = modelName,
                onValueChange = { modelName = it },
                label = { Text("模型名") },
                placeholder = { Text("例如 demo-model") },
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("byok_model"),
            )

            OutlinedTextField(
                value = apiKey,
                onValueChange = { apiKey = it },
                label = { Text(if (keyConfigured) "API Key（已保存，留空则不覆盖）" else "API Key") },
                placeholder = { Text("sk-…") },
                singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("byok_key"),
            )

            errorMessage?.let { message ->
                Text(
                    text = message,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.testTag("byok_error"),
                )
            }

            Button(
                onClick = {
                    if (baseUrl.isBlank() || modelName.isBlank()) {
                        errorMessage = "请填写端点 URL 与模型名"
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
                    .testTag("byok_save"),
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
                        .testTag("byok_clear_key"),
                ) {
                    Text("清除本机 API Key")
                }
            }
        }
    }
}
