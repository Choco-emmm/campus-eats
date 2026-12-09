package com.campuseats.ui.eat

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.campuseats.recommend.BudgetVerdict
import com.campuseats.recommend.DailyRecommendationResult
import com.campuseats.recommend.RecommendedMerchant
import com.campuseats.recommend.RecommendationSource
import com.campuseats.storage.MealSlot
import com.campuseats.storage.MerchantProfile
import com.campuseats.storage.TemporaryStatus
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * 首页 AI 每日推荐状态协调器：持有推荐结果、单次当下需求输入与加载态，
 * 对外暴露常规 / 换一批 / 单次需求触发与缓存标脏入口。
 */
class DailyRecommendationCoordinator(
    private val runner: suspend (MealSlot?, String?, Boolean) -> DailyRecommendationResult,
    private val onDirty: () -> Unit,
    private val scope: CoroutineScope,
    private val slot: MealSlot?,
) {
    var result by mutableStateOf<DailyRecommendationResult?>(null)
    var oneShotInput by mutableStateOf("")
    var loading by mutableStateOf(false)

    fun load(forceRefresh: Boolean = false) {
        if (loading) return
        scope.launch {
            loading = true
            result = runner(slot, oneShotInput.ifBlank { null }, forceRefresh)
            loading = false
        }
    }

    /** 换一批：把最近批次放入滑动排除队列后重召回。 */
    fun refresh() = load(forceRefresh = true)

    /** 提交单次当下需求：走临时结果，不覆盖常规缓存。 */
    fun submitOneShot() = load(forceRefresh = true)

    fun markDirty() = onDirty()
}

@Composable
fun rememberDailyRecommendationCoordinator(
    runner: suspend (MealSlot?, String?, Boolean) -> DailyRecommendationResult,
    onDirty: () -> Unit,
    slot: MealSlot?,
    scope: CoroutineScope = rememberCoroutineScope(),
): DailyRecommendationCoordinator = remember(runner, onDirty, slot) {
    DailyRecommendationCoordinator(runner = runner, onDirty = onDirty, scope = scope, slot = slot)
}

/**
 * AI 每日推荐区：单次当下需求输入、生效中临时状态只读胶囊、
 * 推荐卡槽位徽标 + 一到两句理由，以及降级时的一行克制提示。
 */
@Composable
fun DailyRecommendationSection(
    coordinator: DailyRecommendationCoordinator,
    activeStatuses: List<TemporaryStatus>,
    onOpenProfile: () -> Unit,
    onMerchantClick: (MerchantProfile) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                "AI 帮我选",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            TextButton(
                onClick = onOpenProfile,
                modifier = Modifier.testTag("eat_profile_shortcut"),
            ) { Text("饮食偏好") }
        }

        if (activeStatuses.isNotEmpty()) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                activeStatuses.forEach { status ->
                    FilterChip(
                        selected = false,
                        onClick = onOpenProfile,
                        label = { Text(status.label) },
                        modifier = Modifier.testTag("eat_status_chip_${status.id}"),
                    )
                }
            }
        }

        OutlinedTextField(
            value = coordinator.oneShotInput,
            onValueChange = { coordinator.oneShotInput = it },
            placeholder = { Text("这一顿想吃点什么") },
            singleLine = true,
            trailingIcon = {
                IconButton(
                    onClick = { coordinator.submitOneShot() },
                    enabled = !coordinator.loading,
                    modifier = Modifier.testTag("eat_oneshot_submit"),
                ) {
                    Icon(Icons.Default.Refresh, contentDescription = "按当下需求重推荐")
                }
            },
            modifier = Modifier
                .fillMaxWidth()
                .testTag("eat_oneshot_input"),
        )

        coordinator.result?.fallbackNotice?.let { notice ->
            Text(
                text = notice,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.testTag("eat_fallback_notice"),
            )
        }

        coordinator.result?.items?.forEach { item ->
            RecommendationCard(
                item = item,
                onClick = { onMerchantClick(item.profile) },
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.End,
        ) {
            val offline = coordinator.result?.source == RecommendationSource.LOCAL_FALLBACK
            val refreshLabel = when {
                coordinator.loading -> "推荐中…"
                offline -> "换一批（本地）"
                else -> "让 AI 重新推荐"
            }
            TextButton(
                onClick = { coordinator.refresh() },
                enabled = !coordinator.loading,
                modifier = Modifier.testTag("eat_refresh_button"),
            ) {
                if (coordinator.loading) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp,
                    )
                } else {
                    Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                }
                Spacer(Modifier.width(6.dp))
                Text(refreshLabel)
            }
        }
    }
}

@Composable
private fun RecommendationCard(
    item: RecommendedMerchant,
    onClick: () -> Unit,
) {
    Card(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("eat_ai_card"),
        onClick = onClick,
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = item.profile.merchant.name,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = item.profile.merchant.stance.displayName,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier
                            .testTag("eat_stance_badge")
                            .padding(horizontal = 8.dp, vertical = 2.dp),
                    )
                    Text(
                        text = item.badge,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                        modifier = Modifier
                            .testTag("eat_slot_badge")
                            .padding(horizontal = 8.dp, vertical = 2.dp),
                    )
                    if (item.budgetVerdict == BudgetVerdict.SLIGHTLY_OVER) {
                        Text(
                            text = "略超预算",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier
                                .testTag("eat_budget_over")
                                .padding(horizontal = 8.dp, vertical = 2.dp),
                        )
                    }
                }
            }
            Text(
                text = item.reason,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.testTag("eat_ai_reason"),
            )
        }
    }
}
