package com.campuseats.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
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
import androidx.compose.ui.unit.dp
import com.campuseats.parser.GroupBuyKeywords
import com.campuseats.parser.WatchSourceType
import com.campuseats.storage.CaptureAuditLog
import com.campuseats.storage.MerchantProfile
import com.campuseats.storage.WatchSource
import java.time.Instant
import java.time.ZoneId

/**
 * 通知捕获设置页：权限引导、已屏蔽来源管理、7 天捕获日志查看与一键清空。
 * 系统交互全部经端口，本页只做动作分发。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NotifyCaptureSettingsScreen(
    permissionGranted: Boolean,
    batteryOptimizationIgnored: Boolean = false,
    ignoredSources: List<String>,
    watchSources: List<WatchSource> = emptyList(),
    merchants: List<MerchantProfile> = emptyList(),
    captureAlertsEnabled: Boolean = true,
    onToggleCaptureAlerts: (Boolean) -> Unit = {},
    onAddWatchSource: (merchantId: String, sourceName: String, type: WatchSourceType) -> Unit = { _, _, _ -> },
    onRemoveWatchSource: (String) -> Unit = {},
    onToggleWatchSource: (String, Boolean) -> Unit = { _, _ -> },
    customOpenKeywords: List<String>,
    customIgnoreKeywords: List<String>,
    auditLogs: List<CaptureAuditLog>,
    zoneId: ZoneId,
    onBack: () -> Unit,
    onOpenPermissionSettings: () -> Unit,
    onRequestBatteryOptimization: () -> Unit = {},
    onOpenAppSettings: () -> Unit = {},
    onRefreshBatteryStatus: () -> Unit = {},
    onRemoveIgnoredSource: (String) -> Unit,
    onAddCustomOpenKeyword: (String) -> Unit,
    onRemoveCustomOpenKeyword: (String) -> Unit,
    onAddCustomIgnoreKeyword: (String) -> Unit,
    onRemoveCustomIgnoreKeyword: (String) -> Unit,
    onResetCustomKeywords: () -> Unit,
    onClearAuditLogs: () -> Unit,
) {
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
                    Text(
                        "通知捕获",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                    )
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
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            PermissionCard(
                granted = permissionGranted,
                onOpenSettings = onOpenPermissionSettings,
            )

            BatteryKeepAliveCard(
                ignoredBatteryOptimizations = batteryOptimizationIgnored,
                onRequestBatteryOptimization = onRequestBatteryOptimization,
                onOpenAppSettings = onOpenAppSettings,
                onRefresh = onRefreshBatteryStatus,
            )

            WatchSourceCard(
                watchSources = watchSources,
                merchants = merchants,
                captureAlertsEnabled = captureAlertsEnabled,
                onToggleCaptureAlerts = onToggleCaptureAlerts,
                onAddWatchSource = onAddWatchSource,
                onRemoveWatchSource = onRemoveWatchSource,
                onToggleWatchSource = onToggleWatchSource,
            )

            KeywordCard(
                customOpenKeywords = customOpenKeywords,
                customIgnoreKeywords = customIgnoreKeywords,
                onAddOpen = onAddCustomOpenKeyword,
                onRemoveOpen = onRemoveCustomOpenKeyword,
                onAddIgnore = onAddCustomIgnoreKeyword,
                onRemoveIgnore = onRemoveCustomIgnoreKeyword,
                onReset = onResetCustomKeywords,
            )

            IgnoredSourcesCard(
                sources = ignoredSources,
                onRemove = onRemoveIgnoredSource,
            )

            AuditLogCard(
                logs = auditLogs,
                zoneId = zoneId,
                onClear = onClearAuditLogs,
            )
        }
    }
}

@Composable
private fun SettingsCard(title: String, content: @Composable () -> Unit) {
    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("notify_settings_card_${title.hashCode()}"),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            content()
        }
    }
}

@Composable
private fun PermissionCard(
    granted: Boolean,
    onOpenSettings: () -> Unit,
) {
    SettingsCard(title = "通知使用权") {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                imageVector = Icons.Default.Notifications,
                contentDescription = null,
                modifier = Modifier.width(20.dp),
                tint = MaterialTheme.colorScheme.primary,
            )
            Spacer(Modifier.width(8.dp))
            Text(
                "通知使用权",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
            )
        }
        Text(
            if (granted) "已开启通知捕获：微信、企业微信、微店弹窗命中开团关键词即落入捕获线索，普通私聊直接丢弃。"
            else "尚未授予通知监听权限：需在系统设置中允许本应用读取通知。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        FilledTonalButton(
            onClick = onOpenSettings,
            modifier = Modifier.testTag("notify_permission_button"),
        ) {
            Text(if (granted) "重新检查通知使用权" else "打开系统通知使用权设置")
        }
    }
}

@Composable
private fun BatteryKeepAliveCard(
    ignoredBatteryOptimizations: Boolean,
    onRequestBatteryOptimization: () -> Unit,
    onOpenAppSettings: () -> Unit,
    onRefresh: () -> Unit,
) {
    SettingsCard(title = "后台保活") {
        Text(
            "后台保活（两步）",
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
        )
        Text(
            "开团提醒、跟团发货与查价都靠本地闹钟。系统清理后台会吞掉提醒，建议两步都做完：",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        Text(
            "① 不限制电池：${if (ignoredBatteryOptimizations) "已完成" else "待设置"}",
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.testTag("battery_step_one_status"),
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilledTonalButton(
                onClick = onRequestBatteryOptimization,
                modifier = Modifier.testTag("battery_opt_button"),
            ) {
                Text(if (ignoredBatteryOptimizations) "调整电池设置" else "去设置不限制电池")
            }
            OutlinedButton(
                onClick = onRefresh,
                modifier = Modifier.testTag("battery_opt_refresh"),
            ) { Text("重新检查") }
        }

        Text(
            "② 允许自启动：厂商系统（MIUI / ColorOS / EMUI 等）需在应用详情里手动打开自启动与后台运行。",
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.testTag("autostart_step_status"),
        )
        OutlinedButton(
            onClick = onOpenAppSettings,
            modifier = Modifier.testTag("autostart_settings_button"),
        ) {
            Text("打开应用详情设置")
        }
    }
}

@Composable
private fun WatchSourceCard(
    watchSources: List<WatchSource>,
    merchants: List<MerchantProfile>,
    captureAlertsEnabled: Boolean,
    onToggleCaptureAlerts: (Boolean) -> Unit,
    onAddWatchSource: (merchantId: String, sourceName: String, type: WatchSourceType) -> Unit,
    onRemoveWatchSource: (String) -> Unit,
    onToggleWatchSource: (String, Boolean) -> Unit,
) {
    var sourceName by remember { mutableStateOf("") }
    var merchantId by remember { mutableStateOf<String?>(null) }
    var type by remember { mutableStateOf(WatchSourceType.GROUP_CHAT) }

    SettingsCard(title = "特别关注") {
        Text(
            "特别关注",
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
        )
        Text(
            "特别关注的微信群收到 @所有人 / 活动等词，或商家私聊发来小程序 / 链接 / 时间，即使没写「开团」也会直接建今日活动；普通群友闲聊不误建。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                "捕获时弹高优先级横幅",
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.weight(1f),
            )
            Switch(
                checked = captureAlertsEnabled,
                onCheckedChange = onToggleCaptureAlerts,
                modifier = Modifier.testTag("capture_alerts_switch"),
            )
        }

        watchSources.forEach { source ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(source.sourceName, style = MaterialTheme.typography.bodyMedium)
                    Text(
                        "${source.sourceType.displayName} · ${
                            merchants.firstOrNull { it.merchant.id == source.merchantId }?.merchant?.name ?: "商家已删除"
                        }",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(
                    checked = source.enabled,
                    onCheckedChange = { onToggleWatchSource(source.id, it) },
                    modifier = Modifier.testTag("watch_toggle_${source.id.hashCode()}"),
                )
                IconButton(
                    onClick = { onRemoveWatchSource(source.id) },
                    modifier = Modifier.testTag("watch_remove_${source.id.hashCode()}"),
                ) {
                    Icon(Icons.Default.Delete, contentDescription = "移除特别关注 ${source.sourceName}")
                }
            }
        }
        if (watchSources.isEmpty()) {
            Text(
                "还没有特别关注来源，先在下面添加一个。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        Text("添加来源", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
        OutlinedTextField(
            value = sourceName,
            onValueChange = { sourceName = it },
            label = { Text("通知里的来源名（群名 / 好友名）") },
            singleLine = true,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("watch_source_name"),
        )
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            WatchSourceType.entries.forEach { option ->
                FilterChip(
                    selected = type == option,
                    onClick = { type = option },
                    label = { Text(option.displayName) },
                    modifier = Modifier.testTag("watch_type_${option.name}"),
                )
            }
        }
        Text(
            "绑定商家",
            style = MaterialTheme.typography.labelMedium,
        )
        if (merchants.isEmpty()) {
            Text(
                "还没有商家，先去添加再回来绑定。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            merchants.take(10).forEach { profile ->
                FilterChip(
                    selected = merchantId == profile.merchant.id,
                    onClick = { merchantId = profile.merchant.id },
                    label = { Text(profile.merchant.name) },
                    modifier = Modifier
                        .padding(end = 4.dp)
                        .testTag("watch_merchant_${profile.merchant.id}"),
                )
            }
        }
        FilledTonalButton(
            onClick = {
                val name = sourceName.trim()
                val target = merchantId
                if (name.isNotEmpty() && target != null) {
                    onAddWatchSource(target, name, type)
                    sourceName = ""
                }
            },
            modifier = Modifier.testTag("watch_add"),
        ) {
            Text("添加特别关注")
        }
    }
}

@Composable
private fun KeywordCard(
    customOpenKeywords: List<String>,
    customIgnoreKeywords: List<String>,
    onAddOpen: (String) -> Unit,
    onRemoveOpen: (String) -> Unit,
    onAddIgnore: (String) -> Unit,
    onRemoveIgnore: (String) -> Unit,
    onReset: () -> Unit,
) {
    SettingsCard(title = "开团关键词") {
        Text(
            "开团关键词",
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
        )
        Text(
            "本地规则识别只看关键词与时间：命中开团 / 接龙 / 截单才生成捕获线索，其余消息直接丢弃。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            "内置开团词：${GroupBuyKeywords.builtInOpenActions.joinToString("、")}",
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.testTag("builtin_open_keywords"),
        )
        Text(
            "内置停接词：${GroupBuyKeywords.builtInStopActions.joinToString("、")}",
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.testTag("builtin_stop_keywords"),
        )

        KeywordEditor(
            title = "自定义开团触发词",
            description = "常吃的面包店爱说「出炉」「补货」「预售」？补充后同样能触发捕获。",
            keywords = customOpenKeywords,
            inputTag = "custom_open_input",
            addTag = "custom_open_add",
            removeTagPrefix = "remove_custom_open_",
            onAdd = onAddOpen,
            onRemove = onRemoveOpen,
        )

        KeywordEditor(
            title = "自定义屏蔽词",
            description = "含有这些词的消息即使带开团词也会被丢弃，例如「广告」「拼多多」。",
            keywords = customIgnoreKeywords,
            inputTag = "custom_ignore_input",
            addTag = "custom_ignore_add",
            removeTagPrefix = "remove_custom_ignore_",
            onAdd = onAddIgnore,
            onRemove = onRemoveIgnore,
        )

        OutlinedButton(
            onClick = onReset,
            modifier = Modifier.testTag("reset_custom_keywords"),
        ) {
            Text("重置自定义词表")
        }
    }
}

@Composable
private fun KeywordEditor(
    title: String,
    description: String,
    keywords: List<String>,
    inputTag: String,
    addTag: String,
    removeTagPrefix: String,
    onAdd: (String) -> Unit,
    onRemove: (String) -> Unit,
) {
    var input by remember { mutableStateOf("") }
    Text(title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
    Text(
        description,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(
            value = input,
            onValueChange = { input = it },
            modifier = Modifier
                .weight(1f)
                .testTag(inputTag),
            singleLine = true,
        )
        FilledTonalButton(
            onClick = {
                val value = input.trim()
                if (value.isNotEmpty() && value !in keywords) onAdd(value)
                input = ""
            },
            modifier = Modifier.testTag(addTag),
        ) {
            Text("添加")
        }
    }
    keywords.sorted().forEach { keyword ->
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                "· $keyword",
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.weight(1f),
            )
            IconButton(
                onClick = { onRemove(keyword) },
                modifier = Modifier.testTag("$removeTagPrefix${keyword.hashCode()}"),
            ) {
                Icon(Icons.Default.Delete, contentDescription = "移除 $keyword")
            }
        }
    }
}

@Composable
private fun IgnoredSourcesCard(
    sources: List<String>,
    onRemove: (String) -> Unit,
) {
    SettingsCard(title = "已屏蔽来源") {
        Text(
            "已屏蔽来源",
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
        )
        Text(
            "在捕获线索卡片点「忽略此来源」后，该群 / 客服 / 小程序不再参与捕获；移除后立即恢复监听。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (sources.isEmpty()) {
            Text(
                "还没有屏蔽任何来源。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            sources.sorted().forEach { source ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "· $source",
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.weight(1f),
                    )
                    IconButton(
                        onClick = { onRemove(source) },
                        modifier = Modifier.testTag("remove_ignored_source_${source.hashCode()}"),
                    ) {
                        Icon(Icons.Default.Delete, contentDescription = "恢复监听 $source")
                    }
                }
            }
        }
    }
}

@Composable
private fun AuditLogCard(
    logs: List<CaptureAuditLog>,
    zoneId: ZoneId,
    onClear: () -> Unit,
) {
    SettingsCard(title = "捕获日志") {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                "捕获日志（保留 7 天）",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.weight(1f),
            )
            FilledTonalButton(
                onClick = onClear,
                modifier = Modifier.testTag("notify_clear_audit_button"),
            ) {
                Text("一键清空")
            }
        }
        Text(
            "只记录已生成线索或开团活动的消息；被丢弃的普通私聊不会写入这里。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (logs.isEmpty()) {
            Text(
                "暂无捕获记录。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            logs.take(50).forEach { log ->
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        "${formatTime(log.createdAtEpochMillis, zoneId)} · ${log.title ?: "未知来源"} · ${outcomeLabel(log.outcome)}",
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                    val refs = listOfNotNull(
                        log.leadId?.let { "线索 $it" },
                        log.activityId?.let { "活动 $it" },
                        log.rejectReason?.let { "原因 $it" },
                    )
                    if (refs.isNotEmpty()) {
                        Text(refs.joinToString(" · "), style = MaterialTheme.typography.labelSmall)
                    }
                    log.bodyPreview?.let {
                        Text(
                            it,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}

private fun outcomeLabel(outcome: String): String = when (outcome) {
    "AutoPromoted" -> "已生成开团活动"
    "LeadCreated" -> "已捕获线索"
    "ClosedExisting" -> "已联动停接"
    "Failed" -> "写入失败"
    "Ignored", "Rejected" -> "已忽略"
    else -> outcome
}

private fun formatTime(millis: Long, zone: ZoneId): String {
    val zdt = Instant.ofEpochMilli(millis).atZone(zone)
    return "%02d-%02d %02d:%02d".format(zdt.monthValue, zdt.dayOfMonth, zdt.hour, zdt.minute)
}
