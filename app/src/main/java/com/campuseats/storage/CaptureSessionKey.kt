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
}
