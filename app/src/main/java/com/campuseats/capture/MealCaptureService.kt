package com.campuseats.capture

import com.campuseats.core.Clock
import com.campuseats.storage.MealRecordDraft
import com.campuseats.storage.MerchantDraft
import com.campuseats.storage.MerchantProfile
import com.campuseats.storage.MerchantRepository
import com.campuseats.storage.ChannelEntryDraft
import kotlinx.coroutines.flow.first

/**
 * 一张订单卡片 + 是否命中已有商家。
 */
data class MealCaptureCandidate(
    val order: ParsedBillOrder,
    val matchedMerchant: MerchantProfile?,
)

data class MealCaptureResult(
    val rawText: String,
    val candidates: List<MealCaptureCandidate>,
    val warnings: List<String>,
) {
    val selectable: List<MealCaptureCandidate> get() = candidates.filter { it.order.selectable }
    val needsSelection: Boolean get() = selectable.size > 1
    val needsMerchantBinding: Boolean get() = selectable.isNotEmpty() && selectable.all { it.matchedMerchant == null }
}

/**
 * 截屏 OCR → 账单解析 → 商家匹配的业务编排。OCR 只经 [OcrEngine] 接缝，单测注入 `FakeOcrEngine`。
 */
class MealCaptureService(
    private val ocrEngine: OcrEngine,
    private val merchants: MerchantRepository,
    private val clock: Clock,
) {
    suspend fun analyze(imageUri: String): Result<MealCaptureResult> {
        val recognized = ocrEngine.recognizeText(imageUri)
        val text = recognized.getOrElse { error ->
            return Result.failure(error)
        }
        val parsed = BillParser.parse(text)
        val all = merchants.observeMerchants().first()
        val candidates = parsed.orders.map { order ->
            MealCaptureCandidate(order = order, matchedMerchant = matchMerchant(order.merchantName, all))
        }
        return Result.success(
            MealCaptureResult(rawText = text, candidates = candidates, warnings = parsed.warnings)
        )
    }

    suspend fun rememberAlias(merchantId: String, alias: String) {
        val cleaned = alias.trim()
        if (cleaned.isEmpty()) return
        val existing = merchants.observeMerchant(merchantId).first() ?: return
        if (existing.merchant.aliases.any { normalize(it) == normalize(cleaned) }) return
        if (normalize(existing.merchant.name) == normalize(cleaned)) return
        merchants.updateMerchant(
            MerchantDraft(
                id = existing.merchant.id,
                name = existing.merchant.name,
                aliases = existing.merchant.aliases + cleaned,
                supplyMode = existing.merchant.supplyMode,
                stance = existing.merchant.stance,
                noteUrl = existing.merchant.noteUrl,
                groupIds = existing.groups.map { it.id }.toSet(),
                channels = existing.channels.map { entry ->
                    ChannelEntryDraft(
                        id = entry.id,
                        platform = entry.platform,
                        label = entry.label,
                        rawTarget = entry.rawTarget,
                        isPreferred = entry.isPreferred,
                    )
                },
            )
        )
    }

    fun toDraft(
        order: ParsedBillOrder,
        merchantId: String,
        sourcePhotoUri: String? = null,
    ): MealRecordDraft = MealRecordDraft(
        merchantId = merchantId,
        itemNames = order.itemNames,
        paidPriceCents = order.paidPriceCents,
        couponNote = order.couponNote,
        eatenAtEpochMillis = clock.nowEpochMillis(),
        sourcePhotoUri = sourcePhotoUri?.takeIf { it.isNotBlank() },
    )

    fun matchMerchant(name: String, all: List<MerchantProfile>): MerchantProfile? {
        if (name.isBlank()) return null
        val target = normalize(name)
        val targetBase = baseName(name)
        return all.firstOrNull { profile ->
            normalize(profile.merchant.name) == target ||
                baseName(profile.merchant.name) == targetBase ||
                profile.merchant.aliases.any { alias -> normalize(alias) == target || baseName(alias) == targetBase }
        }
    }

    companion object {
        /** 归一化店名：清洗重复分店后缀、统一全角括号、去掉空白与常见分隔符、小写。 */
        fun normalize(raw: String): String = BillParser.cleanMerchantName(raw)
            .replace('（', '(')
            .replace('）', ')')
            .lowercase()
            .filterNot { it.isWhitespace() || it == '·' || it == '-' || it == '_' || it == '|' }

        /** 去掉括号分店后缀后的主体名，用于「商家X」与「商家X(分店A)」互相命中。 */
        fun baseName(raw: String): String = normalize(BillParser.cleanMerchantName(raw).substringBefore('('))
    }
}
