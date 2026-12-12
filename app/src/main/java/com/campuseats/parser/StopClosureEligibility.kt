package com.campuseats.parser

/**
 * 停接联动资格判定：通知链路取消全局停接词优先劫持。
 *
 * 带开团词、价格/商品结构、开团/取餐时间结构或时间字段标签的消息不属于纯状态停接短句；
 * 纯状态短句是否唯一定位归场，复用编排层既有的来源级停接管线判定。
 */
object StopClosureEligibility {

    /** 「开团时间：」「取餐时间：」「截单时间：」这类时间字段标签。 */
    private val timeFieldLabel = Regex("""(?:开团|开订|下单|报名|参团|取餐|自取|自提|截单|截止)时间\s*[:：]""")

    /**
     * 是否为可走停接联动的纯状态短句：不含开团词、价格/商品、开团/取餐时间结构与时间字段标签。
     * 仅截单时刻而无开团/取餐时间与字段标签的消息仍留在停接管线判定。
     */
    fun isPureStatusStop(text: String, evidence: OpenEvidence, slots: List<ParsedSlot>): Boolean =
        !hasOpenOrBodyStructure(evidence, slots) && !timeFieldLabel.containsMatchIn(text)

    private fun hasOpenOrBodyStructure(evidence: OpenEvidence, slots: List<ParsedSlot>): Boolean {
        if (evidence.openKeywordHit != null) return true
        if (evidence.priceOrMenu) return true
        return slots.any {
            it.openMinuteOfDay != null || it.pickupMinuteOfDay != null
        }
    }
}
