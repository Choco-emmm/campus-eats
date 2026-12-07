package com.campuseats.parser

import com.campuseats.storage.MerchantMatchTier
import com.campuseats.storage.MerchantProfile

/**
 * 三级商家匹配阶梯（ADR-0003 / Spec #16）：
 * ① 渠道入口精确绑定；② 清洗括号分店后缀与群尾缀后命中主名 / 别名；③ 字符相似度模糊匹配（仅线索候选）。
 */
data class MerchantMatch(
    val profile: MerchantProfile,
    val tier: MerchantMatchTier,
    val matchedOn: String,
) {
    /** 仅 ① / ② 两级可参与自动晋升；③ 必须人工关联。 */
    val autoPromotable: Boolean
        get() = tier == MerchantMatchTier.CHANNEL_BINDING || tier == MerchantMatchTier.NAME_ALIAS
}

/**
 * 纯 Kotlin 三级匹配器，零 Android 依赖。
 */
class MerchantMatcher(
    private val fuzzyThreshold: Double = 0.72,
) {

    fun match(
        candidateName: String?,
        channelTarget: String?,
        merchants: List<MerchantProfile>,
    ): MerchantMatch? {
        channelTarget?.let { target ->
            if (target.isNotBlank()) {
                merchants.firstOrNull { profile ->
                    profile.channels.any { entry -> entry.rawTarget == target }
                }?.let { return MerchantMatch(it, MerchantMatchTier.CHANNEL_BINDING, target) }
            }
        }

        val name = candidateName?.takeIf { it.isNotBlank() } ?: return null
        val normalized = normalizeName(name)
        val base = baseName(name)
        merchants.firstOrNull { profile ->
            normalizeName(profile.merchant.name) == normalized ||
                baseName(profile.merchant.name) == base ||
                profile.merchant.aliases.any { alias ->
                    normalizeName(alias) == normalized || baseName(alias) == base
                }
        }?.let { return MerchantMatch(it, MerchantMatchTier.NAME_ALIAS, name) }

        fuzzyCandidates(name, merchants, limit = 1).firstOrNull()
            ?.let { return MerchantMatch(it, MerchantMatchTier.FUZZY, name) }
        return null
    }

    /** ③ 级模糊候选：按相似度降序，仅用于人工关联时推荐。 */
    fun fuzzyCandidates(
        candidateName: String?,
        merchants: List<MerchantProfile>,
        limit: Int = 3,
    ): List<MerchantProfile> {
        val name = candidateName?.takeIf { it.isNotBlank() } ?: return emptyList()
        val normalized = normalizeName(name)
        if (normalized.isEmpty()) return emptyList()
        return merchants
            .map { profile -> profile to similarity(normalized, normalizeName(profile.merchant.name)) }
            .filter { (_, score) -> score >= fuzzyThreshold }
            .sortedByDescending { (_, score) -> score }
            .take(limit)
            .map { (profile, _) -> profile }
    }

    internal companion object {
        fun normalizeName(raw: String): String = raw
            .trim()
            .replace('（', '(')
            .replace('）', ')')
            .lowercase()
            .filterNot { it.isWhitespace() || it in "·-_｜|/，,。.!！!?" }

        /** 去掉括号分店后缀后的主体名。 */
        fun baseName(raw: String): String =
            normalizeName(raw.substringBefore('(').trim())

        internal fun similarity(a: String, b: String): Double {
            if (a.isEmpty() && b.isEmpty()) return 1.0
            val maxLen = maxOf(a.length, b.length)
            if (maxLen == 0) return 1.0
            val distance = levenshtein(a, b)
            return 1.0 - distance.toDouble() / maxLen
        }

        private fun levenshtein(a: String, b: String): Int {
            val previous = IntArray(b.length + 1)
            val current = IntArray(b.length + 1)
            for (j in 0..b.length) previous[j] = j
            for (i in 1..a.length) {
                current[0] = i
                for (j in 1..b.length) {
                    val cost = if (a[i - 1] == b[j - 1]) 0 else 1
                    current[j] = minOf(
                        previous[j] + 1,
                        current[j - 1] + 1,
                        previous[j - 1] + cost,
                    )
                }
                System.arraycopy(current, 0, previous, 0, current.size)
            }
            return previous[b.length]
        }
    }
}
