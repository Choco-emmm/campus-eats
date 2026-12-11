package com.campuseats.ui.settings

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
import com.campuseats.parser.LocalKeywordCategory
import com.campuseats.parser.StoredKeywordList

/**
 * 「全局词表」二级页：开团词 / 停接词 / 屏蔽词三类逐类管理。
 *
 * 全局词表是出厂种子的可编辑副本；所有词都可增删。已绑定群在绑定时复制本份词表，
 * 此后全局改动不跟随该群。
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun KeywordLexiconScreen(
    globalKeywords: StoredKeywordList,
    onBack: () -> Unit,
    onAddKeyword: (LocalKeywordCategory, String) -> Unit,
    onRemoveKeyword: (LocalKeywordCategory, String) -> Unit,
    onRestoreAllDefaults: () -> Unit,
    /** 一次性提示：升级后种子新增了默认词，仅提示一次，不自动写入全局词表。 */
    newSeedHintVisible: Boolean = false,
    onNewSeedHintAcknowledged: () -> Unit = {},
) {
    var selected by remember { mutableStateOf(LocalKeywordCategory.OPEN) }
    var input by remember { mutableStateOf("") }

    val words = globalKeywords.words(selected)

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
                        "全局词表",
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
                "未绑定来源一律用这份全局词表；已绑定群在绑定时复制一份快照，之后互不影响。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (newSeedHintVisible) {
                NewSeedHintBanner(onAcknowledged = onNewSeedHintAcknowledged)
            }
            Text(
                keywordLexiconSummary(globalKeywords),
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
                        },
                        label = { Text(category.displayName) },
                        modifier = Modifier.testTag("lexicon_tab_${category.name}"),
                    )
                }
            }

            if (selected == LocalKeywordCategory.OPEN && words.isEmpty()) {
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
                        "当前${selected.displayName}（${words.size}）",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        categoryHint(selected),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (words.isEmpty()) {
                        Text(
                            "暂无词。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    } else {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            words.forEach { keyword ->
                                KeywordChip(
                                    keyword = keyword,
                                    removeDescription = "删除${selected.displayName} $keyword",
                                    tag = "lexicon_chip_${selected.name}_${keyword.hashCode()}",
                                    onRemove = { onRemoveKeyword(selected, keyword) },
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
                            label = { Text("添加${selected.displayName}") },
                            singleLine = true,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("lexicon_input"),
                        )
                        FilledTonalButton(
                            onClick = {
                                val word = input.trim()
                                if (word.isNotEmpty() && word !in words) onAddKeyword(selected, word)
                                input = ""
                            },
                            modifier = Modifier.testTag("lexicon_add"),
                        ) {
                            Text("添加")
                        }
                    }
                }
            }

            OutlinedButton(
                onClick = onRestoreAllDefaults,
                modifier = Modifier.testTag("lexicon_restore_all"),
            ) {
                Text("恢复出厂种子")
            }
            Text(
                "恢复出厂种子会把全局词表重置为内置默认词；已绑定群的词表不受影响。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun NewSeedHintBanner(onAcknowledged: () -> Unit) {
    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("lexicon_new_seed_hint"),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                "词表默认词已更新",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSecondaryContainer,
            )
            Text(
                "新增的默认词仅作提示，未自动写入你的全局词表；可在下方按类别自行添加。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSecondaryContainer,
            )
            FilledTonalButton(
                onClick = onAcknowledged,
                modifier = Modifier.testTag("lexicon_new_seed_hint_ack"),
            ) {
                Text("知道了")
            }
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
                "「发团来源」仍可能命中，但普通群需要至少一个开团词才会落线索。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSecondaryContainer,
            )
            FilledTonalButton(
                onClick = onRestoreAllDefaults,
                modifier = Modifier.testTag("lexicon_empty_open_restore"),
            ) {
                Text("恢复出厂种子")
            }
        }
    }
}

@Composable
private fun KeywordChip(
    keyword: String,
    removeDescription: String,
    tag: String,
    onRemove: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(50),
        color = MaterialTheme.colorScheme.surfaceVariant,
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
