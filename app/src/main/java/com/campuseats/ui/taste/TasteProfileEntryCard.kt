package com.campuseats.ui.taste

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.campuseats.storage.TasteProfileRepository
import com.campuseats.taste.TasteProfileService

/**
 * 「我的」Tab 顶部高优先级入口卡片：摘要或空态引导 + 生效中阶段性临时状态胶囊。
 */
@Composable
fun TasteProfileEntryCard(
    repository: TasteProfileRepository,
    onClick: () -> Unit,
    service: TasteProfileService? = null,
) {
    val profile by repository.observeProfile().collectAsState(initial = null)
    val dashboardState = service?.let {
        it.observeDashboard().collectAsState(initial = null)
    }
    val dashboard = dashboardState?.value
    val locked = profile?.userLocked
    val activeStatuses = profile?.let { repository.activeStatuses(it) }.orEmpty()
    val updateEligible = dashboard?.gate?.eligible == true

    val hasContent = !locked?.hardTaboos.isNullOrEmpty() ||
        !locked?.lockedLikes.isNullOrEmpty() ||
        activeStatuses.isNotEmpty()

    Card(
        onClick = onClick,
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("taste_profile_entry"),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        "我的口味画像",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        if (hasContent) {
                            "忌口 ${locked?.hardTaboos.orEmpty().size} 项 · 偏好 ${locked?.lockedLikes.orEmpty().size} 项"
                        } else {
                            "还没维护长期饮食偏好，点这里记录忌口、偏好与阶段性状态。"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                    contentDescription = null,
                    modifier = Modifier.size(20.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (updateEligible) {
                Text(
                    "已有新的用餐记录，可进入更新 AI 画像。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                    modifier = Modifier.testTag("taste_entry_update_hint"),
                )
            }
            if (activeStatuses.isNotEmpty()) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    activeStatuses.forEach { status ->
                        AssistChip(
                            onClick = onClick,
                            label = { Text(status.label) },
                            modifier = Modifier.testTag("taste_status_chip_${status.id}"),
                        )
                    }
                }
            }
        }
    }
}
