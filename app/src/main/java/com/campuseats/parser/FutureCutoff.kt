package com.campuseats.parser

import com.campuseats.core.Clock
import java.time.LocalDate
import java.time.ZoneId

/**
 * 绝对未来截单预告判定（纯 Kotlin，零 Android 依赖）。
 *
 * 识别「今晚 12 点截单啦」「明天上午 10 点截团」「16:10 后停止接龙」「X 点截止」这类
 * 带明确截单时刻的通知；相对倒计时（「还有 N 分钟截单」）走 [CountdownCutoffDetector] 既有链路，
 * 本判定只覆盖绝对时刻预告。
 *
 * 本地编排与展示层停接分类共用同一套结构判定，保证截单更新线索不会被渲染成停接线索。
 */
object FutureCutoffDetector {

    /** 命中的未来截单预告：[atEpochMillis] 严格晚于注入时钟的当前时刻。 */
    data class FutureCutoff(
        val atEpochMillis: Long,
        val slot: ParsedSlot,
    )

    /** 截单触发短语（含以开放名词收尾的停接表述）。 */
    private val cutoffPhrases = listOf(
        "截单", "截团", "截止", "停接",
        "停止接龙", "停止接单", "停止报名", "截止报名",
    )

    /** 时刻表达式（12:10 / 12点 / 十二点半 / 16:10 后）。 */
    private val timeExpression = Regex(
        """([0-9]{1,2}|[零一二两三四五六七八九十]{1,3})\s*[:：点时]\s*(半|[0-9]{1,2}|[零一二三四五六七八九十]{1,2})?\s*分?"""
    )

    /** 正文是否携带一个绝对截单时刻（结构判定，不校验早晚；展示层分类复用此口径）。 */
    fun hasCutoffMoment(text: String): Boolean =
        cutoffPhrases.any { text.contains(it) } && timeExpression.containsMatchIn(text)

    /**
     * 解析严格晚于当前时刻的未来截单预告；无绝对未来截单时刻返回 null。
     * 多个候选时刻并存时取最晚的截单时刻。
     */
    fun detect(text: String, clock: Clock): FutureCutoff? {
        val slots = GroupBuyTimeParser.parse(text, clock)
        val now = clock.nowEpochMillis()
        val future = slots
            .filter { it.cutoffMinuteOfDay != null }
            .mapNotNull { slot -> slot to instantOf(slot, clock.zoneId()) }
            .filter { (_, instant) -> instant > now }
            .maxByOrNull { (_, instant) -> instant }
            ?: return null
        return FutureCutoff(future.second, future.first)
    }

    private fun instantOf(slot: ParsedSlot, zone: ZoneId): Long {
        val minute = slot.cutoffMinuteOfDay ?: return 0L
        return LocalDate.ofEpochDay(slot.dateEpochDay)
            .atTime((minute / 60).coerceIn(0, 23), (minute % 60).coerceIn(0, 59))
            .atZone(zone).toInstant().toEpochMilli()
    }
}
