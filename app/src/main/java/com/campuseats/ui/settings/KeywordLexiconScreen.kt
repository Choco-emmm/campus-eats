package com.campuseats.ui.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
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
import com.campuseats.parser.GroupBuyKeywords
import com.campuseats.parser.LocalCaptureRules
import com.campuseats.parser.LocalKeywordCategory

/**
 * 「识别词表」二级页：开团词 / 停接词 / 屏蔽词三类逐类管理。
 *
 * 生效词 = `(内置默认 - 已停用内置) ∪ 自定义新增`；内置词点 `×` 停用，自定义词点 `×` 删除，
 * 两者都能在「已停用的内置词」里单独恢复，也可以一键恢复全部默认。
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun KeywordLexiconScreen(
    rules: LocalCaptureRules,
    onBack: () -> Unit,
    onAddKeyword: (LocalKeywordCategory, String) -> Unit,
    onRemoveCustomKeyword: (LocalKeywordCategory, String) -> Unit,
    onDisableBuiltInKeyword: (LocalKeywordCategory, String) -> Unit,
    onRestoreBuiltInKeyword: (LocalKeywordCategory, String) -> Unit,
    onRestoreAllDefaults: () -> Unit,
) {
    var selected by remember { mutableStateOf(LocalKeywordCategory.OPEN) }
    var input by remember { mutableStateOf("") }
    var disabledExpanded by remember { mutableStateOf(false) }

    val effective = GroupBuyKeywords.effectiveKeywords(selected, rules)
    val customWords = rules.extraKeywords(selected)
    val disabledBuiltIns = GroupBuyKeywords.builtInKeywords(selected).filter { it in rules.disabledBuiltInKeywords(selected) }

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
                        "识别词表",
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
                .padding(16.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                "本地规则只认这里列出的词。内置词可以停用，后续版本新增的内置词仍会默认生效；自定义词只影响本机。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                keywordLexiconSummary(rules),
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.testTag("lexicon_summary"),
            )

            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                LocalKeywordCategory.entries.forEach { category ->
                    FilterChip(
                        selected = selected == category,
                        onClick = {
                            selected = category
                            input = ""
                            disabledExpanded = false
                        },
                        label = { Text(category.displayName) },
                        modifier = Modifier.testTag("lexicon_tab_${category.name}"),
                    )
                }
            }

            if (selected == LocalKeywordCategory.OPEN && effective.isEmpty()) {
                EmptyOpenKeywordsNotice(onRestoreAllDefaults = onRestoreAllDefaults)
            }

            Card(
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(
                        "当前生效的${selected.displayName}（${effective.size}）",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        categoryHint(selected),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (effective.isEmpty()) {
                        Text(
                            "暂无生效词。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    } else {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            effective.forEach { keyword ->
                                val isCustom = keyword in customWords &&
                                    keyword !in GroupBuyKeywords.builtInKeywords(selected)
                                KeywordChip(
                                    keyword = keyword,
                                    isCustom = isCustom,
                                    removeDescription = if (isCustom) {
                                        "删除自定义${selected.displayName} $keyword"
                                    } else {
                                        "停用内置${selected.displayName} $keyword"
                                    },
                                    tag = "lexicon_chip_${selected.name}_${keyword.hashCode()}",
                                    onRemove = {
                                        if (isCustom) {
                                            onRemoveCustomKeyword(selected, keyword)
                                        } else {
                                            onDisableBuiltInKeyword(selected, keyword)
                                        }
                                    },
                                )
                            }
                        }
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        OutlinedTextField(
                            value = input,
                            onValueChange = { input = it },
                            label = { Text("添加自定义${selected.displayName}") },
                            singleLine = true,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("lexicon_input"),
                        )
                        FilledTonalButton(
                            onClick = {
                                val word = input.trim()
                                if (word.isNotEmpty() && word !in effective) onAddKeyword(selected, word)
                                input = ""
                            },
                            modifier = Modifier.testTag("lexicon_add"),
                        ) {
                            Text("添加")
                        }
                    }
                }
            }

            Card(
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.padding(12.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { disabledExpanded = !disabledExpanded }
                            .testTag("lexicon_disabled_toggle"),
                    ) {
                        Text(
                            "已停用的内置词（${disabledBuiltIns.size}）",
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.weight(1f),
                        )
                        Icon(
                            imageVector = if (disabledExpanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                            contentDescription = if (disabledExpanded) "收起已停用的内置词" else "展开已停用的内置词",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    if (disabledExpanded) {
                        if (disabledBuiltIns.isEmpty()) {
                            Text(
                                "还没有停用任何内置${selected.displayName}。",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(top = 4.dp),
                            )
                        } else {
                            disabledBuiltIns.forEach { keyword ->
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        keyword,
                                        style = MaterialTheme.typography.bodyMedium,
                                        modifier = Modifier.weight(1f),
                                    )
                                    TextButton(
                                        onClick = { onRestoreBuiltInKeyword(selected, keyword) },
                                        modifier = Modifier.testTag("lexicon_restore_${keyword.hashCode()}"),
                                    ) {
                                        Text("恢复")
                                    }
                                }
                            }
                        }
                    }
                }
            }

            OutlinedButton(
                onClick = onRestoreAllDefaults,
                modifier = Modifier.testTag("lexicon_restore_all"),
            ) {
                Text("恢复全部默认")
            }
            Text(
                "恢复全部默认会清空三类自定义词，并恢复所有被停用的内置词。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun EmptyOpenKeywordsNotice(onRestoreAllDefaults: () -> Unit) {
    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("lexicon_empty_open_notice"),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                "当前无生效开团词，普通群将不会触发捕获",
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSecondaryContainer,
            )
            Text(
                "「特别关注」来源仍可能命中，但普通群需要至少一个开团词才会落线索。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSecondaryContainer,
            )
            FilledTonalButton(
                onClick = onRestoreAllDefaults,
                modifier = Modifier.testTag("lexicon_empty_open_restore"),
            ) {
                Text("恢复全部默认")
            }
        }
    }
}

@Composable
private fun KeywordChip(
    keyword: String,
    isCustom: Boolean,
    removeDescription: String,
    tag: String,
    onRemove: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(50),
        color = if (isCustom) {
            MaterialTheme.colorScheme.secondaryContainer
        } else {
            MaterialTheme.colorScheme.surfaceVariant
        },
        modifier = Modifier.testTag(tag),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(start = 12.dp, end = 2.dp),
        ) {
            Text(keyword, style = MaterialTheme.typography.bodySmall)
            IconButton(
                onClick = onRemove,
                modifier = Modifier
                    .size(28.dp)
                    .testTag("${tag}_remove"),
            ) {
                Icon(
                    imageVector = Icons.Default.Close,
                    contentDescription = removeDescription,
                    modifier = Modifier.size(14.dp),
                )
            }
        }
    }
}

private fun categoryHint(category: LocalKeywordCategory): String = when (category) {
    LocalKeywordCategory.OPEN -> "命中即视为明确的「开团动作」，普通群据此生成捕获线索或开团活动。"
    LocalKeywordCategory.STOP -> "命中即联动关闭当日还没结束的活动，而不是当成新开团。"
    LocalKeywordCategory.BLOCK -> "命中的消息整条按噪声丢弃，即使同时带开团词也不会落库。"
}
