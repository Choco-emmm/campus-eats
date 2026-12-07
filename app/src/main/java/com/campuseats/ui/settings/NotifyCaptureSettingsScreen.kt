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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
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
import com.campuseats.notify.NotifySource
import com.campuseats.storage.CaptureAuditLog
import com.campuseats.storage.UserPreferences
import java.time.Instant
import java.time.ZoneId

/**
 * #18 通知监听配置页：权限引导、分来源白名单、自动清理与折叠强制清理开关、
 * 7 天滚动捕获审计日志查看与一键清空。系统交互全部经端口，本页只做动作分发。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NotifyCaptureSettingsScreen(
    permissionGranted: Boolean,
    preferences: UserPreferences,
    auditLogs: List<CaptureAuditLog>,
    zoneId: ZoneId,
    onBack: () -> Unit,
    onOpenPermissionSettings: () -> Unit,
    onUpdateWechatGroups: (List<String>) -> Unit,
    onUpdateWecomServices: (List<String>) -> Unit,
    onUpdateServiceNoticeMiniPrograms: (List<String>) -> Unit,
    onUpdateWeidianMerchants: (List<String>) -> Unit,
    onToggleWeidianPushChannel: (Boolean) -> Unit,
    onToggleAutoClean: (NotifySource, Boolean) -> Unit,
    onToggleForceCleanFoldedGroup: (String, Boolean) -> Unit,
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
                        "通知监听",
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

            WhitelistCard(
                title = "微信群白名单",
                description = "仅监听名单内群聊的新消息通知；会话名与微信通知标题一致。",
                items = preferences.wechatGroupWhitelist,
                inputTag = "wechat_group_input",
                addTag = "wechat_group_add",
                onUpdate = onUpdateWechatGroups,
                autoCleanLabel = "确认入库后自动清理微信群通知",
                autoCleanChecked = preferences.autoCleanWechatGroup,
                autoCleanTag = "auto_clean_wechat_group",
                onToggleAutoClean = { onToggleAutoClean(NotifySource.WECHAT_GROUP, it) },
                forceCleanGroups = preferences.forceCleanFoldedGroups,
                onToggleForceClean = onToggleForceCleanFoldedGroup,
            )

            WhitelistCard(
                title = "企微 / 客服号白名单",
                description = "线上面包店企微或客服号直推，按客服名匹配。",
                items = preferences.wecomServiceWhitelist,
                inputTag = "wecom_service_input",
                addTag = "wecom_service_add",
                onUpdate = onUpdateWecomServices,
                autoCleanLabel = "确认入库后自动清理企微客服通知",
                autoCleanChecked = preferences.autoCleanWecomService,
                autoCleanTag = "auto_clean_wecom_service",
                onToggleAutoClean = { onToggleAutoClean(NotifySource.WECOM_SERVICE, it) },
            )

            WhitelistCard(
                title = "微信服务通知小程序白名单",
                description = "会话标题为「服务通知」时，按正文开头的小程序名匹配。",
                items = preferences.wechatServiceNoticeWhitelist,
                inputTag = "service_notice_input",
                addTag = "service_notice_add",
                onUpdate = onUpdateServiceNoticeMiniPrograms,
                autoCleanLabel = "确认入库后自动清理服务通知",
                autoCleanChecked = preferences.autoCleanServiceNotice,
                autoCleanTag = "auto_clean_service_notice",
                onToggleAutoClean = { onToggleAutoClean(NotifySource.WECHAT_SERVICE_NOTICE, it) },
            )

            WeidianCard(
                preferences = preferences,
                onUpdateMerchants = onUpdateWeidianMerchants,
                onTogglePushChannel = onToggleWeidianPushChannel,
                onToggleAutoClean = { onToggleAutoClean(NotifySource.WEIDIAN, it) },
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
private fun PermissionCard(
    granted: Boolean,
    onOpenSettings: () -> Unit,
) {
    Card(
        shape = androidx.compose.foundation.shape.RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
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
                if (granted) "已获得通知监听权限，可在白名单来源入库后按需清理通知。"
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
}

@Composable
private fun WhitelistCard(
    title: String,
    description: String,
    items: List<String>,
    inputTag: String,
    addTag: String,
    onUpdate: (List<String>) -> Unit,
    autoCleanLabel: String,
    autoCleanChecked: Boolean,
    autoCleanTag: String,
    onToggleAutoClean: (Boolean) -> Unit,
    forceCleanGroups: Set<String> = emptySet(),
    onToggleForceClean: ((String, Boolean) -> Unit)? = null,
) {
    Card(
        shape = androidx.compose.foundation.shape.RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            Text(
                description,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            WhitelistEditor(
                items = items,
                inputTag = inputTag,
                addTag = addTag,
                onUpdate = onUpdate,
            )
            CleanSwitchRow(
                label = autoCleanLabel,
                checked = autoCleanChecked,
                tag = autoCleanTag,
                onChange = onToggleAutoClean,
            )
            if (onToggleForceClean != null && items.isNotEmpty()) {
                Text(
                    "折叠通知默认只抓不清；仅下列群可显式强制清理 `[N条]` 折叠通知。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                items.forEach { group ->
                    CleanSwitchRow(
                        label = "强制清理折叠通知：$group",
                        checked = group in forceCleanGroups,
                        tag = "force_clean_folded_${group.hashCode()}",
                        onChange = { onToggleForceClean(group, it) },
                    )
                }
            }
        }
    }
}

@Composable
private fun WeidianCard(
    preferences: UserPreferences,
    onUpdateMerchants: (List<String>) -> Unit,
    onTogglePushChannel: (Boolean) -> Unit,
    onToggleAutoClean: (Boolean) -> Unit,
) {
    Card(
        shape = androidx.compose.foundation.shape.RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text("微店白名单", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            Text(
                "默认只监听「个人订阅消息」；运营消息与付款 / 派送 / 签收等物流通知自动忽略。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            WhitelistEditor(
                items = preferences.weidianMerchantWhitelist,
                inputTag = "weidian_merchant_input",
                addTag = "weidian_merchant_add",
                onUpdate = onUpdateMerchants,
            )
            CleanSwitchRow(
                label = "同时监听微店「推送消息」渠道",
                checked = preferences.weidianPushChannelEnabled,
                tag = "weidian_push_switch",
                onChange = onTogglePushChannel,
            )
            CleanSwitchRow(
                label = "确认入库后自动清理微店通知",
                checked = preferences.autoCleanWeidian,
                tag = "auto_clean_weidian",
                onChange = onToggleAutoClean,
            )
        }
    }
}

@Composable
private fun WhitelistEditor(
    items: List<String>,
    inputTag: String,
    addTag: String,
    onUpdate: (List<String>) -> Unit,
) {
    var input by remember { mutableStateOf("") }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(
            value = input,
            onValueChange = { input = it },
            modifier = Modifier.weight(1f).testTag(inputTag),
            singleLine = true,
        )
        FilledTonalButton(
            onClick = {
                val value = input.trim()
                if (value.isNotEmpty() && value !in items) {
                    onUpdate(items + value)
                }
                input = ""
            },
            modifier = Modifier.testTag(addTag),
        ) {
            Text("添加")
        }
    }
    items.forEach { item ->
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                "· $item",
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.weight(1f),
            )
            IconButton(onClick = { onUpdate(items - item) }, modifier = Modifier.testTag("remove_${item.hashCode()}")) {
                Icon(Icons.Default.Delete, contentDescription = "移除 $item")
            }
        }
    }
}

@Composable
private fun CleanSwitchRow(
    label: String,
    checked: Boolean,
    tag: String,
    onChange: (Boolean) -> Unit,
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = onChange, modifier = Modifier.testTag(tag))
    }
}

@Composable
private fun AuditLogCard(
    logs: List<CaptureAuditLog>,
    zoneId: ZoneId,
    onClear: () -> Unit,
) {
    Card(
        shape = androidx.compose.foundation.shape.RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "捕获审计日志（保留 7 天）",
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
                            "${formatTime(log.createdAtEpochMillis, zoneId)} · ${log.sourceName ?: "未知来源"} · ${log.outcome}" +
                                if (log.cleaned) " · 已清理" else " · 未清理",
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
                            Text(it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        }
    }
}

private fun formatTime(millis: Long, zone: ZoneId): String {
    val zdt = Instant.ofEpochMilli(millis).atZone(zone)
    return "%02d-%02d %02d:%02d".format(zdt.monthValue, zdt.dayOfMonth, zdt.hour, zdt.minute)
}
