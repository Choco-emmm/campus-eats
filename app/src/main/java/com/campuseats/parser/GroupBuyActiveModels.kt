package com.campuseats.parser

import com.campuseats.storage.SupplyMode

/**
 * 主动识图 / 主动文本导入的结构化解析结果。
 *
 * AI 档由模型直出这份结构化字段；本地规则档同样映射到同一草稿，
 * 但 AI 返回的文本不再回灌给本地规则识别（避免标签行被当成商家名、价格被误判成日期）。
 * 所有字段都可能为 null：模型 / 规则只补全它看得到的部分，缺项留给人工在确认表单里补录。
 */
data class GroupBuyActiveDraft(
    /** 候选商家名；未识别到为 null。 */
    val merchantName: String?,
    /** AI 推断的供给形态；推断不出为 null，新建商家时由调用方兜底。 */
    val supplyMode: SupplyMode?,
    /** 开团时刻（epoch millis，本地时区）；未识别到为 null。 */
    val openAtEpochMillis: Long?,
    /** 截单时刻（epoch millis，本地时区）；未识别到为 null。 */
    val cutoffAtEpochMillis: Long?,
    /** 取餐时刻（epoch millis，本地时区）；未识别到为 null。 */
    val pickupAtEpochMillis: Long?,
    /** 商品 / 选品清单；可能为空。 */
    val itemNames: List<String>,
    /** 活动一句话摘要；未识别到为 null。 */
    val summary: String?,
    /** 参考价（分）；未识别到为 null。 */
    val priceCents: Long?,
) {
    /** 是否没有任何可用线索：商家名、时间、商品、摘要全空。 */
    val isEmpty: Boolean
        get() = merchantName.isNullOrBlank() && openAtEpochMillis == null &&
            cutoffAtEpochMillis == null && pickupAtEpochMillis == null &&
            itemNames.isEmpty() && summary.isNullOrBlank() && priceCents == null
}
