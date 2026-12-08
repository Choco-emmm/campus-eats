package com.campuseats.parser

import kotlinx.serialization.json.Json

/**
 * 大模型响应的通用清洗与宽松解码：剥离 `<think>` 思考块（含未闭合到结尾的情况）
 * 与 Markdown 代码围栏，提供统一的宽松 JSON 解码器，供画像提炼与每日推荐两侧复用。
 */
object ModelResponseCleaner {

    private val closedThink = Regex("(?s)<think>.*?</think>")
    private val unclosedThink = Regex("(?s)<think>.*$")
    private val codeFence = Regex("(?s)```(?:json|JSON)?\\s*(.*?)```")

    /** 剥离思考块与代码围栏；返回去除首尾空白后的正文。 */
    fun stripWrappers(raw: String): String {
        var text = raw.trim()
        text = closedThink.replace(text, "")
        text = unclosedThink.replace(text, "")
        codeFence.find(text)?.let { text = it.groupValues[1] }
        return text.trim()
    }

    /** 宽松 JSON 解码器：容忍缺字段、未知键与宽松字面量。 */
    val LenientJson: Json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        coerceInputValues = true
    }
}
