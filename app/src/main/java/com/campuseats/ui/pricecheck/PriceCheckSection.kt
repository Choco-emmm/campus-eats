package com.campuseats.ui.pricecheck

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ConfirmationNumber
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.campuseats.storage.PriceCheckPlan
import com.campuseats.ui.theme.tabularNumerals
import java.time.Instant
import java.time.ZoneId

/**
 * 「今天吃什么」底部收口：今日查价计划入口。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PriceCheckSection(
    plans: List<PriceCheckPlan>,
    zoneId: ZoneId,
    nowEpochMillis: Long,
    onOpenPlan: (PriceCheckPlan) -> Unit,
    onCreatePlan: () -> Unit,
    onManagePlans: () -> Unit,
    onLaunchPlan: (PriceCheckPlan) -> Unit,
    onOpenCoupon: (PriceCheckPlan) -> Unit,
) {
    val todayPlans = plans.filter { plan ->
        val next = plan.nextTriggerAt(nowEpochMillis, zoneId)
        Instant.ofEpochMilli(next).atZone(zoneId).toLocalDate() ==
            Instant.ofEpochMilli(nowEpochMillis).atZone(zoneId).toLocalDate()
    }

    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("price_check_section"),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column {
                    Text("今日查价计划", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                    Text(
                        text = if (todayPlans.isEmpty()) "还没有今天的查价计划" else "${todayPlans.size} 场待查价",
                        style = MaterialTheme.typography.labelSmall.tabularNumerals(),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                TextButton(onClick = onManagePlans, modifier = Modifier.testTag("price_check_manage_button")) {
                    Text("管理")
                }
            }

            if (plans.isEmpty()) {
                Text(
                    text = "设一个周期查价计划，到点提醒你去比价；当餐已经打卡就自动静默。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                todayPlans.forEach { plan ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("price_check_plan_${plan.id}"),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                Icons.Default.Schedule,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                            )
                            Column {
                                Text(plan.name, style = MaterialTheme.typography.bodyMedium)
                                Text(
                                    text = "${plan.triggerText} · ${plan.repeatLabel} · ${plan.scopeLabel}",
                                    style = MaterialTheme.typography.labelSmall.tabularNumerals(),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            if (plan.couponUrl != null) {
                                OutlinedButton(
                                    onClick = { onOpenCoupon(plan) },
                                    modifier = Modifier.testTag("price_check_coupon_${plan.id}"),
                                ) {
                                    Icon(Icons.Default.ConfirmationNumber, contentDescription = null, modifier = Modifier.size(14.dp))
                                    Text(" 神券")
                                }
                            }
                            FilledTonalButton(
                                onClick = { onLaunchPlan(plan) },
                                modifier = Modifier.testTag("price_check_launch_${plan.id}"),
                            ) {
                                Text("去比价")
                            }
                        }
                    }
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilledTonalButton(
                    onClick = onCreatePlan,
                    modifier = Modifier.testTag("price_check_create_button"),
                ) {
                    Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                    Text(" 新建查价计划")
                }
                if (plans.isNotEmpty()) {
                    TextButton(onClick = { plans.firstOrNull()?.let(onOpenPlan) }) {
                        Text("调整第一个计划")
                    }
                }
            }
        }
    }
}
