package com.campuseats.ui.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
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
import com.campuseats.notify.NotificationHealthStatus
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
    listenerConnected: Boolean = true,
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
    notifyGuideSeen: Boolean = false,
    onGuideDismissed: () -> Unit = {},
    keepAliveNotificationEnabled: Boolean = false,
    onToggleKeepAlive: (Boolean) -> Unit = {},
    notificationHealth: NotificationHealthStatus = NotificationHealthStatus.EMPTY,
    onClearNotificationHealth: () -> Unit = {},
    onBack: () -> Unit,
    onOpenPermissionSettings: () -> Unit,
    onRequestBatteryOptimization: () -> Unit = {},
    onOpenAppSettings: () -> Unit = {},
    onRefreshBatteryStatus: () -> Unit = {},
    onRemoveIgnoredSource: (String) -> Unit,
    /** 已屏蔽的未绑定群名列表；逐行恢复监听后新消息重新可被捕获。 */
    mutedUnboundGroups: List<String> = emptyList(),
    onUnmuteUnboundGroup: (String) -> Unit = {},
    onOpenKeywordLexicon: () -> Unit = {},
    onClearAuditLogs: () -> Unit,
    onOpenSourceWizard: () -> Unit = {},
    onOpenScreenshotImport: () -> Unit = {},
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
            NotificationHealthBanner(
                permissionGranted = permissionGranted,
                listenerConnected = listenerConnected,
                batteryOptimizationIgnored = batteryOptimizationIgnored,
                notifyGuideSeen = notifyGuideSeen,
                keepAliveNotificationEnabled = keepAliveNotificationEnabled,
                notificationHealth = notificationHealth,
                zoneId = zoneId,
                onOpenPermissionSettings = onOpenPermissionSettings,
                onRequestBatteryOptimization = onRequestBatteryOptimization,
                onOpenAppSettings = onOpenAppSettings,
                onRefreshBatteryStatus = onRefreshBatteryStatus,
                onGuideDismissed = onGuideDismissed,
                onToggleKeepAlive = onToggleKeepAlive,
                onClearNotificationHealth = onClearNotificationHealth,
            )

            Card(
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        "发团来源",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        "从通知栏 / 最近群聊勾选会话批量建源；也可以上传微信群列表截图导入。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilledTonalButton(
                            onClick = onOpenSourceWizard,
                            modifier = Modifier.testTag("source_wizard_entry"),
                        ) { Text("从通知栏 / 最近群聊选择") }
                        OutlinedButton(
                            onClick = onOpenScreenshotImport,
                            modifier = Modifier.testTag("source_screenshot_entry"),
                        ) { Text("上传微信群列表截图") }
                    }
                }
            }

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

            MutedUnboundGroupsCard(
                groups = mutedUnboundGroups,
                onRestore = onUnmuteUnboundGroup,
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
            val ownerMerchant = merchants.firstOrNull { it.merchant.id == source.merchantId }?.merchant
            val merchantDefaultIds = ownerMerchant?.defaultPickupPointIds.orEmpty()
            Column(Modifier.fillMaxWidth()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(source.sourceName, style = MaterialTheme.typography.bodyMedium)
                        Text(
                            "${source.sourceType.displayName} · ${
                                ownerMerchant?.name ?: "商家已删除"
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
                            source.pickupPointSummary(points, merchantDefaultIds),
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
        val addMerchantDefaultIds = merchants
            .firstOrNull { it.merchant.id == merchantId }
            ?.merchant?.defaultPickupPointIds
            .orEmpty()
        Text(
            "支持的取餐点（可多选，点击点位即改为本群单独指定）",
            style = MaterialTheme.typography.labelMedium,
        )
        if (selectedPointIds.isEmpty()) {
            Text(
                "未单独指定时继承商家默认（${addMerchantDefaultIds.distinct().size} 个）",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.testTag("watch_add_points_inherit_hint"),
            )
        } else {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    "当前为本群单独指定（${selectedPointIds.size} 个）",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.secondary,
                )
                TextButton(
                    onClick = { selectedPointIds = emptySet() },
                    modifier = Modifier.testTag("watch_add_points_restore_default"),
                ) {
                    Text("恢复继承商家默认")
                }
            }
        }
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
        val merchantDefaultIds = merchants
            .firstOrNull { it.merchant.id == source.merchantId }
            ?.merchant?.defaultPickupPointIds
            .orEmpty()
        val defaultNames = merchantDefaultIds.distinct().mapNotNull { id ->
            points.firstOrNull { it.id == id }?.name
        }
        AlertDialog(
            onDismissRequest = { editingPointsFor = null },
            title = { Text("「${source.sourceName}」的取餐点") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (draft.isEmpty()) {
                        Text(
                            "未单独指定时继承商家默认（${merchantDefaultIds.distinct().size} 个）",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.testTag("watch_points_inherit_hint"),
                        )
                        if (defaultNames.isNotEmpty()) {
                            Text(
                                "当前继承：${defaultNames.joinToString("、")}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    } else {
                        Text(
                            "当前为本群单独指定（${draft.size} 个）；点击下方点位可增减或恢复继承商家默认。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.testTag("watch_points_override_hint"),
                        )
                    }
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
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (draft.isNotEmpty() || source.pickupPointIds.isNotEmpty()) {
                        TextButton(
                            onClick = {
                                onUpdateWatchSupportedPoints(source.id, emptyList())
                                editingPointsFor = null
                            },
                            modifier = Modifier.testTag("watch_points_restore_default"),
                        ) {
                            Text("恢复继承商家默认")
                        }
                    }
                    TextButton(
                        onClick = {
                            onUpdateWatchSupportedPoints(source.id, draft.toList())
                            editingPointsFor = null
                        },
                        modifier = Modifier.testTag("watch_points_save"),
                    ) { Text("保存") }
                }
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
        var draftKeywords by remember(source.id) {
            mutableStateOf(source.unifiedTriggerKeywords.joinToString("，"))
        }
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
                    Text("第一步：什么时候触发", style = MaterialTheme.typography.titleSmall)
                    Text(
                        if (draftMode == TriggerMode.ANY_NOTIFICATION) {
                            "该来源任意新消息都会触发识别并自动成场，适合专属接龙群或少闲聊群。"
                        } else {
                            "仅当消息命中下方任一条件时触发；若全部留空则暂不解析该来源。"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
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
                            label = { Text("开团触发词（复用本群开团词，逗号分隔）") },
                            singleLine = true,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("watch_trigger_edit_keywords"),
                        )
                    }
                    Text("第二步：交给谁解析", style = MaterialTheme.typography.titleSmall)
                    Text(
                        if (draftParse == ParseMode.LOCAL_ONLY) {
                            "仅用本机规则识别时间与餐段，零外发、无 AI 费用。"
                        } else {
                            "触发后自动交给已配置的 AI 模型解析复杂接龙，需先配置模型 Key。"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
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

private fun WatchSource.pickupPointSummary(
    points: List<PickupPoint>,
    merchantDefaultPointIds: List<String> = emptyList(),
): String {
    if (pickupPointIds.isNotEmpty()) {
        val names = pickupPointIds.mapNotNull { id -> points.firstOrNull { it.id == id }?.name }
        if (names.isEmpty()) return "取餐点：未指定"
        return if (merchantDefaultPointIds.isNotEmpty()) {
            "取餐点（本群单独指定）：${names.joinToString("、")}"
        } else {
            "取餐点：${names.joinToString("、")}"
        }
    }
    val distinctDefaults = merchantDefaultPointIds.distinct()
    return if (distinctDefaults.isNotEmpty()) {
        "未单独指定时继承商家默认（${distinctDefaults.size} 个）"
    } else {
        "取餐点：未指定"
    }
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
        val openTriggers = unifiedTriggerKeywords
        val conditionParts = buildList {
            if (openTriggers.isNotEmpty()) add("命中 ${openTriggers.size} 词")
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
private fun MutedUnboundGroupsCard(
    groups: List<String>,
    onRestore: (String) -> Unit,
) {
    SettingsCard(title = "已屏蔽的未绑定群") {
        Text(
            "在线索卡片点「屏蔽此群（不再捕获）」后，该群通知静默丢弃；恢复监听后新消息重新可被发现。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (groups.isEmpty()) {
            Text(
                "还没有屏蔽任何未绑定群。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            groups.sorted().forEachIndexed { index, group ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "· $group",
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.weight(1f),
                    )
                    OutlinedButton(
                        onClick = { onRestore(group) },
                        modifier = Modifier.testTag("restore_muted_group_$index"),
                    ) {
                        Text("恢复监听")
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
