package com.campuseats.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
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
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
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
import com.campuseats.parser.ParseMode
import com.campuseats.parser.StoredKeywordList
import com.campuseats.parser.TriggerAttachmentKind
import com.campuseats.parser.TriggerMode
import com.campuseats.parser.WatchSourceType
import com.campuseats.storage.CaptureAuditLog
import com.campuseats.storage.DurableInboxEntry
import com.campuseats.storage.InboxStatus
import com.campuseats.storage.MerchantProfile
import com.campuseats.storage.PickupPoint
import com.campuseats.storage.WatchSource
import com.campuseats.storage.parseWatchKeywords
import com.campuseats.ui.theme.LocalSemanticColors
import java.time.Instant
import java.time.ZoneId

/**
 * 绑定向导提交回调：归属商家、精准群名、来源类型、群词表、常用取餐点，以及触发方式、
 * 解析方式与按条件触发的条件配置。调用方只负责把这份草稿落到来源仓库。
 */
typealias WatchSourceAddCallback = (
    merchantId: String,
    sourceName: String,
    type: WatchSourceType,
    keywordList: StoredKeywordList,
    pickupPointIds: List<String>,
    triggerMode: TriggerMode,
    parseMode: ParseMode,
    triggerAtAll: Boolean,
    triggerSenders: List<String>,
    triggerAttachments: List<TriggerAttachmentKind>,
    triggerKeywords: List<String>,
) -> Unit

/** 回写既有来源的触发闸门与解析方式配置。 */
typealias WatchSourceTriggerConfigCallback = (
    id: String,
    triggerMode: TriggerMode,
    parseMode: ParseMode,
    triggerAtAll: Boolean,
    triggerSenders: List<String>,
    triggerAttachments: List<TriggerAttachmentKind>,
    triggerKeywords: List<String>,
) -> Unit

/**
 * 通知捕获设置页：权限引导、发团来源、已屏蔽来源管理、识别词表入口、7 天捕获日志查看与一键清空。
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
    pickupPoints: List<PickupPoint> = emptyList(),
    captureAlertsEnabled: Boolean = true,
    onToggleCaptureAlerts: (Boolean) -> Unit = {},
    onAddWatchSource: WatchSourceAddCallback = { _, _, _, _, _, _, _, _, _, _, _ -> },
    onUpdateWatchTriggerConfig: WatchSourceTriggerConfigCallback = { _, _, _, _, _, _, _ -> },
    onRemoveWatchSource: (String) -> Unit = {},
    onToggleWatchSource: (String, Boolean) -> Unit = { _, _ -> },
    onUpdateWatchKeywords: (String, StoredKeywordList) -> Unit = { _, _ -> },
    onUpdateWatchSupportedPoints: (String, List<String>) -> Unit = { _, _ -> },
    onOpenMerchant: (String) -> Unit = {},
    globalKeywords: StoredKeywordList = StoredKeywordList(),
    auditLogs: List<CaptureAuditLog>,
    zoneId: ZoneId,
    inboxEntries: List<DurableInboxEntry> = emptyList(),
    onResubmitInbox: (String) -> Unit = {},
    expirySummaryEnabled: Boolean = false,
    expirySummaryHour: Int = 10,
    expirySummaryMinute: Int = 0,
    onToggleExpirySummary: (Boolean) -> Unit = {},
    onSetExpirySummaryTime: (hour: Int, minute: Int) -> Unit = { _, _ -> },
    notifyGuideSeen: Boolean = false,
    onGuideDismissed: () -> Unit = {},
    keepAliveNotificationEnabled: Boolean = false,
    onToggleKeepAlive: (Boolean) -> Unit = {},
    notificationHealth: NotificationHealthStatus = NotificationHealthStatus.EMPTY,
    onClearNotificationHealth: () -> Unit = {},
    adviceAutoGenerateEnabled: Boolean = false,
    adviceDailyHour: Int = 20,
    adviceDailyMinute: Int = 0,
    adviceNotifyEnabled: Boolean = true,
    onToggleAdviceAutoGenerate: (Boolean) -> Unit = {},
    onSetAdviceTime: (hour: Int, minute: Int) -> Unit = { _, _ -> },
    onToggleAdviceNotify: (Boolean) -> Unit = {},
    onBack: () -> Unit,
    onOpenPermissionSettings: () -> Unit,
    onRequestBatteryOptimization: () -> Unit = {},
    onOpenAppSettings: () -> Unit = {},
    onRefreshBatteryStatus: () -> Unit = {},
    onRemoveIgnoredSource: (String) -> Unit,
    onOpenKeywordLexicon: () -> Unit = {},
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

            if (!notifyGuideSeen) {
                NotifyGuideCard(onDismiss = onGuideDismissed)
            }

            BatteryKeepAliveCard(
                ignoredBatteryOptimizations = batteryOptimizationIgnored,
                onRequestBatteryOptimization = onRequestBatteryOptimization,
                onOpenAppSettings = onOpenAppSettings,
                onRefresh = onRefreshBatteryStatus,
            )

            ExpirySummaryCard(
                enabled = expirySummaryEnabled,
                hour = expirySummaryHour,
                minute = expirySummaryMinute,
                onToggle = onToggleExpirySummary,
                onSetTime = onSetExpirySummaryTime,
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

            AdviceAutoGenerateCard(
                enabled = adviceAutoGenerateEnabled,
                hour = adviceDailyHour,
                minute = adviceDailyMinute,
                notifyEnabled = adviceNotifyEnabled,
                onToggle = onToggleAdviceAutoGenerate,
                onSetTime = onSetAdviceTime,
                onToggleNotify = onToggleAdviceNotify,
            )

            WatchSourceCard(
                watchSources = watchSources,
                merchants = merchants,
                points = pickupPoints,
                captureAlertsEnabled = captureAlertsEnabled,
                globalKeywords = globalKeywords,
                auditLogs = auditLogs,
                onToggleCaptureAlerts = onToggleCaptureAlerts,
                onAddWatchSource = onAddWatchSource,
                onUpdateWatchTriggerConfig = onUpdateWatchTriggerConfig,
                onRemoveWatchSource = onRemoveWatchSource,
                onToggleWatchSource = onToggleWatchSource,
                onUpdateWatchKeywords = onUpdateWatchKeywords,
                onUpdateWatchSupportedPoints = onUpdateWatchSupportedPoints,
                onOpenMerchant = onOpenMerchant,
            )

            KeywordLexiconEntryCard(
                globalKeywords = globalKeywords,
                onOpen = onOpenKeywordLexicon,
            )

            IgnoredSourcesCard(
                sources = ignoredSources,
                onRemove = onRemoveIgnoredSource,
            )

            AuditLogCard(
                logs = auditLogs,
                zoneId = zoneId,
                inboxEntries = inboxEntries,
                onResubmit = onResubmitInbox,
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
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                imageVector = Icons.Default.Notifications,
                contentDescription = null,
                modifier = Modifier.width(20.dp),
                tint = MaterialTheme.colorScheme.primary,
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

/** 偏好开关行：左侧说明文案，右侧开关；临期汇总与采购建议卡片共用同一行口径。 */
@Composable
private fun PreferenceToggleRow(
    description: String,
    checked: Boolean,
    onToggle: (Boolean) -> Unit,
    switchTag: String,
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(
                description,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Switch(
            checked = checked,
            onCheckedChange = onToggle,
            modifier = Modifier.testTag(switchTag),
        )
    }
}

/** 偏好时刻选择行：触发时刻按钮 + TimePicker 弹窗；两张卡片共用同一套交互。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PreferenceTimeRow(
    hour: Int,
    minute: Int,
    onSetTime: (hour: Int, minute: Int) -> Unit,
    buttonTag: String,
    confirmTag: String,
    dialogTitle: String,
) {
    var showTimePicker by remember { mutableStateOf(false) }

    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            "触发时刻",
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.weight(1f),
        )
        OutlinedButton(
            onClick = { showTimePicker = true },
            modifier = Modifier.testTag(buttonTag),
        ) {
            Text("%02d:%02d".format(hour, minute))
        }
    }

    if (showTimePicker) {
        val pickerState = rememberTimePickerState(
            initialHour = hour,
            initialMinute = minute,
            is24Hour = true,
        )
        AlertDialog(
            onDismissRequest = { showTimePicker = false },
            title = { Text(dialogTitle) },
            text = { TimePicker(state = pickerState) },
            confirmButton = {
                TextButton(
                    onClick = {
                        onSetTime(pickerState.hour, pickerState.minute)
                        showTimePicker = false
                    },
                    modifier = Modifier.testTag(confirmTag),
                ) { Text("确定") }
            },
            dismissButton = {
                TextButton(onClick = { showTimePicker = false }) { Text("取消") }
            },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ExpirySummaryCard(
    enabled: Boolean,
    hour: Int,
    minute: Int,
    onToggle: (Boolean) -> Unit,
    onSetTime: (hour: Int, minute: Int) -> Unit,
) {
    SettingsCard(title = "每日临期汇总通知") {
        PreferenceToggleRow(
            description = "每天固定时刻汇总当天临期 / 已过期的囤货条目，只发一条；仅记生产日期、没有到期日的条目不会误报。",
            checked = enabled,
            onToggle = onToggle,
            switchTag = "expiry_summary_switch",
        )
        if (enabled) {
            PreferenceTimeRow(
                hour = hour,
                minute = minute,
                onSetTime = onSetTime,
                buttonTag = "expiry_summary_time_button",
                confirmTag = "expiry_summary_time_confirm",
                dialogTitle = "选择每日提醒时刻",
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AdviceAutoGenerateCard(
    enabled: Boolean,
    hour: Int,
    minute: Int,
    notifyEnabled: Boolean,
    onToggle: (Boolean) -> Unit,
    onSetTime: (hour: Int, minute: Int) -> Unit,
    onToggleNotify: (Boolean) -> Unit,
) {
    SettingsCard(title = "每日定时自动生成 AI 采购建议") {
        PreferenceToggleRow(
            description = "每天固定时刻比对本地囤货、关注单品与团购活动，确有新变化才生成一次采购建议；没有实质变化不会打扰你。",
            checked = enabled,
            onToggle = onToggle,
            switchTag = "advice_auto_switch",
        )
        if (enabled) {
            PreferenceTimeRow(
                hour = hour,
                minute = minute,
                onSetTime = onSetTime,
                buttonTag = "advice_time_button",
                confirmTag = "advice_time_confirm",
                dialogTitle = "选择每日生成时刻",
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "生成后发送通知",
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.weight(1f),
                )
                Switch(
                    checked = notifyEnabled,
                    onCheckedChange = onToggleNotify,
                    modifier = Modifier.testTag("advice_notify_switch"),
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun WatchSourceCard(
    watchSources: List<WatchSource>,
    merchants: List<MerchantProfile>,
    points: List<PickupPoint>,
    captureAlertsEnabled: Boolean,
    globalKeywords: StoredKeywordList,
    auditLogs: List<CaptureAuditLog>,
    onToggleCaptureAlerts: (Boolean) -> Unit,
    onAddWatchSource: WatchSourceAddCallback,
    onUpdateWatchTriggerConfig: WatchSourceTriggerConfigCallback,
    onRemoveWatchSource: (String) -> Unit,
    onToggleWatchSource: (String, Boolean) -> Unit,
    onUpdateWatchKeywords: (String, StoredKeywordList) -> Unit,
    onUpdateWatchSupportedPoints: (String, List<String>) -> Unit,
    onOpenMerchant: (String) -> Unit,
) {
    var sourceName by remember { mutableStateOf("") }
    var merchantId by remember { mutableStateOf<String?>(null) }
    var type by remember { mutableStateOf(WatchSourceType.GROUP_CHAT) }
    var selectedPointIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var triggerMode by remember { mutableStateOf(TriggerMode.CONDITIONAL) }
    var parseMode by remember { mutableStateOf(ParseMode.LOCAL_ONLY) }
    var triggerAtAll by remember { mutableStateOf(false) }
    var sendersDraft by remember { mutableStateOf("") }
    var attachmentsDraft by remember { mutableStateOf<Set<TriggerAttachmentKind>>(emptySet()) }
    var keywordsDraft by remember { mutableStateOf("") }
    var editingKeywordsFor by remember { mutableStateOf<WatchSource?>(null) }
    var editingPointsFor by remember { mutableStateOf<WatchSource?>(null) }
    var editingTriggerFor by remember { mutableStateOf<WatchSource?>(null) }

    // 最近来源：只取捕获日志里的会话名元数据（不落正文 / 私聊内容），排除已绑定来源，供向导一键带入。
    val recentSources = remember(auditLogs, watchSources) {
        val boundNames = watchSources.map { it.sourceName.trim() }.toSet()
        auditLogs
            .asSequence()
            .mapNotNull { it.title?.trim()?.takeIf { name -> name.isNotEmpty() && name !in boundNames } }
            .distinct()
            .toList()
            .takeLast(6)
            .reversed()
    }

    SettingsCard(title = "发团来源") {
        Text(
            "绑定即复制一份全局词表到本群，此后全局改动不跟随；该群可单独增删词。商家私聊发来小程序 / 链接 / 时间表达时按信号规则处理。",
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
            Column(Modifier.fillMaxWidth()) {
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
                        Text(
                            source.keywordListSummary(),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(
                            source.pickupPointSummary(points),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(
                            source.triggerParseSummary(),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        if (source.hasEmptyCondition) {
                            Text(
                                "未设置触发条件 · 暂不解析",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.error,
                                modifier = Modifier
                                    .clickable { editingTriggerFor = source }
                                    .testTag("watch_empty_condition_${source.id.hashCode()}"),
                            )
                        }
                    }
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Checkbox(
                            checked = source.enabled,
                            onCheckedChange = { onToggleWatchSource(source.id, it) },
                            modifier = Modifier.testTag("watch_toggle_${source.id.hashCode()}"),
                        )
                        Text("启用", style = MaterialTheme.typography.labelSmall)
                    }
                    IconButton(
                        onClick = { onOpenMerchant(source.merchantId) },
                        modifier = Modifier.testTag("watch_open_${source.id.hashCode()}"),
                    ) {
                        Icon(
                            Icons.AutoMirrored.Filled.KeyboardArrowRight,
                            contentDescription = "查看商家 ${source.sourceName}",
                        )
                    }
                    IconButton(
                        onClick = { onRemoveWatchSource(source.id) },
                        modifier = Modifier.testTag("watch_remove_${source.id.hashCode()}"),
                    ) {
                        Icon(Icons.Default.Delete, contentDescription = "移除发团来源 ${source.sourceName}")
                    }
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    TextButton(
                        onClick = { editingTriggerFor = source },
                        modifier = Modifier.testTag("watch_trigger_${source.id.hashCode()}"),
                    ) {
                        Text("触发")
                    }
                    TextButton(
                        onClick = { editingKeywordsFor = source },
                        modifier = Modifier.testTag("watch_keywords_${source.id.hashCode()}"),
                    ) {
                        Text("词表")
                    }
                    TextButton(
                        onClick = { editingPointsFor = source },
                        modifier = Modifier.testTag("watch_points_${source.id.hashCode()}"),
                    ) {
                        Text("取餐点")
                    }
                }
            }
        }
        if (watchSources.isEmpty()) {
            Text(
                "还没有发团来源，先在下面添加一个。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        Text("添加来源", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
        if (recentSources.isNotEmpty()) {
            Text(
                "最近来源（仅本地会话名，不含聊天正文）",
                style = MaterialTheme.typography.labelMedium,
            )
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                recentSources.forEach { recent ->
                    FilterChip(
                        selected = sourceName == recent,
                        onClick = { sourceName = recent },
                        label = { Text(recent) },
                        modifier = Modifier
                            .padding(end = 4.dp)
                            .testTag("watch_recent_${recent.hashCode()}"),
                    )
                }
            }
        }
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

        Text("触发方式", style = MaterialTheme.typography.labelMedium)
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            TriggerMode.entries.forEach { option ->
                FilterChip(
                    selected = triggerMode == option,
                    onClick = { triggerMode = option },
                    label = { Text(option.displayName) },
                    modifier = Modifier.testTag("watch_trigger_mode_${option.name}"),
                )
            }
        }
        Text("解析方式", style = MaterialTheme.typography.labelMedium)
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            ParseMode.entries.forEach { option ->
                FilterChip(
                    selected = parseMode == option,
                    onClick = { parseMode = option },
                    label = { Text(option.displayName) },
                    modifier = Modifier.testTag("watch_parse_mode_${option.name}"),
                )
            }
        }

        if (triggerMode == TriggerMode.CONDITIONAL) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(
                    checked = triggerAtAll,
                    onCheckedChange = { triggerAtAll = it },
                    modifier = Modifier.testTag("watch_trigger_at_all"),
                )
                Text("@所有人 全员消息", style = MaterialTheme.typography.labelMedium)
            }
            OutlinedTextField(
                value = sendersDraft,
                onValueChange = { sendersDraft = it },
                label = { Text("放行发送人昵称（逗号分隔）") },
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("watch_trigger_senders"),
            )
            Text("附件载体", style = MaterialTheme.typography.labelMedium)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                TriggerAttachmentKind.entries.forEach { option ->
                    FilterChip(
                        selected = option in attachmentsDraft,
                        onClick = {
                            attachmentsDraft = if (option in attachmentsDraft) {
                                attachmentsDraft - option
                            } else {
                                attachmentsDraft + option
                            }
                        },
                        label = { Text(option.displayName) },
                        modifier = Modifier
                            .padding(end = 4.dp)
                            .testTag("watch_trigger_attachment_${option.name}"),
                    )
                }
            }
            OutlinedTextField(
                value = keywordsDraft,
                onValueChange = { keywordsDraft = it },
                label = { Text("触发词（逗号分隔）") },
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("watch_trigger_keywords"),
            )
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
        Text(
            "支持的取餐点（可多选，不选表示未指定）",
            style = MaterialTheme.typography.labelMedium,
        )
        if (points.isNotEmpty()) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                points.forEach { point ->
                    FilterChip(
                        selected = point.id in selectedPointIds,
                        onClick = {
                            selectedPointIds = if (point.id in selectedPointIds) {
                                selectedPointIds - point.id
                            } else {
                                selectedPointIds + point.id
                            }
                        },
                        label = { Text(point.name) },
                        modifier = Modifier
                            .padding(end = 4.dp)
                            .testTag("watch_add_point_${point.id.hashCode()}"),
                    )
                }
            }
        } else {
            Text(
                "还没有常用取餐点；可先在「常用取餐点」里新增。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        FilledTonalButton(
            onClick = {
                val name = sourceName.trim()
                val target = merchantId
                if (name.isNotEmpty() && target != null) {
                    // 绑定即复制当前全局词表快照，可在该群的词表弹窗里再改。
                    onAddWatchSource(
                        target,
                        name,
                        type,
                        globalKeywords,
                        selectedPointIds.toList(),
                        triggerMode,
                        parseMode,
                        triggerAtAll,
                        sendersDraft.split(",").map { it.trim() }.filter { it.isNotEmpty() },
                        attachmentsDraft.toList(),
                        keywordsDraft.split(",").map { it.trim() }.filter { it.isNotEmpty() },
                    )
                    sourceName = ""
                    selectedPointIds = emptySet()
                    triggerAtAll = false
                    sendersDraft = ""
                    attachmentsDraft = emptySet()
                    keywordsDraft = ""
                }
            },
            modifier = Modifier.testTag("watch_add"),
        ) {
            Text("添加发团来源")
        }
    }

    editingKeywordsFor?.let { source ->
        var openDraft by remember(source.id) {
            mutableStateOf(source.keywordList.open.joinToString("，"))
        }
        var stopDraft by remember(source.id) {
            mutableStateOf(source.keywordList.stop.joinToString("，"))
        }
        var blockDraft by remember(source.id) {
            mutableStateOf(source.keywordList.block.joinToString("，"))
        }
        AlertDialog(
            onDismissRequest = { editingKeywordsFor = null },
            title = { Text("「${source.sourceName}」的群词表") },
            text = {
                Column(
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 520.dp)
                        .verticalScroll(rememberScrollState()),
                ) {
                    Text(
                        "只对本群生效；保存后全局词表改动不会再跟随该群。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    OutlinedTextField(
                        value = openDraft,
                        onValueChange = { openDraft = it },
                        label = { Text("开团词（逗号 / 空格分隔）") },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("watch_keywords_open_input"),
                    )
                    OutlinedTextField(
                        value = stopDraft,
                        onValueChange = { stopDraft = it },
                        label = { Text("停接词（逗号 / 空格分隔）") },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("watch_keywords_stop_input"),
                    )
                    OutlinedTextField(
                        value = blockDraft,
                        onValueChange = { blockDraft = it },
                        label = { Text("屏蔽词（逗号 / 空格分隔）") },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("watch_keywords_block_input"),
                    )
                }
            },
            confirmButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(
                        onClick = {
                            onUpdateWatchKeywords(source.id, globalKeywords)
                            editingKeywordsFor = null
                        },
                        modifier = Modifier.testTag("watch_keywords_restore_global"),
                    ) {
                        Text("恢复为当前全局词表")
                    }
                    TextButton(
                        onClick = {
                            onUpdateWatchKeywords(
                                source.id,
                                StoredKeywordList(
                                    open = parseKeywordText(openDraft),
                                    stop = parseKeywordText(stopDraft),
                                    block = parseKeywordText(blockDraft),
                                ),
                            )
                            editingKeywordsFor = null
                        },
                        modifier = Modifier.testTag("watch_keywords_save"),
                    ) {
                        Text("保存")
                    }
                }
            },
            dismissButton = {
                TextButton(onClick = { editingKeywordsFor = null }) { Text("取消") }
            },
        )
    }

    editingPointsFor?.let { source ->
        var draft by remember(source.id) { mutableStateOf(source.pickupPointIds.toSet()) }
        AlertDialog(
            onDismissRequest = { editingPointsFor = null },
            title = { Text("「${source.sourceName}」的取餐点") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "勾选该来源支持的取餐点；不选表示未指定。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        points.forEach { point ->
                            FilterChip(
                                selected = point.id in draft,
                                onClick = {
                                    draft = if (point.id in draft) draft - point.id else draft + point.id
                                },
                                label = { Text(point.name) },
                                modifier = Modifier.testTag("watch_point_edit_${point.id.hashCode()}"),
                            )
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        onUpdateWatchSupportedPoints(source.id, draft.toList())
                        editingPointsFor = null
                    },
                    modifier = Modifier.testTag("watch_points_save"),
                ) { Text("保存") }
            },
            dismissButton = {
                TextButton(onClick = { editingPointsFor = null }) { Text("取消") }
            },
        )
    }

    editingTriggerFor?.let { source ->
        var draftMode by remember(source.id) { mutableStateOf(source.triggerMode) }
        var draftParse by remember(source.id) { mutableStateOf(source.parseMode) }
        var draftAtAll by remember(source.id) { mutableStateOf(source.triggerAtAll) }
        var draftSenders by remember(source.id) { mutableStateOf(source.triggerSenders.joinToString("，")) }
        var draftAttachments by remember(source.id) { mutableStateOf(source.triggerAttachments.toSet()) }
        var draftKeywords by remember(source.id) { mutableStateOf(source.triggerKeywords.joinToString("，")) }
        AlertDialog(
            onDismissRequest = { editingTriggerFor = null },
            title = { Text("「${source.sourceName}」的触发条件") },
            text = {
                Column(
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 520.dp)
                        .verticalScroll(rememberScrollState()),
                ) {
                    Text(
                        "按条件触发时，一项都不勾选会暂不解析该来源的通知；显式取消全部勾选即进入此态。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text("触发方式", style = MaterialTheme.typography.labelMedium)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        TriggerMode.entries.forEach { option ->
                            FilterChip(
                                selected = draftMode == option,
                                onClick = { draftMode = option },
                                label = { Text(option.displayName) },
                                modifier = Modifier.testTag("watch_trigger_edit_mode_${option.name}"),
                            )
                        }
                    }
                    Text("解析方式", style = MaterialTheme.typography.labelMedium)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        ParseMode.entries.forEach { option ->
                            FilterChip(
                                selected = draftParse == option,
                                onClick = { draftParse = option },
                                label = { Text(option.displayName) },
                                modifier = Modifier.testTag("watch_trigger_edit_parse_${option.name}"),
                            )
                        }
                    }
                    if (draftMode == TriggerMode.CONDITIONAL) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(
                                checked = draftAtAll,
                                onCheckedChange = { draftAtAll = it },
                                modifier = Modifier.testTag("watch_trigger_edit_at_all"),
                            )
                            Text("@所有人 全员消息", style = MaterialTheme.typography.labelMedium)
                        }
                        OutlinedTextField(
                            value = draftSenders,
                            onValueChange = { draftSenders = it },
                            label = { Text("放行发送人昵称（逗号分隔）") },
                            singleLine = true,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("watch_trigger_edit_senders"),
                        )
                        Text("附件载体", style = MaterialTheme.typography.labelMedium)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            TriggerAttachmentKind.entries.forEach { option ->
                                FilterChip(
                                    selected = option in draftAttachments,
                                    onClick = {
                                        draftAttachments = if (option in draftAttachments) {
                                            draftAttachments - option
                                        } else {
                                            draftAttachments + option
                                        }
                                    },
                                    label = { Text(option.displayName) },
                                    modifier = Modifier
                                        .padding(end = 4.dp)
                                        .testTag("watch_trigger_edit_attachment_${option.name}"),
                                )
                            }
                        }
                        OutlinedTextField(
                            value = draftKeywords,
                            onValueChange = { draftKeywords = it },
                            label = { Text("触发词（逗号分隔）") },
                            singleLine = true,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("watch_trigger_edit_keywords"),
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        onUpdateWatchTriggerConfig(
                            source.id,
                            draftMode,
                            draftParse,
                            draftAtAll,
                            parseWatchKeywords(draftSenders),
                            draftAttachments.toList(),
                            parseWatchKeywords(draftKeywords),
                        )
                        editingTriggerFor = null
                    },
                    modifier = Modifier.testTag("watch_trigger_edit_save"),
                ) { Text("保存") }
            },
            dismissButton = {
                TextButton(onClick = { editingTriggerFor = null }) { Text("取消") }
            },
        )
    }
}

/** 把「甲,乙 丙、丁」这类输入切成去重词表。 */
private fun parseKeywordText(raw: String): List<String> = parseWatchKeywords(raw)

private fun WatchSource.pickupPointSummary(points: List<PickupPoint>): String {
    val names = pickupPointIds.mapNotNull { id -> points.firstOrNull { it.id == id }?.name }
    return if (names.isEmpty()) "取餐点：未指定" else "取餐点：${names.joinToString("、")}"
}

private fun WatchSource.keywordListSummary(): String {
    val list = keywordList
    if (list.totalCount() == 0) return "词表：继承全局"
    return "群词表：开团 ${list.open.size} · 停接 ${list.stop.size} · 屏蔽 ${list.block.size}"
}

/**
 * 来源行触发 / 解析摘要：不点开弹窗也能判断该群会不会解析。
 * 空条件来源另有「未设置触发条件 · 暂不解析」红字单独标出，这里不猜命中词数。
 */
internal fun WatchSource.triggerParseSummary(): String {
    val triggerLabel = when (triggerMode) {
        TriggerMode.ANY_NOTIFICATION -> "收到即触发"
        TriggerMode.CONDITIONAL -> "按条件"
    }
    val parseLabel = when (parseMode) {
        ParseMode.LOCAL_ONLY -> "纯本地"
        ParseMode.AI_HOSTED -> "AI 托管"
    }
    val segments = mutableListOf(triggerLabel)
    if (triggerMode == TriggerMode.CONDITIONAL) {
        val conditionParts = buildList {
            if (triggerKeywords.isNotEmpty()) add("命中 ${triggerKeywords.size} 词")
            if (triggerSenders.isNotEmpty()) add("放行 ${triggerSenders.size} 人")
            if (triggerAttachments.isNotEmpty()) add("附件 ${triggerAttachments.size} 类")
            if (triggerAtAll) add("@所有人")
        }
        segments.add(if (conditionParts.isEmpty()) "条件未配置" else conditionParts.joinToString(" · "))
    }
    segments.add(parseLabel)
    return segments.joinToString(" · ")
}

@Composable
private fun KeywordLexiconEntryCard(
    globalKeywords: StoredKeywordList,
    onOpen: () -> Unit,
) {
    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onOpen)
            .testTag("keyword_lexicon_entry"),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(16.dp),
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    "本地识别词表",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    keywordLexiconSummary(globalKeywords),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.testTag("keyword_lexicon_summary"),
                )
            }
            Icon(
                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = "管理识别词表",
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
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
    inboxEntries: List<DurableInboxEntry> = emptyList(),
    onResubmit: (String) -> Unit = {},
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
        val activeInbox = inboxEntries.filter { it.status != InboxStatus.DONE }
        if (activeInbox.isNotEmpty()) {
            Text(
                "待处理队列（48h 内）",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
            )
            activeInbox.take(50).forEach { entry ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            buildString {
                                append(formatTime(entry.receivedAt, zoneId))
                                append(" · ").append(entry.sourceKey)
                                append(" · ").append(inboxStatusLabel(entry.status))
                                if (entry.retryCount > 0) append(" · 重试 ${entry.retryCount}")
                            },
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            entry.rawBody.lineSequence().firstOrNull().orEmpty().take(60),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    TextButton(
                        onClick = { onResubmit(entry.id) },
                        modifier = Modifier.testTag("inbox_resubmit_${entry.id}"),
                    ) {
                        Text("重新解析")
                    }
                }
            }
        }
    }
}

private fun inboxStatusLabel(status: InboxStatus): String = when (status) {
    InboxStatus.PENDING -> "待处理"
    InboxStatus.PROCESSING -> "处理中"
    InboxStatus.FAILED -> "重试失败"
    InboxStatus.DONE -> "已完成"
}

private fun outcomeLabel(outcome: String): String = when (outcome) {
    "AutoPromoted" -> "已生成开团活动"
    "LeadCreated" -> "已捕获线索"
    "ClosedExisting" -> "已联动停接"
    "CutoffUpdated" -> "已更新截单时间"
    "Failed" -> "写入失败"
    "Ignored", "Rejected" -> "已忽略"
    else -> outcome
}

private fun formatTime(millis: Long, zone: ZoneId): String {
    val zdt = Instant.ofEpochMilli(millis).atZone(zone)
    return "%02d-%02d %02d:%02d".format(zdt.monthValue, zdt.dayOfMonth, zdt.hour, zdt.minute)
}
