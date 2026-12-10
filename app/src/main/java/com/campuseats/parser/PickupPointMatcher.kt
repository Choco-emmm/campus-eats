package com.campuseats.parser

import com.campuseats.storage.PickupPoint

/** 一个取餐点在一段团购原文里的命中记录。 */
data class PickupPointMatch(
    val point: PickupPoint,
    /** 命中时实际用到的名称或别名（原文未归一化）。 */
    val matchedAlias: String,
)

/**
 * 纯 Kotlin 取餐点匹配器：把团购原文与常用取餐点的名称 / 别名做归一化包含比对，
 * 命中任一别名即返回。唯一命中可自动填，多命中交由界面出候选 Chip；未命中不阻塞保存。
 */
class PickupPointMatcher {

    fun match(text: String?, points: List<PickupPoint>): List<PickupPointMatch> {
        val normalizedText = PickupPointNormalizer.normalize(text)
        if (normalizedText.isEmpty()) return emptyList()
        return points.mapNotNull { point ->
            val alias = (point.aliases + point.name).firstOrNull { candidate ->
                val aliasNorm = PickupPointNormalizer.normalize(candidate)
                aliasNorm.isNotEmpty() && contains(normalizedText, aliasNorm)
            } ?: return@mapNotNull null
            PickupPointMatch(point, alias)
        }
    }

    /** 归一化后的双向包含：别名落在原文里，或短标签被较长别名覆盖。 */
    private fun contains(normalizedText: String, normalizedAlias: String): Boolean =
        normalizedText.contains(normalizedAlias) ||
            (normalizedAlias.length >= normalizedText.length && normalizedAlias.contains(normalizedText))
}
