package com.campuseats.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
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
import com.campuseats.storage.PickupPoint
import com.campuseats.storage.PickupPointDraft

/**
 * 「常用取餐点」二级管理页：新增 / 编辑 / 删除 / 上下移排序。
 * 仅覆盖校园团餐与线上团购自提点，不承载外卖收货地址簿。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PickupPointsScreen(
    points: List<PickupPoint>,
    onBack: () -> Unit,
    onSave: (PickupPointDraft) -> Unit,
    onDelete: (PickupPoint) -> Unit,
    onMoveUp: (PickupPoint) -> Unit,
    onMoveDown: (PickupPoint) -> Unit,
) {
    var editorOpen by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<PickupPoint?>(null) }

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
                        "常用取餐点",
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
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                "别名用于从团购原文里匹配取餐点描述；大小写、空格与「楼下 / 门口 / 自提」等后缀会自动归一。这里只记自提点，不记外卖收货地址。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    "已收录 ${points.size} 个取餐点",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                )
                FilledTonalButton(
                    onClick = {
                        editing = null
                        editorOpen = true
                    },
                    modifier = Modifier.testTag("pickup_points_add"),
                ) {
                    Icon(Icons.Default.Edit, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("新增取餐点")
                }
            }

            if (points.isEmpty()) {
                Text(
                    "还没有常用取餐点。点「新增取餐点」记下宿舍、工位、三饭、南门等常去的自提点。",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.testTag("pickup_points_empty"),
                )
            } else {
                LazyColumn(
                    contentPadding = PaddingValues(bottom = 24.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    items(points, key = { it.id }) { point ->
                        PickupPointRow(
                            point = point,
                            index = points.indexOf(point),
                            total = points.size,
                            onEdit = {
                                editing = point
                                editorOpen = true
                            },
                            onDelete = { onDelete(point) },
                            onMoveUp = { onMoveUp(point) },
                            onMoveDown = { onMoveDown(point) },
                        )
                    }
                }
            }
        }
    }

    if (editorOpen) {
        PickupPointEditorDialog(
            existing = editing,
            onDismiss = { editorOpen = false },
            onSave = { draft ->
                editorOpen = false
                onSave(draft)
            },
        )
    }
}

@Composable
private fun PickupPointRow(
    point: PickupPoint,
    index: Int,
    total: Int,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
) {
    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("pickup_point_card_${point.id}"),
    ) {
        Row(
            modifier = Modifier.padding(14.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    point.name,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                )
                if (point.aliases.isNotEmpty()) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        point.aliases.forEach { alias ->
                            Surface(
                                shape = RoundedCornerShape(50),
                                color = MaterialTheme.colorScheme.surfaceVariant,
                            ) {
                                Text(
                                    alias,
                                    style = MaterialTheme.typography.bodySmall,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                                )
                            }
                        }
                    }
                }
            }
            IconButton(
                onClick = onMoveUp,
                enabled = index > 0,
                modifier = Modifier.testTag("pickup_point_up_${point.id}"),
            ) {
                Icon(Icons.Default.ExpandLess, contentDescription = "上移")
            }
            IconButton(
                onClick = onMoveDown,
                enabled = index < total - 1,
                modifier = Modifier.testTag("pickup_point_down_${point.id}"),
            ) {
                Icon(Icons.Default.ExpandMore, contentDescription = "下移")
            }
            IconButton(
                onClick = onEdit,
                modifier = Modifier.testTag("pickup_point_edit_${point.id}"),
            ) {
                Icon(Icons.Default.Edit, contentDescription = "编辑")
            }
            IconButton(
                onClick = onDelete,
                modifier = Modifier.testTag("pickup_point_delete_${point.id}"),
            ) {
                Icon(Icons.Default.Delete, contentDescription = "删除")
            }
        }
    }
}

/** 常用取餐点新增 / 编辑表单：名称必填，别名以逗号 / 顿号 / 空格分隔。 */
@Composable
internal fun PickupPointEditorDialog(
    existing: PickupPoint?,
    onDismiss: () -> Unit,
    onSave: (PickupPointDraft) -> Unit,
) {
    var name by remember { mutableStateOf(existing?.name.orEmpty()) }
    var aliases by remember { mutableStateOf(existing?.aliases?.joinToString(", ").orEmpty()) }
    var error by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (existing == null) "新增取餐点" else "编辑取餐点") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it; error = null },
                    label = { Text("名称") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("pickup_point_name_input"),
                )
                OutlinedTextField(
                    value = aliases,
                    onValueChange = { aliases = it },
                    label = { Text("别名（选填，逗号 / 顿号 / 空格分隔）") },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("pickup_point_alias_input"),
                )
                error?.let {
                    Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    val cleanedName = name.trim()
                    if (cleanedName.isEmpty()) {
                        error = "名称不能为空"
                    } else {
                        onSave(
                            PickupPointDraft(
                                id = existing?.id,
                                name = cleanedName,
                                aliases = parseAliases(aliases),
                            )
                        )
                    }
                },
                modifier = Modifier.testTag("pickup_point_save_button"),
            ) {
                Text("保存")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        },
    )
}

internal fun parseAliases(raw: String): List<String> =
    raw.split(',', '，', '、', ' ', '\n', ';', '；', '\t')
        .map { it.trim() }
        .filter { it.isNotEmpty() }
        .distinct()
