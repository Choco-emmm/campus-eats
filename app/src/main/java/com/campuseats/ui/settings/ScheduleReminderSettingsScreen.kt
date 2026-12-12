package com.campuseats.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberTimePickerState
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
import com.campuseats.storage.PriceCheckPlan
import com.campuseats.ui.pricecheck.PriceCheckPlanListContent

/**
 * 「定时与提醒」设置页：统一承接每日临期汇总通知、每日定时生成 AI 采购建议与查价计划。
 * 三类设置项均从通知捕获设置页迁出；本页只做动作分发，不直接调度闹钟。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ScheduleReminderSettingsScreen(
    expirySummaryEnabled: Boolean,
    expirySummaryHour: Int,
    expirySummaryMinute: Int,
    onToggleExpirySummary: (Boolean) -> Unit,
    onSetExpirySummaryTime: (hour: Int, minute: Int) -> Unit,
    adviceAutoGenerateEnabled: Boolean,
    adviceDailyHour: Int,
    adviceDailyMinute: Int,
    adviceNotifyEnabled: Boolean,
    onToggleAdviceAutoGenerate: (Boolean) -> Unit,
    onSetAdviceTime: (hour: Int, minute: Int) -> Unit,
    onToggleAdviceNotify: (Boolean) -> Unit,
    plans: List<PriceCheckPlan>,
    onCreatePlan: () -> Unit,
    onOpenPlan: (PriceCheckPlan) -> Unit,
    onTogglePlan: (PriceCheckPlan, Boolean) -> Unit,
    onBack: () -> Unit,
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
                    Text("定时与提醒", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                },
            )
        },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            ExpirySummaryCard(
                enabled = expirySummaryEnabled,
                hour = expirySummaryHour,
                minute = expirySummaryMinute,
                onToggle = onToggleExpirySummary,
                onSetTime = onSetExpirySummaryTime,
            )

            AdviceAutoGenerateCard(
                enabled = adviceAutoGenerateEnabled,
                hour = adviceDailyHour,
                minute = adviceDailyMinute,
                notifyEnabled = adviceNotifyEnabled,
                onToggle = onToggleAdviceAutoGenerate,
                onSetTime = onSetAdviceTime,
                onToggleNotify = onToggleAdviceNotify,
            )

            Card(
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        "查价计划",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                    PriceCheckPlanListContent(
                        plans = plans,
                        onCreatePlan = onCreatePlan,
                        onOpenPlan = onOpenPlan,
                        onTogglePlan = onTogglePlan,
                    )
                }
            }
        }
    }
}

@Composable
private fun SettingsCard(title: String, content: @Composable () -> Unit) {
    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
            )
            content()
        }
    }
}

@Composable
private fun PreferenceToggleRow(
    description: String,
    checked: Boolean,
    onToggle: (Boolean) -> Unit,
    switchTag: String,
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(
                description,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Switch(
            checked = checked,
            onCheckedChange = onToggle,
            modifier = Modifier.testTag(switchTag),
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PreferenceTimeRow(
    hour: Int,
    minute: Int,
    onSetTime: (hour: Int, minute: Int) -> Unit,
    buttonTag: String,
    confirmTag: String,
    dialogTitle: String,
) {
    var showTimePicker by remember { mutableStateOf(false) }

    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            "触发时刻",
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.weight(1f),
        )
        OutlinedButton(
            onClick = { showTimePicker = true },
            modifier = Modifier.testTag(buttonTag),
        ) {
            Text("%02d:%02d".format(hour, minute))
        }
    }

    if (showTimePicker) {
        val pickerState = rememberTimePickerState(
            initialHour = hour,
            initialMinute = minute,
            is24Hour = true,
        )
        AlertDialog(
            onDismissRequest = { showTimePicker = false },
            title = { Text(dialogTitle) },
            text = { TimePicker(state = pickerState) },
            confirmButton = {
                TextButton(
                    onClick = {
                        onSetTime(pickerState.hour, pickerState.minute)
                        showTimePicker = false
                    },
                    modifier = Modifier.testTag(confirmTag),
                ) { Text("确定") }
            },
            dismissButton = {
                TextButton(onClick = { showTimePicker = false }) { Text("取消") }
            },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ExpirySummaryCard(
    enabled: Boolean,
    hour: Int,
    minute: Int,
    onToggle: (Boolean) -> Unit,
    onSetTime: (hour: Int, minute: Int) -> Unit,
) {
    SettingsCard(title = "每日临期汇总通知") {
        PreferenceToggleRow(
            description = "每天固定时刻汇总当天临期 / 已过期的囤货条目，只发一条；仅记生产日期、没有到期日的条目不会误报。",
            checked = enabled,
            onToggle = onToggle,
            switchTag = "expiry_summary_switch",
        )
        if (enabled) {
            PreferenceTimeRow(
                hour = hour,
                minute = minute,
                onSetTime = onSetTime,
                buttonTag = "expiry_summary_time_button",
                confirmTag = "expiry_summary_time_confirm",
                dialogTitle = "选择每日提醒时刻",
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AdviceAutoGenerateCard(
    enabled: Boolean,
    hour: Int,
    minute: Int,
    notifyEnabled: Boolean,
    onToggle: (Boolean) -> Unit,
    onSetTime: (hour: Int, minute: Int) -> Unit,
    onToggleNotify: (Boolean) -> Unit,
) {
    SettingsCard(title = "每日定时自动生成 AI 采购建议") {
        PreferenceToggleRow(
            description = "每天固定时刻比对本地囤货、关注单品与团购活动，确有新变化才生成一次采购建议；没有实质变化不会打扰你。",
            checked = enabled,
            onToggle = onToggle,
            switchTag = "advice_auto_switch",
        )
        if (enabled) {
            PreferenceTimeRow(
                hour = hour,
                minute = minute,
                onSetTime = onSetTime,
                buttonTag = "advice_time_button",
                confirmTag = "advice_time_confirm",
                dialogTitle = "选择每日生成时刻",
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "生成后发送通知",
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.weight(1f),
                )
                Switch(
                    checked = notifyEnabled,
                    onCheckedChange = onToggleNotify,
                    modifier = Modifier.testTag("advice_notify_switch"),
                )
            }
        }
    }
}
