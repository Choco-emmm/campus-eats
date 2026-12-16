package com.campuseats.ui.groupbuy

import androidx.compose.runtime.*
import com.campuseats.capture.IrregularSourceUpgradeEvaluator
import com.campuseats.capture.IrregularSourceUpgradeHint
import com.campuseats.core.AppContainer
import com.campuseats.parser.ParseMode
import com.campuseats.storage.GroupBuyActivity
import com.campuseats.storage.WatchSource
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

internal class SourceUpgrades(
    val hints: Map<String, IrregularSourceUpgradeHint>,
    val upgrade: (WatchSource) -> Unit,
    val dismiss: (String) -> Unit,
)

@Composable
internal fun rememberSourceUpgrades(
    app: AppContainer,
    sources: List<WatchSource>,
    activities: List<GroupBuyActivity>,
    configured: Boolean,
    message: (String) -> Unit,
): SourceUpgrades {
    val scope = rememberCoroutineScope()
    var dismissed by remember(app) { mutableStateOf(emptySet<String>()) }
    val counts by remember(app) {
        app.preferencesRepository.observeFalsePositiveDeleteCounts()
    }.collectAsState(initial = emptyMap())
    val hints = remember(counts, sources, activities, configured, dismissed) {
        IrregularSourceUpgradeEvaluator.evaluate(
            sources, activities, app.clock.nowEpochMillis(), configured, dismissed, counts,
        )
    }
    return SourceUpgrades(
        hints,
        upgrade = { source ->
            scope.launch {
                try {
                    app.watchSourceRepository.setParseMode(source.id, ParseMode.AI_HOSTED)
                    message("已为「${source.sourceName}」开启 AI 托管")
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    message(e.message ?: "切换 AI 托管失败")
                }
            }
        },
        dismiss = { dismissed = dismissed + it },
    )
}
