package com.campuseats.taste

import com.campuseats.storage.AiInferredProfile

/**
 * 冷启动与水位线判断结果：[coldStart] 时跳过长期提炼；[eligible] 仅代表前台可提示，
 * 是否真正发起调用仍由用户在前台确认或手动点击触发。
 */
data class DistillGate(
    val validRecordCount: Int,
    val coldStart: Boolean,
    val eligible: Boolean,
    val newSinceLastDistill: Int,
)

/**
 * 提炼触发闸门：只做确定性判断，不发起任何网络调用。
 *
 * - 有效记录不足 [COLD_START_MIN_RECORDS] 条：冷启动，不调用长期提炼；
 * - 达到水位线：距上次提炼新增 ≥ [WATERMARK_NEW_RECORDS] 条，
 *   或新增 ≥ [WATERMARK_NEW_RECORDS_LOW] 条且距上次提炼 ≥ [WATERMARK_MIN_DAYS] 天。
 */
object TasteDistillGate {

    const val COLD_START_MIN_RECORDS = 10
    const val WATERMARK_NEW_RECORDS = 8
    const val WATERMARK_NEW_RECORDS_LOW = 3
    const val WATERMARK_MIN_DAYS = 14

    private const val DAY_MILLIS = 86_400_000L

    fun evaluate(
        validRecordCount: Int,
        ai: AiInferredProfile,
        now: Long,
    ): DistillGate {
        val coldStart = validRecordCount < COLD_START_MIN_RECORDS
        val newSince = (validRecordCount - ai.distilledRecordCount).coerceAtLeast(0)
        val daysSinceLast = ai.lastDistilledAtEpochMillis?.let { (now - it) / DAY_MILLIS }
        val reachedWatermark = newSince >= WATERMARK_NEW_RECORDS ||
            (newSince >= WATERMARK_NEW_RECORDS_LOW &&
                daysSinceLast != null &&
                daysSinceLast >= WATERMARK_MIN_DAYS)
        return DistillGate(
            validRecordCount = validRecordCount,
            coldStart = coldStart,
            eligible = !coldStart && reachedWatermark,
            newSinceLastDistill = newSince,
        )
    }
}
