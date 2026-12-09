package com.campuseats.recommend

/** 由本地统计信号生成确定性兜底理由；与大模型理由解耦，供兜底链路与 ReasonGuard 改写共用。 */
object LocalReasonText {

    fun build(candidate: RecalledCandidate): String {
        val reasons = mutableListOf<String>()
        if (candidate.urgentCutoffAtEpochMillis != null) {
            reasons += "今日校园团餐，留意截单时间"
        }
        if (candidate.recentGoodCount > 0) {
            reasons += "近 14 天收到 ${candidate.recentGoodCount} 次好评"
        }
        candidate.daysSinceLastEaten?.let { days ->
            if (days > 0) reasons += "上次吃过 $days 天前"
        }
        if (candidate.likedItems.isNotEmpty()) {
            reasons += "常点：${candidate.likedItems.joinToString("、")}"
        }
        if (reasons.isEmpty() && SlotAssigner.exploreEligible(candidate)) {
            return "还没打过卡，正好试试"
        }
        return reasons.joinToString("；").ifEmpty { "还没打过卡，正好试试" }
    }
}
