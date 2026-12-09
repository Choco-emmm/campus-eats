package com.campuseats.parser

/**
 * 单时刻候选：解析出的时刻（epoch millis，可空）与原文片段。
 * 多候选时不静默取第一个，交由界面出候选 Chip 由用户点选。
 */
data class TimeCandidate(
    val epochMillis: Long?,
    val rawText: String,
)

/** 开团 / 截单 / 取餐三组候选，每组独立决策。 */
data class TimeCandidates(
    val open: List<TimeCandidate> = emptyList(),
    val cutoff: List<TimeCandidate> = emptyList(),
    val pickup: List<TimeCandidate> = emptyList(),
)

/**
 * 一组候选的落库决策：
 * - [AutoFill] 唯一命中：自动填入；
 * - [Suggest] 多候选：出 Chip 待用户点选，未点选不落库；
 * - [Empty] 零候选：时刻留空，界面以「以群通知为准」兜底。
 */
sealed interface SlotDecision {
    data class AutoFill(val candidate: TimeCandidate) : SlotDecision
    data class Suggest(val candidates: List<TimeCandidate>) : SlotDecision
    data object Empty : SlotDecision
}

/** 纯函数：按候选数量决定唯一自动填 / 多候选建议 / 零候选留空。 */
object TimeCandidateResolver {

    fun resolve(candidates: List<TimeCandidate>): SlotDecision = when (candidates.size) {
        0 -> SlotDecision.Empty
        1 -> SlotDecision.AutoFill(candidates.first())
        else -> SlotDecision.Suggest(candidates)
    }
}
