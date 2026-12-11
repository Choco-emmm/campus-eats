package com.campuseats.storage

/**
 * 场次身份键：`merchantId + 用餐日 + 餐段 + 接龙标识`。
 * 接龙标识缺省时同日同餐段合并为同一场；缺省维度留空占位，参与同一字符串归一比较。
 */
object CaptureSessionKey {
    fun of(
        merchantId: String,
        mealDateEpochDay: Long?,
        mealSlot: CampusMealSlot?,
        bookingKey: String?,
    ): String {
        val slot = mealSlot?.name.orEmpty()
        val key = bookingKey?.takeIf { it.isNotBlank() }.orEmpty()
        return "${merchantId.trim()}|${mealDateEpochDay ?: ""}|$slot|$key"
    }
}
