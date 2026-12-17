package com.campuseats.ui.eat

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.campuseats.storage.CampusPickupWindow
import com.campuseats.storage.RecommendationPoolPolicy

/**
 * 「推荐候选池规则」快捷配置面板（ADR-0017 §5）：四个供给来源开关 + 三档校园团餐取餐窗口，
 * 「今日 + 明天」档下再细分明天三餐勾选。改动经 [onUpdate] 落 DataStore 后立即刷新推荐候选。
 *
 * 避雷商家与当日未出摊的临时出摊是硬性排除底线，不在本面板内提供开关。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RecommendationPoolRulesSheet(
    policy: RecommendationPoolPolicy,
    onUpdate: (RecommendationPoolPolicy) -> Unit,
    onDismiss: () -> Unit,
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        modifier = Modifier.testTag("pool_rules_sheet"),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Text(
                text = "推荐候选池规则",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
            )

            Text(
                text = "纳入推荐的供给来源",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            PoolSwitchRow(
                title = "常驻外卖",
                description = "美团 / 闪购等随时可点的外卖商家。",
                checked = policy.includeDelivery,
                testTag = "pool_rule_delivery",
                onCheckedChange = { onUpdate(policy.copy(includeDelivery = it)) },
            )
            PoolSwitchRow(
                title = "有可订中活动的校园团餐",
                description = "此刻正在接单、且取餐时间命中下方窗口的团餐。",
                checked = policy.includeActiveCampusGroupMeal,
                testTag = "pool_rule_active_campus",
                onCheckedChange = { onUpdate(policy.copy(includeActiveCampusGroupMeal = it)) },
            )
            PoolSwitchRow(
                title = "无活动但常驻的校园团餐",
                description = "当前未开团 / 已截团的常驻团餐商家，默认不进推荐。",
                checked = policy.includePermanentCampusGroupMealWithoutActivity,
                testTag = "pool_rule_permanent_campus",
                onCheckedChange = {
                    onUpdate(policy.copy(includePermanentCampusGroupMealWithoutActivity = it))
                },
            )
            PoolSwitchRow(
                title = "家里囤货现货",
                description = "把当前有现货的囤货条目作为可选候选，默认关闭。",
                checked = policy.includePantryStock,
                testTag = "pool_rule_pantry",
                onCheckedChange = { onUpdate(policy.copy(includePantryStock = it)) },
            )

            Text(
                text = "校园团餐取餐窗口",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            WindowOption(
                title = "仅今日取餐",
                selected = policy.campusPickupWindow == CampusPickupWindow.TODAY_ONLY,
                testTag = "pool_window_today",
                onSelect = {
                    onUpdate(policy.copy(campusPickupWindow = CampusPickupWindow.TODAY_ONLY))
                },
            )
            WindowOption(
                title = "今日 + 明天",
                selected = policy.campusPickupWindow == CampusPickupWindow.TODAY_AND_TOMORROW,
                testTag = "pool_window_tomorrow",
                onSelect = {
                    onUpdate(
                        policy.copy(campusPickupWindow = CampusPickupWindow.TODAY_AND_TOMORROW),
                    )
                },
            )
            if (policy.campusPickupWindow == CampusPickupWindow.TODAY_AND_TOMORROW) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    PoolSwitchRow(
                        title = "明天早餐",
                        checked = policy.tomorrowBreakfast,
                        testTag = "pool_tomorrow_breakfast",
                        compact = true,
                        onCheckedChange = { onUpdate(policy.copy(tomorrowBreakfast = it)) },
                    )
                    PoolSwitchRow(
                        title = "明天午餐",
                        checked = policy.tomorrowLunch,
                        testTag = "pool_tomorrow_lunch",
                        compact = true,
                        onCheckedChange = { onUpdate(policy.copy(tomorrowLunch = it)) },
                    )
                    PoolSwitchRow(
                        title = "明天晚餐",
                        checked = policy.tomorrowDinner,
                        testTag = "pool_tomorrow_dinner",
                        compact = true,
                        onCheckedChange = { onUpdate(policy.copy(tomorrowDinner = it)) },
                    )
                }
            }
            WindowOption(
                title = "不限取餐日",
                selected = policy.campusPickupWindow == CampusPickupWindow.ANY_BOOKABLE,
                testTag = "pool_window_any",
                onSelect = {
                    onUpdate(policy.copy(campusPickupWindow = CampusPickupWindow.ANY_BOOKABLE))
                },
            )

            Text(
                text = "「避雷」商家与当日未标记出摊的临时出摊商家始终排除，不受以上规则影响。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun PoolSwitchRow(
    title: String,
    checked: Boolean,
    testTag: String,
    onCheckedChange: (Boolean) -> Unit,
    description: String? = null,
    compact: Boolean = false,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("$testTag.row"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(text = title, style = MaterialTheme.typography.bodyLarge)
            if (description != null && !compact) {
                Text(
                    text = description,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange, modifier = Modifier.testTag(testTag))
    }
}

@Composable
private fun WindowOption(
    title: String,
    selected: Boolean,
    testTag: String,
    onSelect: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("$testTag.row"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        RadioButton(selected = selected, onClick = onSelect, modifier = Modifier.testTag(testTag))
        Text(
            text = title,
            style = MaterialTheme.typography.bodyLarge,
            modifier = Modifier.weight(1f),
        )
    }
}
