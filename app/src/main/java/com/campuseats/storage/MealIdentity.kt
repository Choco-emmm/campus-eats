package com.campuseats.storage

import java.time.Instant
import java.time.ZoneId

/**
 * 校园团餐用餐段：午餐 / 晚餐（ADR-0014）。与用餐记录的六档餐段解耦，
 * 团餐场次只按午 / 晚归场；null 表示归属含糊，保留待人工核实，不静默猜测。
 */
enum class CampusMealSlot(val displayName: String) {
    LUNCH("午餐"),
    DINNER("晚餐"),
    ;

    companion object {
        /** 旧库 / 旧备份缺字段或枚举名非法时回退 null，不强行归场。 */
        fun fromName(name: String?): CampusMealSlot? = entries.firstOrNull { it.name == name }
    }
}

/**
 * 活动接受预订状态：与「开团处置」（用户个人行动决定）正交，互不覆盖。
 * - [ACCEPTING] 明确正在接单；截单时刻可以留空，界面以群通知口径展示。
 * - [CLOSED] 已停接 / 满员，不再接单。
 * - [UNKNOWN] 归属含糊的历史活动或尚未核实状态，保留可人工补充。
 */
enum class BookingState(val displayName: String) {
    ACCEPTING("正在接单"),
    CLOSED("已停接"),
    UNKNOWN("状态待核实"),
    ;

    companion object {
        /** 旧库 / 旧备份缺字段或枚举名非法时回退 [UNKNOWN]（含糊保留），不默认成正在接单。 */
        fun fromName(name: String?): BookingState = entries.firstOrNull { it.name == name } ?: UNKNOWN
    }
}

/**
 * 场次归属推演：按实际用餐日归场，而不是通知日 + 13:00 分界。
 * 取餐时刻优先，其次截单时刻，最后开团时刻——前晚开订次日午餐时，
 * 开团时刻落在前一晚，仍按次日取餐 / 截单时刻记到次日午餐。
 */
object MealIdentity {

    /** 用餐日（本地时区 epoch day）；三段时刻都缺失时返回 null（含糊保留）。 */
    fun mealDateEpochDay(
        openAt: Long?,
        cutoffAt: Long?,
        pickupAt: Long?,
        zone: ZoneId,
    ): Long? {
        val anchor = pickupAt ?: cutoffAt ?: openAt ?: return null
        return Instant.ofEpochMilli(anchor).atZone(zone).toLocalDate().toEpochDay()
    }

    /** 用餐段推演：沿用每日 13:00 分界；三段时刻都缺失时返回 null。 */
    fun mealSlot(
        openAt: Long?,
        cutoffAt: Long?,
        pickupAt: Long?,
        zone: ZoneId,
    ): CampusMealSlot? {
        val anchor = pickupAt ?: cutoffAt ?: openAt ?: return null
        val zdt = Instant.ofEpochMilli(anchor).atZone(zone)
        val minuteOfDay = zdt.hour * 60 + zdt.minute
        return if (minuteOfDay < MealSession.SESSION_BOUNDARY_MINUTE) {
            CampusMealSlot.LUNCH
        } else {
            CampusMealSlot.DINNER
        }
    }
}
