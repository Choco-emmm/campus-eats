package com.campuseats.storage

/**
 * 会话名与启用中发团来源的绑定判定结果（纯函数三态）。
 *
 * - [Bound]：唯一定位到一条启用来源；
 * - [Unbound]：没有任何启用来源与该会话名归一化后精确相等；
 * - [Ambiguous]：同一会话名命中 ≥2 条启用来源（重复登记），不静默取第一条，落线索待人工去重。
 */
sealed interface BoundSourceMatch {
    data class Bound(val source: WatchSource) : BoundSourceMatch
    data object Unbound : BoundSourceMatch
    data class Ambiguous(val sources: List<WatchSource>) : BoundSourceMatch
}

object BoundSourceMatcher {

    /** 归一化：忽略微信占位符、表情、大小写和空白；判定只允许归一化后精确相等。 */
    fun normalizeName(raw: String): String =
        raw.lowercase().replace(DECORATION, "")

    fun resolve(groupKey: String, sources: List<WatchSource>): BoundSourceMatch {
        val key = normalizeName(groupKey)
        if (key.isEmpty()) return BoundSourceMatch.Unbound
        val hits = sources.filter { normalizeName(it.sourceName) == key }
        return when {
            hits.size > 1 -> BoundSourceMatch.Ambiguous(hits)
            hits.size == 1 -> BoundSourceMatch.Bound(hits.first())
            else -> BoundSourceMatch.Unbound
        }
    }

    private val DECORATION = Regex(
        """\s+|\[(?:表情|图片|动画表情|微笑|玫瑰|爱心|呲牙|捂脸|强|抱拳|庆祝)\]|[0-9#*]\uFE0F?\u20E3|""" +
            """[©®‼⁉™ℹ↔-↙↩↪⌚⌛⌨⏏⏩-⏳⏸-⏺Ⓜ▪▫▶◀◻-◾⤴⤵⬅-⬇⬛⬜⭐⭕〰〽㊗㊙]|""" +
            """[\x{1F000}-\x{1FAFF}\u2600-\u27BF\uFE0E\uFE0F\u200D\x{E0020}-\x{E007F}]""",
    )
}
