package com.campuseats.ui.pantry

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

/** 囤货表单内日期选择目标：生产日期或到期日。 */
enum class PantryDateTarget { PRODUCED, EXPIRES }

internal val PANTRY_DAY_FORMATTER: DateTimeFormatter = DateTimeFormatter.ofPattern("M月d日")

/** 生产日期 / 到期日选择按钮：未选定时展示占位文案，选中后展示日期并提供清除入口。 */
@Composable
fun PantryDateButton(
    label: String,
    epochDay: Int?,
    onClick: () -> Unit,
    onClear: () -> Unit,
    tag: String,
    modifier: Modifier = Modifier,
    clearTag: String? = null,
) {
    Row(modifier = modifier, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        OutlinedButton(onClick = onClick, modifier = Modifier.testTag(tag)) {
            Text(
                epochDay?.let {
                    LocalDate.ofEpochDay(it.toLong()).format(PANTRY_DAY_FORMATTER)
                } ?: label,
            )
        }
        if (clearTag != null) {
            TextButton(
                onClick = onClear,
                modifier = clearTag?.let { Modifier.testTag(it) } ?: Modifier,
                enabled = epochDay != null,
            ) { Text("清除") }
        }
    }
}

/** 囤货表单复用的日期选择弹窗：按目标日期类型回填所选日期，确认 / 取消后关闭。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PantryDatePickerDialog(
    target: PantryDateTarget,
    current: Int?,
    todayEpochDay: Int,
    confirmTag: String,
    onSelect: (PantryDateTarget, Int) -> Unit,
    onDismiss: () -> Unit,
) {
    val initialMillis = current?.let {
        LocalDate.ofEpochDay(it.toLong()).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
    } ?: LocalDate.ofEpochDay(todayEpochDay.toLong()).atStartOfDay(ZoneOffset.UTC)
        .toInstant().toEpochMilli()
    val dateState = rememberDatePickerState(initialSelectedDateMillis = initialMillis)
    DatePickerDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(
                onClick = {
                    dateState.selectedDateMillis?.let { millis ->
                        val day = Instant.ofEpochMilli(millis).atZone(ZoneOffset.UTC)
                            .toLocalDate().toEpochDay().toInt()
                        onSelect(target, day)
                    }
                    onDismiss()
                },
                modifier = Modifier.testTag(confirmTag),
            ) { Text("确定") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        },
    ) {
        DatePicker(state = dateState)
    }
}
