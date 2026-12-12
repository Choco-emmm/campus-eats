package com.campuseats.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.campuseats.storage.MerchantProfile
import com.campuseats.storage.SupplyMode
import kotlinx.coroutines.launch

/** 快捷芯片最多展示的商家数（含当前选中项）。 */
const val MERCHANT_QUICK_PICK_LIMIT = 5

/**
 * 统一商家选择器：页面内只展示最近/常用的少数快捷芯片，
 * 点「搜索 / 选择其他商家」展开可搜索底部面板，面板内支持 3 秒极简新建并自动回填。
 *
 * @param recentMerchantIds 调用方按业务场景挑出的最近/常用商家（例如最近开团或最近用餐）。
 * @param quickCreate 面板内新建商家：返回新商家 id 表示创建成功并自动选中；null 表示不可用。
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun MerchantSelectorField(
    merchants: List<MerchantProfile>,
    selectedMerchantId: String?,
    label: String,
    onSelect: (String) -> Unit,
    modifier: Modifier = Modifier,
    recentMerchantIds: List<String> = emptyList(),
    quickCreate: (suspend (name: String, supplyMode: SupplyMode) -> String?)? = null,
    tagPrefix: String = "merchant_picker",
) {
    var sheetVisible by rememberSaveable { mutableStateOf(false) }

    val selected = merchants.firstOrNull { it.merchant.id == selectedMerchantId }
    val quickPicks = remember(merchants, selectedMerchantId, recentMerchantIds) {
        quickMerchants(merchants, selectedMerchantId, recentMerchantIds)
    }

    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(label, style = MaterialTheme.typography.labelMedium)
        Text(
            text = selected?.merchant?.name ?: "未选择商家",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.testTag("${tagPrefix}_selected"),
        )
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            quickPicks.forEach { profile ->
                FilterChip(
                    selected = profile.merchant.id == selectedMerchantId,
                    onClick = { onSelect(profile.merchant.id) },
                    label = { Text(profile.merchant.name) },
                    modifier = Modifier.testTag("${tagPrefix}_chip_${profile.merchant.id}"),
                )
            }
            OutlinedButton(
                onClick = { sheetVisible = true },
                modifier = Modifier.testTag("${tagPrefix}_open"),
            ) {
                Icon(Icons.Default.Search, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text("搜索 / 选择其他商家")
            }
        }
    }

    if (sheetVisible) {
        MerchantPickerSheet(
            merchants = merchants,
            selectedMerchantId = selectedMerchantId,
            onSelect = onSelect,
            onDismiss = { sheetVisible = false },
            quickCreate = quickCreate,
            tagPrefix = tagPrefix,
            title = "选择商家",
        )
    }
}

/**
 * 独立可搜索商家底部面板：页面内已有触发入口（如线索绑定）可直接拉起本面板。
 * 面板内可实时过滤、展示供给形态徽标，并支持极简新建后自动选中回填。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MerchantPickerSheet(
    merchants: List<MerchantProfile>,
    selectedMerchantId: String?,
    onSelect: (String) -> Unit,
    onDismiss: () -> Unit,
    quickCreate: (suspend (name: String, supplyMode: SupplyMode) -> String?)? = null,
    tagPrefix: String = "merchant_picker",
    title: String = "选择商家",
    bindAsSource: Boolean = false,
    onBindAsSourceChange: ((Boolean) -> Unit)? = null,
    rememberAlias: Boolean = false,
    onRememberAliasChange: ((Boolean) -> Unit)? = null,
    /** 提供后在面板底部展示「暂不绑定商家」入口（未归属餐流程，#208）。 */
    onSkip: (() -> Unit)? = null,
) {
    var searchQuery by rememberSaveable { mutableStateOf("") }
    var showQuickCreate by rememberSaveable { mutableStateOf(false) }
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val filtered = remember(searchQuery, merchants) {
        val query = searchQuery.trim()
        if (query.isEmpty()) {
            merchants
        } else {
            merchants.filter { profile ->
                profile.merchant.name.contains(query, ignoreCase = true) ||
                    profile.merchant.aliases.any { it.contains(query, ignoreCase = true) }
            }
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        modifier = Modifier.testTag("${tagPrefix}_sheet"),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
            )
            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                label = { Text("按名称或别名搜索") },
                singleLine = true,
                leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("${tagPrefix}_search"),
            )
            if (onBindAsSourceChange != null) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Checkbox(
                        checked = bindAsSource,
                        onCheckedChange = onBindAsSourceChange,
                        modifier = Modifier.testTag("${tagPrefix}_bind_source"),
                    )
                    Text("同时绑定为发团来源")
                }
            }
            if (onRememberAliasChange != null) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Checkbox(
                        checked = rememberAlias,
                        onCheckedChange = onRememberAliasChange,
                        modifier = Modifier.testTag("${tagPrefix}_bind_alias"),
                    )
                    Text("把候选名记为商家别名")
                }
            }
            if (filtered.isEmpty()) {
                Text(
                    text = "没有匹配的商家，可直接新建。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.testTag("${tagPrefix}_empty"),
                )
            }
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 360.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                items(filtered, key = { it.merchant.id }) { profile ->
                    MerchantPickerRow(
                        profile = profile,
                        selected = profile.merchant.id == selectedMerchantId,
                        tag = "${tagPrefix}_row_${profile.merchant.id}",
                        onClick = { onSelect(profile.merchant.id) },
                    )
                }
            }
            if (quickCreate != null) {
                TextButton(
                    onClick = { showQuickCreate = true },
                    modifier = Modifier.testTag("${tagPrefix}_quick_create"),
                ) {
                    Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("新建商家（不离开当前页面）")
                }
            }
            if (onSkip != null) {
                TextButton(
                    onClick = onSkip,
                    modifier = Modifier.testTag("${tagPrefix}_skip"),
                ) {
                    Text("暂不绑定商家")
                }
            }
        }
    }

    if (showQuickCreate && quickCreate != null) {
        QuickCreateMerchantDialog(
            defaultName = searchQuery.trim(),
            tagPrefix = tagPrefix,
            onDismiss = { showQuickCreate = false },
            onCreate = { name, mode -> quickCreate.invoke(name, mode) },
            onCreated = { newId ->
                showQuickCreate = false
                searchQuery = ""
                onSelect(newId)
            },
        )
    }
}

@Composable
private fun MerchantPickerRow(
    profile: MerchantProfile,
    selected: Boolean,
    tag: String,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 10.dp)
            .testTag(tag),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = profile.merchant.name,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            )
            if (profile.merchant.aliases.isNotEmpty()) {
                Text(
                    text = "别名：${profile.merchant.aliases.joinToString("、")}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        SupplyModePill(profile.merchant.supplyMode)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun QuickCreateMerchantDialog(
    defaultName: String,
    tagPrefix: String,
    onDismiss: () -> Unit,
    onCreate: suspend (String, SupplyMode) -> String?,
    onCreated: (String) -> Unit,
) {
    var name by remember { mutableStateOf(defaultName) }
    var mode by remember { mutableStateOf<SupplyMode>(SupplyMode.CAMPUS_GROUP_MEAL) }
    var error by remember { mutableStateOf<String?>(null) }
    var submitting by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    AlertDialog(
        onDismissRequest = { if (!submitting) onDismiss() },
        title = { Text("新建商家") },
        text = {
            Column(
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier
                    .heightIn(max = 360.dp)
                    .verticalScroll(rememberScrollState()),
            ) {
                OutlinedTextField(
                    value = name,
                    onValueChange = {
                        name = it
                        error = null
                    },
                    label = { Text("商家名称") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("${tagPrefix}_new_name"),
                )
                Text("供给形态", style = MaterialTheme.typography.labelMedium)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    SupplyMode.all.forEach { item ->
                        FilterChip(
                            selected = mode == item,
                            onClick = { mode = item },
                            label = { Text(item.displayName) },
                            modifier = Modifier.testTag("${tagPrefix}_new_mode_${item.code}"),
                        )
                    }
                }
                error?.let {
                    Text(
                        text = it,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = name.isNotBlank() && !submitting,
                onClick = {
                    submitting = true
                    scope.launch {
                        val created = runCatching { onCreate(name.trim(), mode) }
                            .getOrElse {
                                error = it.message ?: "新建商家失败"
                                null
                            }
                        submitting = false
                        if (created != null) {
                            onCreated(created)
                        } else if (error == null) {
                            error = "新建商家失败"
                        }
                    }
                },
                modifier = Modifier.testTag("${tagPrefix}_new_confirm"),
            ) {
                Text(if (submitting) "创建中…" else "创建并选中")
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                enabled = !submitting,
                modifier = Modifier.testTag("${tagPrefix}_new_cancel"),
            ) { Text("取消") }
        },
    )
}

/** 当前选中项 + 最近常用项 + 列表前几项，去重后最多 [MERCHANT_QUICK_PICK_LIMIT] 家。 */
internal fun quickMerchants(
    merchants: List<MerchantProfile>,
    selectedMerchantId: String?,
    recentMerchantIds: List<String>,
): List<MerchantProfile> {
    val byId = merchants.associateBy { it.merchant.id }
    val ordered = LinkedHashSet<String>()
    selectedMerchantId?.takeIf { it in byId }?.let(ordered::add)
    recentMerchantIds.forEach { id -> if (id in byId) ordered.add(id) }
    merchants.forEach { profile -> ordered.add(profile.merchant.id) }
    return ordered.take(MERCHANT_QUICK_PICK_LIMIT).mapNotNull(byId::get)
}
