package com.campuseats.ui.merchant

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.FilterList
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Unarchive
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.ScaffoldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.campuseats.storage.CustomGroup
import com.campuseats.storage.displayTitle
import com.campuseats.storage.MerchantFilter
import com.campuseats.storage.MerchantProfile
import com.campuseats.storage.MerchantStance
import com.campuseats.storage.SupplyMode
import com.campuseats.ui.components.AddChannelEntryButton
import com.campuseats.ui.components.StancePill
import com.campuseats.ui.components.StatusPill
import com.campuseats.ui.components.SupplyModePill

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun MerchantListScreen(
    merchants: List<MerchantProfile>,
    groups: List<CustomGroup>,
    filter: MerchantFilter,
    onFilterChange: (MerchantFilter) -> Unit,
    onCreateMerchant: () -> Unit,
    onOpenDetail: (String) -> Unit,
    onLaunchPreferred: (MerchantProfile) -> Unit,
    onEditMerchant: (String) -> Unit,
    onCreateGroup: (String) -> Unit,
    onDeleteGroup: (String) -> Unit,
    onRestoreMerchant: (String) -> Unit = {},
    onImportFavorites: () -> Unit = {},
    onImportGroupList: () -> Unit = {},
    onBack: (() -> Unit)? = null,
    showTopBar: Boolean = true,
) {
    var showGroupDialog by remember { mutableStateOf(false) }
    var showMoreMenu by remember { mutableStateOf(false) }
    var showFilterSheet by remember { mutableStateOf(false) }
    val listState = rememberLazyListState()
    val activeFilterCount = listOf(
        filter.supplyMode != null,
        filter.stance != null,
        filter.groupId != null,
        filter.includeArchived,
    ).count { it }

    LaunchedEffect(filter.supplyMode, filter.stance, filter.groupId, filter.includeArchived) {
        listState.scrollToItem(0)
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        contentWindowInsets = if (showTopBar) {
            ScaffoldDefaults.contentWindowInsets
        } else {
            WindowInsets(0, 0, 0, 0)
        },
        topBar = {
            if (showTopBar) {
                TopAppBar(
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.background,
                    ),
                    navigationIcon = {
                        if (onBack != null) {
                            IconButton(onClick = onBack) {
                                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                            }
                        }
                    },
                    title = {
                        Text(
                            text = "商家管理",
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold,
                        )
                    },
                )
            }
        },
        floatingActionButton = {
            FloatingActionButton(
                onClick = onCreateMerchant,
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
                modifier = Modifier.testTag("fab_create_merchant"),
            ) {
                Icon(Icons.Default.Add, contentDescription = "新建商家")
            }
        },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
        ) {
            // 顶部仅固定单行紧凑搜索栏 + 筛选按钮（带激活角标）+ 更多菜单
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 6.dp)
                    .testTag("merchant_compact_top_bar"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                OutlinedTextField(
                    value = filter.query,
                    onValueChange = { onFilterChange(filter.copy(query = it)) },
                    placeholder = {
                        Text(
                            text = "搜索商家或别名",
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    },
                    leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                    trailingIcon = if (filter.query.isNotEmpty()) {
                        {
                            IconButton(
                                onClick = { onFilterChange(filter.copy(query = "")) },
                                modifier = Modifier.testTag("merchant_search_clear"),
                            ) {
                                Icon(Icons.Default.Close, contentDescription = "清空搜索")
                            }
                        }
                    } else {
                        null
                    },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("merchant_search_input"),
                )

                IconButton(
                    onClick = { showFilterSheet = true },
                    modifier = Modifier.testTag("merchant_filter_sheet_button"),
                ) {
                    BadgedBox(
                        badge = {
                            if (activeFilterCount > 0) {
                                Badge(
                                    modifier = Modifier.testTag("merchant_filter_active_badge"),
                                ) {
                                    Text("$activeFilterCount")
                                }
                            }
                        },
                    ) {
                        Icon(
                            imageVector = Icons.Default.FilterList,
                            contentDescription = "筛选",
                        )
                    }
                }

                Box {
                    IconButton(
                        onClick = { showMoreMenu = true },
                        modifier = Modifier.testTag("merchant_more_menu_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Default.MoreVert,
                            contentDescription = "更多操作",
                        )
                    }
                    DropdownMenu(
                        expanded = showMoreMenu,
                        onDismissRequest = { showMoreMenu = false },
                    ) {
                        DropdownMenuItem(
                            text = { Text("导入美团 / 淘宝闪购收藏截图") },
                            leadingIcon = {
                                Icon(Icons.Default.PhotoLibrary, contentDescription = null)
                            },
                            onClick = {
                                showMoreMenu = false
                                onImportFavorites()
                            },
                            modifier = Modifier.testTag("merchant_import_favorites"),
                        )
                        DropdownMenuItem(
                            text = { Text("群列表导入") },
                            leadingIcon = {
                                Icon(Icons.Default.PhotoLibrary, contentDescription = null)
                            },
                            onClick = {
                                showMoreMenu = false
                                onImportGroupList()
                            },
                            modifier = Modifier.testTag("merchant_import_group_list"),
                        )
                        DropdownMenuItem(
                            text = { Text("管理自定义分组") },
                            leadingIcon = {
                                Icon(Icons.Default.FolderOpen, contentDescription = null)
                            },
                            onClick = {
                                showMoreMenu = false
                                showGroupDialog = true
                            },
                            modifier = Modifier.testTag("merchant_manage_groups"),
                        )
                    }
                }
            }

            LazyColumn(
                state = listState,
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier
                    .fillMaxSize()
                    .testTag("merchant_list"),
            ) {
                item(key = "merchant_filter_header") {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("merchant_filter_header"),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        // 供给形态 filter row
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            FilterChip(
                                selected = filter.supplyMode == null,
                                onClick = { onFilterChange(filter.copy(supplyMode = null)) },
                                label = { Text("全部形态") },
                            )
                            SupplyMode.all.forEach { mode ->
                                FilterChip(
                                    selected = filter.supplyMode == mode,
                                    onClick = {
                                        onFilterChange(
                                            filter.copy(
                                                supplyMode = if (filter.supplyMode == mode) null else mode,
                                            ),
                                        )
                                    },
                                    label = { Text(mode.displayName) },
                                )
                            }
                        }

                        // 商家印象 + 自定义分组 + 归档 filter row
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            MerchantStance.entries.forEach { stance ->
                                FilterChip(
                                    selected = filter.stance == stance,
                                    onClick = {
                                        onFilterChange(
                                            filter.copy(
                                                stance = if (filter.stance == stance) null else stance,
                                            ),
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
                                            filter.copy(
                                                groupId = if (filter.groupId == group.id) null else group.id,
                                            ),
                                        )
                                    },
                                    label = { Text("#${group.name}") },
                                )
                            }
                            FilterChip(
                                selected = filter.includeArchived,
                                onClick = {
                                    onFilterChange(filter.copy(includeArchived = !filter.includeArchived))
                                },
                                label = { Text("含已归档") },
                                modifier = Modifier.testTag("merchant_filter_include_archived"),
                            )
                        }
                    }
                }

                if (merchants.isEmpty()) {
                    item(key = "merchant_empty_state") {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 32.dp)
                                .testTag("merchant_empty_state"),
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
                                text = "点击右下角「+」新建商家，或从截图批量导入。",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Spacer(Modifier.height(16.dp))
                            Button(onClick = onCreateMerchant) {
                                Text("新建商家")
                            }
                            Spacer(Modifier.height(10.dp))
                            OutlinedButton(
                                onClick = onImportFavorites,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("merchant_empty_import_favorites"),
                            ) {
                                Icon(
                                    Icons.Default.PhotoLibrary,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp),
                                )
                                Spacer(Modifier.width(6.dp))
                                Text("导入美团 / 淘宝闪购收藏截图")
                            }
                            Spacer(Modifier.height(8.dp))
                            OutlinedButton(
                                onClick = onImportGroupList,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("merchant_empty_import_group_list"),
                            ) {
                                Icon(
                                    Icons.Default.PhotoLibrary,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp),
                                )
                                Spacer(Modifier.width(6.dp))
                                Text("群列表导入")
                            }
                        }
                    }
                } else {
                    items(merchants, key = { it.merchant.id }) { profile ->
                        MerchantListCard(
                            profile = profile,
                            onClick = { onOpenDetail(profile.merchant.id) },
                            onLaunchPreferred = { onLaunchPreferred(profile) },
                            onEdit = { onEditMerchant(profile.merchant.id) },
                            onRestore = { onRestoreMerchant(profile.merchant.id) },
                        )
                    }
                    item(key = "merchant_bottom_spacer") { Spacer(Modifier.height(72.dp)) }
                }
            }
        }
    }

    if (showFilterSheet) {
        MerchantFilterBottomSheet(
            filter = filter,
            groups = groups,
            activeFilterCount = activeFilterCount,
            onFilterChange = onFilterChange,
            onDismiss = { showFilterSheet = false },
        )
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
    onRestore: () -> Unit,
) {
    Card(
        onClick = onClick,
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("merchant_card_${profile.merchant.id}"),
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
                if (profile.merchant.isArchived) {
                    FilledTonalButton(
                        onClick = onRestore,
                        modifier = Modifier.testTag("merchant_restore_${profile.merchant.id}"),
                    ) {
                        Icon(
                            imageVector = Icons.Default.Unarchive,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(Modifier.width(4.dp))
                        Text("恢复")
                    }
                } else if (profile.channels.isEmpty()) {
                    AddChannelEntryButton(onEdit = onEdit)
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

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun MerchantFilterBottomSheet(
    filter: MerchantFilter,
    groups: List<CustomGroup>,
    activeFilterCount: Int,
    onFilterChange: (MerchantFilter) -> Unit,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        modifier = Modifier.testTag("merchant_filter_bottom_sheet"),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "筛选商家",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                )
                TextButton(
                    onClick = {
                        onFilterChange(
                            filter.copy(
                                supplyMode = null,
                                stance = null,
                                groupId = null,
                                includeArchived = false,
                            ),
                        )
                    },
                    enabled = activeFilterCount > 0,
                    modifier = Modifier.testTag("merchant_filter_sheet_reset"),
                ) {
                    Text("重置")
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "供给形态",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    FilterChip(
                        selected = filter.supplyMode == null,
                        onClick = { onFilterChange(filter.copy(supplyMode = null)) },
                        label = { Text("全部形态") },
                    )
                    SupplyMode.all.forEach { mode ->
                        FilterChip(
                            selected = filter.supplyMode == mode,
                            onClick = {
                                onFilterChange(
                                    filter.copy(
                                        supplyMode = if (filter.supplyMode == mode) null else mode,
                                    ),
                                )
                            },
                            label = { Text(mode.displayName) },
                            modifier = Modifier.testTag("merchant_sheet_supply_${mode.code}"),
                        )
                    }
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "商家印象",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    MerchantStance.entries.forEach { stance ->
                        FilterChip(
                            selected = filter.stance == stance,
                            onClick = {
                                onFilterChange(
                                    filter.copy(
                                        stance = if (filter.stance == stance) null else stance,
                                    ),
                                )
                            },
                            label = { Text(stance.displayName) },
                            modifier = Modifier.testTag("merchant_sheet_stance_${stance.name}"),
                        )
                    }
                }
            }

            if (groups.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "自定义分组",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        groups.forEach { group ->
                            FilterChip(
                                selected = filter.groupId == group.id,
                                onClick = {
                                    onFilterChange(
                                        filter.copy(
                                            groupId = if (filter.groupId == group.id) null else group.id,
                                        ),
                                    )
                                },
                                label = { Text("#${group.name}") },
                                modifier = Modifier.testTag("merchant_sheet_group_${group.id}"),
                            )
                        }
                    }
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "归档状态",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                FilterChip(
                    selected = filter.includeArchived,
                    onClick = {
                        onFilterChange(filter.copy(includeArchived = !filter.includeArchived))
                    },
                    label = { Text("含已归档") },
                    modifier = Modifier.testTag("merchant_sheet_include_archived"),
                )
            }

            Button(
                onClick = onDismiss,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("merchant_filter_sheet_done"),
            ) {
                Text("完成")
            }
        }
    }
}
