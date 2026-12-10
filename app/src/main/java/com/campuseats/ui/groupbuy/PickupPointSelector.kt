package com.campuseats.ui.groupbuy

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import kotlinx.coroutines.launch
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.campuseats.parser.PickupPointMatcher
import com.campuseats.storage.PickupPoint

/**
 * 开团活动 / 跟团订单共用的取餐点选择器。
 *
 * 候选来自该发团来源支持的常用取餐点（[supportedPoints]）：
 * - 0 个：显示「未指定」；
 * - 1 个：自动填入；
 * - 多个：Chip 单选，点击即可一键切换；
 * - 有识别原文 [recognizedText] 且匹配唯一：自动填入；零命中：标「未匹配」并保留原文，
 *   可「加入常用点」，加入后自动选中；未知点描述不阻塞保存。
 *
 * 上次记忆 [rememberedPointId] 仅在仍属于候选集合时预选，避免选中已被移除的点。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PickupPointSelector(
    supportedPoints: List<PickupPoint>,
    selectedPointId: String?,
    rememberedPointId: String?,
    recognizedText: String?,
    onSelect: (String?) -> Unit,
    onAddFavorite: suspend (String) -> PickupPoint?,
    /** 候选为空时的「去配置来源支持点」跳转；为 null 时只展示引导文案。 */
    onConfigurePickupPoints: (() -> Unit)? = null,
    tagPrefix: String = "pickup_point",
) {
    val scope = rememberCoroutineScope()
    val candidates = remember(supportedPoints) { supportedPoints.distinctBy { it.id } }
    val candidatesKey = candidates.map { it.id }.joinToString(",")
    val resolved = resolvePickupSelection(
        supported = candidates,
        selectedId = selectedPointId,
        rememberedId = rememberedPointId,
        recognizedText = recognizedText,
    )
    var currentId by remember(candidatesKey, selectedPointId) {
        mutableStateOf(resolved)
    }
    // 初始解析出的预选（上次记忆 / 唯一候选 / 原文唯一命中）回流给宿主草稿，
    // 避免用户未点选就保存时把预选值丢掉。
    LaunchedEffect(candidatesKey, selectedPointId, rememberedPointId, recognizedText) {
        if (selectedPointId != resolved) onSelect(resolved)
    }

    val recognized = recognizedText?.trim().orEmpty()
    val matcher = remember { PickupPointMatcher() }
    val unmatched = recognized.isNotEmpty() &&
        currentId == null &&
        matcher.match(recognized, candidates).isEmpty()

    Column(modifier = Modifier.fillMaxWidth().testTag("${tagPrefix}_section")) {
        Text("取餐点", style = MaterialTheme.typography.labelMedium)
        Spacer(Modifier.height(8.dp))

        when {
            unmatched -> {
                Text(
                    "未匹配",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.testTag("${tagPrefix}_unmatched"),
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    recognized,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.testTag("${tagPrefix}_recognized_text"),
                )
                Spacer(Modifier.height(8.dp))
                OutlinedButton(
                    onClick = {
                        scope.launch {
                            onAddFavorite(recognized)?.let { point ->
                                currentId = point.id
                                onSelect(point.id)
                            }
                        }
                    },
                    modifier = Modifier.testTag("${tagPrefix}_add_favorite"),
                ) {
                    Text("加入常用点")
                }
            }

            candidates.isEmpty() -> {
                Text(
                    "未指定",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.testTag("${tagPrefix}_unspecified"),
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    "尚未为该商家的发团来源配置支持取餐点，配置后可在此直接选取。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.testTag("${tagPrefix}_configure_guide"),
                )
                if (onConfigurePickupPoints != null) {
                    Spacer(Modifier.height(4.dp))
                    TextButton(
                        onClick = onConfigurePickupPoints,
                        modifier = Modifier.testTag("${tagPrefix}_configure_action"),
                    ) {
                        Text("去配置来源支持点")
                    }
                }
            }

            else -> {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    candidates.forEach { point ->
                        FilterChip(
                            selected = currentId == point.id,
                            onClick = {
                                currentId = point.id
                                onSelect(point.id)
                            },
                            label = { Text(point.name) },
                            modifier = Modifier.testTag("${tagPrefix}_chip_${point.id}"),
                        )
                    }
                }
            }
        }
    }
}

/**
 * 活动提供取餐点的多选选择器：一场团餐可勾选多个常用取餐点，订单再从中选实际点。
 * 候选与别名匹配沿用单选选择器同一套规则；勾选 / 取消勾选都回流宿主草稿，未匹配原文可「加入常用点」。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ActivityPickupPointMultiSelector(
    supportedPoints: List<PickupPoint>,
    selectedIds: List<String>,
    recognizedText: String?,
    onToggle: (String) -> Unit,
    onAddFavorite: suspend (String) -> PickupPoint?,
    /** 候选为空时的「去配置来源支持点」跳转；为 null 时只展示引导文案。 */
    onConfigurePickupPoints: (() -> Unit)? = null,
    tagPrefix: String = "activity_pickup",
) {
    val scope = rememberCoroutineScope()
    val candidates = remember(supportedPoints) { supportedPoints.distinctBy { it.id } }
    val selected = remember(selectedIds) { selectedIds.toSet() }
    val recognized = recognizedText?.trim().orEmpty()
    val matcher = remember { PickupPointMatcher() }
    val unmatched = recognized.isNotEmpty() &&
        selected.isEmpty() &&
        matcher.match(recognized, candidates).isEmpty()

    Column(modifier = Modifier.fillMaxWidth().testTag("${tagPrefix}_section")) {
        Text("取餐点（可多选）", style = MaterialTheme.typography.labelMedium)
        Spacer(Modifier.height(8.dp))

        when {
            unmatched -> {
                Text(
                    "未匹配",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.testTag("${tagPrefix}_unmatched"),
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    recognized,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.testTag("${tagPrefix}_recognized_text"),
                )
                Spacer(Modifier.height(8.dp))
                OutlinedButton(
                    onClick = {
                        scope.launch {
                            onAddFavorite(recognized)?.let { point -> onToggle(point.id) }
                        }
                    },
                    modifier = Modifier.testTag("${tagPrefix}_add_favorite"),
                ) {
                    Text("加入常用点")
                }
            }

            candidates.isEmpty() -> {
                Text(
                    "未指定",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.testTag("${tagPrefix}_unspecified"),
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    "尚未为该商家的发团来源配置支持取餐点，配置后可在此多选。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.testTag("${tagPrefix}_configure_guide"),
                )
                if (onConfigurePickupPoints != null) {
                    Spacer(Modifier.height(4.dp))
                    TextButton(
                        onClick = onConfigurePickupPoints,
                        modifier = Modifier.testTag("${tagPrefix}_configure_action"),
                    ) {
                        Text("去配置来源支持点")
                    }
                }
            }

            else -> {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    candidates.forEach { point ->
                        FilterChip(
                            selected = point.id in selected,
                            onClick = { onToggle(point.id) },
                            label = { Text(point.name) },
                            modifier = Modifier.testTag("${tagPrefix}_chip_${point.id}"),
                        )
                    }
                }
            }
        }
    }
}

/**
 * 纯函数：按「已有选择 → 上次记忆 → 原文匹配 → 唯一候选」的优先级解析初始选中的取餐点 id。
 * 零命中原文返回 null（由 UI 标「未匹配」），不抛错。
 */
internal fun resolvePickupSelection(
    supported: List<PickupPoint>,
    selectedId: String?,
    rememberedId: String?,
    recognizedText: String?,
): String? {
    val byId = supported.associateBy { it.id }
    selectedId?.let { if (it in byId) return it }
    rememberedId?.let { if (it in byId) return it }
    val recognized = recognizedText?.trim().orEmpty()
    if (recognized.isNotEmpty()) {
        val hits = PickupPointMatcher().match(recognized, supported)
        return when (hits.size) {
            1 -> hits.first().point.id
            else -> null
        }
    }
    return supported.singleOrNull()?.id
}
