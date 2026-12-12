package com.campuseats.storage

/**
 * 场次身份键，按活动形态分支：
 * - 校园团餐：`merchantId + 用餐日 + 餐段 + bookingKey`；
 * - 线上团购：`merchantId + 开团日 + bookingKey`，不按餐段，取餐 / 餐段恒空。
 * 接龙标识缺省时同日合并为同一场；缺省维度留空占位，参与同一字符串归一比较。
 */
object CaptureSessionKey {
    fun of(
        mode: GroupBuyActivityMode,
        merchantId: String,
        mealDateEpochDay: Long?,
        mealSlot: CampusMealSlot?,
        bookingKey: String?,
    ): String {
        val slot = if (mode == GroupBuyActivityMode.CAMPUS_GROUP_MEAL) {
            mealSlot?.name.orEmpty()
        } else {
            ""
        }
        val key = bookingKey?.takeIf { it.isNotBlank() }.orEmpty()
        return "${merchantId.trim()}|${mealDateEpochDay ?: ""}|$slot|$key"
    }

    /**
     * 线索候选场次是否与某场活动同身份：同商家 + 同用餐日；校园团餐再比对餐段。
     * 线索不含 bookingKey 字段时降级为「同商家 + 同日」匹配，与活动归场键缺省口径一致。
     *
     * 线索已显式记下所归活动 id（[leadActivityId]）时以该关联为准：
     * 同日多场并存时不会把线索错配到另一场。
     */
    fun leadMatchesActivity(
        merchantId: String?,
        slots: List<LeadSlot>,
        activity: GroupBuyActivity,
        leadActivityId: String? = null,
    ): Boolean {
        leadActivityId?.takeIf { it.isNotBlank() }?.let { return it == activity.id }
        if (merchantId == null || merchantId != activity.merchantId) return false
        // 线索无场次候选时只按商家身份归并（场次待核实线索）；有候选时要求同用餐日。
        if (slots.isEmpty()) return true
        if (activity.mealDateEpochDay == null) return false
        val anchor = slots.firstOrNull { it.dateEpochDay == activity.mealDateEpochDay } ?: return false
        if (activity.activityMode == GroupBuyActivityMode.CAMPUS_GROUP_MEAL && activity.mealSlot != null) {
            if (anchor.mealSlot != null && anchor.mealSlot != activity.mealSlot) return false
        }
        return true
    }
}
