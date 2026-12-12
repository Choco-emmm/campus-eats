package com.campuseats.storage

import kotlinx.serialization.Serializable

/**
 * 商家学习反馈样本事件类型（ADR-0017 T4 / #246）。
 *
 * 样本是「用户对 AI 产出的纠偏 / 核实 / 确认 / 误判」与「常规落库」的最小可追溯记录：
 * 提炼出口只允许写 [MerchantOperatingProfileService.mergeCandidates]，锁定规则与
 * IGNORED 屏蔽项永不被改写或复活。
 */
enum class LearningSampleEvent(val displayName: String) {
    /** 用户编辑修正 AI 活动：记录「AI 原始值 → 用户最终值」差值。高权重。 */
    USER_EDIT_CORRECTION("编辑修正"),

    /** 待核实活动 / 线索核实后补全了缺失的时间 / 场次信息。高权重。 */
    VERIFY_COMPLETED("核实补全"),

    /** 用户直接确认待核实内容无误，未做改动。正向样本。 */
    VERIFY_CONFIRMED("确认无误"),

    /** AI 误判落团后被删除：负样本，引导后续对同类消息执行 SKIP。高权重。 */
    FALSE_POSITIVE_DELETE("误判删除"),

    /** 常规活动落库成功：普通佐证样本，供水位线静默提炼。 */
    ACTIVITY_LANDED("常规落库"),
    ;

    companion object {
        fun fromName(name: String?): LearningSampleEvent =
            entries.firstOrNull { it.name == name } ?: ACTIVITY_LANDED
    }
}

/**
 * AI 产出快照（脱敏后的结构化事实，不含联系人 / 群昵称等原始身份信息）。
 *
 * 编辑修正场景下作为「AI 原始值」一侧落盘；核实 / 误判场景下记录被操作活动的快照。
 */
@Serializable
data class ActivitySnapshot(
    val summary: String? = null,
    val openAtEpochMillis: Long? = null,
    val cutoffAtEpochMillis: Long? = null,
    val pickupAtEpochMillis: Long? = null,
    val mealDateEpochDay: Int? = null,
    val mealSlot: String? = null,
    val pickupPointRaw: String? = null,
    val tags: List<String> = emptyList(),
    val timeSource: String? = null,
)

/**
 * 商家学习反馈样本（领域模型）。
 *
 * @param eventType 事件类型，见 [LearningSampleEvent]。
 * @param aiSnapshot AI 原始快照；核实补全 / 确认无误时记录被核实活动的识别结果。
 * @param finalSummary 用户最终值或原文摘要（编辑修正后的摘要 / 误判活动摘要 / 落团摘要）。
 * @param diffSummary 差值说明（编辑修正：改了哪些字段；其余事件可空）。
 * @param highWeight 高权重样本：经短防抖快速触发该商家单店增量提炼。
 * @param consumed 是否已被提炼消费；未配置模型 / 离线时样本保留、不置消费标记。
 */
data class MerchantLearningSample(
    val id: String,
    val merchantId: String,
    val eventType: LearningSampleEvent,
    val aiSnapshot: ActivitySnapshot,
    val finalSummary: String?,
    val diffSummary: String?,
    val highWeight: Boolean,
    val consumed: Boolean,
    val createdAtEpochMillis: Long,
    val updatedAtEpochMillis: Long,
)
