package com.campuseats.recommend

import com.campuseats.parser.ModelResponseCleaner
import com.campuseats.storage.MerchantStance
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** 大模型返回的单条推荐：短码、映射后的真实商家 ID、槽位与自然理由。 */
data class ParsedPick(
    val code: String,
    val merchantId: String,
    val slot: RecommendSlot?,
    val reason: String,
)

/**
 * 宽松解析与强校验：剥离 `<think>` 与 Markdown 围栏后解析 JSON；
 * 返回短码必须命中本次候选池且映射回真实非避雷商家，否则拦截丢弃。
 */
class AiRecommendationParser {

    private val json: Json = ModelResponseCleaner.LenientJson

    fun parse(
        rawContent: String,
        codeToMerchantId: Map<String, String>,
        candidates: List<RecalledCandidate>,
    ): List<ParsedPick> {
        val byId = candidates.associateBy { it.profile.merchant.id }
        val cleaned = ModelResponseCleaner.stripWrappers(rawContent)

        val decoded = runCatching { decodeList(cleaned) }.getOrDefault(emptyList())
        val picks = decoded.ifEmpty { regexFallback(cleaned) }

        val result = mutableListOf<ParsedPick>()
        val seen = LinkedHashSet<String>()
        for (pick in picks) {
            val merchantId = codeToMerchantId[pick.code] ?: continue
            val profile = byId[merchantId] ?: continue
            if (profile.profile.merchant.stance == MerchantStance.AVOID) continue
            if (!seen.add(merchantId)) continue
            result += pick.copy(merchantId = merchantId)
        }
        return result
    }

    @Serializable
    private data class PickJson(
        val code: String? = null,
        val slot: String? = null,
        val reason: String? = null,
    )

    @Serializable
    private data class Envelope(val recommendations: List<PickJson> = emptyList())

    private fun decodeList(content: String): List<ParsedPick> {
        val array = runCatching {
            json.decodeFromString<List<PickJson>>(content)
        }.getOrElse {
            json.decodeFromString<Envelope>(content).recommendations
        }
        return array.mapNotNull { item ->
            val code = item.code?.trim().orEmpty()
            if (code.isEmpty()) return@mapNotNull null
            ParsedPick(
                code = code,
                merchantId = "",
                slot = item.slot?.let { SlotContract.fromRawSlot(it) },
                reason = item.reason?.trim().orEmpty(),
            )
        }
    }

    private fun regexFallback(content: String): List<ParsedPick> {
        val codeRegex = Regex("""["']code["']\s*:\s*["'](M\d+)["']""")
        val slotRegex = Regex("""["']slot["']\s*:\s*["'](SAFE|FIT|EXPLORE)["']""")
        val reasonRegex = Regex("""["']reason["']\s*:\s*["']((?:[^"\\]|\\.)*)["']""")
        return codeRegex.findAll(content).map { match ->
            val code = match.groupValues[1]
            val slot = slotRegex.find(content)?.groupValues?.firstOrNull()?.let { SlotContract.fromRawSlot(it) }
            val reason = reasonRegex.find(content)?.groupValues?.getOrNull(1).orEmpty()
            ParsedPick(code = code, merchantId = "", slot = slot, reason = reason)
        }.toList()
    }
}
