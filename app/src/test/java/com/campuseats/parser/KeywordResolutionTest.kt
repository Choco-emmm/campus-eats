package com.campuseats.parser

import com.campuseats.testutil.FakeClock
import com.google.common.truth.Truth.assertThat
import org.junit.Test

/**
 * 两份词表模型（全局可编辑 + 绑定即复制成群词表）解析与命中可解释（纯 Kotlin，无 Android 依赖）。
 *
 * 解析只消费 [resolveKeywords] 产出的一份 [KeywordList]；群详情预览与实际判定复用同一结果。
 * 绑定群且群表非空 → 标 [KeywordOrigin.GROUP]；未绑定 / 无来源 / 群表空 → 回退全局标 [KeywordOrigin.GLOBAL]。
 */
class KeywordResolutionTest {

    private val parser = GroupBuyL1Parser()
    private val clock = FakeClock(1_760_000_000_000L)

    /** 全局词表：开团补一个「补货」，停接加「关团」，屏蔽加「广告位」。 */
    private fun globalList(): StoredKeywordList = StoredKeywordList(
        open = listOf("开团", "参团", "接龙", "补货"),
        stop = listOf("截单", "关团"),
        block = listOf("广告位", "推广"),
    )

    // 绑定即复制：群词表非空时判定走群表，命中来源标「本群」。
    @Test
    fun boundGroup_usesGroupList_andTagsOriginGroup() {
        val group = StoredKeywordList(
            open = listOf("出炉"),
            stop = listOf("关团"),
            block = listOf("广告位"),
        )

        val resolved = resolveKeywords(globalList(), group)
        val hit = resolved.hitOpen("今天出炉啦")

        assertThat(hit?.keyword).isEqualTo("出炉")
        assertThat(hit?.origin).isEqualTo(KeywordOrigin.GROUP)
        assertThat(hit?.category).isEqualTo(LocalKeywordCategory.OPEN)
        assertThat(resolved.open.map { it.keyword }).containsExactly("出炉")
    }

    // 绑定复制后全局再改不影响该群：全局新增/删除词不回流到群表。
    @Test
    fun globalChangeAfterBinding_doesNotAffectGroup() {
        val group = StoredKeywordList(
            open = listOf("出炉"),
            stop = listOf("关团"),
            block = listOf("广告位"),
        )

        val updatedGlobal = globalList().copy(open = listOf("开团", "接龙", "新增词"))
        val resolved = resolveKeywords(updatedGlobal, group)

        assertThat(resolved.open.map { it.keyword }).containsExactly("出炉")
        assertThat(resolved.open.map { it.keyword }).doesNotContain("新增词")
        assertThat(resolved.stop.map { it.keyword }).containsExactly("关团")
    }

    // 未绑定 / 无来源一律回退全局词表，命中来源标「全局」。
    @Test
    fun unboundSource_fallsBackToGlobal_andTagsOriginGlobal() {
        val resolved = resolveKeywords(globalList(), null)

        val hit = resolved.hitOpen("今天参团")
        assertThat(hit?.keyword).isEqualTo("参团")
        assertThat(hit?.origin).isEqualTo(KeywordOrigin.GLOBAL)
        assertThat(resolved.open.map { it.keyword })
            .containsExactly("开团", "参团", "接龙", "补货")
    }

    // 群词表为空时按全局处理，避免空表误吞所有消息。
    @Test
    fun emptyGroupList_fallsBackToGlobal() {
        val resolved = resolveKeywords(globalList(), StoredKeywordList())
        assertThat(resolved.originOfFirstOpen()).isEqualTo(KeywordOrigin.GLOBAL)
        assertThat(resolved.open.map { it.keyword })
            .containsExactly("开团", "参团", "接龙", "补货")
    }

    // 「恢复为当前全局词表」是显式覆盖：把全局快照整体复制回群表。
    @Test
    fun restoreGlobalKeywords_overridesGroupWithGlobalSnapshot() {
        val group = StoredKeywordList(open = listOf("出炉"), stop = emptyList(), block = listOf("广告位"))
        val globalSnapshot = globalList()

        val restored = resolveKeywords(globalSnapshot, globalSnapshot)
        assertThat(restored.open.map { it.keyword })
            .containsExactly("开团", "参团", "接龙", "补货")
        assertThat(restored.open.firstOrNull { it.keyword == "出炉" }).isNull()

        // 恢复后再改全局，已恢复的群表仍不跟随。
        val nextGlobal = globalSnapshot.copy(open = listOf("开团"))
        val afterRestore = resolveKeywords(nextGlobal, globalSnapshot)
        assertThat(afterRestore.open.map { it.keyword })
            .containsExactly("开团", "参团", "接龙", "补货")
    }

    // 命中可解释：停接 / 屏蔽命中同样返回结构化结果（命中词 + 来源 + 类别）。
    @Test
    fun stopAndBlockHits_areStructured() {
        val resolved = resolveKeywords(globalList(), null)

        val stopHit = resolved.hitStop("今晚先关团了")
        assertThat(stopHit?.keyword).isEqualTo("关团")
        assertThat(stopHit?.origin).isEqualTo(KeywordOrigin.GLOBAL)
        assertThat(stopHit?.category).isEqualTo(LocalKeywordCategory.STOP)

        val blockHit = resolved.hitBlock("广告位招租")
        assertThat(blockHit?.keyword).isEqualTo("广告位")
        assertThat(blockHit?.origin).isEqualTo(KeywordOrigin.GLOBAL)
        assertThat(blockHit?.category).isEqualTo(LocalKeywordCategory.BLOCK)
    }

    // 同一段文本在不同群可得出不同结论；群表内的开团词只在该群生效。
    @Test
    fun sourceScopedExtra_openOnlyInThatSource() {
        val group = StoredKeywordList(open = listOf("出炉"), stop = emptyList(), block = emptyList())

        val sourceEffective = resolveKeywords(globalList(), group)
        val globalEffective = resolveKeywords(globalList(), null)

        assertThat(parser.parse("今天出炉啦", clock, sourceEffective).action)
            .isEqualTo(CaptureAction.OPEN)
        assertThat(parser.parse("今天出炉啦", clock, globalEffective).action)
            .isNotEqualTo(CaptureAction.OPEN)
    }

    // 详情页预览词表与解析实际使用同一份计算结果。
    @Test
    fun resolvedSet_isSingleSourceConsumedByParser() {
        val group = StoredKeywordList(open = listOf("出炉"), stop = emptyList(), block = emptyList())
        val effective = resolveKeywords(globalList(), group)

        val result = parser.parse("出炉补货接龙", clock, effective)

        assertThat(effective.open.map { it.keyword }).contains("出炉")
        assertThat(result.matchedHit?.keyword).isNotNull()
    }

    // 通用词下线后，「今天有活动，详情看图」不再仅凭活动 / 详情命中；
    // 没有 @所有人 / 卡片链接图片等信号时，不构成开团信号，也不命中开团词。
    @Test
    fun genericWords_noLongerCountAsOpenSignal() {
        val effective = resolveKeywords(globalList(), null)
        val text = "今天有活动，详情看图"

        assertThat(effective.hitOpen(text)).isNull()
        assertThat(WatchSignals.hasGroupChatSignal(text, effective)).isFalse()
        assertThat(parser.parse(text, clock, effective).action).isEqualTo(CaptureAction.NEUTRAL)
    }

    // 归一化：逐项去首尾空白、去空项、保序去重，不新增隐式规则。
    @Test
    fun mergedKeywords_areTrimmedDedupedAndBlankFree() {
        val global = StoredKeywordList(
            open = listOf("  出炉 ", "", "出炉", " 补货 "),
            stop = listOf("截单"),
            block = listOf("广告位"),
        )
        val effective = resolveKeywords(global, null)

        val open = effective.open.map { it.keyword }
        assertThat(open).containsExactly("出炉", "补货")
        assertThat(open).doesNotContain("")
        assertThat(open.size).isEqualTo(open.toSet().size)
    }

    private fun KeywordList.originOfFirstOpen(): KeywordOrigin? = open.firstOrNull()?.origin
}
