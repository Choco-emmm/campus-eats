package com.campuseats.storage

import kotlinx.serialization.Serializable
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

/** 预订窗口重复节奏：每天 / 每周指定星期 / 每月指定日期。 */
@Serializable
enum class BookingRepeat {
    /** 每天重复。 */
    DAILY,

    /** 按 [BookingWindowRule.weekDays] 指定的星期重复。 */
    WEEKLY,

    /** 按 [BookingWindowRule.monthDays] 指定的日期重复。 */
    MONTHLY,
}

/**
 * 单个餐段的常用预订窗口：开订时刻 → 截单时刻（当日分钟数 0..1439），供通知归属场次时辅助定位。
 *
 * @param openMinuteOfDay 开订时刻（当日分钟数）；null 表示该餐段未配置窗口。
 * @param cutoffMinuteOfDay 截单时刻（当日分钟数）；null 表示该餐段未配置窗口。
 * @param openDayOffset 开订相对用餐日提前的天数：0 当日开订；1 前一日傍晚开订（跨午夜午餐）；
 *   2.. 提前数天的周订团餐。开订时刻晚于截单时刻时同样按跨午夜处理。
 */
@Serializable
data class MealBookingWindow(
    val openMinuteOfDay: Int? = null,
    val cutoffMinuteOfDay: Int? = null,
    val openDayOffset: Int = 0,
) {
    /** 两个时刻都齐备才算已配置；任一为空表示窗口已清空。 */
    val isConfigured: Boolean
        get() = openMinuteOfDay != null && cutoffMinuteOfDay != null

    companion object {
        /** 解析 `HH:mm` 为当日分钟数；非法输入返回 null。 */
        fun parseMinute(text: String): Int? {
            val parts = text.trim().split(":")
            if (parts.size != 2) return null
            val hour = parts[0].toIntOrNull() ?: return null
            val minute = parts[1].toIntOrNull() ?: return null
            if (hour !in 0..23 || minute !in 0..59) return null
            return hour * 60 + minute
        }

        /** 当日分钟数格式化为 `HH:mm`；空值返回空串。 */
        fun formatMinute(minute: Int?): String =
            minute?.let { "%02d:%02d".format(it / 60, it % 60) }.orEmpty()
    }
}

/**
 * 一条常用预订窗口规则：某餐段按固定节奏重复，开订时刻 → 截单时刻，以及可选的常规取餐时刻。
 *
 * @param id 规则稳定标识，供编辑 / 删除定位。
 * @param slot 餐段（早餐 / 午餐 / 晚餐）。
 * @param repeat 重复节奏；默认每天。
 * @param weekDays 每周命中星期（ISO 1=周一 … 7=周日）；仅 [BookingRepeat.WEEKLY] 生效。
 * @param monthDays 每月命中日期（1..31）；仅 [BookingRepeat.MONTHLY] 生效。
 * @param openMinuteOfDay 开订时刻（当日分钟数 0..1439）；null 表示未配置。
 * @param cutoffMinuteOfDay 截单时刻（当日分钟数 0..1439）；null 表示未配置。
 * @param openDayOffset 开订相对用餐日提前的天数：0 当日；1 前一日傍晚；2.. 提前数天。
 *   开订时刻晚于截单时刻时同样按跨午夜处理。
 * @param pickupMinuteOfDay 可选的常规取餐时刻（当日分钟数 0..1439）；null 表示未配置。
 */
@Serializable
data class BookingWindowRule(
    val id: String,
    val slot: CampusMealSlot,
    val repeat: BookingRepeat = BookingRepeat.DAILY,
    val weekDays: List<Int> = emptyList(),
    val monthDays: List<Int> = emptyList(),
    val openMinuteOfDay: Int? = null,
    val cutoffMinuteOfDay: Int? = null,
    val openDayOffset: Int = 0,
    val pickupMinuteOfDay: Int? = null,
    val cutoffDayOffset: Int = 0,
) {
    /** 任一时刻（开订 / 截单 / 常规取餐）已填即算规则已配置。 */
    val isConfigured: Boolean
        get() = openMinuteOfDay != null || cutoffMinuteOfDay != null || pickupMinuteOfDay != null

    /** 相对用餐日零点比较，允许前一晚截单及特殊作息。 */
    fun validatePickupAfterCutoff(): String? {
        val open = openMinuteOfDay?.minus(openDayOffset * 1440L)
        val cutoff = cutoffMinuteOfDay?.minus(cutoffDayOffset * 1440L)
        return when {
            openDayOffset < 0 || cutoffDayOffset < 0 -> "提前天数不能为负数"
            open != null && cutoff != null && open > cutoff -> "开订时刻不能晚于截单时刻"
            cutoff != null && pickupMinuteOfDay != null && cutoff > pickupMinuteOfDay -> "常规取餐时刻不能早于截单时刻"
            open != null && pickupMinuteOfDay != null && open > pickupMinuteOfDay -> "常规取餐时刻不能早于开订时刻"
            else -> null
        }
    }

    fun describeRule(): String = describeRule(this)
}

/** 格式化单条预订窗口规则摘要，含可选常规取餐时刻（` · 取餐 HH:mm`）。 */
fun describeRule(rule: BookingWindowRule): String {
    val open = MealBookingWindow.formatMinute(rule.openMinuteOfDay)
    val cutoff = MealBookingWindow.formatMinute(rule.cutoffMinuteOfDay)
    val pickup = MealBookingWindow.formatMinute(rule.pickupMinuteOfDay)
    return buildString {
        append(rule.slot.displayName)
        if (open.isNotEmpty()) {
            append(' ')
            when (rule.openDayOffset) {
                0 -> {}
                1 -> append("前一天 ")
                else -> append("提前").append(rule.openDayOffset).append("天 ")
            }
            append(open).append(" 开订")
        }
        if (cutoff.isNotEmpty()) {
            append(if (open.isNotEmpty()) " → " else " ")
            if (rule.cutoffDayOffset > 0) append("提前").append(rule.cutoffDayOffset).append("天 ")
            append(cutoff).append(" 截单")
        }
        if (pickup.isNotEmpty()) {
            append(" · 取餐 ").append(pickup)
        }
    }
}

/** 商家规则集合的持久化 JSON 信封；旧库该列存单餐段窗口 JSON，读取时兼容转换。 */
@Serializable
data class BookingWindowRulesEnvelope(
    val rules: List<BookingWindowRule> = emptyList(),
)

/** 旧单餐段窗口转新规则（每天重复），供旧数据 / 草稿兼容转换。 */
internal fun MealBookingWindow.toRule(slot: CampusMealSlot, id: String): BookingWindowRule =
    BookingWindowRule(
        id = id,
        slot = slot,
        repeat = BookingRepeat.DAILY,
        openMinuteOfDay = openMinuteOfDay,
        cutoffMinuteOfDay = cutoffMinuteOfDay,
        openDayOffset = openDayOffset,
    )

/** 把旧午 / 晚两条窗口转换为规则集合；未配置的餐段不产生规则。 */
internal fun legacyRules(
    lunch: MealBookingWindow?,
    dinner: MealBookingWindow?,
): List<BookingWindowRule> = listOfNotNull(
    lunch?.takeIf { it.isConfigured }?.toRule(CampusMealSlot.LUNCH, "legacy-lunch"),
    dinner?.takeIf { it.isConfigured }?.toRule(CampusMealSlot.DINNER, "legacy-dinner"),
)

/** 规则集合按餐段回填旧午 / 晚窗口投影；该餐段无配置规则时返回空窗口。 */
internal fun List<BookingWindowRule>.projection(slot: CampusMealSlot): MealBookingWindow =
    firstOrNull { it.slot == slot && it.isConfigured }
        ?.let { MealBookingWindow(it.openMinuteOfDay, it.cutoffMinuteOfDay, it.openDayOffset) }
        ?: MealBookingWindow()

/**
 * 商家预订窗口 → 用餐日 + 餐段归属推断。
 *
 * 优先级：正文明确给出的用餐日 / 餐段 / 时刻优先于窗口推断；本推断只在正文证据不足时补缺。
 * 两条及以上规则同时覆盖当前时刻（尤其跨午 / 晚餐段）视为归属含糊，保留候选待人工核实，
 * 不静默猜测合并。不同商家的窗口互不影响；独立接龙的合并判定仍由活动作用域负责。
 */
object BookingWindowResolver {

    /** 窗口推断命中的唯一用餐场次。 */
    data class Match(val mealDateEpochDay: Long, val slot: CampusMealSlot)

    /** 归属推断结论：唯一命中 / 多规则歧义保留候选 / 未命中。 */
    sealed interface WindowResolution {
        /** 唯一定位到一场：用餐日 + 餐段都可归属。 */
        data class Unique(val dateEpochDay: Long, val slot: CampusMealSlot) : WindowResolution

        /** 多条规则同时命中，正文不足以消歧；候选保留待人工核实。 */
        data class Ambiguous(val candidates: List<Match>) : WindowResolution

        /** 未配置任何规则，或当前时刻不在任何窗口内。 */
        data object NoMatch : WindowResolution
    }

    /** 兼容旧签名：从旧午 / 晚两条窗口推断。 */
    fun resolve(
        nowMillis: Long,
        zone: ZoneId,
        lunch: MealBookingWindow?,
        dinner: MealBookingWindow?,
    ): Match? = resolve(nowMillis, zone, legacyRules(lunch, dinner))

    /** 规则集合推断；歧义 / 未命中返回 null，保留既有「不静默猜测」口径。 */
    fun resolve(
        nowMillis: Long,
        zone: ZoneId,
        rules: List<BookingWindowRule>,
    ): Match? = when (val resolution = resolveDetailed(nowMillis, zone, rules)) {
        is WindowResolution.Unique -> Match(resolution.dateEpochDay, resolution.slot)
        else -> null
    }

    /** 规则集合推断的详细结论，供调用方区分唯一命中、歧义候选与未命中。 */
    fun resolveDetailed(
        nowMillis: Long,
        zone: ZoneId,
        rules: List<BookingWindowRule>,
    ): WindowResolution {
        val today = Instant.ofEpochMilli(nowMillis).atZone(zone).toLocalDate()
        val matches = rules.mapNotNull { matchFor(it, nowMillis, today, zone) }
        if (matches.isEmpty()) return WindowResolution.NoMatch
        // 午 / 晚多条规则同时命中说明归属含糊，不挑一个静默合并；
        // 同一规则跨多天开订区间重叠时，取最临近的用餐日。
        if (matches.map { it.slot }.distinct().size > 1) {
            return WindowResolution.Ambiguous(matches)
        }
        val unique = matches.maxByOrNull { it.mealDateEpochDay }!!
        return WindowResolution.Unique(unique.mealDateEpochDay, unique.slot)
    }

    private fun matchFor(
        rule: BookingWindowRule,
        nowMillis: Long,
        today: LocalDate,
        zone: ZoneId,
    ): Match? {
        val openMinute = rule.openMinuteOfDay ?: return null
        val cutoffMinute = rule.cutoffMinuteOfDay ?: return null
        // 开订晚于截单视为跨午夜（傍晚开订、次日早晨截单）；显式提前天数优先。
        val explicitOffset = rule.openDayOffset.coerceAtLeast(0)
        val offset = if (explicitOffset > 0) explicitOffset else if (openMinute > cutoffMinute) 1 else 0
        if (rule.cutoffDayOffset !in 0..offset || offset > 14) return null
        if (rule.copy(openDayOffset = offset).validatePickupAfterCutoff() != null) return null
        val earliest = today.plusDays(rule.cutoffDayOffset.toLong())
        val latest = today.plusDays(offset.toLong())
        val now = Instant.ofEpochMilli(nowMillis)
        var matched: LocalDate? = null
        var date = earliest
        while (!date.isAfter(latest)) {
            if (appliesOn(rule, date)) {
                val openInstant = date.minusDays(offset.toLong())
                    .atTime(LocalTime.of(openMinute / 60, openMinute % 60))
                    .atZone(zone).toInstant()
                val cutoffInstant = date.minusDays(rule.cutoffDayOffset.toLong())
                    .atTime(LocalTime.of(cutoffMinute / 60, cutoffMinute % 60))
                    .atZone(zone).toInstant()
                if (!now.isBefore(openInstant) && now.isBefore(cutoffInstant)) {
                    matched = date
                }
            }
            date = date.plusDays(1)
        }
        return matched?.let { Match(it.toEpochDay(), rule.slot) }
    }

    private fun appliesOn(rule: BookingWindowRule, date: LocalDate): Boolean = when (rule.repeat) {
        BookingRepeat.DAILY -> true
        BookingRepeat.WEEKLY -> date.dayOfWeek.value in rule.weekDays
        BookingRepeat.MONTHLY -> date.dayOfMonth in rule.monthDays
    }
}
