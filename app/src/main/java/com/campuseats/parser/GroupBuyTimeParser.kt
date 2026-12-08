package com.campuseats.parser

import com.campuseats.core.Clock
import java.time.LocalDate
import java.time.DayOfWeek

/**
 * 解析出的候选场次（纯 Kotlin，零 Android 依赖）。
 *
 * @param dateEpochDay 目标日期（epoch day）；[openMinuteOfDay] / [cutoffMinuteOfDay] / [pickupMinuteOfDay] 为当日分钟数。
 * @param hasExplicitDate 文本是否给出了明确日期表达式（含相对日期与星期）。
 * @param hasSpecificTime 是否解析出具体时刻（几点几分）。
 */
data class ParsedSlot(
    val dateEpochDay: Long,
    val openMinuteOfDay: Int? = null,
    val cutoffMinuteOfDay: Int? = null,
    val pickupMinuteOfDay: Int? = null,
    val bucket: TimeBucket = TimeBucket.ALL_DAY,
    val hasExplicitDate: Boolean = false,
    val hasSpecificTime: Boolean = false,
)

/**
 * L1 中文时间表达式解析（ADR-0002：纯 Kotlin 规则主干，可 JVM 直跑）。
 *
 * 支持：`12月8日`、`12.8`、`明天 / 明日 / 后天`、`周二下午团`、`11:30—11:45`、`11点40`、`11点半`、
 * 早 / 午 / 下午 / 晚 时段词；单段文本或排期图按行拆出 1..N 个候选时间节点。
 */
object GroupBuyTimeParser {

    private val MONTH_DAY = Regex("""(\d{1,2})\s*月\s*(\d{1,2})\s*[日号]?""")
    private val DOT_DAY = Regex("""(?<!\d)(\d{1,2})[./-](\d{1,2})(?!\d)""")
    private val WEEKDAY = Regex("""(?:周|星期)([一二三四五六日天])""")
    private val RANGE_TIME = Regex(
        """(\d{1,2})\s*[:：点]\s*(\d{1,2})?\s*[—\-~至到]\s*(\d{1,2})\s*[:：点]\s*(\d{1,2})?"""
    )
    private val SINGLE_TIME = Regex(
        """(\d{1,2})\s*[:：点]\s*(半|\d{1,2})?\s*分?"""
    )

    private val WEEKDAY_NUMBER = mapOf(
        "一" to DayOfWeek.MONDAY,
        "二" to DayOfWeek.TUESDAY,
        "三" to DayOfWeek.WEDNESDAY,
        "四" to DayOfWeek.THURSDAY,
        "五" to DayOfWeek.FRIDAY,
        "六" to DayOfWeek.SATURDAY,
        "日" to DayOfWeek.SUNDAY,
        "天" to DayOfWeek.SUNDAY,
    )

    /** 解析整段文本，按行拆出候选场次；无任何时间线索时返回空列表。 */
    fun parse(text: String, clock: Clock): List<ParsedSlot> {
        val today = clock.today()
        val lines = text.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }
        val slots = mutableListOf<ParsedSlot>()
        for (line in lines) {
            parseLine(line, today)?.let { slots += it }
        }
        return slots.distinct()
    }

    private fun parseLine(line: String, today: LocalDate): ParsedSlot? {
        val dateResult = resolveDate(line, today)
        val date = dateResult?.date ?: today
        val explicitDate = dateResult?.explicit == true
        val evening = containsAny(line, "晚上", "今晚", "晚", "傍晚")

        val range = RANGE_TIME.find(line)
        var openMinute: Int? = null
        var cutoffMinute: Int? = null
        var pickupMinute: Int? = null
        var specificTime = false

        if (range != null) {
            val first = minuteOf(range.groupValues[1], range.groupValues[2], evening)
            val second = minuteOf(range.groupValues[3], range.groupValues[4], evening)
            if (first != null && second != null) {
                // `11:30—11:45` 这类区间：前段记为开团时刻，后段记为取餐时刻。
                openMinute = first
                pickupMinute = second
                specificTime = true
            }
        } else {
            val match = SINGLE_TIME.find(line) ?: return nullIfNoClue(line, date, explicitDate)
            val minute = minuteOf(match.groupValues[1], match.groupValues[2], evening) ?: return null
            specificTime = true
            when {
                containsAny(line, "截单", "截止", "停接", "截团") -> cutoffMinute = minute
                containsAny(line, "取餐", "自取", "自提", "拿餐", "取货") -> pickupMinute = minute
                containsAny(line, "开团", "开啦", "下单", "报名", "参团", "开售") -> openMinute = minute
                else -> pickupMinute = minute
            }
        }

        val bucket = resolveBucket(line, openMinute ?: cutoffMinute ?: pickupMinute)
        return ParsedSlot(
            dateEpochDay = date.toEpochDay(),
            openMinuteOfDay = openMinute,
            cutoffMinuteOfDay = cutoffMinute,
            pickupMinuteOfDay = pickupMinute,
            bucket = bucket,
            hasExplicitDate = explicitDate,
            hasSpecificTime = specificTime,
        )
    }

    private fun nullIfNoClue(
        line: String,
        date: LocalDate,
        explicitDate: Boolean,
    ): ParsedSlot? {
        // 只有时段词（如「明天中午菜单」「下午团」）而无具体时刻时，仍保留一个仅带日期/桶的场次。
        val bucket = resolveBucket(line, null)
        if (!explicitDate && bucket == TimeBucket.ALL_DAY) return null
        return ParsedSlot(
            dateEpochDay = date.toEpochDay(),
            bucket = bucket,
            hasExplicitDate = explicitDate,
            hasSpecificTime = false,
        )
    }

    private data class DateResolution(val date: LocalDate, val explicit: Boolean)

    private fun resolveDate(line: String, today: LocalDate): DateResolution? {
        MONTH_DAY.find(line)?.let { m ->
            val month = m.groupValues[1].toIntOrNull() ?: return null
            val day = m.groupValues[2].toIntOrNull() ?: return null
            if (month !in 1..12 || day !in 1..31) return null
            var year = today.year
            var date = LocalDate.of(year, month, day)
            if (date.isBefore(today)) date = LocalDate.of(year + 1, month, day)
            return DateResolution(date, explicit = true)
        }
        DOT_DAY.find(line)?.let { m ->
            val month = m.groupValues[1].toIntOrNull() ?: return null
            val day = m.groupValues[2].toIntOrNull() ?: return null
            if (month !in 1..12 || day !in 1..31) return null
            var year = today.year
            var date = LocalDate.of(year, month, day)
            if (date.isBefore(today)) date = LocalDate.of(year + 1, month, day)
            return DateResolution(date, explicit = true)
        }
        WEEKDAY.find(line)?.let { m ->
            val target = WEEKDAY_NUMBER[m.groupValues[1]] ?: return null
            val todayDow = today.dayOfWeek
            val delta = (target.value - todayDow.value + 7) % 7
            return DateResolution(today.plusDays(delta.toLong()), explicit = true)
        }
        when {
            containsAny(line, "明天", "明日") -> return DateResolution(today.plusDays(1), explicit = true)
            containsAny(line, "后天") -> return DateResolution(today.plusDays(2), explicit = true)
            containsAny(line, "今天", "今日", "今晚") -> return DateResolution(today, explicit = true)
        }
        return null
    }

    private fun resolveBucket(line: String, minuteOfDay: Int?): TimeBucket {
        when {
            containsAny(line, "早上", "早晨", "早餐", "早") -> return TimeBucket.MORNING
            containsAny(line, "中午", "午餐", "午饭", "午") -> return TimeBucket.NOON
            containsAny(line, "下午") -> return TimeBucket.NOON
            containsAny(line, "晚上", "晚", "傍晚") -> return TimeBucket.EVENING
        }
        return TimeBucket.ofMinuteOfDay(minuteOfDay)
    }

    private fun minuteOf(hourText: String, minuteText: String?, evening: Boolean): Int? {
        var hour = hourText.toIntOrNull() ?: return null
        if (hour !in 0..23) return null
        // `今晚6点半` 这类晚间 12 小时制表述：1..11 点推断为下午 +12。
        if (evening && hour in 1..11) hour += 12
        val minute = when (minuteText) {
            null -> 0
            "半" -> 30
            else -> minuteText.toIntOrNull() ?: return null
        }
        if (minute !in 0..59) return null
        return hour * 60 + minute
    }

    private fun containsAny(text: String, vararg keywords: String): Boolean =
        keywords.any { text.contains(it) }
}
