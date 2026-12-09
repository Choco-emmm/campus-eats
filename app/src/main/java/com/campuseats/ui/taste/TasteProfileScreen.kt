package com.campuseats.ui.taste

import androidx.compose.foundation.BorderStroke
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
import androidx.compose.material.icons.filled.Lock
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
import com.campuseats.storage.NoteKind
import com.campuseats.storage.TasteBudget
import com.campuseats.storage.TasteProfile
import com.campuseats.storage.TasteProfileRepository
import com.campuseats.storage.TemporaryStatus
import com.campuseats.storage.UserLockedProfile
import com.campuseats.taste.DistillOutcome
import com.campuseats.taste.TasteProfileService
import com.campuseats.ui.components.NoteVisibilityTag
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * 饮食偏好页：「我的固定偏好」手改偏好、忌口、阶段性临时状态、探索欲、预算与备注；
 * 「AI 推测」展示本地统计之上的增量提炼结果，支持忽略、升格锁定、撤销与安全重置。
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun TasteProfileScreen(
    repository: TasteProfileRepository,
    service: TasteProfileService,
    onBack: () -> Unit,
    onDirty: () -> Unit = {},
) {
    val scope = rememberCoroutineScope()
    val profile by repository.observeProfile().collectAsState(initial = null)
    val dashboard by service.observeDashboard().collectAsState(initial = null)

    var draft by androidx.compose.runtime.remember { mutableStateOf<UserLockedProfile?>(null) }
    val source = profile?.userLocked
    var noteText by androidx.compose.runtime.remember { mutableStateOf("") }
    var globalBudgetText by androidx.compose.runtime.remember { mutableStateOf("") }
    var slotBudgetTexts by androidx.compose.runtime.remember {
        mutableStateOf<Map<MealSlot, String>>(emptyMap())
    }
    var message by remember { mutableStateOf<String?>(null) }
    var showSuppressed by remember { mutableStateOf(false) }
    var confirmReset by remember { mutableStateOf(false) }
    var clearUndoSnapshot by remember { mutableStateOf<UserLockedProfile?>(null) }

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

    fun refresh() {
        scope.launch {
            when (val outcome = service.distill()) {
                DistillOutcome.Success -> {
                    message = null
                    onDirty()
                }
                DistillOutcome.SkippedColdStart -> message = "记录不足 10 条，暂不进行 AI 提炼。"
                DistillOutcome.NotConfigured -> message = "尚未配置 AI 模型，已保留原有画像。"
                is DistillOutcome.Failed -> message = outcome.message
            }
        }
    }

    /** AI 区变更动作：提交后标脏当前餐段推荐缓存，与用户区保存口径一致。 */
    fun launchAiAction(action: suspend () -> Unit) {
        scope.launch {
            action()
            onDirty()
        }
    }

    fun undoClearUserArea() {
        val snapshot = clearUndoSnapshot ?: return
        clearUndoSnapshot = null
        draft = snapshot
        noteText = snapshot.note
        globalBudgetText = Money.formatYuanPlain(snapshot.budget.globalMaxCents)
        slotBudgetTexts = snapshot.budget.slotOverrides.mapValues { (_, cents) ->
            Money.formatYuanPlain(cents)
        }
        scope.launch {
            repository.updateUserLocked(snapshot)
            onDirty()
        }
    }

    LaunchedEffect(clearUndoSnapshot) {
        if (clearUndoSnapshot != null) {
            delay(CLEAR_UNDO_WINDOW_MILLIS)
            clearUndoSnapshot = null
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
                        "饮食偏好",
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
                "我的固定偏好",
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
                title = "手动偏好",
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

            if (clearUndoSnapshot != null) {
                ClearUndoBar(onUndo = ::undoClearUserArea)
            }

            ClearUserArea(
                onConfirm = {
                    clearUndoSnapshot = profile?.userLocked ?: working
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

            AiZoneSection(
                profile = profile,
                gate = dashboard?.gate,
                message = message,
                onRefresh = { refresh() },
                onDismiss = { tag -> launchAiAction { service.dismissAiTag(tag) } },
                onPromote = { tag -> launchAiAction { service.promoteAiTag(tag) } },
                onUndo = { launchAiAction { service.undoAiInferred() } },
                onReset = { confirmReset = true },
                suppressedExpanded = showSuppressed,
                onToggleSuppressed = { showSuppressed = !showSuppressed },
                onRestore = { tag -> launchAiAction { service.restoreSuppressedTag(tag) } },
            )
        }
    }

    if (confirmReset) {
        AlertDialog(
            onDismissRequest = { confirmReset = false },
            title = { Text("重置 AI 推测？") },
            text = { Text("仅清空 AI 推测的偏好、软避雷、餐段习惯与摘要，并清除提炼水位线；你的忌口、手动偏好与临时状态会保留。") },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmReset = false
                        message = null
                        scope.launch {
                            service.resetAiZone()
                            onDirty()
                        }
                    },
                    modifier = Modifier.testTag("taste_ai_reset_confirm_button"),
                ) { Text("确认重置") }
            },
            dismissButton = {
                TextButton(onClick = { confirmReset = false }) { Text("取消") }
            },
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AiZoneSection(
    profile: TasteProfile?,
    gate: com.campuseats.taste.DistillGate?,
    message: String?,
    onRefresh: () -> Unit,
    onDismiss: (String) -> Unit,
    onPromote: (String) -> Unit,
    onUndo: () -> Unit,
    onReset: () -> Unit,
    suppressedExpanded: Boolean,
    onToggleSuppressed: () -> Unit,
    onRestore: (String) -> Unit,
) {
    if (gate?.coldStart == true) {
        Card(
            shape = RoundedCornerShape(16.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("taste_ai_coldstart"),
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
                    "已记录 ${gate.validRecordCount} 条有效用餐记录，满 10 条后 AI 可提炼长期偏好；现在可先在上方维护忌口与偏好。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        return
    }

    val ai = profile?.aiInferred
    val hasSnapshot = profile?.previousAiSnapshot != null

    if (hasSnapshot) {
        Card(
            shape = RoundedCornerShape(16.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
            modifier = Modifier.fillMaxWidth().testTag("taste_ai_change_bar"),
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    "本次 AI 画像已更新",
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.weight(1f),
                )
                TextButton(
                    onClick = onUndo,
                    modifier = Modifier.testTag("taste_ai_undo"),
                ) { Text("撤销本次更新") }
            }
        }
    }

    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (gate?.eligible == true) {
            Text(
                "已有新记录，建议更新画像。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f),
            )
        } else {
            Text(
                "AI 推测",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f),
            )
        }
        FilledTonalButton(
            onClick = onRefresh,
            modifier = Modifier.testTag("taste_ai_refresh"),
        ) { Text("立即更新") }
    }

    message?.let {
        Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }

    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("taste_ai_zone"),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                "AI 推测 · 随时可改",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSecondaryContainer,
            )

            if (ai == null || (ai.inferredLikes.isEmpty() && ai.softDislikes.isEmpty() &&
                ai.slotHabits.isEmpty() && ai.summary.isBlank())
            ) {
                Text(
                    "尚未提炼，点击「立即更新」生成推测偏好与软避雷。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                if (ai.inferredLikes.isNotEmpty()) {
                    Text("推测偏好", style = MaterialTheme.typography.titleSmall)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        ai.inferredLikes.forEach { tag ->
                            AiTagChip(
                                label = tag.tag,
                                chipTag = "taste_ai_like_${stableTagId(tag.tag)}",
                                onPromote = { onPromote(tag.tag) },
                                onDismiss = { onDismiss(tag.tag) },
                            )
                        }
                    }
                }
                if (ai.softDislikes.isNotEmpty()) {
                    Text("软避雷", style = MaterialTheme.typography.titleSmall)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        ai.softDislikes.forEach { tag ->
                            AiTagChip(
                                label = tag.tag,
                                chipTag = "taste_ai_dislike_${stableTagId(tag.tag)}",
                                onPromote = { onPromote(tag.tag) },
                                onDismiss = { onDismiss(tag.tag) },
                            )
                        }
                    }
                }
                if (ai.slotHabits.isNotEmpty()) {
                    Text("餐段习惯", style = MaterialTheme.typography.titleSmall)
                    ai.slotHabits.forEach { (slot, habit) ->
                        Text(
                            "${slot.displayName}：$habit",
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
                if (ai.summary.isNotBlank()) {
                    Text(ai.summary, style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }

    SuppressedSection(
        tags = profile?.suppressedTags.orEmpty(),
        expanded = suppressedExpanded,
        onToggle = onToggleSuppressed,
        onRestore = onRestore,
    )

    OutlinedButton(
        onClick = onReset,
        modifier = Modifier.testTag("taste_ai_reset"),
    ) { Text("重置 AI 推测") }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AiTagChip(
    label: String,
    chipTag: String,
    onPromote: () -> Unit,
    onDismiss: () -> Unit,
) {
    AssistChip(
        onClick = onPromote,
        label = { Text(label, style = MaterialTheme.typography.bodySmall) },
        modifier = Modifier.testTag(chipTag),
        trailingIcon = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(
                    onClick = onPromote,
                    modifier = Modifier
                        .size(24.dp)
                        .testTag("${chipTag}_promote"),
                ) {
                    Icon(Icons.Default.Lock, contentDescription = "锁定 $label", modifier = Modifier.size(14.dp))
                }
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier
                        .size(24.dp)
                        .testTag("${chipTag}_remove"),
                ) {
                    Icon(Icons.Default.Close, contentDescription = "忽略 $label", modifier = Modifier.size(14.dp))
                }
            }
        },
    )
}

@Composable
private fun SuppressedSection(
    tags: List<String>,
    expanded: Boolean,
    onToggle: () -> Unit,
    onRestore: (String) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        TextButton(onClick = onToggle, modifier = Modifier.testTag("taste_ai_suppressed_toggle")) {
            Text(if (expanded) "收起已忽略的 AI 标签（${tags.size}）" else "已忽略的 AI 标签（${tags.size}）")
        }
        if (expanded) {
            if (tags.isEmpty()) {
                Text("暂无已忽略的标签。", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            } else {
                tags.forEach { tag ->
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(tag, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                        TextButton(
                            onClick = { onRestore(tag) },
                            modifier = Modifier.testTag("taste_suppressed_${stableTagId(tag)}_restore"),
                        ) { Text("恢复") }
                    }
                }
            }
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
                            tag = "${chipPrefix}_chip_${stableTagId(tag)}",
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
                TasteProfile.TEMPORARY_EXPIRY_DAYS.forEach { days ->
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
            Text("单餐参考预算", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            OutlinedTextField(
                value = globalText,
                onValueChange = { text ->
                    onGlobalChange(text, Money.parseYuanToCents(text))
                },
                label = { Text("默认单餐参考预算（元，可留空）") },
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("taste_budget_global"),
            )
            Text(
                "默认价可由六个餐段分别覆盖；只作每日推荐参考，不作为采购预算。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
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
                            label = { Text("${slot.displayName}参考预算（元）") },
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
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("补充说明", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                NoteVisibilityTag(NoteKind.TASTE_SUPPLEMENT)
            }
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

private const val CLEAR_UNDO_WINDOW_MILLIS = 5_000L

/** 标签的稳定测试标识：可 Slug 文本直接规范化；纯中文等文本用 FNV-1a 散列，避免依赖运行时 hashCode。 */
private fun stableTagId(tag: String): String {
    val slug = tag.trim().lowercase().replace(Regex("[^a-z0-9]+"), "_").trim('_')
    if (slug.isNotEmpty()) return slug
    var hash = 2166136265u
    tag.trim().encodeToByteArray().forEach { byte ->
        hash = (hash xor byte.toUInt()) * 16777619u
    }
    return hash.toString(16)
}

@Composable
private fun ClearUndoBar(onUndo: () -> Unit) {
    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("taste_clear_undo_bar"),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                "已清空我的固定偏好，可在 5 秒内撤销。",
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.weight(1f),
            )
            TextButton(
                onClick = onUndo,
                modifier = Modifier.testTag("taste_clear_undo"),
            ) { Text("撤销") }
        }
    }
}

@Composable
private fun ClearUserArea(onConfirm: () -> Unit) {
    var showConfirm by androidx.compose.runtime.remember { mutableStateOf(false) }
    OutlinedButton(
        onClick = { showConfirm = true },
        modifier = Modifier.testTag("taste_clear_user"),
    ) { Text("清空我的固定偏好") }
    if (showConfirm) {
        AlertDialog(
            onDismissRequest = { showConfirm = false },
            title = { Text("清空我的固定偏好？") },
            text = { Text("将删除你维护的硬性忌口、手动偏好、临时状态、预算与备注，清空后可短时撤销。") },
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
