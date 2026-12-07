package com.campuseats.ui.pricecheck

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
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
import com.campuseats.storage.CustomGroup
import com.campuseats.storage.MerchantProfile
import com.campuseats.storage.PriceCheckPlan
import com.campuseats.storage.PriceCheckPlanDraft
import java.time.DayOfWeek

/**
 * 查价计划编辑器（Spec #14）：触发时刻、重复星期、查价范围、神券入口与静默开关。
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun PriceCheckPlanEditorScreen(
    plan: PriceCheckPlan?,
    groups: List<CustomGroup>,
    merchants: List<MerchantProfile>,
    onBack: () -> Unit,
    onSave: (PriceCheckPlanDraft) -> Unit,
    onDelete: ((String) -> Unit)? = null,
) {
    var name by remember(plan?.id) { mutableStateOf(plan?.name.orEmpty()) }
    var timeText by remember(plan?.id) {
        mutableStateOf(plan?.triggerText ?: "11:30")
    }
    var repeatDays by remember(plan?.id) { mutableStateOf(plan?.repeatDays ?: emptySet()) }
    var groupId by remember(plan?.id) { mutableStateOf(plan?.groupId) }
    var selectedMerchantIds by remember(plan?.id) {
        mutableStateOf(plan?.merchantIds?.toSet() ?: emptySet())
    }
    var silentWhenLogged by remember(plan?.id) { mutableStateOf(plan?.silentWhenLogged ?: true) }
    var enabled by remember(plan?.id) { mutableStateOf(plan?.enabled ?: true) }
    var couponUrl by remember(plan?.id) { mutableStateOf(plan?.couponUrl.orEmpty()) }
    var timeError by remember(plan?.id) { mutableStateOf<String?>(null) }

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
                    Text(
                        text = if (plan == null) "新建查价计划" else "编辑查价计划",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                    )
                },
            )
        },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                label = { Text("计划名字（如 午饭前比价）") },
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("plan_name"),
            )

            OutlinedTextField(
                value = timeText,
                onValueChange = {
                    timeText = it
                    timeError = null
                },
                label = { Text("触发时刻") },
                placeholder = { Text("HH:mm") },
                singleLine = true,
                isError = timeError != null,
                supportingText = { timeError?.let { Text(it) } },
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("plan_time"),
            )

            Text("重复星期（不选 = 每天）", style = MaterialTheme.typography.labelMedium)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                DayOfWeek.entries.forEach { day ->
                    FilterChip(
                        selected = day in repeatDays,
                        onClick = {
                            repeatDays = if (day in repeatDays) repeatDays - day else repeatDays + day
                        },
                        label = { Text("周" + "一二三四五六日"[day.value - 1]) },
                        modifier = Modifier.testTag("plan_day_${day.value}"),
                    )
                }
            }

            Text("查价范围", style = MaterialTheme.typography.labelMedium)
            Text(
                text = "不选分组、不选商家时，默认查全部日常商家。",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(
                    selected = groupId == null,
                    onClick = { groupId = null },
                    label = { Text("不限分组") },
                    modifier = Modifier.testTag("plan_group_ALL"),
                )
                groups.forEach { group ->
                    FilterChip(
                        selected = groupId == group.id,
                        onClick = { groupId = if (groupId == group.id) null else group.id },
                        label = { Text(group.name) },
                        modifier = Modifier.testTag("plan_group_${group.id}"),
                    )
                }
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                merchants.forEach { profile ->
                    FilterChip(
                        selected = profile.merchant.id in selectedMerchantIds,
                        onClick = {
                            val id = profile.merchant.id
                            selectedMerchantIds = if (id in selectedMerchantIds) {
                                selectedMerchantIds - id
                            } else {
                                selectedMerchantIds + id
                            }
                        },
                        label = { Text(profile.merchant.name) },
                        modifier = Modifier.testTag("plan_merchant_${profile.merchant.id}"),
                    )
                }
            }

            OutlinedTextField(
                value = couponUrl,
                onValueChange = { couponUrl = it },
                label = { Text("神券入口链接（可选）") },
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("plan_coupon_url"),
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("当餐已打卡自动静默", style = MaterialTheme.typography.bodyMedium)
                    Text(
                        text = "开启后，如果触发时当餐已经打过卡就不打扰你",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(
                    checked = silentWhenLogged,
                    onCheckedChange = { silentWhenLogged = it },
                    modifier = Modifier.testTag("plan_silent_switch"),
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("启用这个计划", style = MaterialTheme.typography.bodyMedium)
                Switch(
                    checked = enabled,
                    onCheckedChange = { enabled = it },
                    modifier = Modifier.testTag("plan_enabled_switch"),
                )
            }

            Button(
                onClick = {
                    val minute = parseMinuteOfDay(timeText)
                    if (minute == null) {
                        timeError = "请按 HH:mm 填写，如 11:30"
                        return@Button
                    }
                    onSave(
                        PriceCheckPlanDraft(
                            id = plan?.id,
                            name = name,
                            triggerMinuteOfDay = minute,
                            repeatDays = repeatDays,
                            groupId = groupId,
                            merchantIds = selectedMerchantIds.toList(),
                            silentWhenLogged = silentWhenLogged,
                            enabled = enabled,
                            couponUrl = couponUrl,
                        )
                    )
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("save_plan_button"),
            ) {
                Text(if (plan == null) "保存查价计划" else "保存修改")
            }

            if (plan != null && onDelete != null) {
                OutlinedButton(
                    onClick = { onDelete(plan.id) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("delete_plan_button"),
                ) {
                    Icon(Icons.Default.Delete, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("删除这个计划")
                }
            }

            Spacer(Modifier.height(48.dp))
        }
    }
}

internal fun parseMinuteOfDay(raw: String): Int? {
    val cleaned = raw.trim().replace('：', ':')
    if (cleaned.isEmpty()) return null
    val parts = cleaned.split(':')
    if (parts.size != 2) return null
    val hour = parts[0].toIntOrNull() ?: return null
    val minute = parts[1].toIntOrNull() ?: return null
    if (hour !in 0..23 || minute !in 0..59) return null
    return hour * 60 + minute
}
