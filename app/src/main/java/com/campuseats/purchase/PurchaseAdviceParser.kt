package com.campuseats.purchase

import com.campuseats.parser.ModelResponseCleaner
import com.campuseats.storage.GroupBuyActivity
import com.campuseats.storage.GroupBuyActivityMode
import com.campuseats.storage.MerchantProfile
import com.campuseats.storage.MerchantStance
import com.campuseats.storage.TrackedItem
import com.campuseats.storage.TrackedItemTag
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** 解析 + 确定性校验后的采购建议草稿（尚未挂生成时间与缓存元数据）。 */
data class ParsedAdvice(
    val summary: String?,
    val decisions: List<GroupBuyDecision>,
    val suggestions: List<PurchaseSuggestion>,
    val inspirations: List<PurchaseInspiration>,
)

/**
 * 结构化响应解析与确定性校验：
 * - 剥离 `<think>` 与围栏后宽松解码；信封无法解析时返回 null，由服务回退本地视图；
 * - 过滤无效 ID、避雷商家、单品避雷；库外灵感清洗任何 URL / 价格并强制打「库外灵感」标；
 * - 校验在客户端完成，不向界面暴露异常栈。
 */
class PurchaseAdviceParser {

    private val json: Json = ModelResponseCleaner.LenientJson

    fun parse(rawContent: String, context: AdviceContext): ParsedAdvice? {
        val cleaned = ModelResponseCleaner.stripWrappers(rawContent)
        val envelope = runCatching { json.decodeFromString<Envelope>(cleaned) }.getOrNull()
            ?: return null

        val activityById = context.activities.associateBy { it.id }
        val merchantById = context.eligibleMerchants.associateBy { it.merchant.id }
        val trackedById = context.trackedItems.associateBy { it.id }

        val decisions = envelope.groupBuyDecisions.mapNotNull { entry ->
            val activityId = entry.activityId?.trim().orEmpty()
            val activity = activityById[activityId] ?: return@mapNotNull null
            if (activity.activityMode != GroupBuyActivityMode.ONLINE_GROUP_BUY) return@mapNotNull null
            val verdict = PurchaseVerdict.fromRaw(entry.verdict) ?: return@mapNotNull null
            val reason = entry.reason?.trim().orEmpty()
            if (reason.isEmpty()) return@mapNotNull null
            val profile = merchantById[activity.merchantId]
            if (profile == null ||
                profile.merchant.stance == MerchantStance.AVOID ||
                profile.merchant.isArchived ||
                profile.merchant.deletedAtEpochMillis != null
            ) {
                return@mapNotNull null
            }
            val suggestedItems = entry.suggestedItems.orEmpty()
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .distinct()
                .take(MAX_SUGGESTED_ITEMS)
            GroupBuyDecision(
                activityId = activity.id,
                verdict = verdict,
                reason = reason,
                suggestedItems = suggestedItems,
                merchantId = activity.merchantId,
                merchantName = profile?.merchant?.name,
                activitySummary = activity.summary,
                profile = profile,
                cardState = activity.cardState(context.nowEpochMillis),
            )
        }

        val suggestions = envelope.purchaseSuggestions.mapNotNull { entry ->
            val merchantId = entry.merchantId?.trim().orEmpty()
            val profile = merchantById[merchantId] ?: return@mapNotNull null
            if (profile.merchant.stance == MerchantStance.AVOID) return@mapNotNull null
            val trackedId = entry.trackedItemId?.trim().orEmpty().takeIf { it.isNotEmpty() }
            var tracked: TrackedItem? = null
            if (trackedId != null) {
                tracked = trackedById[trackedId] ?: return@mapNotNull null
                if (tracked.merchantId != merchantId || tracked.tag == TrackedItemTag.AVOID) {
                    return@mapNotNull null
                }
            }
            val reason = entry.reason?.trim().orEmpty()
            if (reason.isEmpty()) return@mapNotNull null
            val targetPriceNote = entry.targetPriceNote?.trim().orEmpty().ifEmpty { null }
            PurchaseSuggestion(
                merchantId = merchantId,
                trackedItemId = tracked?.id,
                reason = reason,
                targetPriceNote = targetPriceNote,
                merchantName = profile.merchant.name,
                profile = profile,
            )
        }

        val inspirations = envelope.openInspirations.orEmpty().mapNotNull { entry ->
            val label = cleanDirty(entry.label)
            if (label.isEmpty()) return@mapNotNull null
            val reason = cleanDirty(entry.reason).ifEmpty { "方向参考" }
            PurchaseInspiration(label = label, reason = reason)
        }.take(MAX_INSPIRATIONS)

        val summary = envelope.summary?.trim().orEmpty().ifEmpty { null }
        return ParsedAdvice(summary, decisions, suggestions, inspirations)
    }

    /** 丢弃任何 URL 与价格片段，避免库外灵感把捏造链接 / 价格带进界面。 */
    internal fun cleanDirty(text: String?): String {
        if (text.isNullOrBlank()) return ""
        var out = text
        out = urlRegex.replace(out, "")
        out = priceRegex.replace(out, "")
        return out.replace(Regex("\\s+"), " ").trim().trim('，', '、', '：', ':', '|', '｜')
    }

    @Serializable
    private data class Envelope(
        val summary: String? = null,
        val groupBuyDecisions: List<DecisionJson> = emptyList(),
        val purchaseSuggestions: List<SuggestionJson> = emptyList(),
        val openInspirations: List<InspirationJson> = emptyList(),
    )

    @Serializable
    private data class DecisionJson(
        val activityId: String? = null,
        val verdict: String? = null,
        val reason: String? = null,
        val suggestedItems: List<String>? = null,
    )

    @Serializable
    private data class SuggestionJson(
        val merchantId: String? = null,
        val trackedItemId: String? = null,
        val reason: String? = null,
        val targetPriceNote: String? = null,
    )

    @Serializable
    private data class InspirationJson(
        val label: String? = null,
        val reason: String? = null,
    )

    private companion object {
        const val MAX_SUGGESTED_ITEMS = 3
        const val MAX_INSPIRATIONS = 2
        val urlRegex = Regex(
            """(https?://\S+|www\.\S+|[\w.-]+\.(?:com|cn|net|meituan|taobao|tmall|jd|pdd|weidian|kdt|xiaohongshu|1688)\S*|[\w]+://\S+)""",
        )
        val priceRegex = Regex("""[￥¥]\s*\d+(?:\.\d+)?|\d+(?:\.\d+)?\s*(?:元|块|块钱|人民币|RMB|rmb)""")
    }
}
