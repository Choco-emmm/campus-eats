package com.campuseats.ui.eat

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.campuseats.R
import com.campuseats.core.Money
import com.campuseats.recommend.Recommendation
import com.campuseats.recommend.RecommendationFilters
import com.campuseats.storage.CustomGroup
import com.campuseats.storage.MerchantProfile
import com.campuseats.storage.MerchantStance
import com.campuseats.ui.components.StancePill
import com.campuseats.ui.components.StatusPill
import com.campuseats.ui.components.SupplyModePill
import com.campuseats.ui.theme.DarkDeckBackLeft
import com.campuseats.ui.theme.DarkDeckBackRight
import com.campuseats.ui.theme.DarkDeckPaper
import com.campuseats.ui.theme.TABULAR_NUMERALS
import com.campuseats.ui.theme.WarmDeckBackLeft
import com.campuseats.ui.theme.WarmDeckBackRight
import com.campuseats.ui.theme.WarmDeckPaper
import com.campuseats.ui.theme.tabularNumerals

private const val FLIP_TRANSITION_MILLIS = 180

/**
 * 「今天吃什么」大翻牌抽签卡片：
 * 展示商家名、自定义分组、历史参考价与透明推荐理由，支持按分组/商家印象筛选候选池。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun EatDecisionSection(
    recommendations: List<Recommendation>,
    groups: List<CustomGroup>,
    filters: RecommendationFilters,
    merchants: List<MerchantProfile>,
    onFiltersChange: (RecommendationFilters) -> Unit,
    onLaunch: (MerchantProfile) -> Unit,
    onOpenMerchant: (String) -> Unit,
    onAddMerchant: () -> Unit,
    onOpenMerchantList: () -> Unit,
) {
    var cursor by remember(recommendations.identityKey()) { mutableIntStateOf(0) }

    if (merchants.isEmpty()) {
        EatEmptyCard(
            title = "还没有常吃或团餐商家",
            description = "先把常点的美团 / 淘宝闪购外卖店或校园团餐团长录入商家库，配置首选渠道入口后即可一键直达点单。",
            actionText = "添加第一家商家",
            onAction = onAddMerchant,
            modifier = Modifier.testTag("eat_empty_guide"),
        )
        return
    }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (recommendations.isEmpty()) {
            EatEmptyCard(
                title = "当前餐次暂无可推荐的商家",
                description = if (filters.stance == null && filters.groupId == null) {
                    "候选商家都在 3 天避腻期内，或都被标记为「避雷」。可以放宽筛选，或去商家管理里补充新店。"
                } else {
                    "当前筛选条件下没有符合条件的商家，换个分组或商家印象看看。"
                },
                actionText = "去商家管理",
                onAction = onOpenMerchantList,
                modifier = Modifier.testTag("eat_no_recommendation_guide"),
            )
            return@Column
        }

        val index = cursor.coerceIn(0, recommendations.lastIndex)
        val current = recommendations[index]
        val haptics = LocalHapticFeedback.current

        MerchantDeck(recommendations.size) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "翻牌选店",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        text = "${index + 1} / ${recommendations.size}",
                        style = MaterialTheme.typography.labelMedium.tabularNumerals(),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                AnimatedContent(
                    targetState = current,
                    transitionSpec = { flipTransition() },
                    label = "eat_recommendation_flip",
                ) { shown ->
                    RecommendationBody(recommendation = shown)
                }

                BoxWithConstraints(Modifier.fillMaxWidth()) {
                    val stacked = maxWidth < 236.dp || LocalDensity.current.fontScale > 1.25f
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                        maxItemsInEachRow = if (stacked) 1 else 2,
                    ) {
                        OutlinedButton(
                            onClick = {
                                haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                                cursor = (index + 1) % recommendations.size
                            },
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 10.dp),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("eat_next_button"),
                        ) {
                            Icon(Icons.Default.Shuffle, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("换下一家")
                        }
                        Button(
                            onClick = { onLaunch(current.profile) },
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 10.dp),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("eat_choose_button"),
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.OpenInNew,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(Modifier.width(6.dp))
                            Text("就吃它")
                        }
                    }
                }

                TextButton(
                    onClick = { onOpenMerchant(current.profile.merchant.id) },
                    modifier = Modifier.testTag("eat_open_merchant_button"),
                ) {
                    Text("看详情 / 记一餐")
                }
            }
        }

        EatFilterRow(
            groups = groups,
            filters = filters,
            onFiltersChange = onFiltersChange,
        )
    }
}

/**
 * 翻牌过渡：约 180ms 的轻滑淡入。
 * 使用标准 Compose 动画管线，系统「移除动画」把时长缩放为 0 时自动退化为瞬时切换。
 */
private fun flipTransition(): ContentTransform {
    val slideSpec = tween<IntOffset>(durationMillis = FLIP_TRANSITION_MILLIS, easing = FastOutSlowInEasing)
    val fadeSpec = tween<Float>(durationMillis = FLIP_TRANSITION_MILLIS, easing = FastOutSlowInEasing)
    return (slideInHorizontally(slideSpec) { width -> width / 8 } + fadeIn(fadeSpec))
        .togetherWith(fadeOut(fadeSpec) + slideOutHorizontally(slideSpec) { width -> -width / 8 })
}

@Composable
private fun MerchantDeck(candidateCount: Int, content: @Composable () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val dark = colors.surface.luminance() < 0.5f
    val paper = lerp(colors.surface, if (dark) DarkDeckPaper else WarmDeckPaper, if (dark) 0.07f else 0.10f)
    val shape = RoundedCornerShape(24.dp)
    val layers = deckBackLayerCount(candidateCount)
    Box(Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = if (layers > 0) 12.dp else 0.dp)) {
        repeat(layers) { layer ->
            val left = layer == 0
            val tint = when {
                dark && left -> DarkDeckBackLeft
                dark -> DarkDeckBackRight
                left -> WarmDeckBackLeft
                else -> WarmDeckBackRight
            }
            Box(
                Modifier.matchParentSize()
                    .offset(x = if (left) (-4).dp else 4.dp, y = (-5).dp)
                    .rotate(if (left) -1.8f else 1.8f)
                    .background(lerp(colors.surface, tint, if (dark) 0.45f else 0.72f), shape)
                    .testTag("eat_back_layer_$layer"),
            )
        }
        Card(
            shape = shape,
            colors = CardDefaults.cardColors(containerColor = paper, contentColor = colors.onSurface),
            elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
            border = BorderStroke(1.dp, colors.outlineVariant),
            modifier = Modifier.fillMaxWidth().testTag("eat_recommendation_card"),
        ) { content() }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RecommendationBody(recommendation: Recommendation) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val merchant = recommendation.profile.merchant
            Text(
                text = merchant.name,
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.weight(1f).testTag("eat_recommendation_name"),
            )
            Image(
                painter = painterResource(if (merchant.id.hashCode() % 2 == 0) R.drawable.deck_bowl else R.drawable.deck_roll),
                contentDescription = null,
                modifier = Modifier.size(if (LocalDensity.current.fontScale > 1.25f) 48.dp else 72.dp),
            )
        }

        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            SupplyModePill(recommendation.profile.merchant.supplyMode)
            StancePill(recommendation.profile.merchant.stance)
            recommendation.profile.groups.forEach { group ->
                StatusPill(
                    text = "#${group.name}",
                    containerColor = MaterialTheme.colorScheme.surfaceContainer,
                    contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (recommendation.referencePriceCents != null) {
                StatusPill(
                    text = "参考 ${Money.formatYuan(recommendation.referencePriceCents)}",
                    containerColor = MaterialTheme.colorScheme.secondaryContainer,
                    contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                    fontFeatureSettings = TABULAR_NUMERALS,
                )
            }
        }

        Text(
            text = "为什么推荐它",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Column(
            modifier = Modifier.testTag("eat_reason_list"),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            recommendation.reasonTexts.forEach { reason ->
                Text(
                    text = "· $reason",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }
        }
    }
}

private fun List<Recommendation>.identityKey(): String =
    joinToString("|") { "${it.profile.merchant.id}:${it.score}" }

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun EatFilterRow(
    groups: List<CustomGroup>,
    filters: RecommendationFilters,
    onFiltersChange: (RecommendationFilters) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (groups.isNotEmpty()) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(
                    selected = filters.groupId == null,
                    onClick = { onFiltersChange(filters.copy(groupId = null)) },
                    label = { Text("全部分组") },
                    modifier = Modifier.testTag("eat_filter_group_ALL"),
                )
                groups.forEach { group ->
                    FilterChip(
                        selected = filters.groupId == group.id,
                        onClick = {
                            onFiltersChange(
                                filters.copy(groupId = if (filters.groupId == group.id) null else group.id)
                            )
                        },
                        label = { Text("#${group.name}") },
                        modifier = Modifier.testTag("eat_filter_group_${group.id}"),
                    )
                }
            }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(
                selected = filters.stance == null,
                onClick = { onFiltersChange(filters.copy(stance = null)) },
                label = { Text("全部印象") },
                modifier = Modifier.testTag("eat_filter_stance_ALL"),
            )
            MerchantStance.entries.forEach { stance ->
                FilterChip(
                    selected = filters.stance == stance,
                    onClick = {
                        onFiltersChange(
                            filters.copy(stance = if (filters.stance == stance) null else stance)
                        )
                    },
                    label = { Text(stance.displayName) },
                    modifier = Modifier.testTag("eat_filter_stance_${stance.name}"),
                )
            }
        }
    }
}

@Composable
private fun EatEmptyCard(
    title: String,
    description: String,
    actionText: String,
    onAction: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Card(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 3.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
        modifier = modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                text = description,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(4.dp))
            Button(onClick = onAction) {
                Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(actionText)
            }
        }
    }
}
