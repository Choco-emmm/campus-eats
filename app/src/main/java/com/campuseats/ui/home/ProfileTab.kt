package com.campuseats.ui.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

/**
 * 「我的」Tab：把商家管理、备份与同校分享、通知捕获设置、AI 辅助解析按用途分组收纳，
 * 首页顶栏因此只保留标题与副标题。
 */
@Composable
fun ProfileTabBody(
    contentPadding: PaddingValues,
    keepAlivePending: Boolean = false,
    defaultProvince: String? = null,
    onOpenProvince: () -> Unit = {},
    onOpenMerchants: () -> Unit,
    onOpenBackup: () -> Unit,
    onOpenNotifySettings: () -> Unit,
    onOpenByokSettings: () -> Unit,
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
        ProfileEntry(
            title = "商家管理",
            description = "维护常吃外卖店、校园团餐与线上团购店，配置首选渠道入口。",
            tag = "profile_merchants",
            onClick = onOpenMerchants,
        )
        ProfileEntry(
            title = "备份与同校分享",
            description = "导出 / 导入本地 JSON，换机或分享给同学。",
            tag = "profile_backup",
            onClick = onOpenBackup,
        )
        ProfileEntry(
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
        ProfileEntry(
            title = "通知捕获设置",
            description = "查看与自定义开团关键词、已屏蔽来源和捕获日志。",
            tag = "profile_notify",
            badge = if (keepAlivePending) "后台保活待处理" else null,
            onClick = onOpenNotifySettings,
        )
        ProfileEntry(
            title = "AI 辅助解析",
            description = "自填大模型 API Key，仅手动点击时调用，不填也可离线使用。",
            tag = "profile_byok",
            onClick = onOpenByokSettings,
        )
    }
}

@Composable
private fun ProfileEntry(
    title: String,
    description: String,
    tag: String,
    badge: String? = null,
    onClick: () -> Unit,
) {
    Card(
        onClick = onClick,
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
        modifier = Modifier
            .fillMaxWidth()
            .testTag(tag),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    description,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (badge != null) {
                    Text(
                        text = badge,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.testTag("profile_keepalive_badge"),
                    )
                }
            }
            Icon(
                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = null,
                modifier = Modifier.size(20.dp),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

