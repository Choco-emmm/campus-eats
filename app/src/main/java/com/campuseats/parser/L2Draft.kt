package com.campuseats.parser

/**
 * L2（可选 BYOK）返回文本经 [L2ResultParser] 整理后的「待确认草稿」。
 *
 * 所有字段都可能为 null / 空：L2 只补全它看得到的部分，缺项保留给人工在可编辑表单里补录。
 * 草稿永远不直接落库，必须经用户在确认表单里 1 键保存才写入本地（ADR-0002）。
 */
data class L2Draft(
    /** 候选商家名（未命中本地商家库时仍需人工关联或新建）。 */
    val merchantName: String?,
    /** 实付价（分）；未识别到为 null。 */
    val paidPriceCents: Long?,
    /** 用券 / 优惠备注；未识别到为 null。 */
    val couponNote: String?,
    /** 品名列表；可能为空。 */
    val itemNames: List<String>,
    /** 1..N 个候选时间节点（复用 L1 的 [ParsedSlot]）；用餐记录场景可为空。 */
    val slots: List<ParsedSlot>,
    /** 活动 / 摘要文本；未识别到为 null。 */
    val summary: String?,
) {
    companion object {
        val EMPTY = L2Draft(
            merchantName = null,
            paidPriceCents = null,
            couponNote = null,
            itemNames = emptyList(),
            slots = emptyList(),
            summary = null,
        )
    }
}
