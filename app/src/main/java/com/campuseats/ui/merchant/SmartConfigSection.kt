package com.campuseats.ui.merchant

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.campuseats.capture.SourceSmartConfigPlan
import com.campuseats.capture.SourceSmartConfigResult
import com.campuseats.core.AppContainer
import com.campuseats.storage.BoundSourceMatcher
import com.campuseats.storage.Merchant
import com.campuseats.storage.WatchSource
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@Composable
internal fun SmartConfigSection(
    container: AppContainer,
    merchant: Merchant,
    sources: List<WatchSource>,
    configured: Boolean,
    onIgnore: () -> Unit,
    showMessage: (String) -> Unit,
) {
    if (sources.isEmpty()) return
    val scope = rememberCoroutineScope()
    val prefs = container.preferencesRepository
    val dismissed by remember(merchant.id) {
        prefs.observeSmartConfigDismissed(merchant.id)
    }.collectAsState(initial = null)
    val counts by remember(merchant.id) {
        container.durableInboxRepository.observeRecentCounts(merchant.id)
    }.collectAsState(initial = null)
    val samples = counts ?: return
    fun count(source: WatchSource) = samples[BoundSourceMatcher.normalizeName(source.sourceName)] ?: 0
    val total = samples.values.sum()
    // 引导只看「该商家近 7 天累计样本」：绑定新群时会复制含内置屏蔽词的全局词表，
    // 若要求屏蔽词为空、或要求单群各自满 5 条，都会让刚绑定的新群永远看不到引导。
    val eligible = sources.filter { count(it) > 0 }
    val guide = dismissed == false && merchant.bookingWindowRules.isEmpty() &&
        total >= GUIDE_MIN_SAMPLES && eligible.isNotEmpty()

    var targetId by remember(merchant.id) { mutableStateOf<String?>(null) }
    val target = sources.find { it.id == targetId } ?: sources.singleOrNull()
    // 引导条优先指向样本最多的群；用户已显式选群时尊重其选择。
    val suggested = target?.takeIf { count(it) > 0 } ?: eligible.maxByOrNull(::count)
    var busy by remember(merchant.id) { mutableStateOf(false) }
    var preview by remember(merchant.id) { mutableStateOf<SourceSmartConfigPlan?>(null) }

    fun analyze(source: WatchSource) {
        if (busy) return
        busy = true
        scope.launch {
            try {
                when (val result = container.sourceSmartConfigService.analyze(merchant.id, source.id)) {
                    SourceSmartConfigResult.NotConfigured -> showMessage("配置模型后可用")
                    SourceSmartConfigResult.NoSamples -> showMessage("所选来源暂无可用通知")
                    SourceSmartConfigResult.Failed -> showMessage("模型请求失败或返回格式无效，请重试")
                    is SourceSmartConfigResult.Success -> {
                        if (result.plan.items.isEmpty()) showMessage("没有可新增的建议")
                        else preview = result.plan
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                showMessage("分析失败，请检查网络和模型配置")
            } finally {
                busy = false
            }
        }
    }

    Card(modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (configured && total > 0) {
                Text(
                    "分析会将所选来源的近期通知、来源设置和商家运行画像在本机脱敏后发给你的模型。确认后才会保存。",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            if (guide) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (configured && suggested != null) {
                        TextButton(
                            onClick = { analyze(suggested) },
                            enabled = !busy,
                            modifier = Modifier.weight(1f).testTag(SmartConfigTags.GUIDE_ANALYZE),
                        ) { Text("通知已攒够，立即分析「${suggested.sourceName}」") }
                    } else {
                        Text("通知已攒够，试试生成发团规律与群词表", Modifier.weight(1f))
                    }
                    TextButton(
                        onClick = onIgnore,
                        modifier = Modifier.testTag(SmartConfigTags.IGNORE),
                    ) { Text("忽略") }
                }
            }
            Text("近 7 天 $total 条通知", style = MaterialTheme.typography.titleSmall)
            if (total == 0) {
                Text(
                    "只要该群的关键开团消息能弹进系统通知栏（如免打扰群靠 @所有人 / 群公告通知，或临时关免打扰观察几天），攒够近期通知即可一键生成配置。",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            if (sources.size > 1 && total > 0) {
                Text("选择要分析的发团来源")
                sources.forEach { source ->
                    FilterChip(
                        selected = target == source,
                        enabled = !busy && count(source) > 0,
                        onClick = { targetId = source.id },
                        label = { Text("${source.sourceName} · ${count(source)} 条") },
                    )
                }
            }
            if (!configured) Text("配置模型后可用", style = MaterialTheme.typography.bodySmall)
            Button(
                onClick = { target?.let(::analyze) },
                enabled = !busy && configured && target != null && count(target) > 0,
                modifier = Modifier.fillMaxWidth().testTag(SmartConfigTags.ANALYZE),
            ) { Text(if (busy && preview == null) "正在分析近期通知…" else "✨ 从近期通知智能配置") }
        }
    }

    preview?.let { plan ->
        SmartConfigPreview(
            plan = plan,
            saving = busy,
            onDismiss = { preview = null },
            onApply = { selected ->
                if (!busy) {
                    busy = true
                    scope.launch {
                        try {
                            container.sourceSmartConfigApplier.apply(plan, selected)
                            showMessage("已应用 ${selected.size} 项智能配置")
                        } catch (e: CancellationException) {
                            throw e
                        } catch (_: Exception) {
                            showMessage("未能保存，请检查商家与来源配置后重新分析")
                        } finally {
                            preview = null
                            busy = false
                        }
                    }
                }
            },
        )
    }
}

/** 智能配置区跨测试共用的语义标签。 */
internal object SmartConfigTags {
    const val ANALYZE = "smart_config"
    const val GUIDE_ANALYZE = "smart_guide_analyze"
    const val IGNORE = "smart_ignore"
}

/** 冷启动引导所需的最少累计样本数。 */
internal const val GUIDE_MIN_SAMPLES = 5

@Composable
private fun SmartConfigPreview(
    plan: SourceSmartConfigPlan,
    saving: Boolean,
    onDismiss: () -> Unit,
    onApply: (Set<String>) -> Unit,
) {
    var selected by remember(plan) {
        mutableStateOf(plan.items.filter { it.defaultSelected }.map { it.id }.toSet())
    }
    AlertDialog(
        onDismissRequest = { if (!saving) onDismiss() },
        title = { Text("智能配置 · ${plan.source.sourceName}") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                plan.items.groupBy { it.title }.forEach { (title, items) ->
                    val append = items.first().id.startsWith("open:") || items.first().id.startsWith("block:")
                    Text(
                        if (append) "$title · 增量追加" else title,
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(top = 12.dp),
                    )
                    items.forEach { item ->
                        val checked = item.id in selected
                        Row(
                            Modifier.fillMaxWidth().toggleable(checked, enabled = !saving, role = Role.Checkbox) {
                                selected = if (it) selected + item.id else selected - item.id
                            }.padding(vertical = 10.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Checkbox(checked, onCheckedChange = null)
                            Column {
                                if (item.hasConflict) {
                                    Text("勾选将替换原值", color = MaterialTheme.colorScheme.error)
                                    Text("${item.original} → ${item.suggestion}")
                                } else Text(item.suggestion)
                                item.reason?.takeIf { it.isNotBlank() }?.let {
                                    Text(it, style = MaterialTheme.typography.bodySmall)
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onApply(selected) }, enabled = !saving && selected.isNotEmpty()) {
                Text(if (saving) "保存中…" else "应用已选")
            }
        },
        dismissButton = { TextButton(onClick = onDismiss, enabled = !saving) { Text("取消") } },
    )
}
