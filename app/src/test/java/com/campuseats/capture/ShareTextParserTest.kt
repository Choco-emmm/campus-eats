package com.campuseats.capture

import com.campuseats.storage.ChannelPlatform
import com.google.common.truth.Truth.assertThat
import org.junit.Test

/**
 * 三平台分享文本解析（Spec #14）：链接、口令、候选店名与噪声过滤。
 * 全部使用脱敏占位名，不出现真实群名 / 商家名 / 订单号。
 */
class ShareTextParserTest {

    @Test
    fun meituanShare_extractsLinkAndCandidateName() {
        val text = """
            甜品商家A
            https://dpurl.cn/AbCdEf 复制打开美团，看看「甜品商家A」的双拼套餐
            分享自美团外卖
        """.trimIndent()

        val candidates = ShareTextParser.parse(text)

        assertThat(candidates).hasSize(1)
        assertThat(candidates.first().platform).isEqualTo(ChannelPlatform.MEITUAN)
        assertThat(candidates.first().rawTarget).isEqualTo("https://dpurl.cn/AbCdEf")
        assertThat(candidates.first().isCode).isFalse()
        assertThat(candidates.first().candidateMerchantName).isEqualTo("甜品商家A")
    }

    @Test
    fun taobaoAndWeidianShare_bothRecognisedInOneText() {
        val text = """
            商家X 淘宝闪购链接 https://m.tb.cn/h.abc123
            微店链接 https://weidian.com/item.html?itemID=000
        """.trimIndent()

        val candidates = ShareTextParser.parse(text)

        assertThat(candidates.map { it.platform })
            .containsExactly(ChannelPlatform.TAOBAO_SHANGOU, ChannelPlatform.WEIDIAN)
            .inOrder()
        assertThat(candidates.map { it.candidateMerchantName }).containsExactly("商家X", "商家X")
    }

    @Test
    fun taobaoCode_withPlatformKeywordFallsBackToCodeCandidate() {
        val text = "【淘宝闪购】甜品商家A 双拼套餐 ¥AbC123xY¥ 复制口令打开手机淘宝"

        val candidates = ShareTextParser.parse(text)

        assertThat(candidates).hasSize(1)
        assertThat(candidates.first().platform).isEqualTo(ChannelPlatform.TAOBAO_SHANGOU)
        assertThat(candidates.first().rawTarget).isEqualTo("¥AbC123xY¥")
        assertThat(candidates.first().isCode).isTrue()
        assertThat(candidates.first().candidateMerchantName).isNull()
    }

    @Test
    fun codeWithoutRecognisablePlatform_isIgnored() {
        val candidates = ShareTextParser.parse("群里发了口令 ¥AbC123xY¥ 自己去看看")

        assertThat(candidates).isEmpty()
    }

    @Test
    fun unknownLinkAndMarketingText_producesNoCandidates() {
        assertThat(ShareTextParser.parse("今天中午吃什么？大家投票一下")).isEmpty()
        assertThat(ShareTextParser.parse("https://example.com/hello 普通链接")).isEmpty()
        assertThat(ShareTextParser.parse("")).isEmpty()
    }

    @Test
    fun duplicateLinks_areDeduplicated() {
        val text = "https://dpurl.cn/AbCdEf 和 https://dpurl.cn/AbCdEf"

        val candidates = ShareTextParser.parse(text)

        assertThat(candidates).hasSize(1)
    }
}
