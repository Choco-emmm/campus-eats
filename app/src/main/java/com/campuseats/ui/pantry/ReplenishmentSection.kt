package com.campuseats.ui.pantry

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.campuseats.storage.ReplenishmentEntry
import com.campuseats.storage.ReplenishmentReason
import com.campuseats.ui.components.StatusPill
import com.campuseats.ui.theme.LocalSemanticColors

/**
 * 囤货视图内的确定性「待补货 / 想买」清单：聚合无现货的常回购与全部想买单品，
 * 点击「去购买」直达对应商家的渠道入口。
 */
@Composable
fun ReplenishmentSection(
    entries: List<ReplenishmentEntry>,
    onLaunch: (ReplenishmentEntry) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (entries.isEmpty()) return

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(
            text = "待补货 / 想买（${entries.size}）",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.testTag("replenishment_header"),
        )

        entries.forEach { entry ->
            val tracked = entry.tracked
            val merchantName = entry.profile?.merchant?.name
            Card(
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("replenishment_card_${tracked.id}"),
            ) {
                Row(
                    modifier = Modifier.padding(14.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(
                                text = tracked.itemName,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                            )
                            ReasonPill(reason = entry.reason)
                        }
                        Text(
                            text = buildString {
                                merchantName?.let { append(it) }
                                tracked.targetPriceNote?.takeIf { it.isNotBlank() }?.let {
                                    if (isNotEmpty()) append(" · ")
                                    append("目标好价：$it")
                                }
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    FilledTonalButton(
                        onClick = { onLaunch(entry) },
                        modifier = Modifier.testTag("replenishment_launch_${tracked.id}"),
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.OpenInNew,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(Modifier.width(4.dp))
                        Text("去购买")
                    }
                }
            }
        }
    }
}

@Composable
private fun ReasonPill(reason: ReplenishmentReason) {
    val colors = MaterialTheme.colorScheme
    val semantic = LocalSemanticColors.current
    val (bg, fg) = when (reason) {
        ReplenishmentReason.STAPLE_OUT_OF_STOCK ->
            colors.secondaryContainer to colors.onSecondaryContainer
        ReplenishmentReason.WANT_TO_TRY ->
            colors.primaryContainer to colors.onPrimaryContainer
    }
    StatusPill(text = reason.displayName, containerColor = bg, contentColor = fg)
}
