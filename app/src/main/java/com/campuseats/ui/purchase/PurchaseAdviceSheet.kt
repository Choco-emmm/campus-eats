package com.campuseats.ui.purchase

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.campuseats.purchase.AdviceSource
import com.campuseats.purchase.GroupBuyDecision
import com.campuseats.purchase.PurchaseAdviceResult
import com.campuseats.purchase.PurchaseSuggestion
import com.campuseats.storage.ActivityCardState
import com.campuseats.storage.GroupBuyDisposition
import com.campuseats.storage.MerchantProfile
import com.campuseats.ui.pantry.InflightOrderLine
import com.campuseats.ui.pantry.SpaceInflightOverviewBar
import com.campuseats.ui.pantry.ZoneSummaryLine
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * 采购建议视图：顶部空间与在途概览 + 当下需求输入；下方按开团决策 / 建议采购 / 库外灵感分区。
 * 未配置大模型、离线或解析异常时，同一视图渲染确定性本地面板与一行配置引导。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PurchaseAdviceSheet(
    host: PurchaseAdviceHostState,
    onOpenActivity: (String) -> Unit = {},
    onDismiss: () -> Unit,
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        modifier = Modifier.testTag("purchase_advice_sheet"),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = "采购建议",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
            )
            SpaceInflightOverviewBar(
                onOpenActivity = onOpenActivity,
                snapshot = host.snapshot,
                onSetStatus = host::setSpaceStatus,
                onSetCap = host::setSpaceCap,
                onSetNote = host::setSpaceNote,
                testTag = "purchase_space_overview_bar",
            )

            OutlinedTextField(
                value = host.coordinator.oneShotDemand,
                onValueChange = { host.coordinator.setDemand(it) },
                modifier = Modifier.testTag("purchase_demand_input"),
                placeholder = { Text("本次想补什么？可留空") },
                minLines = 1,
                maxLines = 3,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilledTonalButton(
                    onClick = { host.coordinator.regenerate() },
                    modifier = Modifier.testTag("purchase_regenerate"),
                ) {
                    Text("重新生成")
                }
                OutlinedButton(onClick = onDismiss) { Text("关闭") }
            }

            val result = host.coordinator.result
            if (result == null) {
                Text(
                    text = if (host.coordinator.loading) "正在整理采购建议…" else "还没有可展示的建议",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                return@Column
            }

            if (result.source == AdviceSource.LOCAL_FALLBACK) {
                LocalFallbackPanel(result, host.onOpenByokSettings)
            } else {
                AiAdviceContent(result, host)
            }
        }
    }
}

@Composable
private fun AiAdviceContent(result: PurchaseAdviceResult, host: PurchaseAdviceHostState) {
    result.summary?.let { summary ->
        Card {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("总览", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                Text(summary, style = MaterialTheme.typography.bodyMedium)
                AdviceMetadata(result)
            }
        }
    }

    if (result.decisions.isNotEmpty()) {
        SectionTitle("开团决策")
        result.decisions.forEach { decision ->
            DecisionCard(decision, host)
        }
    }

    if (result.suggestions.isNotEmpty()) {
        SectionTitle("建议采购")
        result.suggestions.forEach { suggestion ->
            SuggestionCard(suggestion, host)
        }
    }

    if (result.inspirations.isNotEmpty()) {
        SectionTitle("库外灵感")
        result.inspirations.forEachIndexed { index, inspiration ->
            Card(
                modifier = Modifier.testTag("purchase_inspiration_$index"),
            ) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        InspirationTag()
                        Spacer(Modifier.width(8.dp))
                        Text(inspiration.label, fontWeight = FontWeight.SemiBold)
                    }
                    Text(inspiration.reason, style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}

@Composable
private fun DecisionCard(decision: GroupBuyDecision, host: PurchaseAdviceHostState) {
    val liveActivity = host.pendingOnlineActivities.firstOrNull { it.id == decision.activityId }
    val liveState = liveActivity?.cardState(0L) ?: decision.cardState
    Card(Modifier.testTag("purchase_decision_${decision.activityId}")) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                VerdictPill(decision.verdict.displayName)
                StateChip(liveState.label(), "decision_state_${decision.activityId}")
                Text(
                    decision.merchantName ?: decision.activitySummary,
                    fontWeight = FontWeight.SemiBold,
                )
            }
            Text(decision.reason, style = MaterialTheme.typography.bodyMedium)
            if (decision.suggestedItems.isNotEmpty()) {
                Text(
                    "建议单品：${decision.suggestedItems.joinToString("、")}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = {
                        host.coordinator.setDisposition(decision.activityId, GroupBuyDisposition.WATCHING)
                    },
                    modifier = Modifier.testTag("decision_watch_${decision.activityId}"),
                ) { Text("关注中") }
                OutlinedButton(
                    onClick = {
                        host.coordinator.setDisposition(decision.activityId, GroupBuyDisposition.SKIPPED)
                    },
                    modifier = Modifier.testTag("decision_skip_${decision.activityId}"),
                ) { Text("跳过") }
                decision.profile?.let { profile ->
                    FilledTonalButton(
                        onClick = { host.onLaunchPreferred(profile) },
                        modifier = Modifier.testTag("decision_channel_${decision.activityId}"),
                    ) {
                        Icon(Icons.AutoMirrored.Filled.OpenInNew, contentDescription = null, Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("直达渠道")
                    }
                }
            }
        }
    }
}

@Composable
private fun SuggestionCard(suggestion: PurchaseSuggestion, host: PurchaseAdviceHostState) {
    Card(Modifier.testTag("purchase_suggestion_${suggestion.merchantId}")) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                suggestion.merchantName ?: suggestion.merchantId,
                fontWeight = FontWeight.SemiBold,
            )
            Text(suggestion.reason, style = MaterialTheme.typography.bodyMedium)
            suggestion.targetPriceNote?.let { note ->
                Text(
                    "目标好价：$note",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            suggestion.profile?.let { profile ->
                FilledTonalButton(
                    onClick = { host.onLaunchPreferred(profile) },
                    modifier = Modifier.testTag("suggestion_channel_${suggestion.merchantId}"),
                ) {
                    Icon(Icons.AutoMirrored.Filled.OpenInNew, contentDescription = null, Modifier.size(18.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("直达渠道")
                }
            }
        }
    }
}

@Composable
private fun LocalFallbackPanel(result: PurchaseAdviceResult, onOpenByokSettings: () -> Unit) {
    val panel = result.localPanel ?: return
    Card(Modifier.testTag("purchase_local_panel")) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("本地离线建议", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            panel.zones.forEach { zone -> ZoneSummaryLine(zone) }
            if (panel.inflightOrders.isEmpty()) {
                Text("在途：无尚未入库的线上团购订单", style = MaterialTheme.typography.bodySmall)
            } else {
                panel.inflightOrders.forEach { order -> InflightOrderLine(order) }
            }
            if (panel.replenishment.isEmpty()) {
                Text("待补货 / 想买：暂无", style = MaterialTheme.typography.bodySmall)
            } else {
                panel.replenishment.forEach { entry ->
                    Text(
                        "${entry.reason.displayName}：${entry.tracked.itemName}" +
                            (entry.profile?.let { "（${it.merchant.name}）" } ?: ""),
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
        }
    }

    Row(
        modifier = Modifier.testTag("purchase_config_guide"),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            result.fallbackNotice ?: "当前为本地离线建议",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f),
        )
        OutlinedButton(onClick = onOpenByokSettings) { Text("去配置") }
    }
}

@Composable
private fun SectionTitle(title: String) {
    Text(
        title,
        style = MaterialTheme.typography.titleSmall,
        fontWeight = FontWeight.SemiBold,
        modifier = Modifier.padding(top = 4.dp),
    )
}

@Composable
private fun VerdictPill(text: String) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
    ) {
        Text(
            text,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onPrimaryContainer,
        )
    }
}

@Composable
private fun StateChip(text: String, testTag: String) {
    Card(
        modifier = Modifier.testTag(testTag),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
    ) {
        Text(
            text = text,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

private fun ActivityCardState.label(): String = when (this) {
    ActivityCardState.UPCOMING_PREVIEW -> "待开团预告"
    ActivityCardState.BOOKABLE -> "正在接单"
    ActivityCardState.JOINED -> "已跟团"
}

@Composable
private fun InspirationTag() {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer),
    ) {
        Text(
            "库外灵感",
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onTertiaryContainer,
        )
    }
}

private val generatedAtFormatter: DateTimeFormatter =
    DateTimeFormatter.ofPattern("M月d日 HH:mm")

private fun formatGeneratedAt(epochMillis: Long): String =
    Instant.ofEpochMilli(epochMillis).atZone(ZoneId.systemDefault()).format(generatedAtFormatter)

/** 结果元信息：本次一次性需求快照与生成时间，便于用户核对建议口径。 */
@Composable
private fun AdviceMetadata(result: PurchaseAdviceResult) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        result.demandSnapshot?.takeIf { it.isNotBlank() }?.let { demand ->
            Text(
                text = "本次需求：$demand",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.testTag("purchase_advice_demand"),
            )
        }
        Text(
            text = "生成时间：${formatGeneratedAt(result.generatedAtEpochMillis)}",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.testTag("purchase_advice_generated_at"),
        )
    }
}
