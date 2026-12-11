package com.campuseats.parser

/** 命中词层级：全局词表 / 绑定时复制的本群快照。内置词是全局词表的默认初值，不独立成层。 */
enum class KeywordHitTier { GLOBAL, SOURCE }

/** 一条生效词命中：词面 + 所属词表，供线索 / 审计日志带出可解释依据。 */
data class EffectiveKeywordHit(
    val keyword: String,
    val tier: KeywordHitTier,
)

/**
 * 词表归属来源：已绑定群用绑定时从全局整份复制的群快照；null 表示未绑定，走全局词表。
 * 绑定之后再改全局，该群判定不变（快照语义）。
 */
data class LexiconSource(
    val watchSourceId: String,
    val sourceName: String,
)

/**
 * 生效词表消费端口：唯一一份有效词表由词表模块提供（全局 ∪ 本群快照）。
 * 本模块先给最小端口与默认实现（默认实现暂走全局词表）；群快照读取在词表模块接入，
 * 接线点：[GroupBuyCaptureService] 构造参数 `effectiveKeywordPort`。
 */
interface EffectiveKeywordPort {
    /** 解析某来源应使用的生效开团词列表。 */
    fun resolveOpenKeywords(source: LexiconSource?): List<EffectiveKeywordHit>

    /** 返回正文命中的开团词（按词表顺序）；未命中返回空。 */
    fun openActionHits(text: String, source: LexiconSource?): List<EffectiveKeywordHit>
}

/** 默认实现：全局规则词表，层级标 [KeywordHitTier.GLOBAL]；群快照由词表模块接入。 */
class DefaultEffectiveKeywordPort(
    private val rules: LocalCaptureRules,
) : EffectiveKeywordPort {
    override fun resolveOpenKeywords(source: LexiconSource?): List<EffectiveKeywordHit> =
        GroupBuyKeywords.effectiveKeywords(LocalKeywordCategory.OPEN, rules)
            .map { EffectiveKeywordHit(it, KeywordHitTier.GLOBAL) }

    override fun openActionHits(
        text: String,
        source: LexiconSource?,
    ): List<EffectiveKeywordHit> = resolveOpenKeywords(source)
        .filter { text.contains(it.keyword, ignoreCase = true) }
}
