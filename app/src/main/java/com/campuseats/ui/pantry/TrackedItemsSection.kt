package com.campuseats.ui.pantry

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import com.campuseats.storage.NoteKind
import com.campuseats.storage.TrackedItem
import com.campuseats.storage.TrackedItemDraft
import com.campuseats.storage.TrackedItemTag
import com.campuseats.ui.components.NoteVisibilityTag
import com.campuseats.ui.components.StatusPill
import com.campuseats.ui.theme.LocalSemanticColors

/** 商家详情页内嵌的关注单品区块：快捷新增、切换状态、编辑目标好价与删除。 */
@Composable
fun TrackedItemsSection(
    items: List<TrackedItem>,
    onAdd: () -> Unit,
    onCycleTag: (TrackedItem) -> Unit,
    onEdit: (TrackedItem) -> Unit,
    onDelete: (TrackedItem) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "关注单品（${items.size}）",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.testTag("detail_tracked_section"),
            )
            FilledTonalButton(
                onClick = onAdd,
                modifier = Modifier.testTag("detail_tracked_add"),
            ) {
                Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text("记单品")
            }
        }

        if (items.isEmpty()) {
            Text(
                text = "记下真正在意的单品：想买种草、常回购补货，或容易踩坑的避雷款。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        items.forEach { item ->
            Card(
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("detail_tracked_card_${item.id}"),
            ) {
                Row(
                    modifier = Modifier.padding(14.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(
                                text = item.itemName,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                            )
                            TagPill(
                                tag = item.tag,
                                modifier = Modifier.testTag("detail_tracked_tag_${item.id}"),
                                onClick = { onCycleTag(item) },
                            )
                        }
                        item.targetPriceNote?.takeIf { it.isNotBlank() }?.let { note ->
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = "目标好价：$note",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                NoteVisibilityTag(NoteKind.TRACKED_ITEM_NOTE)
                            }
                        }
                    }
                    IconButton(
                        onClick = { onEdit(item) },
                        modifier = Modifier.testTag("detail_tracked_edit_${item.id}"),
                    ) {
                        Icon(Icons.Default.Edit, contentDescription = "编辑单品")
                    }
                    IconButton(
                        onClick = { onDelete(item) },
                        modifier = Modifier.testTag("detail_tracked_delete_${item.id}"),
                    ) {
                        Icon(Icons.Default.Delete, contentDescription = "删除单品")
                    }
                }
            }
        }
    }
}

@Composable
internal fun TagPill(
    tag: TrackedItemTag,
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
) {
    val colors = MaterialTheme.colorScheme
    val semantic = LocalSemanticColors.current
    val (bg, fg) = when (tag) {
        TrackedItemTag.WANT_TO_TRY -> colors.primaryContainer to colors.onPrimaryContainer
        TrackedItemTag.STAPLE -> colors.secondaryContainer to colors.onSecondaryContainer
        TrackedItemTag.AVOID -> semantic.urgentContainer to semantic.urgent
    }
    if (onClick == null) {
        StatusPill(text = tag.displayName, containerColor = bg, contentColor = fg)
    } else {
        Row(
            modifier = Modifier
                .clickable(onClick = onClick)
                .then(modifier),
        ) {
            StatusPill(text = tag.displayName, containerColor = bg, contentColor = fg)
        }
    }
}

/** 关注单品新增 / 编辑表单：品名、三档状态与可选目标好价备注。 */
@Composable
internal fun TrackedItemEditorDialog(
    existing: TrackedItem?,
    onDismiss: () -> Unit,
    onSave: (TrackedItemDraft) -> Unit,
) {
    var itemName by remember { mutableStateOf(existing?.itemName.orEmpty()) }
    var tag by remember { mutableStateOf(existing?.tag ?: TrackedItemTag.WANT_TO_TRY) }
    var note by remember { mutableStateOf(existing?.targetPriceNote.orEmpty()) }
    var error by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (existing == null) "记录关注单品" else "编辑关注单品") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    value = itemName,
                    onValueChange = { itemName = it; error = null },
                    label = { Text("品名") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("tracked_name_input"),
                )
                Text("状态", style = MaterialTheme.typography.labelMedium)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TrackedItemTag.entries.forEach { option ->
                        FilterChip(
                            selected = tag == option,
                            onClick = { tag = option },
                            label = { Text(option.displayName) },
                            modifier = Modifier.testTag("tracked_tag_${option.name}"),
                        )
                    }
                }
                OutlinedTextField(
                    value = note,
                    onValueChange = { note = it },
                    label = {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text("目标好价备注（选填）")
                            NoteVisibilityTag(NoteKind.TRACKED_ITEM_NOTE)
                        }
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("tracked_note_input"),
                )
                error?.let {
                    Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    val cleanedName = itemName.trim()
                    if (cleanedName.isEmpty()) {
                        error = "品名不能为空"
                    } else {
                        onSave(
                            TrackedItemDraft(
                                id = existing?.id,
                                merchantId = existing?.merchantId.orEmpty(),
                                itemName = cleanedName,
                                tag = tag,
                                targetPriceNote = note.trim().ifEmpty { null },
                            )
                        )
                    }
                },
                modifier = Modifier.testTag("tracked_save_button"),
            ) {
                Text("保存")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        },
    )
}


