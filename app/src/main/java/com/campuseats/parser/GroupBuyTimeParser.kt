package com.campuseats.parser

import com.campuseats.core.Clock
import com.campuseats.storage.MealSlotTimeGuard
import com.campuseats.storage.toMealSlot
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
    /** 产出该候选的原文分句片段，便于 Chip 回溯来源。 */
    val rawText: String = "",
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
        """([0-9]{1,2}|[零一二两三四五六七八九十]{1,3})\s*[:：点时]\s*([0-9]{1,2}|半|[零一二三四五六七八九十]{1,2})?\s*[—\-~至到]\s*([0-9]{1,2}|[零一二两三四五六七八九十]{1,3})\s*[:：点时]\s*([0-9]{1,2}|半|[零一二三四五六七八九十]{1,2})?"""
    )
    private val SINGLE_TIME = Regex(
        """([0-9]{1,2}|[零一二两三四五六七八九十]{1,3})\s*[:：点时]\s*(半|[0-9]{1,2}|[零一二三四五六七八九十]{1,2})?\s*分?"""
    )
    private val CLAUSE_DELIMITERS = Regex("[，,；;、。!?！？]")

    /** 紧邻这些单位的数字是金额 / 份数 / 人数 / 倒计时，不构成月日候选。 */
    private val NON_DATE_UNIT_PREFIX = Regex("""^(?:元|块|¥|￥|份|人|个|盒|斤|两|分钟|秒)""")

    /** 餐段复合名词含「下午 / 午」字样，判断 12 小时制时段移位时需先屏蔽，避免把上午截团误移到夜间。 */
    private val MEAL_SLOT_NOUNS = Regex("""下午餐|下午茶""")
    private val OPEN_KEYWORDS = arrayOf("开团", "开订", "开啦", "下单", "报名", "参团", "开售", "开始接龙")
    private val CUTOFF_KEYWORDS = arrayOf(
        "截团", "截单", "截止", "停接",
        "停止接龙", "停止接单", "停止报名", "截止报名",
        "前下单", "前可下单", "前接龙", "前可接龙", "前报名",
    )
    private val ADJACENT_PM_MARKER = Regex("""(?:下午|晚上|今晚|傍晚|晚间|晚)\s*$""")

    /** 凌晨 / 半夜等明确夜间早段语境；出现时保留 00:00–06:00 时刻，不再防呆丢弃。 */
    private val DAWN_MARKERS = arrayOf("凌晨", "半夜", "凌晨半", "清晨", "拂晓")

    /** 明确上午语境：1..5 点不按午后消息发送时段顺延到下午。 */
    private val MORNING_MARKERS = arrayOf("上午", "早上", "早晨", "早餐", "早")

    /** 未明示凌晨语境时需要防呆的异常早段（00:00–05:59）。 */
    private const val DAWN_END_MINUTE = 6 * 60

    private val CN_DIGITS = mapOf(
        '零' to 0,
        '一' to 1,
        '二' to 2,
        '两' to 2,
        '三' to 3,
        '四' to 4,
        '五' to 5,
        '六' to 6,
        '七' to 7,
        '八' to 8,
        '九' to 9,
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

    /** 解析整段文本，按行再按分句拆出全部候选场次；无任何时间线索时返回空列表。 */
    fun parse(text: String, clock: Clock): List<ParsedSlot> {
        val today = clock.today()
        val sendZdt = clock.nowInstant().atZone(clock.zoneId())
        val sendMinuteOfDay = sendZdt.hour * 60 + sendZdt.minute
        val clauses = text.lineSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .flatMap { line ->
                line.split(CLAUSE_DELIMITERS).map { it.trim() }.filter { it.isNotEmpty() }
            }
            .toList()
        // 整条通知里出现的第一个明确日期作为缺日期分句的归属锚点；
        // 分句自身带明确日期时优先用自身，锚点只补缺，不静默落到通知当天。
        val anchor = clauses.firstNotNullOfOrNull { resolveDate(it, today)?.date }
        val rawParsed = clauses.flatMap { clause -> parseClause(clause, today, anchor, sendMinuteOfDay) }
        val explicitBucketsByDay = rawParsed
            .mapNotNull { item -> item.explicitBucket?.let { item.slot.dateEpochDay to it } }
            .groupBy({ it.first }, { it.second })
            .mapValues { (_, buckets) -> buckets.distinct().singleOrNull() }
        val slots = rawParsed.map { item ->
            val slot = item.slot
            val inherited = if (item.explicitBucket == null &&
                slot.cutoffMinuteOfDay != null &&
                slot.openMinuteOfDay == null &&
                slot.pickupMinuteOfDay == null
            ) {
                explicitBucketsByDay[slot.dateEpochDay]
            } else {
                null
            }
            val resolved = if (inherited != null) slot.copy(bucket = inherited) else slot
            sanitizeRejectedPickup(resolved, item.explicitDawn)
        }
        return slots.distinct()
    }

    /** 硬拦截与餐段倒挂的取餐时刻；凌晨早段仅在原文未明示夜间语境时丢弃。保留其余字段，不据此估算截单。 */
    private fun sanitizeRejectedPickup(slot: ParsedSlot, explicitDawn: Boolean): ParsedSlot {
        val pickup = slot.pickupMinuteOfDay ?: return slot
        val slotKind = slot.bucket.toMealSlot()
        val inverted = MealSlotTimeGuard.isPickupInverted(slotKind, pickup)
        val dawnGhost = !explicitDawn && MealSlotTimeGuard.isDawn(pickup)
        if (!inverted && !dawnGhost) return slot
        return slot.copy(pickupMinuteOfDay = null)
    }

    private data class ClauseSlot(
        val slot: ParsedSlot,
        val explicitBucket: TimeBucket?,
        val explicitDawn: Boolean,
    )

    private fun parseClause(
        clause: String,
        today: LocalDate,
        anchor: LocalDate?,
        sendMinuteOfDay: Int,
    ): List<ClauseSlot> {
        val dateResult = resolveDate(clause, today)
        val date = dateResult?.date ?: anchor ?: today
        val explicitDate = dateResult?.explicit == true
        val explicitBucket = explicitBucketOf(clause)
        val explicitDawn = containsAny(clause, *DAWN_MARKERS)

        val range = RANGE_TIME.find(clause)
        if (range != null) {
            val first = minuteOf(range.groupValues[1], range.groupValues[2], clause, range.range.first, sendMinuteOfDay)
            val secondStart = range.groups[3]?.range?.first ?: range.range.first
            val second = minuteOf(range.groupValues[3], range.groupValues[4], clause, secondStart, sendMinuteOfDay)
            if (first != null && second != null) {
                val cutoff = containsAny(clause, *CUTOFF_KEYWORDS)
                val pickup = containsAny(clause, "配送", "派送", "送达", "取餐", "自取", "自提", "拿餐", "取货")
                val opening = containsAny(clause, *OPEN_KEYWORDS)
                val bucket = resolveBucket(clause, first)
                return listOf(
                    ClauseSlot(
                        ParsedSlot(
                            dateEpochDay = date.toEpochDay(),
                            openMinuteOfDay = first.takeIf { opening || (!cutoff && !pickup) },
                            cutoffMinuteOfDay = second.takeIf { cutoff },
                            pickupMinuteOfDay = second.takeUnless { cutoff },
                            bucket = bucket,
                            hasExplicitDate = explicitDate,
                            hasSpecificTime = true,
                            rawText = clause,
                        ),
                        explicitBucket = explicitBucket,
                        explicitDawn = explicitDawn,
                    ),
                )
            }
        }

        val matches = SINGLE_TIME.findAll(clause).toList()
        if (matches.isEmpty()) {
            return listOfNotNull(
                nullIfNoClue(clause, date, explicitDate)?.let {
                    ClauseSlot(it, explicitBucket = explicitBucket, explicitDawn = explicitDawn)
                },
            )
        }
        return matches.mapNotNull { match ->
            buildSingleSlot(match, clause, date, explicitDate, sendMinuteOfDay)?.let {
                ClauseSlot(it, explicitBucket = explicitBucket, explicitDawn = explicitDawn)
            }
        }
    }

    private fun buildSingleSlot(
        match: MatchResult,
        clause: String,
        date: LocalDate,
        explicitDate: Boolean,
        sendMinuteOfDay: Int,
    ): ParsedSlot? {
        val minute = minuteOf(match.groupValues[1], match.groupValues[2], clause, match.range.first, sendMinuteOfDay) ?: return null
        var openMinute: Int? = null
        var cutoffMinute: Int? = null
        var pickupMinute: Int? = null
        when {
            containsAny(clause, *CUTOFF_KEYWORDS) -> cutoffMinute = minute
            containsAny(clause, "取餐", "自取", "自提", "拿餐", "取货") -> pickupMinute = minute
            containsAny(clause, *OPEN_KEYWORDS) -> openMinute = minute
            else -> pickupMinute = minute
        }
        val bucket = resolveBucket(clause, openMinute ?: cutoffMinute ?: pickupMinute)
        return ParsedSlot(
            dateEpochDay = date.toEpochDay(),
            openMinuteOfDay = openMinute,
            cutoffMinuteOfDay = cutoffMinute,
            pickupMinuteOfDay = pickupMinute,
            bucket = bucket,
            hasExplicitDate = explicitDate,
            hasSpecificTime = true,
            rawText = clause,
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
            rawText = line,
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
        // 点 / 斜杠 / 连字符月日：先剔除时段区间（如「11:10-11:50」），避免区间连字符被当成月日；
        // 紧邻金额、份数、人数、倒计时等单位的数字属于价量信息，不参与月日推断。
        DOT_DAY.find(stripClockRanges(line))?.let { m ->
            val month = m.groupValues[1].toIntOrNull() ?: return null
            val day = m.groupValues[2].toIntOrNull() ?: return null
            if (month !in 1..12 || day !in 1..31) return null
            if (followsNonDateUnit(line, m.value)) return null
            if (line.substringBefore(m.value).trimEnd().lastOrNull() in listOf('¥', '￥')) return null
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
            containsAny(line, "明天", "明日", "明晚", "明早") -> return DateResolution(today.plusDays(1), explicit = true)
            containsAny(line, "后天") -> return DateResolution(today.plusDays(2), explicit = true)
            containsAny(line, "今天", "今日", "今晚") -> return DateResolution(today, explicit = true)
        }
        return null
    }

    private fun explicitBucketOf(line: String): TimeBucket? {
        // 「上午」含「午」字但不代表午餐餐段，先屏蔽避免截单前缀误判成 NOON 而阻断跨句继承。
        val sanitized = line.replace("上午", " ")
        return when {
            containsAny(sanitized, "早上", "早晨", "早餐", "早") -> TimeBucket.MORNING
            // 「下午」含「午」字，必须先于「午」判断，避免「下午团 / 下午配送」被误归入午餐档。
            containsAny(sanitized, "下午") -> TimeBucket.EVENING
            containsAny(sanitized, "中午", "午餐", "午饭", "午") -> TimeBucket.NOON
            containsAny(sanitized, "晚上", "晚", "傍晚") -> TimeBucket.EVENING
            else -> null
        }
    }

    private fun resolveBucket(line: String, minuteOfDay: Int?): TimeBucket =
        explicitBucketOf(line) ?: TimeBucket.ofMinuteOfDay(minuteOfDay)

    private fun minuteOf(
        hourText: String,
        minuteText: String?,
        periodText: String,
        matchStartIndex: Int = periodText.length,
        sendMinuteOfDay: Int? = null,
    ): Int? {
        var hour = parseNumeric(hourText) ?: return null
        if (hour !in 0..23) return null
        // 12 小时制时段词：先屏蔽「下午餐 / 下午茶」等餐段名词，再检查 下午 / 晚上 / 傍晚 / 今晚；
        // 截团词可在时刻前后。仅当时刻紧邻明确 PM 标记时移位（如「下午3点截单」）。
        val maskedPeriodText = MEAL_SLOT_NOUNS.replace(periodText, " ")
        val prefix = periodText.substring(0, matchStartIndex.coerceIn(0, periodText.length))
        val maskedPrefix = MEAL_SLOT_NOUNS.replace(prefix, " ")
        val hasCutoff = containsAny(periodText, *CUTOFF_KEYWORDS)
        val hasAdjacentPm = ADJACENT_PM_MARKER.containsMatchIn(maskedPrefix)
        val allowPmShift = !hasCutoff || hasAdjacentPm
        val isEvening = containsAny(maskedPeriodText, "晚上", "今晚", "晚", "傍晚", "下午")
        val isNoon = containsAny(maskedPeriodText, "中午", "午餐", "午饭")
        val isMorning = containsAny(maskedPeriodText, *MORNING_MARKERS)
        val explicitDawn = containsAny(maskedPeriodText, *DAWN_MARKERS)
        if (hour in 1..11 && isEvening && allowPmShift) hour += 12
        if (hour in 1..6 && isNoon) hour += 12
        val minute = when {
            minuteText.isNullOrBlank() -> 0
            minuteText == "半" -> 30
            else -> parseNumeric(minuteText) ?: return null
        }
        if (minute !in 0..59) return null
        // 凌晨防呆：原文未明示「凌晨 / 半夜」时，1..5 点的口语时刻不得落出 00:00–06:00 倒挂时刻；
        // 有午后 / 中午语境或消息在午后送达时顺延到下午，仍无上下文则丢弃该异常时刻。
        if (!explicitDawn && hour in 1..5 && hour * 60 + minute < DAWN_END_MINUTE) {
            val sentPm = sendMinuteOfDay != null && sendMinuteOfDay >= 13 * 60
            val periodAllowsPm = isEvening || isNoon
            if (!isMorning && (periodAllowsPm || sentPm)) {
                hour += 12
            } else {
                return null
            }
        }
        return hour * 60 + minute
    }

    /** 阿拉伯数字或中文数字（一 ~ 九十九）转 int。 */
    internal fun parseNumeric(raw: String): Int? {
        val text = raw.trim()
        if (text.isEmpty()) return null
        text.toIntOrNull()?.let { return it }
        if (text == "十") return 10
        if ("十" in text) {
            val parts = text.split("十", limit = 2)
            val tens = if (parts[0].isEmpty()) 1 else CN_DIGITS[parts[0].first()] ?: return null
            val ones = if (parts.size > 1 && parts[1].isNotEmpty()) {
                CN_DIGITS[parts[1].first()] ?: return null
            } else {
                0
            }
            if (text.count { it == '十' } > 1) return null
            return tens * 10 + ones
        }
        if (text.length == 1) return CN_DIGITS[text.first()]
        return null
    }

    /** 剔除时段区间片段，避免区间内的连字符被月日正则二次命中。 */
    private fun stripClockRanges(text: String): String = RANGE_TIME.replace(text, " ")

    /** 月日候选的后随字符是价量 / 人数 / 倒计时单位时，该数字不是日期。 */
    private fun followsNonDateUnit(text: String, match: String): Boolean {
        val following = text.substringAfter(match).trimStart()
        return NON_DATE_UNIT_PREFIX.containsMatchIn(following)
    }

    private fun containsAny(text: String, vararg keywords: String): Boolean =
        keywords.any { text.contains(it) }
}
