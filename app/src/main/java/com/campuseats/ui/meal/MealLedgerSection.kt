package com.campuseats.ui.meal

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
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
import com.campuseats.core.Money
import com.campuseats.storage.MealRecord
import com.campuseats.storage.MealSentiment
import com.campuseats.storage.MealSlot
import com.campuseats.storage.orderedTimedThenUntimed
import com.campuseats.ui.components.MealPhotoPreviewDialog
import com.campuseats.ui.components.MealPhotoThumbnail
import com.campuseats.ui.components.StatusPill
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private val DAY_LABEL = DateTimeFormatter.ofPattern("M月d日")
private val TIME_LABEL = DateTimeFormatter.ofPattern("HH:mm")

/**
 * 用餐记录分段（ADR-0008「用餐记录」Tab）：
 * 按日分段列出每餐，段头给出当天餐数与花费合计，行内可点开补录。
 */
@Composable
fun MealLedgerSection(
    records: List<MealRecord>,
    merchantNames: Map<String, String>,
    zoneId: ZoneId,
    onEditRecord: (MealRecord) -> Unit,
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(16.dp),
    emptyHint: String = "还没有用餐记录，点「记一餐」把今天吃过的店记下来。",
) {
    var previewPaths by remember { mutableStateOf<List<String>?>(null) }
    if (records.isEmpty()) {
        Column(
            modifier = modifier
                .fillMaxWidth()
                .padding(32.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                text = emptyHint,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        return
    }

    val ordered = records.orderedTimedThenUntimed()
    // 未归属餐单独归到「未归属」分组，不按商家日段聚合（#208）。
    val unassigned = ordered.filter { !it.isAssigned }
    val assigned = ordered.filter { it.isAssigned }
    val timed = assigned.filter { it.eatenAtEpochMillis != null }
    val timedGroups = timed
        .groupBy { Instant.ofEpochMilli(it.eatenAtEpochMillis!!).atZone(zoneId).toLocalDate() }
        .toSortedMap(compareByDescending { it })
    val untimed = assigned.filter { it.eatenAtEpochMillis == null }

    fun displayName(record: MealRecord): String = when {
        record.isAssigned -> merchantNames[record.merchantId] ?: "商家已删除"
        else -> record.merchantNameSnapshot?.takeIf { it.isNotBlank() } ?: "未归属"
    }

    Box(modifier = modifier.fillMaxSize()) {
    LazyColumn(
        modifier = Modifier.fillMaxWidth(),
        contentPadding = contentPadding,
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        timedGroups.forEach { (date, dayRecords) ->
            item(key = "day-$date") {
                val priced = dayRecords.mapNotNull { it.paidPriceCents }
                val totalText = if (priced.isEmpty()) "—" else Money.formatYuan(priced.sum())
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("ledger_day_$date"),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = date.format(DAY_LABEL),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = "${dayRecords.size} 餐 · $totalText",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            items(dayRecords, key = { it.id }) { record ->
                MealLedgerRow(
                    record = record,
                    merchantName = displayName(record),
                    zoneId = zoneId,
                    onClick = { onEditRecord(record) },
                    onPreviewPhotos = { previewPaths = it },
                )
            }
        }
        if (unassigned.isNotEmpty()) {
            item(key = "unassigned") {
                val priced = unassigned.mapNotNull { it.paidPriceCents }
                val totalText = if (priced.isEmpty()) "—" else Money.formatYuan(priced.sum())
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("ledger_day_unassigned"),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "未归属",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = "${unassigned.size} 餐 · $totalText",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            items(unassigned, key = { it.id }) { record ->
                MealLedgerRow(
                    record = record,
                    merchantName = displayName(record),
                    zoneId = zoneId,
                    onClick = { onEditRecord(record) },
                    onPreviewPhotos = { previewPaths = it },
                )
            }
        }
        if (untimed.isNotEmpty()) {
            item(key = "day-unscheduled") {
                val priced = untimed.mapNotNull { it.paidPriceCents }
                val totalText = if (priced.isEmpty()) "—" else Money.formatYuan(priced.sum())
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("ledger_day_unscheduled"),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "未记时间",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = "${untimed.size} 餐 · $totalText",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            items(untimed, key = { it.id }) { record ->
                MealLedgerRow(
                    record = record,
                    merchantName = displayName(record),
                    zoneId = zoneId,
                    onClick = { onEditRecord(record) },
                    onPreviewPhotos = { previewPaths = it },
                )
            }
        }
    }

    previewPaths?.let { paths ->
        MealPhotoPreviewDialog(paths = paths, onDismiss = { previewPaths = null })
    }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MealLedgerRow(
    record: MealRecord,
    merchantName: String,
    zoneId: ZoneId,
    onClick: () -> Unit,
    onPreviewPhotos: (List<String>) -> Unit,
) {
    Card(
        onClick = onClick,
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("ledger_record_${record.id}"),
    ) {
        Row(
            modifier = Modifier.padding(14.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = record.eatenAtEpochMillis?.let {
                        Instant.ofEpochMilli(it).atZone(zoneId).format(TIME_LABEL)
                    } ?: "未记时间",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                record.mealSlot?.let { slot ->
                    Text(
                        text = slot.displayName,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = merchantName,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.SemiBold,
                )
                val itemsText = record.itemNames.joinToString("、").take(40)
                if (itemsText.isNotEmpty()) {
                    Text(
                        text = itemsText,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (record.photoPaths.isNotEmpty()) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        record.photoPaths.forEachIndexed { index, path ->
                            MealPhotoThumbnail(
                                path = path,
                                index = index,
                                tagPrefix = "ledger_photo_${record.id}",
                                onClick = { onPreviewPhotos(record.photoPaths) },
                            )
                        }
                    }
                }
            }
            Column(horizontalAlignment = Alignment.End) {
                Text(
                    text = record.paidPriceText,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                )
                record.sentiment?.let { sentiment ->
                    StatusPill(
                        text = sentiment.displayName,
                        containerColor = when (sentiment) {
                            MealSentiment.GOOD -> MaterialTheme.colorScheme.secondaryContainer
                            MealSentiment.NEUTRAL -> MaterialTheme.colorScheme.surfaceVariant
                            MealSentiment.BAD -> MaterialTheme.colorScheme.errorContainer
                        },
                        contentColor = when (sentiment) {
                            MealSentiment.GOOD -> MaterialTheme.colorScheme.onSecondaryContainer
                            MealSentiment.NEUTRAL -> MaterialTheme.colorScheme.onSurfaceVariant
                            MealSentiment.BAD -> MaterialTheme.colorScheme.onErrorContainer
                        },
                    )
                }
            }
        }
    }
}
