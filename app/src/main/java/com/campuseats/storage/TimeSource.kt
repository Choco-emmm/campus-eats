package com.campuseats.storage

/**
 * 时间来源（GLOSSARY.md「时间来源」）：活动开团 / 截单 / 取餐时刻的可信度与权威标记。
 *
 * - [MANUAL] 人工编辑：人工锁定后，AI / 本地规则再次识别都不得覆盖既有时刻；
 *   重新识别只作为候选建议呈现，用户点选确认后仍记为人工。
 * - [LOCAL_RULE] 本地规则解析命中明确时刻。
 * - [AI] AI 识图 / 文本识别预填。
 * - [HISTORY] 沿用同场次历史活动的时刻。
 * - [ESTIMATE] 只能根据邻近时刻推算（如取餐前 30 分估截单）。
 */
enum class TimeSource(val displayName: String) {
    MANUAL("人工"),
    LOCAL_RULE("本地规则"),
    AI("AI 识别"),
    HISTORY("历史沿用"),
    ESTIMATE("估算"),
    ;

    companion object {
        /** 旧备份 / 旧库缺该字段时按人工口径回退；非法枚举名同样回退人工。 */
        fun fromName(name: String?): TimeSource = entries.firstOrNull { it.name == name } ?: MANUAL
    }
}

/** 合并优先级：人工 > 本地规则 > AI > 历史沿用 > 估算（数值越大越权威）。 */
private val TIME_SOURCE_RANK: Map<TimeSource, Int> = mapOf(
    TimeSource.MANUAL to 5,
    TimeSource.LOCAL_RULE to 4,
    TimeSource.AI to 3,
    TimeSource.HISTORY to 2,
    TimeSource.ESTIMATE to 1,
)

/** 人工锁定的时刻不被任何自动来源改写。 */
fun TimeSource.isManuallyLocked(): Boolean = this == TimeSource.MANUAL

/**
 * 合并两个来源：已是人工锁定值则保留；否则取可信度更高的一档。
 * 同级来源按传入值保留，避免无意义抖动。
 */
fun mergeTimeSource(current: TimeSource, incoming: TimeSource): TimeSource =
    if (current.isManuallyLocked()) {
        current
    } else if (TIME_SOURCE_RANK.getValue(incoming) >= TIME_SOURCE_RANK.getValue(current)) {
        incoming
    } else {
        current
    }
