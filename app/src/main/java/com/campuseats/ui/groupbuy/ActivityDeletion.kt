package com.campuseats.ui.groupbuy

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.campuseats.capture.IrregularSourceUpgradeHint
import com.campuseats.capture.MerchantLearningService.DistillOutcome
import com.campuseats.capture.toLearningSnapshot
import com.campuseats.core.AppContainer
import com.campuseats.parser.ParseMode
import com.campuseats.parser.Redactor
import com.campuseats.storage.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private data class LocalDeletion(
    val source: WatchSource,
    val message: String,
    val keyword: String?,
    val requestSuggestions: Boolean,
)

@Composable
internal fun activityDeletionHandler(
    app: AppContainer,
    host: SnackbarHostState,
    hints: Map<String, IrregularSourceUpgradeHint>,
    upgrade: (WatchSource) -> Unit,
    dismissHint: (String) -> Unit,
): suspend (GroupBuyActivity, () -> Unit) -> Unit {
    val scope = rememberCoroutineScope()
    var pending by remember { mutableStateOf<LocalDeletion?>(null) }
    pending?.let { deletion ->
        BlockSheet(app, deletion, hints[deletion.source.id], upgrade, dismissHint, onSaved = {
            scope.launch { host.showSnackbar("已为「${deletion.source.sourceName}」添加屏蔽词") }
        }) { pending = null }
    }
    return { activity, afterDelete ->
        app.groupBuyReminderScheduler.onActivityDeleted(activity)
        app.groupBuyRepository.delete(activity.id)
        withContext(Dispatchers.Main.immediate) { afterDelete() }
        val audit = if (app.preferencesRepository.isActiveImportActivity(activity.id)) {
            null
        } else {
            app.captureAuditLogRepository.findLatestByActivityId(activity.id)
        }
        val source = audit?.title?.let {
            (app.watchSourceRepository.resolveBound(it) as? BoundSourceMatch.Bound)?.source
                ?.takeIf { it.merchantId == activity.merchantId && it.createdAtEpochMillis <= audit.createdAtEpochMillis }
        }
        when {
            audit != null && source?.parseMode == ParseMode.LOCAL_ONLY && activity.timeSource != TimeSource.AI -> {
                app.preferencesRepository.recordFalsePositiveDelete(source.id)
                val body = Redactor.redact(audit.bodyPreview ?: activity.summary).redactedText
                val configured = body.isNotBlank() && app.sourceSmartConfigService.isConfigured()
                val message = buildString {
                    append("已删除")
                    audit.hitKeyword?.let { append("（由「$it」触发）") }
                    if (configured) append("\n点击将把脱敏群名、消息和近期开团摘要发给 AI")
                }
                val result = host.showSnackbar(message, "不再捕获同类", duration = SnackbarDuration.Short)
                if (result == SnackbarResult.ActionPerformed) {
                    pending = LocalDeletion(source, body, audit.hitKeyword, configured)
                }
            }
            source?.parseMode == ParseMode.AI_HOSTED && activity.timeSource == TimeSource.AI &&
                app.sourceSmartConfigService.isConfigured() -> {
                val outcome = try {
                    app.merchantLearningService.recordFalsePositiveDelete(
                        activity.merchantId, activity.toLearningSnapshot(), activity.summary, activity.id,
                    )
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    DistillOutcome.Failed(e)
                }
                val feedback = when (outcome) {
                    DistillOutcome.Success -> "已记住误判，AI 托管后续将跳过同类"
                    DistillOutcome.DeferredDebounce -> "已删除，误判已记录，等待 AI 托管学习"
                    is DistillOutcome.Failed -> "已删除，AI 托管暂未能学习这次误判"
                    DistillOutcome.NoPending, DistillOutcome.SkippedActiveImport,
                    DistillOutcome.SkippedNoHostedSource, DistillOutcome.SkippedNotConfigured -> "已删除"
                }
                host.showSnackbar(feedback)
            }
            else -> host.showSnackbar("已删除")
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun BlockSheet(
    app: AppContainer,
    deletion: LocalDeletion,
    hint: IrregularSourceUpgradeHint?,
    upgrade: (WatchSource) -> Unit,
    dismissHint: (String) -> Unit,
    onSaved: () -> Unit,
    close: () -> Unit,
) {
    val source = deletion.source
    val service = app.sourceSmartConfigService
    val scope = rememberCoroutineScope()
    var input by remember { mutableStateOf("") }
    var saving by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    fun add(word: String) {
        if (saving) return
        saving = true
        scope.launch {
            try {
                service.addBlockKeyword(source.merchantId, source.id, word)
                onSaved()
                close()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                error = "添加失败，请确认发团来源仍有效"
                saving = false
            }
        }
    }
    val suggestions by produceState<List<String>?>(null, deletion) {
        if (deletion.requestSuggestions) {
            value = try {
                service.suggestBlockKeywords(source.merchantId, source.id, deletion.message)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                emptyList()
            }
        }
    }
    ModalBottomSheet(
        onDismissRequest = close,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
        Column(
            Modifier.fillMaxWidth().imePadding().verticalScroll(rememberScrollState()).padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text("不再捕获同类 · ${source.sourceName}", style = MaterialTheme.typography.titleMedium)
            Text(deletion.message)
            deletion.keyword?.let { Text("命中开团词「$it」") }
            if (deletion.requestSuggestions) {
                when {
                    suggestions == null -> Text("AI 正在推荐屏蔽词…")
                    suggestions.isNullOrEmpty() -> Text("暂无合适建议，可手动填写")
                }
            }
            suggestions.orEmpty().forEach { word ->
                AssistChip(onClick = { add(word) }, label = { Text("+ 屏蔽「$word」") })
            }
            OutlinedTextField(
                value = input,
                onValueChange = { input = it },
                label = { Text("屏蔽词") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            Button(onClick = { add(input) }, enabled = !saving && input.isNotBlank()) {
                Text("添加屏蔽词")
            }
            if (hint != null) {
                Text(hint.message)
                Row {
                    TextButton(onClick = { dismissHint(source.id) }) { Text("忽略") }
                    FilledTonalButton(onClick = { upgrade(source); close() }) { Text("开启 AI 托管") }
                }
            }
        }
    }
}
