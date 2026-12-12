package com.campuseats.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.campuseats.notify.NotificationHealthStatus
import com.campuseats.notify.sourceAppDisplayName
import com.campuseats.ui.theme.LocalSemanticColors
import java.time.ZoneId

/**
 * 通知捕获顶部健康状态条：把通知使用权、监听三步引导、常驻保活通知、健康卡与后台保活诊断收敛到一处。
 *
 * 全部正常时折叠为单行状态灯；权限丢失 / 监听断连 / 保活异常 / 通知详情被隐藏任一项出现时，
 * 自动展开诊断与引导卡片；用户也可点行首箭头手动展开查看健康元数据。
 */
@Composable
fun NotificationHealthBanner(
    permissionGranted: Boolean,
    listenerConnected: Boolean,
    batteryOptimizationIgnored: Boolean,
    notifyGuideSeen: Boolean,
    keepAliveNotificationEnabled: Boolean,
    notificationHealth: NotificationHealthStatus,
    zoneId: ZoneId,
    onOpenPermissionSettings: () -> Unit,
    onRequestBatteryOptimization: () -> Unit,
    onOpenAppSettings: () -> Unit,
    onRefreshBatteryStatus: () -> Unit,
    onGuideDismissed: () -> Unit,
    onToggleKeepAlive: (Boolean) -> Unit,
    onClearNotificationHealth: () -> Unit,
) {
    val semanticColors = LocalSemanticColors.current
    var manuallyExpanded by remember { mutableStateOf(false) }

    val issues = buildList {
        if (!permissionGranted) add("通知使用权未授予")
        if (!listenerConnected) add("监听服务已断连")
        if (!batteryOptimizationIgnored) add("后台保活未完成")
        if (notificationHealth.needsVisibilityHint) add("通知详情可能被隐藏")
    }
    val anomaly = issues.isNotEmpty()
    val expanded = anomaly || manuallyExpanded

    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("health_banner"),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("health_banner_row"),
            ) {
                Icon(
                    imageVector = Icons.Default.Notifications,
                    contentDescription = null,
                    modifier = Modifier.width(20.dp),
                    tint = MaterialTheme.colorScheme.primary,
                )
                Spacer(Modifier.width(8.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f),
                ) {
                    val dotColor = if (anomaly) semanticColors.amber else MaterialTheme.colorScheme.secondary
                    Spacer(
                        modifier = Modifier
                            .width(10.dp)
                            .heightIn(min = 10.dp)
                            .clip(CircleShape)
                            .background(dotColor)
                            .testTag("health_banner_dot"),
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = if (anomaly) issues.joinToString("、") else "通知捕获运行正常",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.testTag("health_banner_summary"),
                    )
                }
                Icon(
                    imageVector = if (expanded) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
                    contentDescription = if (expanded) "收起诊断" else "展开诊断",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier
                        .clip(CircleShape)
                        .clickable { manuallyExpanded = !manuallyExpanded }
                        .testTag("health_banner_expand"),
                )
            }

            if (expanded) {
                PermissionCard(
                    granted = permissionGranted,
                    onOpenSettings = onOpenPermissionSettings,
                )

                if (!notifyGuideSeen) {
                    NotifyGuideCard(onDismiss = onGuideDismissed)
                }

                BatteryKeepAliveCard(
                    ignoredBatteryOptimizations = batteryOptimizationIgnored,
                    onRequestBatteryOptimization = onRequestBatteryOptimization,
                    onOpenAppSettings = onOpenAppSettings,
                    onRefresh = onRefreshBatteryStatus,
                )

                KeepAliveNotificationCard(
                    enabled = keepAliveNotificationEnabled,
                    onToggle = onToggleKeepAlive,
                )

                NotificationHealthCard(
                    health = notificationHealth,
                    zoneId = zoneId,
                    onClear = onClearNotificationHealth,
                )
            }
        }
    }
}

@Composable
private fun SettingsCard(title: String, content: @Composable () -> Unit) {
    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
            )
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
private fun NotifyGuideCard(onDismiss: () -> Unit) {
    SettingsCard(title = "通知监听三步引导") {
        Text(
            "按下面三步设置，锁屏和后台才能正常收到微信群消息：",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            "① 微信通知显示消息详情：在微信「我 → 设置 → 新消息通知」打开「通知显示消息详情」，锁屏也能看到群消息正文。",
            style = MaterialTheme.typography.bodyMedium,
        )
        Text(
            "② 系统锁屏显示通知内容：在系统通知设置里允许在锁屏上显示通知内容。",
            style = MaterialTheme.typography.bodyMedium,
        )
        Text(
            "③ 电池与后台：允许后台运行、不受电池优化限制，消息才不会被系统清掉。",
            style = MaterialTheme.typography.bodyMedium,
        )
        FilledTonalButton(
            onClick = onDismiss,
            modifier = Modifier.testTag("notify_guide_dismiss"),
        ) {
            Text("我知道了")
        }
    }
}

@Composable
private fun KeepAliveNotificationCard(
    enabled: Boolean,
    onToggle: (Boolean) -> Unit,
) {
    SettingsCard(title = "后台常驻保活通知") {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(
                    "开启后显示一条常驻通知，保持后台监听微信群消息；不想被通知打扰时可以随时关闭。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Switch(
                checked = enabled,
                onCheckedChange = onToggle,
                modifier = Modifier.testTag("keep_alive_switch"),
            )
        }
    }
}

@Composable
private fun NotificationHealthCard(
    health: NotificationHealthStatus,
    zoneId: ZoneId,
    onClear: () -> Unit,
) {
    val semanticColors = LocalSemanticColors.current
    SettingsCard(title = "通知健康卡") {
        Text(
            "只记录最近 20 条或 7 天内通知的元数据：时间、来源 App、正文长度、是否有正文；不保存标题、正文和群名。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (health.isEmpty) {
            Text(
                "尚未收到通知；消息到达后这里会显示最近通知的元数据。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                health.records.forEach { record ->
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            "${formatTime(record.epochMillis, zoneId)} · 来源：${sourceAppDisplayName(record.sourceAppPackage)}",
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        Text(
                            "正文长度：${record.bodyLength} 字 · ${if (record.bodyPresent) "有正文" else "无正文"}",
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                }
            }
            if (health.needsVisibilityHint) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(semanticColors.amberContainer)
                        .padding(12.dp)
                        .testTag("notify_health_warning"),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(
                        "标题或正文为空：通知详情可能被隐藏。",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = semanticColors.amber,
                    )
                    Text(
                        "请到微信「我 → 设置 → 新消息通知」打开「通知显示消息详情」，并在系统通知设置里允许锁屏显示通知内容。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
            ) {
                FilledTonalButton(
                    onClick = onClear,
                    modifier = Modifier.testTag("notify_health_clear_button"),
                ) {
                    Text("清空健康卡")
                }
            }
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

private fun formatTime(millis: Long, zone: ZoneId): String {
    val zdt = java.time.Instant.ofEpochMilli(millis).atZone(zone)
    return "%02d-%02d %02d:%02d".format(zdt.monthValue, zdt.dayOfMonth, zdt.hour, zdt.minute)
}
