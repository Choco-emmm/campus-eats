package com.campuseats.parser

/**
 * 截单倒计时信号：「还有 10 分钟截单」「倒计时 10 分钟」「10 分钟后截单」「即将截单」。
 *
 * 倒计时说明场次仍在接单，只是临近截单；区别于「已停接 / 已满 / 报满 / 截团」等明确停接。
 * 纯 Kotlin，零 Android 依赖。
 */
object CountdownCutoffDetector {

    private val countdownMinute = Regex("""(?:还有|剩|倒计时)\s*(\d+)\s*(分钟|小时)\s*(后)?截单""")
    private val bareSoon = listOf("即将截单", "马上截单", "快截单", "临近截单")

    /** 返回距截单的分钟数；小时按 60 倍折算；无倒计时信号返回 null。 */
    fun minutes(text: String): Int? {
        countdownMinute.find(text)?.let {
            val amount = it.groupValues[1].toIntOrNull() ?: return null
            val unit = it.groupValues[2]
            return if (unit == "小时") amount * 60 else amount
        }
        if (bareSoon.any { text.contains(it) }) return 0
        return null
    }
}
