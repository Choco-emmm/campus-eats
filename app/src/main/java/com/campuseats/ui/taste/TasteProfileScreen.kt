package com.campuseats.ui.taste

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Card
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.campuseats.core.Money
import com.campuseats.storage.ExplorationLevel
import com.campuseats.storage.MealSlot
import com.campuseats.storage.TasteBudget
import com.campuseats.storage.TasteProfile
import com.campuseats.storage.TasteProfileRepository
import com.campuseats.storage.TemporaryStatus
import com.campuseats.storage.UserLockedProfile
import kotlinx.coroutines.launch

/**
 * 口味画像页：「我的主控区」手改偏好、忌口、阶段性临时状态、探索欲、预算与备注；
 * AI 提炼区在后续票据落地前只展示未提炼空态。
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun TasteProfileScreen(
    repository: TasteProfileRepository,
    onBack: () -> Unit,
    onDirty: () -> Unit = {},
) {
    val scope = rememberCoroutineScope()
    val profile by repository.observeProfile().collectAsState(initial = null)

    var draft by androidx.compose.runtime.remember { mutableStateOf<UserLockedProfile?>(null) }
    val source = profile?.userLocked
    var noteText by androidx.compose.runtime.remember { mutableStateOf("") }
    var globalBudgetText by androidx.compose.runtime.remember { mutableStateOf("") }
    var slotBudgetTexts by androidx.compose.runtime.remember {
        mutableStateOf<Map<MealSlot, String>>(emptyMap())
    }

    LaunchedEffect(source) {
        if (draft == null && source != null) {
            draft = source
            noteText = source.note
            globalBudgetText = Money.formatYuanPlain(source.budget.globalMaxCents)
            slotBudgetTexts = source.budget.slotOverrides.mapValues { (_, cents) ->
                Money.formatYuanPlain(cents)
            }
        }
    }
    val working = draft ?: UserLockedProfile()

    fun save(next: UserLockedProfile) {
        draft = next
        scope.launch {
            repository.updateUserLocked(next)
            onDirty()
        }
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
                        "口味画像",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                    )
                },
            )
        },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp)
                .testTag("taste_profile_screen"),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                "我的主控区",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            TagEditorCard(
                title = "硬性忌口",
                hint = "严格避开，推荐与记录都不会纳入这些食材。",
                tags = working.hardTaboos,
                inputTag = "taste_tabloo_input",
                addTag = "taste_tabloo_add",
                chipPrefix = "taste_tabloo",
                onAdd = { tag -> save(working.copy(hardTaboos = working.hardTaboos + tag)) },
                onRemove = { tag ->
                    save(working.copy(hardTaboos = working.hardTaboos.filterNot { it == tag }))
                },
            )
            TagEditorCard(
                title = "锁定偏好",
                hint = "你明确喜欢的口味，长期保留、不随衰减失效。",
                tags = working.lockedLikes,
                inputTag = "taste_like_input",
                addTag = "taste_like_add",
                chipPrefix = "taste_like",
                onAdd = { tag -> save(working.copy(lockedLikes = working.lockedLikes + tag)) },
                onRemove = { tag ->
                    save(working.copy(lockedLikes = working.lockedLikes.filterNot { it == tag }))
                },
            )

            StatusCard(
                statuses = working.temporaryStatuses,
                onAdd = { status ->
                    save(working.copy(temporaryStatuses = working.temporaryStatuses + status))
                },
                onRemove = { id ->
                    save(
                        working.copy(
                            temporaryStatuses = working.temporaryStatuses.filterNot { it.id == id },
                        ),
                    )
                },
                repository = repository,
            )

            ExplorationCard(
                selected = working.explorationLevel,
                onSelect = { level -> save(working.copy(explorationLevel = level)) },
            )

            BudgetCard(
                budget = working.budget,
                globalText = globalBudgetText,
                slotTexts = slotBudgetTexts,
                onGlobalChange = { text, cents ->
                    globalBudgetText = text
                    save(working.copy(budget = working.budget.copy(globalMaxCents = cents)))
                },
                onSlotChange = { slot, text, cents ->
                    slotBudgetTexts = slotBudgetTexts + (slot to text)
                    val overrides = working.budget.slotOverrides.toMutableMap()
                    if (cents == null) overrides.remove(slot) else overrides[slot] = cents
                    save(working.copy(budget = working.budget.copy(slotOverrides = overrides)))
                },
            )

            NoteCard(
                note = noteText,
                onNoteChange = { text ->
                    noteText = text
                    save(working.copy(note = text))
                },
            )

            ClearUserArea(
                onConfirm = {
                    draft = UserLockedProfile()
                    noteText = ""
                    globalBudgetText = ""
                    slotBudgetTexts = emptyMap()
                    scope.launch {
                        repository.resetUserLocked()
                        onDirty()
                    }
                },
            )

            AiPlaceholderCard()
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TagEditorCard(
    title: String,
    hint: String,
    tags: List<String>,
    inputTag: String,
    addTag: String,
    chipPrefix: String,
    onAdd: (String) -> Unit,
    onRemove: (String) -> Unit,
) {
    var input by androidx.compose.runtime.remember { mutableStateOf("") }
    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            Text(hint, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (tags.isEmpty()) {
                Text("暂无。", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            } else {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    tags.forEach { tag ->
                        TagChip(
                            label = tag,
                            tag = "${chipPrefix}_chip_${tag.hashCode()}",
                            onRemove = { onRemove(tag) },
                        )
                    }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = input,
                    onValueChange = { input = it },
                    label = { Text("添加$title") },
                    singleLine = true,
                    modifier = Modifier
                        .weight(1f)
                        .testTag(inputTag),
                )
                FilledTonalButton(
                    onClick = {
                        val trimmed = input.trim()
                        if (trimmed.isNotEmpty() && trimmed !in tags) onAdd(trimmed)
                        input = ""
                    },
                    modifier = Modifier.testTag(addTag),
                ) { Text("添加") }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TagChip(label: String, tag: String, onRemove: () -> Unit) {
    androidx.compose.foundation.layout.Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.padding(start = 12.dp, end = 2.dp),
    ) {
        Text(label, style = MaterialTheme.typography.bodySmall)
        IconButton(
            onClick = onRemove,
            modifier = Modifier
                .size(28.dp)
                .testTag("${tag}_remove"),
        ) {
            Icon(Icons.Default.Close, contentDescription = "移除 $label", modifier = Modifier.size(14.dp))
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun StatusCard(
    statuses: List<TemporaryStatus>,
    onAdd: (TemporaryStatus) -> Unit,
    onRemove: (String) -> Unit,
    repository: TasteProfileRepository,
) {
    var input by androidx.compose.runtime.remember { mutableStateOf("") }
    var expiryDays by androidx.compose.runtime.remember { mutableStateOf<Int?>(TasteProfile.DEFAULT_EXPIRY_DAYS) }

    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text("阶段性临时状态", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            Text(
                "短期饮食变化自动挂载，到期后自动退出生效状态。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                TasteProfile.PRESET_TEMPORARY_LABELS.forEach { preset ->
                    AssistChip(
                        onClick = { onAdd(repository.newTemporaryStatus(preset, expiryDays)) },
                        label = { Text(preset) },
                        modifier = Modifier.testTag("taste_preset_$preset"),
                    )
                }
            }
            if (statuses.isNotEmpty()) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    statuses.forEach { status ->
                        TagChip(
                            label = status.label,
                            tag = "taste_status_chip_${status.id}",
                            onRemove = { onRemove(status.id) },
                        )
                    }
                }
            } else {
                Text("暂无生效中的临时状态。", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf(3, 7, 14).forEach { days ->
                    FilterChip(
                        selected = expiryDays == days,
                        onClick = { expiryDays = days },
                        label = { Text("${days}天") },
                        modifier = Modifier.testTag("taste_expiry_$days"),
                    )
                }
                FilterChip(
                    selected = expiryDays == null,
                    onClick = { expiryDays = null },
                    label = { Text("手动摘除") },
                    modifier = Modifier.testTag("taste_expiry_manual"),
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = input,
                    onValueChange = { input = it },
                    label = { Text("自定义临时状态") },
                    singleLine = true,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("taste_status_input"),
                )
                FilledTonalButton(
                    onClick = {
                        val trimmed = input.trim()
                        if (trimmed.isNotEmpty()) {
                            onAdd(repository.newTemporaryStatus(trimmed, expiryDays))
                            input = ""
                        }
                    },
                    modifier = Modifier.testTag("taste_status_add"),
                ) { Text("添加") }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ExplorationCard(
    selected: ExplorationLevel,
    onSelect: (ExplorationLevel) -> Unit,
) {
    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text("探索欲", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                ExplorationLevel.entries.forEach { level ->
                    FilterChip(
                        selected = selected == level,
                        onClick = { onSelect(level) },
                        label = { Text(level.displayName) },
                        modifier = Modifier.testTag("taste_exploration_${level.name}"),
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun BudgetCard(
    budget: TasteBudget,
    globalText: String,
    slotTexts: Map<MealSlot, String>,
    onGlobalChange: (String, Long?) -> Unit,
    onSlotChange: (MealSlot, String, Long?) -> Unit,
) {
    var expanded by androidx.compose.runtime.remember { mutableStateOf(false) }
    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text("参考预算", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            OutlinedTextField(
                value = globalText,
                onValueChange = { text ->
                    onGlobalChange(text, Money.parseYuanToCents(text))
                },
                label = { Text("全局预算上限（元，可留空）") },
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("taste_budget_global"),
            )
            TextButton(onClick = { expanded = !expanded }) {
                Text(if (expanded) "收起分餐段预算" else "按餐段设置预算")
            }
            if (expanded) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    MealSlot.entries.forEach { slot ->
                        OutlinedTextField(
                            value = slotTexts[slot].orEmpty(),
                            onValueChange = { text ->
                                onSlotChange(slot, text, Money.parseYuanToCents(text))
                            },
                            label = { Text("${slot.displayName}上限（元）") },
                            singleLine = true,
                            modifier = Modifier.testTag("taste_budget_slot_${slot.name}"),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun NoteCard(
    note: String,
    onNoteChange: (String) -> Unit,
) {
    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text("补充说明", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            OutlinedTextField(
                value = note,
                onValueChange = onNoteChange,
                label = { Text("口味、忌口以外的补充（${note.length}/${TasteProfile.MAX_NOTE_LENGTH}）") },
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("taste_note_input"),
            )
        }
    }
}

@Composable
private fun ClearUserArea(onConfirm: () -> Unit) {
    var showConfirm by androidx.compose.runtime.remember { mutableStateOf(false) }
    OutlinedButton(
        onClick = { showConfirm = true },
        modifier = Modifier.testTag("taste_clear_user"),
    ) { Text("清空我的主控区") }
    if (showConfirm) {
        AlertDialog(
            onDismissRequest = { showConfirm = false },
            title = { Text("清空我的主控区？") },
            text = { Text("将删除你维护的硬性忌口、锁定偏好、临时状态、预算与备注，此操作需要二次确认。") },
            confirmButton = {
                TextButton(
                    onClick = {
                        showConfirm = false
                        onConfirm()
                    },
                    modifier = Modifier.testTag("taste_clear_confirm_button"),
                ) { Text("确认清空") }
            },
            dismissButton = {
                TextButton(onClick = { showConfirm = false }) { Text("取消") }
            },
        )
    }
}

@Composable
private fun AiPlaceholderCard() {
    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("taste_ai_empty"),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                "AI 推测 · 随时可改",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSecondaryContainer,
            )
            Text(
                "尚未提炼。积累足够有效用餐记录后，AI 会在这里给出推测偏好与软避雷，可随时修改。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
