package com.campuseats.ui.merchant

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.campuseats.storage.CustomGroup
import com.campuseats.storage.MealRecord
import com.campuseats.storage.displayTitle
import com.campuseats.storage.MerchantFilter
import com.campuseats.storage.MerchantProfile
import com.campuseats.storage.MerchantStance
import com.campuseats.storage.SupplyMode
import com.campuseats.ui.components.StancePill
import com.campuseats.ui.components.StatusPill
import com.campuseats.ui.components.SupplyModePill
import com.campuseats.ui.meal.MealLedgerSection
import java.time.ZoneId

enum class MerchantSection(val label: String) {
    MERCHANTS("商家库"),
    LEDGER("用餐账本"),
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun MerchantListScreen(
    merchants: List<MerchantProfile>,
    groups: List<CustomGroup>,
    filter: MerchantFilter,
    onFilterChange: (MerchantFilter) -> Unit,
    onBack: () -> Unit,
    onCreateMerchant: () -> Unit,
    onOpenDetail: (String) -> Unit,
    onLaunchPreferred: (MerchantProfile) -> Unit,
    onEditMerchant: (String) -> Unit,
    onCreateGroup: (String) -> Unit,
    onDeleteGroup: (String) -> Unit,
    onImportFavorites: () -> Unit = {},
    records: List<MealRecord> = emptyList(),
    merchantNames: Map<String, String> = merchants.associate { it.merchant.id to it.merchant.name },
    zoneId: ZoneId = ZoneId.systemDefault(),
    onEditRecord: (MealRecord) -> Unit = {},
) {
    var showGroupDialog by remember { mutableStateOf(false) }
    var section by rememberSaveable { mutableStateOf(MerchantSection.MERCHANTS) }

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
                        text = "商家管理",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                    )
                },
                actions = {
                    if (section == MerchantSection.MERCHANTS) {
                        TextButton(onClick = { showGroupDialog = true }) {
                            Icon(Icons.Default.FolderOpen, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("分组")
                        }
                    }
                },
            )
        },
        floatingActionButton = {
            if (section == MerchantSection.MERCHANTS) {
                FloatingActionButton(
                    onClick = onCreateMerchant,
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary,
                    modifier = Modifier.testTag("fab_create_merchant"),
                ) {
                    Icon(Icons.Default.Add, contentDescription = "新建商家")
                }
            }
        },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                MerchantSection.entries.forEach { option ->
                    FilterChip(
                        selected = section == option,
                        onClick = { section = option },
                        label = { Text(option.label) },
                        modifier = Modifier.testTag("merchant_section_${option.name}"),
                    )
                }
            }

            if (section == MerchantSection.LEDGER) {
                MealLedgerSection(
                    records = records,
                    merchantNames = merchantNames,
                    zoneId = zoneId,
                    onEditRecord = onEditRecord,
                    modifier = Modifier
                        .fillMaxSize()
                        .testTag("merchant_ledger"),
                )
                return@Column
            }

            OutlinedTextField(
                value = filter.query,
                onValueChange = { onFilterChange(filter.copy(query = it)) },
                placeholder = { Text("搜索商家名称或别名") },
                leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp)
                    .testTag("merchant_search_input"),
            )

            OutlinedButton(
                onClick = onImportFavorites,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
                    .testTag("merchant_import_favorites"),
            ) {
                Icon(Icons.Default.PhotoLibrary, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("导入美团 / 淘宝闪购收藏截图")
            }

            // 供给形态 filter row
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                FilterChip(
                    selected = filter.supplyMode == null,
                    onClick = { onFilterChange(filter.copy(supplyMode = null)) },
                    label = { Text("全部形态") },
                )
                SupplyMode.entries.forEach { mode ->
                    FilterChip(
                        selected = filter.supplyMode == mode,
                        onClick = {
                            onFilterChange(
                                filter.copy(supplyMode = if (filter.supplyMode == mode) null else mode)
                            )
                        },
                        label = { Text(mode.displayName) },
                    )
                }
            }

            // 店铺立场 + 自定义分组 + 归档 filter row
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                MerchantStance.entries.forEach { stance ->
                    FilterChip(
                        selected = filter.stance == stance,
                        onClick = {
                            onFilterChange(
                                filter.copy(stance = if (filter.stance == stance) null else stance)
                            )
                        },
                        label = { Text(stance.displayName) },
                    )
                }
                groups.forEach { group ->
                    FilterChip(
                        selected = filter.groupId == group.id,
                        onClick = {
                            onFilterChange(
                                filter.copy(groupId = if (filter.groupId == group.id) null else group.id)
                            )
                        },
                        label = { Text("#${group.name}") },
                    )
                }
                FilterChip(
                    selected = filter.includeArchived,
                    onClick = { onFilterChange(filter.copy(includeArchived = !filter.includeArchived)) },
                    label = { Text("含已归档") },
                )
            }

            if (merchants.isEmpty()) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(32.dp),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        text = "暂无符合条件的商家",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = "点击右下角「+」新建商家，或调整上方筛选条件。",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(16.dp))
                    Button(onClick = onCreateMerchant) {
                        Text("新建商家")
                    }
                }
            } else {
                LazyColumn(
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.fillMaxSize(),
                ) {
                    items(merchants, key = { it.merchant.id }) { profile ->
                        MerchantListCard(
                            profile = profile,
                            onClick = { onOpenDetail(profile.merchant.id) },
                            onLaunchPreferred = { onLaunchPreferred(profile) },
                            onEdit = { onEditMerchant(profile.merchant.id) },
                        )
                    }
                    item { Spacer(Modifier.height(72.dp)) }
                }
            }
        }
    }

    if (showGroupDialog) {
        ManageGroupsDialog(
            groups = groups,
            onDismiss = { showGroupDialog = false },
            onCreateGroup = onCreateGroup,
            onDeleteGroup = onDeleteGroup,
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MerchantListCard(
    profile: MerchantProfile,
    onClick: () -> Unit,
    onLaunchPreferred: () -> Unit,
    onEdit: () -> Unit,
) {
    Card(
        onClick = onClick,
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = profile.merchant.name,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                        )
                        if (profile.merchant.isArchived) {
                            StatusPill(
                                text = "已归档",
                                containerColor = MaterialTheme.colorScheme.surfaceVariant,
                                contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    if (profile.merchant.aliases.isNotEmpty()) {
                        Text(
                            text = "别名：${profile.merchant.aliases.joinToString(" / ")}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                if (profile.channels.isEmpty()) {
                    OutlinedButton(
                        onClick = onEdit,
                        modifier = Modifier.testTag("add_channel_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Default.Add,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(Modifier.width(4.dp))
                        Text("补充入口")
                    }
                } else {
                    FilledTonalButton(
                        onClick = onLaunchPreferred,
                        modifier = Modifier.testTag("launch_preferred_button"),
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.OpenInNew,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(Modifier.width(4.dp))
                        Text("直达入口")
                    }
                }
            }

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                SupplyModePill(profile.merchant.supplyMode)
                StancePill(profile.merchant.stance)
                profile.groups.forEach { group ->
                    StatusPill(
                        text = "#${group.name}",
                        containerColor = MaterialTheme.colorScheme.surfaceContainer,
                        contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            profile.preferredChannel?.let { preferred ->
                Text(
                    text = "首选渠道：${preferred.displayTitle()}（共 ${profile.channels.size} 个入口）",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun ManageGroupsDialog(
    groups: List<CustomGroup>,
    onDismiss: () -> Unit,
    onCreateGroup: (String) -> Unit,
    onDeleteGroup: (String) -> Unit,
) {
    var newGroupName by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("管理自定义分组") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedTextField(
                        value = newGroupName,
                        onValueChange = { newGroupName = it },
                        placeholder = { Text("如：午饭 / 夜宵 / 面包") },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(
                        onClick = {
                            if (newGroupName.isNotBlank()) {
                                onCreateGroup(newGroupName)
                                newGroupName = ""
                            }
                        },
                    ) {
                        Text("添加")
                    }
                }
                if (groups.isEmpty()) {
                    Text(
                        text = "还没有自定义分组",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    groups.forEach { group ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            AssistChip(onClick = {}, label = { Text(group.name) })
                            IconButton(onClick = { onDeleteGroup(group.id) }) {
                                Icon(Icons.Default.Delete, contentDescription = "删除分组")
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("完成")
            }
        },
    )
}
