package com.campuseats.parser

import kotlinx.serialization.Serializable

/** 命中词所属的词表来源：全局词表 / 本群词表。 */
enum class KeywordOrigin(val displayName: String) {
    GLOBAL("全局"),
    GROUP("本群"),
}

/** 词表类别：开团动作词 / 停接闭团词 / 噪声屏蔽词。 */
enum class LocalKeywordCategory(val displayName: String) {
    OPEN("开团词"),
    STOP("停接词"),
    BLOCK("屏蔽词"),
}

/**
 * 一份可落库的词表（全局词表存偏好，群词表存 `watch_sources` JSON 列）。
 * 三类词各自独立；归一化在 [normalized] 中完成：逐项去首尾空白、去空项、保序去重。
 */
@Serializable
data class StoredKeywordList(
    val open: List<String> = emptyList(),
    val stop: List<String> = emptyList(),
    val block: List<String> = emptyList(),
) {
    fun words(category: LocalKeywordCategory): List<String> = when (category) {
        LocalKeywordCategory.OPEN -> open
        LocalKeywordCategory.STOP -> stop
        LocalKeywordCategory.BLOCK -> block
    }

    fun normalized(): StoredKeywordList = StoredKeywordList(
        open = clean(open),
        stop = clean(stop),
        block = clean(block),
    )

    fun setWords(category: LocalKeywordCategory, words: List<String>): StoredKeywordList {
        val clean = clean(words)
        return when (category) {
            LocalKeywordCategory.OPEN -> copy(open = clean)
            LocalKeywordCategory.STOP -> copy(stop = clean)
            LocalKeywordCategory.BLOCK -> copy(block = clean)
        }
    }

    fun addWord(category: LocalKeywordCategory, word: String): StoredKeywordList {
        val trimmed = word.trim()
        if (trimmed.isEmpty()) return this
        if (words(category).any { it.trim() == trimmed }) return this
        return when (category) {
            LocalKeywordCategory.OPEN -> copy(open = open + trimmed)
            LocalKeywordCategory.STOP -> copy(stop = stop + trimmed)
            LocalKeywordCategory.BLOCK -> copy(block = block + trimmed)
        }
    }

    fun removeWord(category: LocalKeywordCategory, word: String): StoredKeywordList {
        val trimmed = word.trim()
        return when (category) {
            LocalKeywordCategory.OPEN -> copy(open = open.filterNot { it.trim() == trimmed })
            LocalKeywordCategory.STOP -> copy(stop = stop.filterNot { it.trim() == trimmed })
            LocalKeywordCategory.BLOCK -> copy(block = block.filterNot { it.trim() == trimmed })
        }
    }

    fun totalCount(): Int = open.size + stop.size + block.size

    companion object {
        /** 全局词表出厂种子（原内置默认词）；只在全新安装 / 一键恢复默认时使用。 */
        fun seed(): StoredKeywordList = StoredKeywordList(
            open = GroupBuyKeywords.builtInOpenActions,
            stop = GroupBuyKeywords.builtInStopActions,
            block = GroupBuyKeywords.builtInNoiseActions,
        )
    }
}

/** 生效词表中的一条词，标明来源词表与所属类别。 */
@Serializable
data class KeywordEntry(
    val keyword: String,
    val origin: KeywordOrigin,
    val category: LocalKeywordCategory,
)

/** 结构化命中结果：命中词 + 来源词表 + 类别，不只返回布尔。 */
data class KeywordHit(
    val keyword: String,
    val origin: KeywordOrigin,
    val category: LocalKeywordCategory,
)

/**
 * 解析实际消费的一份生效词表；群详情预览与判定复用同一结果。
 */
data class KeywordList(
    val open: List<KeywordEntry>,
    val stop: List<KeywordEntry>,
    val block: List<KeywordEntry>,
) {
    fun entries(category: LocalKeywordCategory): List<KeywordEntry> = when (category) {
        LocalKeywordCategory.OPEN -> open
        LocalKeywordCategory.STOP -> stop
        LocalKeywordCategory.BLOCK -> block
    }

    /** 命中某类词的第一条；未命中返回 null。开团词自动排除紧邻否定前缀（如「不开团」「暂停开团」）。 */
    fun hit(category: LocalKeywordCategory, text: String): KeywordHit? =
        entries(category)
            .firstOrNull { entry ->
                if (entry.keyword.isEmpty()) {
                    false
                } else if (category == LocalKeywordCategory.OPEN) {
                    GroupBuyKeywords.containsPositiveOpenKeyword(text, entry.keyword)
                } else {
                    text.contains(entry.keyword)
                }
            }
            ?.let { KeywordHit(it.keyword, it.origin, it.category) }

    fun hitOpen(text: String): KeywordHit? = hit(LocalKeywordCategory.OPEN, text)

    fun hitStop(text: String): KeywordHit? = hit(LocalKeywordCategory.STOP, text)

    fun hitBlock(text: String): KeywordHit? = hit(LocalKeywordCategory.BLOCK, text)
}

/**
 * 词表解析的唯一入口：绑定来源用群词表；未绑定 / 无来源回退全局词表。
 *
 * 绑定时把当时的全局词表整份复制成群词表；此后全局再改不影响该群（无实时合并）。
 * 群词表为空时按全局词表处理，避免空表误吞所有消息。
 */
fun resolveKeywords(global: StoredKeywordList, group: StoredKeywordList?): KeywordList {
    val groupNormalized = group?.normalized()
    val useGroup = groupNormalized != null && groupNormalized.totalCount() > 0
    val source = if (useGroup) groupNormalized!! else global.normalized()
    val origin = if (useGroup) KeywordOrigin.GROUP else KeywordOrigin.GLOBAL

    return KeywordList(
        open = source.open.map { KeywordEntry(it, origin, LocalKeywordCategory.OPEN) },
        stop = source.stop.map { KeywordEntry(it, origin, LocalKeywordCategory.STOP) },
        block = source.block.map { KeywordEntry(it, origin, LocalKeywordCategory.BLOCK) },
    )
}

private fun clean(words: List<String>): List<String> =
    words.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
