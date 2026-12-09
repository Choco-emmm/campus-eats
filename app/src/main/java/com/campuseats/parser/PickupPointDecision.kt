package com.campuseats.parser

import com.campuseats.storage.PickupPoint

/**
 * 取餐点描述与常用点别名匹配的落库决策：
 * - [AutoFill] 唯一命中：写入 `pickupPointId`，原文仍保留在 `pickupPointRaw`；
 * - [Suggest] 多命中：出候选 Chip 待用户点选；
 * - [Unmatched] 零命中：原文保留并标「未匹配」，保存不阻塞。
 */
sealed interface PickupDecision {
    data class AutoFill(val match: PickupPointMatch) : PickupDecision
    data class Suggest(val matches: List<PickupPointMatch>) : PickupDecision
    data class Unmatched(val rawText: String) : PickupDecision
}

/** 纯函数：复用 [PickupPointMatcher] 的归一化别名匹配，按命中数量归类决策。 */
object PickupDecisionResolver {

    private val matcher = PickupPointMatcher()

    fun resolve(rawText: String?, points: List<PickupPoint>): PickupDecision {
        val raw = rawText?.trim().orEmpty()
        val hits = matcher.match(raw, points)
        return when (hits.size) {
            0 -> PickupDecision.Unmatched(raw)
            1 -> PickupDecision.AutoFill(hits.first())
            else -> PickupDecision.Suggest(hits)
        }
    }
}
