package com.campuseats.ui.meal

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.campuseats.core.Money
import com.campuseats.storage.MealInsights
import com.campuseats.storage.MealRecord
import com.campuseats.storage.MealSlot
import com.campuseats.storage.MerchantProfile
import com.campuseats.storage.StanceSuggestion
import com.campuseats.storage.orderedTimedThenUntimed
import com.campuseats.ui.components.MealPhotoPreviewDialog
import com.campuseats.ui.components.MealPhotoThumbnail
import com.campuseats.ui.components.StatusPill
import com.campuseats.ui.theme.TABULAR_NUMERALS
import com.campuseats.ui.theme.tabularNumerals
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private val RECORD_TIME_FORMATTER: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-M-d HH:mm")

/**
 * 商家详情页的用餐记录区块：好评/踩雷品名汇总 + 历史参考价 + 记录列表 +
 * 保存后非侵入式「商家印象」流转建议（只在用户点击确认时修改印象）。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MerchantRecordsSection(
    profile: MerchantProfile,
    records: List<MealRecord>,
    insights: MealInsights,
    suggestion: StanceSuggestion?,
    zoneId: ZoneId,
    onAddRecord: () -> Unit,
    onEditRecord: (MealRecord) -> Unit,
    onAcceptSuggestion: (StanceSuggestion) -> Unit,
) {
    var dismissedSuggestionId by rememberSaveable(profile.merchant.id) { mutableStateOf<String?>(null) }
    val visibleSuggestion = suggestion?.takeIf { it.sourceRecordId != dismissedSuggestionId }
    val orderedRecords = records.orderedTimedThenUntimed()
    var previewPaths by remember { mutableStateOf<List<String>?>(null) }

    Box(Modifier.fillMaxSize()) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "用餐记录（${records.size}）",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
            )
            FilledTonalButton(
                onClick = onAddRecord,
                modifier = Modifier.testTag("add_meal_record_button"),
            ) {
                Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text("记一餐")
            }
        }

        if (visibleSuggestion != null) {
            Card(
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("stance_suggestion_card"),
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = "一个小建议",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                    )
                    Text(
                        text = visibleSuggestion.reason,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = { onAcceptSuggestion(visibleSuggestion) },
                            modifier = Modifier.testTag("accept_stance_suggestion_button"),
                        ) {
                            Text("流转为「${visibleSuggestion.suggestedStance.displayName}」")
                        }
                        TextButton(
                            onClick = { dismissedSuggestionId = visibleSuggestion.sourceRecordId },
                            modifier = Modifier.testTag("dismiss_stance_suggestion_button"),
                        ) {
                            Text("暂不")
                        }
                    }
                }
            }
        }

        Card(
            shape = RoundedCornerShape(16.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = "历史参考价：${insights.referencePriceText}",
                    style = MaterialTheme.typography.bodyMedium.tabularNumerals(),
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.testTag("meal_reference_price"),
                )

                Text("好评品名", style = MaterialTheme.typography.labelMedium)
                if (insights.likedItems.isEmpty()) {
                    Text(
                        text = "还没有标记好评的品名",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.testTag("liked_items_row"),
                    ) {
                        insights.likedItems.forEach { item ->
                            StatusPill(
                                text = item,
                                containerColor = MaterialTheme.colorScheme.secondaryContainer,
                                contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                            )
                        }
                    }
                }

                Text("踩雷品名", style = MaterialTheme.typography.labelMedium)
                if (insights.dislikedItems.isEmpty()) {
                    Text(
                        text = "还没有踩雷的品名",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.testTag("disliked_items_row"),
                    ) {
                        insights.dislikedItems.forEach { item ->
                            StatusPill(
                                text = item,
                                containerColor = MaterialTheme.colorScheme.errorContainer,
                                contentColor = MaterialTheme.colorScheme.onErrorContainer,
                            )
                        }
                    }
                }
            }
        }

        if (records.isEmpty()) {
            Card(
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = "还没有用餐记录。下单后 3 秒记一笔，之后推荐会参考你的实付价与体感。",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(14.dp),
                )
            }
        } else {
            orderedRecords.forEachIndexed { index, record ->
                Card(
                    onClick = { onEditRecord(record) },
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("meal_record_$index"),
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(
                                    text = record.eatenAtEpochMillis?.let {
                                        Instant.ofEpochMilli(it).atZone(zoneId).format(RECORD_TIME_FORMATTER)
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
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                SentimentPill(record.sentiment)
                                if (record.paidPriceCents != null) {
                                    StatusPill(
                                        text = Money.formatYuan(record.paidPriceCents),
                                        containerColor = MaterialTheme.colorScheme.surfaceContainer,
                                        contentColor = MaterialTheme.colorScheme.onSurface,
                                        fontFeatureSettings = TABULAR_NUMERALS,
                                    )
                                }
                            }
                        }
                        if (record.itemNames.isNotEmpty()) {
                            Text(
                                text = record.itemNames.joinToString("、"),
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium,
                            )
                        }
                        if (!record.couponNote.isNullOrBlank()) {
                            Text(
                                text = "用券：${record.couponNote}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        if (!record.reviewNote.isNullOrBlank()) {
                            Text(
                                text = record.reviewNote,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        if (record.photoPaths.isNotEmpty()) {
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                record.photoPaths.forEachIndexed { photoIndex, path ->
                                    MealPhotoThumbnail(
                                        path = path,
                                        index = photoIndex,
                                        tagPrefix = "merchant_record_photo_$index",
                                        onClick = { previewPaths = record.photoPaths },
                                    )
                                }
                            }
                        }
                    }
                }
                if (index != records.lastIndex) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.surfaceVariant)
                }
            }
        }
    }

    previewPaths?.let { paths ->
        MealPhotoPreviewDialog(paths = paths, onDismiss = { previewPaths = null })
    }
    }
}
