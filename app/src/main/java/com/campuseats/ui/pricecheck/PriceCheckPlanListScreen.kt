package com.campuseats.ui.pricecheck

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.campuseats.storage.PriceCheckPlan

/**
 * 查价计划列表内容：空态、计划卡片、启停开关与编辑入口。
 * 不包裹 Scaffold / 顶栏，供「定时与提醒」设置页与独立列表页复用。
 */
@Composable
fun PriceCheckPlanListContent(
    plans: List<PriceCheckPlan>,
    onCreatePlan: () -> Unit,
    onOpenPlan: (PriceCheckPlan) -> Unit,
    onTogglePlan: (PriceCheckPlan, Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier.padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Button(
            onClick = onCreatePlan,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("plan_list_create_button"),
        ) {
            Icon(Icons.Default.Add, contentDescription = null)
            Text(" 新建查价计划")
        }

        if (plans.isEmpty()) {
            Text(
                text = "还没有查价计划。新建一个，到点提醒你去比价，当餐已打卡会自动静默。",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            Column(
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                plans.forEach { plan ->
                    Card(
                        onClick = { onOpenPlan(plan) },
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("plan_row_${plan.id}"),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(plan.name, style = MaterialTheme.typography.titleSmall)
                                Text(
                                    text = "${plan.triggerText} · ${plan.repeatLabel} · ${plan.scopeLabel}" +
                                        if (plan.silentWhenLogged) " · 已打卡静默" else "",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Switch(
                                checked = plan.enabled,
                                onCheckedChange = { onTogglePlan(plan, it) },
                                modifier = Modifier.testTag("plan_toggle_${plan.id}"),
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * 查价计划独立列表页（保留原路由入口）。列表内容见 [PriceCheckPlanListContent]，
 * 「定时与提醒」设置页直接嵌入该内容，避免两份卡片实现。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PriceCheckPlanListScreen(
    plans: List<PriceCheckPlan>,
    onBack: () -> Unit,
    onCreatePlan: () -> Unit,
    onOpenPlan: (PriceCheckPlan) -> Unit,
    onTogglePlan: (PriceCheckPlan, Boolean) -> Unit,
) {
    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background,
                ),
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                    }
                },
                title = {
                    Text("查价计划", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                },
            )
        },
    ) { innerPadding ->
        PriceCheckPlanListContent(
            plans = plans,
            onCreatePlan = onCreatePlan,
            onOpenPlan = onOpenPlan,
            onTogglePlan = onTogglePlan,
            modifier = Modifier.padding(innerPadding),
        )
    }
}
