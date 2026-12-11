package com.campuseats.ui.merchant

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Archive
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.Unarchive
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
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
import com.campuseats.core.PlatformSchemes
import com.campuseats.parser.StoredKeywordList
import com.campuseats.parser.WatchSourceType
import com.campuseats.storage.ChannelEntry
import com.campuseats.storage.ChannelPlatform
import com.campuseats.storage.CampusMealSlot
import com.campuseats.storage.MealBookingWindow
import com.campuseats.storage.MerchantProfile
import com.campuseats.storage.MerchantSchedule
import com.campuseats.storage.NoteKind
import com.campuseats.storage.OnSiteState
import com.campuseats.storage.onSiteState
import com.campuseats.storage.PickupPoint
import com.campuseats.storage.WatchSource
import com.campuseats.storage.displayTitle
import com.campuseats.storage.MerchantStance
import com.campuseats.storage.parseWatchKeywords
import com.campuseats.ui.components.AddChannelEntryButton
import com.campuseats.ui.components.CollapsibleSectionHeader
import com.campuseats.ui.components.NoteVisibilityTag
import com.campuseats.ui.components.StancePill
import com.campuseats.ui.components.StatusPill
import com.campuseats.ui.components.SupplyModePill

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun MerchantDetailScreen(
    profile: MerchantProfile?,
    onBack: () -> Unit,
    onEdit: () -> Unit,
    onUpdateStance: (MerchantStance) -> Unit,
    onToggleArchive: (Boolean) -> Unit,
    onSoftDelete: () -> Unit,
    /** 临时出摊：点「今天出摊了」把该商家标记为今日在场；常驻商家不展示入口。 */
    onMarkOpenToday: () -> Unit = {},
    todayEpochDay: Int = 0,
    onUpdateBookingWindow: (CampusMealSlot, MealBookingWindow) -> Unit = { _, _ -> },
    onLaunchChannel: (ChannelEntry) -> Unit,
    onLaunchNoteUrl: (String) -> Unit,
    watchSources: List<WatchSource> = emptyList(),
    pickupPoints: List<PickupPoint> = emptyList(),
    globalKeywords: StoredKeywordList = StoredKeywordList(),
    onAddWatchSource: (merchantId: String, name: String, type: WatchSourceType, keywordList: StoredKeywordList, pickupPointIds: List<String>) -> Unit = { _, _, _, _, _ -> },
    onUpdateWatchSource: (id: String, name: String, keywordList: StoredKeywordList, pickupPointIds: List<String>) -> Unit = { _, _, _, _ -> },
    onToggleWatchSource: (id: String, enabled: Boolean) -> Unit = { _, _ -> },
    onToggleSignalCreatesActivity: (id: String, enabled: Boolean) -> Unit = { _, _ -> },
    onDeleteWatchSource: (id: String) -> Unit = {},
    /** 来源编辑里就地新增常用取餐点；返回新建的点，选择器自动勾选。 */
    onAddPickupPoint: suspend (String) -> PickupPoint? = { null },
    recordsSlot: @Composable (String) -> Unit = {},
    pantrySlot: @Composable (String) -> Unit = {},
    trackedSlot: @Composable (String) -> Unit = {},
) {
    var showDeleteConfirm by remember { mutableStateOf(false) }
    var showArchiveConfirm by remember { mutableStateOf(false) }
    var showAddSource by remember { mutableStateOf(false) }
    var editingSource by remember { mutableStateOf<WatchSource?>(null) }
    // 空来源区块默认收起；已有来源时默认展开。数量变化（新增 / 解绑）时按当前是否有内容重置默认态。
    var sourceExpanded by remember(watchSources.size) { mutableStateOf(watchSources.isNotEmpty()) }

    val plainGroupChannels = profile?.channels.orEmpty().filter {
        it.platform == ChannelPlatform.WECHAT_GROUP && PlatformSchemes.isPlainWechatGroupTarget(it.rawTarget)
    }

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
                        text = profile?.merchant?.name ?: "商家详情",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                    )
                },
                actions = {
                    if (profile != null) {
                        // 归档入口固定在顶栏：不随用餐记录 / 囤货条目多少被推走。
                        // 归档方向先弹二次确认；已归档时直接恢复，无需确认。
                        val archived = profile.merchant.isArchived
                        IconButton(
                            onClick = {
                                if (archived) {
                                    onToggleArchive(false)
                                } else {
                                    showArchiveConfirm = true
                                }
                            },
                            modifier = Modifier.testTag("detail_archive_button"),
                        ) {
                            Icon(
                                imageVector = if (archived) Icons.Default.Unarchive else Icons.Default.Archive,
                                contentDescription = if (archived) "取消归档" else "归档商家",
                            )
                        }
                        IconButton(onClick = onEdit, modifier = Modifier.testTag("detail_edit_button")) {
                            Icon(Icons.Default.Edit, contentDescription = "编辑商家")
                        }
                    }
                },
            )
        },
    ) { innerPadding ->
        if (profile == null) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .padding(32.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text("未找到该商家信息", style = MaterialTheme.typography.titleMedium)
            }
            return@Scaffold
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            // Profile overview card
            Card(
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        SupplyModePill(profile.merchant.supplyMode)
                        StancePill(profile.merchant.stance)
                        if (profile.merchant.isArchived) {
                            StatusPill(
                                text = "已归档",
                                containerColor = MaterialTheme.colorScheme.surfaceVariant,
                                contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        profile.groups.forEach { group ->
                            StatusPill(
                                text = "#${group.name}",
                                containerColor = MaterialTheme.colorScheme.surfaceContainer,
                                contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }

                    if (profile.merchant.aliases.isNotEmpty()) {
                        Text(
                            text = "别名：${profile.merchant.aliases.joinToString(" / ")}",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }

                    // Quick 商家印象 switcher
                    Text(
                        text = "商家印象",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        MerchantStance.entries.forEach { item ->
                            FilterChip(
                                selected = profile.merchant.stance == item,
                                onClick = { onUpdateStance(item) },
                                label = { Text(item.displayName) },
                            )
                        }
                    }

                    if (profile.merchant.schedule == MerchantSchedule.TEMPORARY) {
                        val onSiteState = profile.merchant.onSiteState(todayEpochDay)
                        FilledTonalButton(
                            onClick = onMarkOpenToday,
                            enabled = onSiteState != OnSiteState.ON_SITE,
                            modifier = Modifier.testTag("mark_open_today"),
                        ) {
                            Text(if (onSiteState == OnSiteState.ON_SITE) "今日已出摊" else "今天出摊了")
                        }
                    }

                    profile.merchant.notes?.takeIf { it.isNotBlank() }?.let { notes ->
                        Card(
                            shape = androidx.compose.foundation.shape.RoundedCornerShape(14.dp),
                            colors = androidx.compose.material3.CardDefaults.cardColors(
                                containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("merchant_notes_card"),
                        ) {
                            Column(
                                modifier = Modifier.padding(12.dp),
                                verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(4.dp),
                            ) {
                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text("商家备注", style = MaterialTheme.typography.labelMedium)
                                    NoteVisibilityTag(NoteKind.MERCHANT_PRIVATE)
                                }
                                Text(notes, style = MaterialTheme.typography.bodyMedium)
                            }
                        }
                    }

                    profile.merchant.noteUrl?.let { url ->
                        OutlinedButton(
                            onClick = { onLaunchNoteUrl(url) },
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Icon(Icons.Default.Link, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("打开攻略 / 菜单链接")
                        }
                    }
                }
            }

            // 午 / 晚常用预订窗口：辅助通知归属场次；可分别配置或清空。
            Text(
                text = "常用预订窗口",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
            )
            BookingWindowCard(
                title = "午餐预订窗口",
                window = profile.merchant.lunchBookingWindow,
                tagPrefix = "detail_lunch_window",
                onSave = { onUpdateBookingWindow(CampusMealSlot.LUNCH, it) },
            )
            BookingWindowCard(
                title = "晚餐预订窗口",
                window = profile.merchant.dinnerBookingWindow,
                tagPrefix = "detail_dinner_window",
                onSave = { onUpdateBookingWindow(CampusMealSlot.DINNER, it) },
            )

            // 0..N 渠道入口 section
            Text(
                text = "渠道入口（${profile.channels.size}）",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
            )

            if (profile.channels.isEmpty()) {
                Card(
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "尚未配置渠道入口，补充后可一键直达",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.weight(1f),
                        )
                        AddChannelEntryButton(onEdit = onEdit)
                    }
                }
            }

            profile.channels.forEachIndexed { index, channel ->
                Card(
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = channel.displayTitle(),
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                )
                                if (channel.isPreferred) {
                                    StatusPill(
                                        text = "首选",
                                        containerColor = MaterialTheme.colorScheme.primaryContainer,
                                        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                                    )
                                }
                            }
                            Text(
                                text = "${channel.platform.displayName} · ${channel.rawTarget}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        FilledTonalButton(
                            onClick = { onLaunchChannel(channel) },
                            modifier = Modifier.testTag("detail_launch_channel_$index"),
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.OpenInNew,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                            )
                            Spacer(Modifier.width(4.dp))
                            Text("直达")
                        }
                    }
                }
            }

            // 0..N 发团来源区块
            CollapsibleSectionHeader(
                title = "发团来源（${watchSources.size}）",
                expanded = sourceExpanded,
                onToggle = { sourceExpanded = !sourceExpanded },
                expandTag = "detail_source_expand",
                modifier = Modifier.testTag("detail_source_section"),
            ) {
                FilledTonalButton(
                    onClick = { showAddSource = true },
                    modifier = Modifier.testTag("detail_add_source_button"),
                ) {
                    Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("绑定来源")
                }
            }

            if (sourceExpanded) {
                if (watchSources.isEmpty()) {
                    Text(
                        text = "尚未绑定发团来源；绑定后该群 / 客服的开团消息可直接生成今日活动。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                watchSources.forEachIndexed { index, source ->
                    Card(
                        onClick = { editingSource = source },
                        shape = RoundedCornerShape(16.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("detail_source_card_$index"),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(14.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(
                                Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Text(
                                    source.sourceName,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                )
                                Text(
                                    source.sourceType.displayName,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                Text(
                                    source.keywordListSummary(),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                Text(
                                    source.pickupPointSummary(pickupPoints),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Checkbox(
                                    checked = source.enabled,
                                    onCheckedChange = { onToggleWatchSource(source.id, it) },
                                    modifier = Modifier.testTag("detail_source_switch_$index"),
                                )
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        "信号即开团",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                    Checkbox(
                                        checked = source.signalCreatesActivity,
                                        onCheckedChange = { onToggleSignalCreatesActivity(source.id, it) },
                                        modifier = Modifier.testTag("detail_source_signal_$index"),
                                    )
                                }
                            }
                        }
                    }
                }
            }

            pantrySlot(profile.merchant.id)

            trackedSlot(profile.merchant.id)

            recordsSlot(profile.merchant.id)

            // 删除动作留在滚动列底部：归档入口已上移到顶栏，这里不再重复归档。
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                OutlinedButton(
                    onClick = { showDeleteConfirm = true },
                    colors = ButtonDefaults.outlinedButtonColors(
                        contentColor = MaterialTheme.colorScheme.error,
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("detail_delete_button"),
                ) {
                    Icon(Icons.Default.Delete, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("删除商家")
                }
            }

            Spacer(Modifier.height(72.dp))
        }
    }

    if (showArchiveConfirm) {
        MerchantArchiveConfirmDialog(
            merchantName = profile?.merchant?.name.orEmpty(),
            onDismiss = { showArchiveConfirm = false },
            onConfirm = {
                showArchiveConfirm = false
                onToggleArchive(true)
            },
        )
    }

    if (showDeleteConfirm) {
        AlertDialog(
            onDismissRequest = { showDeleteConfirm = false },
            title = { Text("删除商家") },
            text = { Text("确定要删除「${profile?.merchant?.name.orEmpty()}」吗？删除后可在下方提示中一键撤销。") },
            confirmButton = {
                Button(
                    onClick = {
                        showDeleteConfirm = false
                        onSoftDelete()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                    modifier = Modifier.testTag("confirm_delete_button"),
                ) {
                    Text("确认删除")
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteConfirm = false }) {
                    Text("取消")
                }
            },
        )
    }

    if (showAddSource) {
        WatchSourceAddDialog(
            prefills = plainGroupChannels.map { it.rawTarget },
            points = pickupPoints,
            globalKeywords = globalKeywords,
            onDismiss = { showAddSource = false },
            onAddPickupPoint = onAddPickupPoint,
            onConfirm = { name, type, keywordList, pointIds ->
                profile?.let { onAddWatchSource(it.merchant.id, name, type, keywordList, pointIds) }
                showAddSource = false
            },
        )
    }

    editingSource?.let { source ->
        WatchSourceEditDialog(
            source = source,
            points = pickupPoints,
            globalKeywords = globalKeywords,
            onDismiss = { editingSource = null },
            onAddPickupPoint = onAddPickupPoint,
            onSave = { name, keywordList, pointIds ->
                onUpdateWatchSource(source.id, name, keywordList, pointIds)
                editingSource = null
            },
            onDelete = {
                onDeleteWatchSource(source.id)
                editingSource = null
            },
        )
    }
}

@Composable
private fun BookingWindowCard(
    title: String,
    window: MealBookingWindow,
    tagPrefix: String,
    onSave: (MealBookingWindow) -> Unit,
) {
    var openText by remember(window.openMinuteOfDay, window.cutoffMinuteOfDay) {
        mutableStateOf(MealBookingWindow.formatMinute(window.openMinuteOfDay))
    }
    var cutoffText by remember(window.openMinuteOfDay, window.cutoffMinuteOfDay) {
        mutableStateOf(MealBookingWindow.formatMinute(window.cutoffMinuteOfDay))
    }
    var invalid by remember { mutableStateOf(false) }

    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("$tagPrefix\u005fcard"),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                if (!window.isConfigured) {
                    StatusPill(
                        text = "未配置",
                        containerColor = MaterialTheme.colorScheme.surfaceVariant,
                        contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = openText,
                    onValueChange = { openText = it; invalid = false },
                    label = { Text("开订时刻 HH:mm") },
                    singleLine = true,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("$tagPrefix\u005fopen_input"),
                )
                OutlinedTextField(
                    value = cutoffText,
                    onValueChange = { cutoffText = it; invalid = false },
                    label = { Text("截单时刻 HH:mm") },
                    singleLine = true,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("$tagPrefix\u005fcutoff_input"),
                )
            }
            if (invalid) {
                Text(
                    "时刻格式应为 HH:mm（00:00–23:59）",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilledTonalButton(
                    onClick = {
                        val open = MealBookingWindow.parseMinute(openText)
                        val cutoff = MealBookingWindow.parseMinute(cutoffText)
                        if (open != null && cutoff != null) {
                            invalid = false
                            onSave(MealBookingWindow(openMinuteOfDay = open, cutoffMinuteOfDay = cutoff))
                        } else {
                            invalid = true
                        }
                    },
                    modifier = Modifier.testTag("$tagPrefix\u005fsave"),
                ) {
                    Text("保存窗口")
                }
                OutlinedButton(
                    onClick = {
                        openText = ""
                        cutoffText = ""
                        invalid = false
                        onSave(MealBookingWindow())
                    },
                    modifier = Modifier.testTag("$tagPrefix\u005fclear"),
                ) {
                    Text("清空")
                }
            }
        }
    }
}

@Composable
private fun WatchSourceAddDialog(
    prefills: List<String>,
    points: List<PickupPoint>,
    globalKeywords: StoredKeywordList,
    onDismiss: () -> Unit,
    onAddPickupPoint: suspend (String) -> PickupPoint?,
    onConfirm: (name: String, type: WatchSourceType, keywordList: StoredKeywordList, pointIds: List<String>) -> Unit,
) {
    var name by remember { mutableStateOf("") }
    var type by remember { mutableStateOf(WatchSourceType.GROUP_CHAT) }
    var selectedPointIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("绑定发团来源") },
        text = {
            Column(
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 520.dp)
                    .verticalScroll(rememberScrollState()),
            ) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    WatchSourceType.entries.forEach { option ->
                        FilterChip(
                            selected = type == option,
                            onClick = { type = option },
                            label = { Text(option.displayName) },
                            modifier = Modifier.testTag("detail_source_type_${option.name}"),
                        )
                    }
                }
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("通知里的群名 / 好友名") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("detail_source_name_input"),
                )
                if (prefills.isNotEmpty()) {
                    TextButton(
                        onClick = { name = prefills.first() },
                        modifier = Modifier.testTag("detail_source_prefill_button"),
                    ) {
                        Text("从微信群渠道入口带入")
                    }
                }
                Text(
                    "绑定即复制当前全局词表（${globalKeywords.totalCount()} 个词）；保存后全局改动不再跟随该群。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                SourcePickupPointPicker(
                    points = points,
                    selectedIds = selectedPointIds,
                    onToggle = { id ->
                        selectedPointIds = if (id in selectedPointIds) selectedPointIds - id else selectedPointIds + id
                    },
                    onAddPickupPoint = onAddPickupPoint,
                    tagPrefix = "detail_source_add",
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    val cleaned = name.trim()
                    if (cleaned.isNotEmpty()) {
                        onConfirm(cleaned, type, globalKeywords, selectedPointIds.toList())
                    }
                },
                modifier = Modifier.testTag("detail_source_add_confirm"),
            ) {
                Text("绑定")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        },
    )
}

@Composable
private fun WatchSourceEditDialog(
    source: WatchSource,
    points: List<PickupPoint>,
    globalKeywords: StoredKeywordList,
    onDismiss: () -> Unit,
    onAddPickupPoint: suspend (String) -> PickupPoint?,
    onSave: (name: String, keywordList: StoredKeywordList, pointIds: List<String>) -> Unit,
    onDelete: () -> Unit,
) {
    var name by remember(source.id) { mutableStateOf(source.sourceName) }
    var blockDraft by remember(source.id) {
        mutableStateOf(source.keywordList.block.joinToString("，"))
    }
    var selectedPointIds by remember(source.id) { mutableStateOf(source.pickupPointIds.toSet()) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("编辑发团来源") },
        text = {
            Column(
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("群名 / 好友名") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("detail_source_edit_name_input"),
                )
                OutlinedTextField(
                    value = blockDraft,
                    onValueChange = { blockDraft = it },
                    label = { Text("屏蔽词（逗号 / 空格分隔）") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("detail_source_edit_block_input"),
                )
                SourcePickupPointPicker(
                    points = points,
                    selectedIds = selectedPointIds,
                    onToggle = { id ->
                        selectedPointIds = if (id in selectedPointIds) selectedPointIds - id else selectedPointIds + id
                    },
                    onAddPickupPoint = onAddPickupPoint,
                    tagPrefix = "detail_source_edit",
                )
            }
        },
        confirmButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(
                    onClick = onDelete,
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                    modifier = Modifier.testTag("detail_source_edit_delete"),
                ) {
                    Icon(Icons.Default.Delete, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("解绑")
                }
                TextButton(
                    onClick = { onSave(name.trim(), globalKeywords, selectedPointIds.toList()) },
                    modifier = Modifier.testTag("detail_source_edit_restore_global"),
                ) {
                    Text("恢复为当前全局词表")
                }
                TextButton(
                    onClick = {
                        onSave(
                            name.trim(),
                            StoredKeywordList(
                                open = source.keywordList.open,
                                stop = source.keywordList.stop,
                                block = parseWatchKeywords(blockDraft),
                            ),
                            selectedPointIds.toList(),
                        )
                    },
                    modifier = Modifier.testTag("detail_source_edit_save"),
                ) {
                    Text("保存")
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        },
    )
}

private fun WatchSource.pickupPointSummary(points: List<PickupPoint>): String {
    val names = pickupPointIds.mapNotNull { id -> points.firstOrNull { it.id == id }?.name }
    return if (names.isEmpty()) "取餐点：未配置（点开来源可添加）" else "取餐点：${names.joinToString("、")}"
}

private fun WatchSource.keywordListSummary(): String {
    val list = keywordList
    if (list.totalCount() == 0) return "词表：继承全局"
    return "群词表：开团 ${list.open.size} · 停接 ${list.stop.size} · 屏蔽 ${list.block.size}"
}

