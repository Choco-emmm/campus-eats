package com.campuseats.storage

import java.time.LocalDate
import java.time.format.DateTimeFormatter

/**
 * 首页团餐汇总的纯判定规则：「现在可订」与「待取餐」两套准入彼此正交。
 *
 * 可订状态（[BookingState]）描述活动是否还在接单；开团处置（[GroupBuyDisposition]）
 * 描述用户个人行动决定。待取餐提示只跟随处置，不被可订状态或停接标记挡住。
 */
object HomeGroupSummary {

    /** 首页「现在可订」准入：校园团餐形态、未停接、尚未到开订时刻、用餐日不早于今天。 */
    fun isHomeBookable(activity: GroupBuyActivity, todayEpochDay: Long, nowEpochMillis: Long): Boolean {
        if (activity.activityMode != GroupBuyActivityMode.CAMPUS_GROUP_MEAL) return false
        if (activity.isClosed) return false
        if (activity.bookingState == BookingState.CLOSED) return false
        activity.openAtEpochMillis?.let { if (it > nowEpochMillis) return false }
        val mealDay = activity.mealDateEpochDay ?: return false
        if (mealDay < todayEpochDay) return false
        return true
    }

    /** 待取餐：归属「已跟团」活动的订单；活动停接 / 关闭不影响该提示。 */
    fun isPendingPickup(order: GroupBuyOrder, activity: GroupBuyActivity?): Boolean =
        activity != null && activity.disposition == GroupBuyDisposition.JOINED

    /** 用餐日卡片文案：今天 / 明天 / M月d日。 */
    fun mealDayLabel(epochDay: Long, todayEpochDay: Long): String {
        return when (epochDay - todayEpochDay) {
            0L -> "今天"
            1L -> "明天"
            else -> LocalDate.ofEpochDay(epochDay).format(DateTimeFormatter.ofPattern("M月d日"))
        }
    }
}
