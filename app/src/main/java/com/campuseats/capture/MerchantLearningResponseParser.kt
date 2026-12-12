package com.campuseats.capture

import com.campuseats.parser.ModelResponseCleaner
import com.campuseats.storage.SuspectedRuleCandidate
import com.campuseats.storage.SuspectedRuleCategory
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull

/**
 * 宽松解析规律提炼返回的 JSON：剥离思考块与 Markdown 围栏后，取 `rules` 数组，
 * 容忍字符串条目与对象条目混排、缺类别字段。任何解析异常都返回空列表，
 * 由编排层保留既有规律，不破坏已有数据。
 */
object MerchantLearningResponseParser {

    private val json = ModelResponseCleaner.LenientJson

    fun parse(raw: String?): List<SuspectedRuleCandidate> {
        val cleaned = ModelResponseCleaner.stripWrappers(raw ?: return emptyList())
        if (cleaned.isEmpty()) return emptyList()
        val start = cleaned.indexOf('{')
        val end = cleaned.lastIndexOf('}')
        if (start < 0 || end <= start) return emptyList()

        return runCatching {
            val element = json.parseToJsonElement(cleaned.substring(start, end + 1))
            val obj = element as? JsonObject ?: return@runCatching emptyList()
            val array = obj["rules"] as? JsonArray ?: return@runCatching emptyList()
            array.mapNotNull { item -> candidateFrom(item) }
        }.getOrDefault(emptyList())
    }

    private fun candidateFrom(element: kotlinx.serialization.json.JsonElement): SuspectedRuleCandidate? {
        when (element) {
            is JsonPrimitive -> {
                val text = element.contentOrNull?.trim().orEmpty()
                if (text.isEmpty()) return null
                return SuspectedRuleCandidate(SuspectedRuleCategory.OPEN_CUTOFF_PACE, text)
            }
            is JsonObject -> {
                val rawCategory = (element["category"] ?: element["type"] ?: element["ruleType"])
                    ?.let { (it as? JsonPrimitive)?.contentOrNull?.trim() }
                val category = SuspectedRuleCategory.fromCode(rawCategory)
                    ?: SuspectedRuleCategory.OPEN_CUTOFF_PACE
                val text = (element["text"] ?: element["label"] ?: element["rule"])
                    ?.let { (it as? JsonPrimitive)?.contentOrNull?.trim().orEmpty() }
                    .orEmpty()
                if (text.isEmpty()) return null
                val evidence = element["evidenceCount"]?.let { (it as? JsonPrimitive)?.intOrNull }
                return SuspectedRuleCandidate(category, text, evidence?.let { it.toLong() })
            }
            else -> return null
        }
    }
}
