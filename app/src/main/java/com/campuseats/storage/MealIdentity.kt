package com.campuseats.storage

import java.time.Instant
import java.time.ZoneId

/**
 * 校园团餐用餐段：早餐 / 午餐 / 晚餐。与用餐记录的六档餐段解耦，
 * null 表示归属含糊，保留待人工核实，不静默猜测。
 */
enum class CampusMealSlot(val displayName: String) {
    BREAKFAST("早餐"),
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

/**
 * 校园团餐异常时刻硬拦截口径（GLOSSARY.md「开团活动」）：
 * 原文未明示凌晨 / 半夜语境时，00:00–05:59 的早段时刻、午餐取餐晚于 15:00、
 * 晚餐取餐早于 12:00 一律视为倒挂异常，解析 / 历史沿用 / 补全器都不得产出或回填。
 */
object MealSlotTimeGuard {
    /** 凌晨防呆上界：00:00–05:59。 */
    const val DAWN_END_MINUTE = 6 * 60

    /** 午餐取餐允许的最晚时刻边界：晚于 15:00 视为倒挂。 */
    const val LUNCH_PICKUP_LATE_MINUTE = 15 * 60

    /** 晚餐取餐允许的最早时刻边界：早于 12:00 视为倒挂。 */
    const val DINNER_PICKUP_EARLY_MINUTE = 12 * 60

    fun isDawn(minuteOfDay: Int): Boolean = minuteOfDay in 0 until DAWN_END_MINUTE

    /** 取餐时刻与餐段倒挂：午餐过晚 / 晚餐过早。 */
    fun isPickupInverted(slot: CampusMealSlot?, minuteOfDay: Int): Boolean = when (slot) {
        CampusMealSlot.BREAKFAST -> minuteOfDay !in 300..660
        CampusMealSlot.LUNCH -> minuteOfDay > LUNCH_PICKUP_LATE_MINUTE
        CampusMealSlot.DINNER -> minuteOfDay < DINNER_PICKUP_EARLY_MINUTE
        null -> false
    }

    /** 取餐时刻是否属于应硬拦截的异常时刻（凌晨或跨餐段倒挂）。 */
    fun isRejectedPickup(slot: CampusMealSlot?, minuteOfDay: Int): Boolean =
        isDawn(minuteOfDay) || isPickupInverted(slot, minuteOfDay)
}
