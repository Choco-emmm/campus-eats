package com.campuseats.ui.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

/**
 * 「我的」Tab：只保留设置与数据动作（备份、默认省份、捕获设置、AI 辅助、关于）。
 * 商家库与用餐账本已迁到「商家管理」页（首页概览卡进入），避免与首页 / 用餐记录重复。
 */
@Composable
fun ProfileTabBody(
    contentPadding: PaddingValues,
    keepAlivePending: Boolean = false,
    defaultProvince: String? = null,
    onOpenProvince: () -> Unit = {},
    onOpenBackup: () -> Unit,
    onOpenNotifySettings: () -> Unit,
    onOpenByokSettings: () -> Unit,
    updateEntry: (@Composable () -> Unit)? = null,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(contentPadding)
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            "数据与档案",
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        ProfileEntryCard(
            title = "备份与同校分享",
            description = "导出 / 导入本地 JSON，换机或分享给同学。",
            tag = "profile_backup",
            onClick = onOpenBackup,
        )
        ProfileEntryCard(
            title = "默认收货省份",
            description = defaultProvince?.let { "当前：$it，用于跟团订单预计收货推演。" }
                ?: "未设置，跟团订单无法自动推演跨省时效。",
            tag = "profile_province",
            onClick = onOpenProvince,
        )
        Text(
            "自动捕获与解析",
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        ProfileEntryCard(
            title = "通知捕获设置",
            description = "查看与自定义开团关键词、已屏蔽来源和捕获日志。",
            tag = "profile_notify",
            badge = if (keepAlivePending) "后台保活待处理" else null,
            badgeTag = "profile_keepalive_badge",
            onClick = onOpenNotifySettings,
        )
        ProfileEntryCard(
            title = "AI 辅助解析",
            description = "自填大模型 API Key，仅手动点击时调用，不填也可离线使用。",
            tag = "profile_byok",
            onClick = onOpenByokSettings,
        )
        if (updateEntry != null) {
            Text(
                "关于",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            updateEntry()
        }
    }
}
