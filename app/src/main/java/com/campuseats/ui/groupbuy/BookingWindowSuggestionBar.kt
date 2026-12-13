package com.campuseats.ui.groupbuy

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.campuseats.capture.BookingWindowSuggestion
import com.campuseats.capture.WindowSuggestionKind

/**
 * 活动落盘后的预订窗口轻量建议条（#241）：
 * - 用户一键确认即写入对应商家的预订窗口规则；
 * - 忽略则隐藏，绝不静默改写既有规则。
 */
@Composable
fun BookingWindowSuggestionBar(
    suggestion: BookingWindowSuggestion,
    onApply: (BookingWindowSuggestion) -> Unit,
    onDismiss: () -> Unit,
    onAdjust: ((BookingWindowSuggestion) -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.secondaryContainer,
        ),
        modifier = modifier
            .fillMaxWidth()
            .testTag("booking_window_suggestion_bar"),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                text = suggestion.message,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSecondaryContainer,
                modifier = Modifier.testTag("booking_window_suggestion_text"),
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.End),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TextButton(
                    onClick = onDismiss,
                    modifier = Modifier.testTag("booking_window_suggestion_dismiss"),
                ) {
                    Text("忽略")
                }
                if (onAdjust != null) {
                    TextButton(
                        onClick = { onAdjust(suggestion) },
                        modifier = Modifier.testTag("booking_window_suggestion_adjust"),
                    ) {
                        Text("调整后采纳")
                    }
                }
                FilledTonalButton(
                    onClick = { onApply(suggestion) },
                    modifier = Modifier.testTag("booking_window_suggestion_apply"),
                ) {
                    Text(
                        if (suggestion.kind == WindowSuggestionKind.UPDATE_WINDOW) {
                            "更新预订窗口"
                        } else {
                            "保存为预订窗口"
                        },
                    )
                }
            }
        }
    }
}
