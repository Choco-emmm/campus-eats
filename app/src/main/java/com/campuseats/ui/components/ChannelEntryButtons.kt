package com.campuseats.ui.components

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp

/** 「补充入口」弱化按钮：首页卡 / 详情卡 / 列表卡共用同一槽位与测试标签。 */
@Composable
fun AddChannelEntryButton(onEdit: () -> Unit, modifier: Modifier = Modifier) {
    OutlinedButton(
        onClick = onEdit,
        modifier = modifier.testTag("add_channel_button"),
    ) {
        Icon(
            imageVector = Icons.Default.Add,
            contentDescription = null,
            modifier = Modifier.size(16.dp),
        )
        Spacer(Modifier.width(4.dp))
        Text("补充入口")
    }
}
