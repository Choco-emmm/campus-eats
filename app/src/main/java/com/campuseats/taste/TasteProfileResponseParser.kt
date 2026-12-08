package com.campuseats.taste

import com.campuseats.storage.AiInferredProfile
import com.campuseats.storage.AiInferredTag
import com.campuseats.storage.MealSlot
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull

/**
 * 宽松解析大模型返回的口味画像 JSON：先剥离思考块与 Markdown 围栏，再容忍缺字段、
 * 字符串标签与对象标签混排。任何解析异常都返回 null，由上层保留原画像，不破坏已有数据。
 */
object TasteProfileResponseParser {

    private val thinkBlock = Regex("(?s)<think>.*?</think>")
    private val unclosedThink = Regex("(?s)<think>.*$")
    private val codeFence = Regex("(?s)```(?:json|JSON)?\\s*(.*?)```")

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    fun parse(raw: String?): AiInferredProfile? {
        val cleaned = stripWrappers(raw ?: return null) ?: return null
        val start = cleaned.indexOf('{')
        val end = cleaned.lastIndexOf('}')
        if (start < 0 || end <= start) return null

        return runCatching {
            val element = json.parseToJsonElement(cleaned.substring(start, end + 1))
            val obj = element as? JsonObject ?: return@runCatching null
            AiInferredProfile(
                inferredLikes = extractTags(obj, "inferredLikes", "likes", "preferences"),
                softDislikes = extractTags(obj, "softDislikes", "dislikes", "avoid"),
                slotHabits = extractSlotHabits(obj),
                summary = (obj["summary"] as? JsonPrimitive)?.contentOrNull.orEmpty(),
            )
        }.getOrNull()
    }

    private fun stripWrappers(raw: String): String? {
        var text = raw.trim()
        if (text.isEmpty()) return null
        text = thinkBlock.replace(text, "")
        text = unclosedThink.replace(text, "")
        codeFence.find(text)?.let { text = it.groupValues[1] }
        return text.trim().ifEmpty { null }
    }

    private fun extractTags(obj: JsonObject, vararg keys: String): List<AiInferredTag> {
        for (key in keys) {
            val array = obj[key] as? JsonArray ?: continue
            return array.mapNotNull { element -> tagFrom(element) }
        }
        return emptyList()
    }

    private fun tagFrom(element: kotlinx.serialization.json.JsonElement): AiInferredTag? {
        when (element) {
            is JsonPrimitive -> {
                val text = element.contentOrNull?.trim().orEmpty()
                return if (text.isEmpty()) null else AiInferredTag(tag = text, evidenceCount = 0)
            }
            is JsonObject -> {
                val tag = (element["tag"] ?: element["label"] ?: element["name"])
                    ?.let { (it as? JsonPrimitive)?.contentOrNull?.trim().orEmpty() }
                    .orEmpty()
                if (tag.isEmpty()) return null
                val evidence = element["evidenceCount"]?.let {
                    (it as? JsonPrimitive)?.intOrNull
                } ?: 0
                val lastSeen = element["lastSeenEpochMillis"]?.let {
                    (it as? JsonPrimitive)?.contentOrNull?.toLongOrNull()
                } ?: 0L
                return AiInferredTag(tag = tag, evidenceCount = evidence, lastSeenEpochMillis = lastSeen)
            }
            else -> return null
        }
    }

    private fun extractSlotHabits(obj: JsonObject): Map<MealSlot, String> {
        val habits = obj["slotHabits"] as? JsonObject ?: return emptyMap()
        val result = mutableMapOf<MealSlot, String>()
        for ((key, value) in habits) {
            val slot = MealSlot.fromRaw(key) ?: continue
            val text = (value as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()
            if (text.isNotEmpty()) result[slot] = text
        }
        return result
    }
}
