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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.InputChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.campuseats.core.PlatformSchemes
import com.campuseats.storage.ChannelEntryDraft
import com.campuseats.storage.ChannelPlatform
import com.campuseats.storage.CustomGroup
import com.campuseats.storage.MerchantDraft
import com.campuseats.storage.MerchantProfile
import com.campuseats.storage.MerchantSchedule
import com.campuseats.storage.MerchantStance
import com.campuseats.storage.NoteKind
import com.campuseats.storage.SupplyMode
import com.campuseats.ui.components.NoteVisibilityTag

private data class EditableChannelRow(
    val id: String? = null,
    val platform: ChannelPlatform = ChannelPlatform.MEITUAN,
    val label: String = "",
    val rawTarget: String = "",
    val isPreferred: Boolean = false,
    val bindAsSource: Boolean = false,
)

/** 纯群名微信群入口默认勾选绑定发团来源；小程序口令 / 网址口令不自动勾选。 */
private fun defaultBindAsSource(platform: ChannelPlatform, target: String): Boolean =
    platform == ChannelPlatform.WECHAT_GROUP && PlatformSchemes.isPlainWechatGroupTarget(target)

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun MerchantEditorScreen(
    existingProfile: MerchantProfile?,
    initialSupplyMode: SupplyMode,
    groups: List<CustomGroup>,
    onBack: () -> Unit,
    onCreateGroupInline: (String, onCreated: (CustomGroup) -> Unit) -> Unit,
    onSave: (MerchantDraft) -> Unit,
) {
    var name by remember(existingProfile?.merchant?.id) {
        mutableStateOf(existingProfile?.merchant?.name ?: "")
    }
    var supplyMode by remember(existingProfile?.merchant?.id) {
        mutableStateOf(existingProfile?.merchant?.supplyMode ?: initialSupplyMode)
    }
    var schedule by remember(existingProfile?.merchant?.id) {
        mutableStateOf(existingProfile?.merchant?.schedule ?: MerchantSchedule.PERMANENT)
    }
    var stance by remember(existingProfile?.merchant?.id) {
        mutableStateOf(existingProfile?.merchant?.stance ?: MerchantStance.TO_EXPLORE)
    }
    var noteUrl by remember(existingProfile?.merchant?.id) {
        mutableStateOf(existingProfile?.merchant?.noteUrl ?: "")
    }
    var notes by remember(existingProfile?.merchant?.id) {
        mutableStateOf(existingProfile?.merchant?.notes ?: "")
    }
    var ruleNote by remember(existingProfile?.merchant?.id) {
        mutableStateOf(existingProfile?.merchant?.ruleNote ?: "")
    }
    var aliasInput by remember { mutableStateOf("") }
    val aliases = remember(existingProfile?.merchant?.id) {
        mutableStateListOf<String>().apply {
            existingProfile?.merchant?.aliases?.let { addAll(it) }
        }
    }
    var selectedGroupIds by remember(existingProfile?.merchant?.id) {
        mutableStateOf(existingProfile?.groups?.map { it.id }?.toSet() ?: emptySet())
    }
    val channelRows = remember(existingProfile?.merchant?.id) {
        mutableStateListOf<EditableChannelRow>().apply {
            if (existingProfile != null && existingProfile.channels.isNotEmpty()) {
                addAll(
                    existingProfile.channels.map { ch ->
                        EditableChannelRow(
                            id = ch.id,
                            platform = ch.platform,
                            label = ch.label,
                            rawTarget = ch.rawTarget,
                            isPreferred = ch.isPreferred,
                        )
                    }
                )
            } else {
                val defaultPlatform = when (initialSupplyMode) {
                    SupplyMode.DELIVERY -> ChannelPlatform.MEITUAN
                    SupplyMode.CAMPUS_GROUP_MEAL -> ChannelPlatform.WECHAT_GROUP
                    SupplyMode.ONLINE_BAKERY -> ChannelPlatform.WEIDIAN
                    SupplyMode.RETAIL_BRAND -> ChannelPlatform.TAOBAO_TMALL
                }
                add(
                    EditableChannelRow(
                        platform = defaultPlatform,
                        isPreferred = true,
                        bindAsSource = defaultBindAsSource(defaultPlatform, ""),
                    )
                )
            }
        }
    }

    var validationError by remember { mutableStateOf<String?>(null) }
    var showNewGroupDialog by remember { mutableStateOf(false) }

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
                        text = if (existingProfile == null) "新建商家" else "编辑商家",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                    )
                },
                actions = {
                    TextButton(
                        onClick = {
                            val trimmedName = name.trim()
                            val validChannels = channelRows.filter { it.rawTarget.isNotBlank() }
                            when {
                                trimmedName.isEmpty() -> validationError = "请输入商家主名"
                                else -> {
                                    validationError = null
                                    onSave(
                                        MerchantDraft(
                                            id = existingProfile?.merchant?.id,
                                            name = trimmedName,
                                            aliases = aliases.toList(),
                                            supplyMode = supplyMode,
                                            schedule = schedule,
                                            stance = stance,
                                            noteUrl = noteUrl.trim().takeIf { it.isNotEmpty() },
                                            notes = notes.trim().takeIf { it.isNotEmpty() },
                                            ruleNote = ruleNote.trim().takeIf { it.isNotEmpty() },
                                            groupIds = selectedGroupIds,
                                            channels = validChannels.map { row ->
                                                ChannelEntryDraft(
                                                    id = row.id,
                                                    platform = row.platform,
                                                    label = row.label,
                                                    rawTarget = row.rawTarget,
                                                    isPreferred = row.isPreferred,
                                                    bindAsWatchSource = row.bindAsSource,
                                                )
                                            },
                                        )
                                    )
                                }
                            }
                        },
                        modifier = Modifier.testTag("save_merchant_button"),
                    ) {
                        Text("保存", fontWeight = FontWeight.Bold)
                    }
                },
            )
        },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            validationError?.let { error ->
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = error,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.padding(12.dp),
                    )
                }
            }

            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                label = { Text("商家主名 *") },
                placeholder = { Text("例如：甜品商家A") },
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("merchant_name_input"),
            )

            // 供给形态
            SectionHeader("供给形态")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SupplyMode.all.forEach { mode ->
                    FilterChip(
                        selected = supplyMode == mode,
                        onClick = { supplyMode = mode },
                        label = { Text(mode.displayName) },
                        modifier = Modifier.testTag("supply_mode_${mode.code}"),
                    )
                }
            }

            // 出摊节奏
            SectionHeader("出摊节奏")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                MerchantSchedule.entries.forEach { option ->
                    FilterChip(
                        selected = schedule == option,
                        onClick = { schedule = option },
                        label = { Text(option.displayName) },
                        modifier = Modifier.testTag("schedule_${option.code}"),
                    )
                }
            }

            // 商家印象
            SectionHeader("商家印象")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                MerchantStance.entries.forEach { item ->
                    FilterChip(
                        selected = stance == item,
                        onClick = { stance = item },
                        label = { Text(item.displayName) },
                        modifier = Modifier.testTag("stance_${item.name}"),
                    )
                }
            }

            // 别名列表
            SectionHeader("别名（用于跨平台或群名匹配）")
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedTextField(
                    value = aliasInput,
                    onValueChange = { aliasInput = it },
                    placeholder = { Text("输入别名后点击添加") },
                    singleLine = true,
                    modifier = Modifier.weight(1f),
                )
                OutlinedButton(
                    onClick = {
                        val cleaned = aliasInput.trim()
                        if (cleaned.isNotEmpty() && cleaned !in aliases) {
                            aliases.add(cleaned)
                        }
                        aliasInput = ""
                    },
                ) {
                    Text("添加")
                }
            }
            if (aliases.isNotEmpty()) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    aliases.forEach { alias ->
                        InputChip(
                            selected = false,
                            onClick = { aliases.remove(alias) },
                            label = { Text(alias) },
                            trailingIcon = {
                                Icon(Icons.Default.Close, contentDescription = "移除别名", modifier = Modifier.size(16.dp))
                            },
                        )
                    }
                }
            }

            // 自定义分组（可多选）
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                SectionHeader("自定义分组（可多选）")
                TextButton(onClick = { showNewGroupDialog = true }) {
                    Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("新建分组")
                }
            }
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                if (groups.isEmpty()) {
                    Text(
                        text = "暂无分组，可点击右上角新建",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    groups.forEach { group ->
                        val selected = group.id in selectedGroupIds
                        FilterChip(
                            selected = selected,
                            onClick = {
                                selectedGroupIds = if (selected) {
                                    selectedGroupIds - group.id
                                } else {
                                    selectedGroupIds + group.id
                                }
                            },
                            label = { Text(group.name) },
                        )
                    }
                }
            }

            // 商家纯文本备注
            OutlinedTextField(
                value = notes,
                onValueChange = { notes = it },
                label = {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("商家备注（选填）")
                        NoteVisibilityTag(NoteKind.MERCHANT_PRIVATE)
                    }
                },
                placeholder = { Text("如：微辣就很辣 / 顺丰冷链满 88 包邮 / 周五不上新") },
                minLines = 2,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("merchant_notes"),
            )

            // 发团规律说明（锁定规则：用于 AI 托管、AI 识图与智能配置，不被提炼结果改写）
            OutlinedTextField(
                value = ruleNote,
                onValueChange = { ruleNote = it },
                label = { Text("发团规律说明（用于 AI 托管、AI 识图与智能配置，选填）") },
                placeholder = { Text("如：每天中午 12 点开团、周三不出摊、口令含「今天的团」") },
                minLines = 2,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("merchant_rule_note"),
            )

            // 攻略 / 菜单链接
            OutlinedTextField(
                value = noteUrl,
                onValueChange = { noteUrl = it },
                label = { Text("攻略 / 菜单链接（选填）") },
                placeholder = { Text("菜单、攻略或评价链接") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )

            // 0..N 个渠道入口
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                SectionHeader("渠道入口（可选，指定首选）")
                TextButton(
                    onClick = {
                        channelRows.add(
                            EditableChannelRow(
                                platform = ChannelPlatform.MEITUAN,
                                isPreferred = false,
                            )
                        )
                    },
                    modifier = Modifier.testTag("add_channel_button"),
                ) {
                    Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("添加入口")
                }
            }

            channelRows.forEachIndexed { index, row ->
                Card(
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                RadioButton(
                                    selected = row.isPreferred,
                                    onClick = {
                                        for (i in channelRows.indices) {
                                            channelRows[i] = channelRows[i].copy(isPreferred = i == index)
                                        }
                                    },
                                    modifier = Modifier.testTag("channel_${index}_preferred_radio"),
                                )
                                Icon(
                                    imageVector = Icons.Default.Star,
                                    contentDescription = null,
                                    tint = if (row.isPreferred) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
                                    modifier = Modifier.size(16.dp),
                                )
                                Spacer(Modifier.width(4.dp))
                                Text(
                                    text = if (row.isPreferred) "首选渠道入口" else "设为首选",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = if (row.isPreferred) FontWeight.Bold else FontWeight.Normal,
                                )
                            }
                            IconButton(
                                onClick = {
                                    val wasPreferred = row.isPreferred
                                    channelRows.removeAt(index)
                                    if (wasPreferred && channelRows.isNotEmpty()) {
                                        channelRows[0] = channelRows[0].copy(isPreferred = true)
                                    }
                                },
                            ) {
                                Icon(Icons.Default.Delete, contentDescription = "删除渠道入口")
                            }
                        }

                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            ChannelPlatform.entries.forEach { platform ->
                                FilterChip(
                                    selected = row.platform == platform,
                                    onClick = {
                                        channelRows[index] = row.copy(
                                            platform = platform,
                                            bindAsSource = defaultBindAsSource(platform, row.rawTarget),
                                        )
                                    },
                                    label = { Text(platform.displayName) },
                                    modifier = Modifier.testTag("channel_${index}_platform_${platform.name}"),
                                )
                            }
                        }

                        OutlinedTextField(
                            value = row.rawTarget,
                            onValueChange = {
                                channelRows[index] = row.copy(
                                    rawTarget = it,
                                    bindAsSource = defaultBindAsSource(row.platform, it),
                                )
                            },
                            label = { Text("链接 / 口令 / 群名 *") },
                            placeholder = { Text(channelHint(row.platform)) },
                            minLines = 2,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("channel_${index}_target_input"),
                        )

                        if (row.platform == ChannelPlatform.MINI_PROGRAM) {
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                listOf("群接龙", "快团团").forEach { preset ->
                                    FilterChip(
                                        selected = row.label == preset,
                                        onClick = { channelRows[index] = row.copy(label = preset) },
                                        label = { Text(preset) },
                                        modifier = Modifier.testTag("channel_${index}_preset_$preset"),
                                    )
                                }
                            }
                        }

                        OutlinedTextField(
                            value = row.label,
                            onValueChange = { channelRows[index] = row.copy(label = it) },
                            label = { Text("入口别名（选填）") },
                            placeholder = { Text("默认使用平台名：${row.platform.displayName}") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )

                        if (row.platform == ChannelPlatform.WECHAT_GROUP) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Checkbox(
                                    checked = row.bindAsSource,
                                    onCheckedChange = { channelRows[index] = row.copy(bindAsSource = it) },
                                    modifier = Modifier.testTag("channel_${index}_bind_source"),
                                )
                                Text(
                                    "同时绑定为发团来源",
                                    style = MaterialTheme.typography.labelMedium,
                                )
                            }
                        }
                    }
                }
            }

            Spacer(Modifier.height(24.dp))
        }
    }

    if (showNewGroupDialog) {
        var groupName by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showNewGroupDialog = false },
            title = { Text("新建自定义分组") },
            text = {
                OutlinedTextField(
                    value = groupName,
                    onValueChange = { groupName = it },
                    placeholder = { Text("输入分组名称") },
                    singleLine = true,
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (groupName.isNotBlank()) {
                            onCreateGroupInline(groupName) { created ->
                                selectedGroupIds = selectedGroupIds + created.id
                            }
                            showNewGroupDialog = false
                        }
                    },
                ) {
                    Text("创建")
                }
            },
            dismissButton = {
                TextButton(onClick = { showNewGroupDialog = false }) {
                    Text("取消")
                }
            },
        )
    }
}

@Composable
private fun SectionHeader(title: String) {
    Text(
        text = title,
        style = MaterialTheme.typography.titleSmall,
        fontWeight = FontWeight.SemiBold,
        color = MaterialTheme.colorScheme.onSurface,
    )
}

private fun channelHint(platform: ChannelPlatform): String = when (platform) {
    ChannelPlatform.MEITUAN -> "https://dpurl.cn/... 或美团口令"
    ChannelPlatform.TAOBAO_SHANGOU -> "整段淘宝闪购分享文本 / 口令 / 链接，原样粘贴保留"
    ChannelPlatform.TAOBAO_TMALL -> "整段淘宝/天猫分享文本、链接、口令或品牌店名"
    ChannelPlatform.JD -> "京东商品链接或品牌店名"
    ChannelPlatform.PDD -> "拼多多商品链接或品牌店名"
    ChannelPlatform.OFFLINE_MARKET -> "商超名称、门店位置等备注（不跳转外部 App）"
    ChannelPlatform.WECHAT_GROUP -> "微信群名称（跳转时自动复制）"
    ChannelPlatform.MINI_PROGRAM ->
        "${PlatformSchemes.WECHAT_SCHEME_PREFIX}... / ${PlatformSchemes.HTTPS}" +
            "${PlatformSchemes.WECHAT_BRIDGE_HOST}/... / " +
            "${PlatformSchemes.WECHAT_MINI_PROGRAM_TOKEN_PREFIX}... 或小程序名"
    ChannelPlatform.WEIDIAN -> "https://weidian.com/?userid=..."
    ChannelPlatform.CUSTOM_LINK -> "任意外链或备注文字"
}
