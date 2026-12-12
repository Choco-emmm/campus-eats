package com.campuseats.storage

import kotlinx.serialization.Serializable

/**
 * AI 推测规律类别（ADR-0017「商家运行画像」AI 推测区）。
 *
 * - [OPEN_CUTOFF_PACE]：开团 / 截团节奏。
 * - [PICKUP_POINT]：惯用取餐点。
 * - [WEEKDAY]：出摊星期。
 * - [COMMAND_NOISE]：口令与噪音特征。
 */
enum class SuspectedRuleCategory(val code: String, val displayName: String) {
    OPEN_CUTOFF_PACE("OPEN_CUTOFF_PACE", "开截团节奏"),
    PICKUP_POINT("PICKUP_POINT", "惯用取餐点"),
    WEEKDAY("WEEKDAY", "出摊星期"),
    COMMAND_NOISE("COMMAND_NOISE", "口令与噪音特征"),
    ;

    companion object {
        fun fromCode(raw: String?): SuspectedRuleCategory? =
            entries.firstOrNull { it.code == raw }
    }
}

/**
 * AI 推测规律状态：
 * - [ACTIVE]：生效中，参与 AI 托管 / AI 识图上下文。
 * - [IGNORED]：用户划掉屏蔽，永久拦截，后续提炼不得复活同一条。
 */
enum class SuspectedRuleStatus { ACTIVE, IGNORED }

/**
 * 商家 AI 推测规律：由反馈样本提炼出的临时认知。
 *
 * 用户「锁定」后该条升格为锁定规则并移出推测区；锁定规则只读参与上下文，
 * 永不被提炼结果改写。
 */
@Serializable
data class SuspectedRule(
    val id: String,
    val merchantId: String,
    val category: SuspectedRuleCategory,
    val text: String,
    val status: SuspectedRuleStatus,
    /** 上次提炼 / 佐证水位线时间戳；为空表示尚未被复核。 */
    val watermarkEpochMillis: Long?,
    val createdAtEpochMillis: Long,
    val updatedAtEpochMillis: Long,
)

/**
 * 一次增量提炼产出的候选规律（#246 反馈样本入队与编排的写入接缝）。
 * 合并 / 去重 / 屏蔽防复活由仓储确定性完成，编排层不直接写表。
 */
data class SuspectedRuleCandidate(
    val category: SuspectedRuleCategory,
    val text: String,
    val watermarkEpochMillis: Long? = null,
)
