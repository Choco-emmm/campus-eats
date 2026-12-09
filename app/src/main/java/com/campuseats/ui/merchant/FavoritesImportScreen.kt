package com.campuseats.ui.merchant

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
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
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.campuseats.capture.FavoritesImportDecision
import com.campuseats.capture.FavoritesImportPreviewItem
import com.campuseats.storage.MerchantStance
import com.campuseats.ui.components.StancePill
import com.campuseats.ui.components.StatusPill

sealed interface FavoritesImportUiState {
    data object Loading : FavoritesImportUiState
    data class Failed(val message: String) : FavoritesImportUiState
    data class Disabled(val message: String) : FavoritesImportUiState
    data class Ready(
        val items: List<FavoritesImportPreviewItem>,
        val warnings: List<String> = emptyList(),
        val rawText: String = "",
        val fallbackHint: String? = null,
    ) : FavoritesImportUiState
}

sealed interface FavoritesAiUi {
    data object Idle : FavoritesAiUi
    data object Running : FavoritesAiUi
    data class Failed(val message: String) : FavoritesAiUi
    data class Loaded(val count: Int) : FavoritesAiUi
}

/**
 * 收藏截图批量导入预览页（ADR-0007）：勾选 / 改名 / 删除 / 同名合并，再批量落库。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FavoritesImportScreen(
    state: FavoritesImportUiState,
    aiState: FavoritesAiUi = FavoritesAiUi.Idle,
    onBack: () -> Unit,
    onRetry: () -> Unit,
    onAssistAi: () -> Unit = {},
    onOpenAiSettings: () -> Unit = {},
    onSave: (List<FavoritesImportDecision>) -> Unit,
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
                        text = "导入收藏商家",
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
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            when (state) {
                FavoritesImportUiState.Loading -> Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    CircularProgressIndicator(modifier = Modifier.size(20.dp))
                    Text(
                        text = "正在离线识别收藏页截图…",
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.testTag("favorites_loading"),
                    )
                }

                is FavoritesImportUiState.Failed -> Column(
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text("识别失败", style = MaterialTheme.typography.titleSmall)
                    Text(
                        text = state.message,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.testTag("favorites_error"),
                    )
                    OutlinedButton(
                        onClick = onRetry,
                        modifier = Modifier.testTag("favorites_retry"),
                    ) { Text("重新识别") }
                }

                is FavoritesImportUiState.Disabled -> Column(
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text("当前档位下 AI 识图不可用", style = MaterialTheme.typography.titleSmall)
                    Text(
                        text = state.message,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.testTag("favorites_disabled_hint"),
                    )
                    OutlinedButton(
                        onClick = onOpenAiSettings,
                        modifier = Modifier.testTag("favorites_open_ai_settings"),
                    ) { Text("去「AI 模型设置」配置") }
                }

                is FavoritesImportUiState.Ready -> FavoritesPreviewContent(
                    state = state,
                    aiState = aiState,
                    onAssistAi = onAssistAi,
                    onOpenAiSettings = onOpenAiSettings,
                    onSave = onSave,
                )
            }
        }
    }
}

@Composable
private fun FavoritesPreviewContent(
    state: FavoritesImportUiState.Ready,
    aiState: FavoritesAiUi,
    onAssistAi: () -> Unit,
    onOpenAiSettings: () -> Unit,
    onSave: (List<FavoritesImportDecision>) -> Unit,
) {
    val decisions = remember(state.items) {
        mutableStateListOf<FavoritesImportDecision>().apply {
            addAll(
                state.items.map { item ->
                    FavoritesImportDecision(
                        item = item,
                        selected = true,
                        name = item.name,
                        mergeIntoMerchantId = item.existingMerchantId,
                        stance = MerchantStance.TO_EXPLORE,
                    )
                }
            )
        }
    }

    Text(
        text = "识别到 ${decisions.size} 家候选商家，默认按待探入库。",
        style = MaterialTheme.typography.titleSmall,
        fontWeight = FontWeight.SemiBold,
        modifier = Modifier.testTag("favorites_summary"),
    )

    Row(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        OutlinedButton(
            onClick = {
                decisions.forEachIndexed { index, decision ->
                    if (decision.mergeIntoMerchantId == null) {
                        decisions[index] = decision.copy(stance = MerchantStance.TO_EXPLORE)
                    }
                }
            },
            modifier = Modifier.testTag("favorites_batch_to_explore"),
        ) { Text("全部待探") }
        OutlinedButton(
            onClick = {
                decisions.forEachIndexed { index, decision ->
                    if (decision.mergeIntoMerchantId == null) {
                        decisions[index] = decision.copy(stance = MerchantStance.FAVORITE)
                    }
                }
            },
            modifier = Modifier.testTag("favorites_batch_favorite"),
        ) { Text("全部收藏") }
    }

    state.warnings.forEach { warning ->
        Text(
            text = "· $warning",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
    state.fallbackHint?.let { hint ->
        Text(
            text = hint,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.testTag("favorites_fallback_hint"),
        )
    }

    OutlinedButton(
        onClick = onAssistAi,
        enabled = aiState !is FavoritesAiUi.Running,
        modifier = Modifier.testTag("favorites_ai_assist"),
    ) {
        Icon(Icons.Default.AutoAwesome, contentDescription = null, modifier = Modifier.size(16.dp))
        Spacer(Modifier.width(4.dp))
        Text(if (aiState is FavoritesAiUi.Running) "AI 解析中…" else "AI 辅助解析补充")
    }
    when (val ai = aiState) {
        is FavoritesAiUi.Failed -> Text(
            text = ai.message,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.error,
            modifier = Modifier.testTag("favorites_ai_error"),
        )
        is FavoritesAiUi.Loaded -> Text(
            text = "AI 补充解析完成，新增 ${ai.count} 个候选",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.testTag("favorites_ai_result"),
        )
        FavoritesAiUi.Idle, FavoritesAiUi.Running -> Unit
    }

    decisions.forEachIndexed { index, decision ->
        Card(
            shape = MaterialTheme.shapes.large,
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("favorites_item_$index"),
        ) {
            Column(
                modifier = Modifier.padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Checkbox(
                        checked = decision.selected,
                        onCheckedChange = { checked ->
                            decisions[index] = decision.copy(selected = checked)
                        },
                        modifier = Modifier.testTag("favorites_check_$index"),
                    )
                    StatusPill(
                        text = decision.item.platform.displayName,
                        containerColor = MaterialTheme.colorScheme.secondaryContainer,
                        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                    )
                    Spacer(Modifier.weight(1f))
                    TextButton(
                        onClick = { decisions.removeAt(index) },
                        modifier = Modifier.testTag("favorites_delete_$index"),
                    ) {
                        Icon(Icons.Default.Delete, contentDescription = "删除这一项", modifier = Modifier.size(16.dp))
                    }
                }
                OutlinedTextField(
                    value = decision.name,
                    onValueChange = { name ->
                        decisions[index] = decision.copy(name = name)
                    },
                    label = { Text("商家名称") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("favorites_name_$index"),
                )
                if (decision.mergeIntoMerchantId != null) {
                    val preserved = decision.item.existingStance ?: MerchantStance.TO_EXPLORE
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        StancePill(
                            stance = preserved,
                            modifier = Modifier.testTag("favorites_stance_preserved_$index"),
                        )
                        Text(
                            text = "合并入库，保留库内原印象",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                } else {
                    StanceSwitcherRow(
                        stance = decision.stance,
                        index = index,
                        onStanceChange = { next ->
                            decisions[index] = decision.copy(stance = next)
                        },
                    )
                }
                decision.item.existingMerchantName?.let { existingName ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = if (decision.mergeIntoMerchantId != null) {
                                "将补充「$existingName」的${decision.item.platform.displayName}入口"
                            } else {
                                "库内已有「$existingName」，改为新建"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.weight(1f),
                        )
                        Switch(
                            checked = decision.mergeIntoMerchantId != null,
                            onCheckedChange = { merge ->
                                decisions[index] = decision.copy(
                                    mergeIntoMerchantId = if (merge) decision.item.existingMerchantId else null,
                                )
                            },
                            modifier = Modifier.testTag("favorites_merge_$index"),
                        )
                    }
                }
            }
        }
    }

    Spacer(Modifier.height(4.dp))
    Button(
        onClick = { onSave(decisions.toList()) },
        enabled = decisions.any { it.selected && it.name.isNotBlank() },
        modifier = Modifier
            .fillMaxWidth()
            .testTag("favorites_save"),
    ) {
        Text("导入 ${decisions.count { it.selected && it.name.isNotBlank() }} 家商家")
    }
    Text(
        text = "导入后可在商家详情里补真实分享链接或淘口令，下次分享会自动补全该平台入口。",
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

/**
 * 单卡印象切换：Chip 直切「待探 / 收藏」，`⋯` 菜单补「一般 / 避雷」两档。
 */
@Composable
private fun StanceSwitcherRow(
    stance: MerchantStance,
    index: Int,
    onStanceChange: (MerchantStance) -> Unit,
) {
    var menuExpanded by remember { mutableStateOf(false) }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        FilterChip(
            selected = stance == MerchantStance.TO_EXPLORE,
            onClick = { onStanceChange(MerchantStance.TO_EXPLORE) },
            label = { Text(MerchantStance.TO_EXPLORE.displayName) },
            modifier = Modifier.testTag("favorites_chip_to_explore_$index"),
        )
        FilterChip(
            selected = stance == MerchantStance.FAVORITE,
            onClick = { onStanceChange(MerchantStance.FAVORITE) },
            label = { Text(MerchantStance.FAVORITE.displayName) },
            modifier = Modifier.testTag("favorites_chip_favorite_$index"),
        )
        IconButton(
            onClick = { menuExpanded = true },
            modifier = Modifier.testTag("favorites_stance_menu_$index"),
        ) {
            Icon(Icons.Default.MoreVert, contentDescription = "更多印象选项")
        }
        DropdownMenu(
            expanded = menuExpanded,
            onDismissRequest = { menuExpanded = false },
        ) {
            DropdownMenuItem(
                text = { Text(MerchantStance.NEUTRAL.displayName) },
                onClick = {
                    onStanceChange(MerchantStance.NEUTRAL)
                    menuExpanded = false
                },
                modifier = Modifier.testTag("favorites_menu_neutral_$index"),
            )
            DropdownMenuItem(
                text = { Text(MerchantStance.AVOID.displayName) },
                onClick = {
                    onStanceChange(MerchantStance.AVOID)
                    menuExpanded = false
                },
                modifier = Modifier.testTag("favorites_menu_avoid_$index"),
            )
        }
    }
}
