package com.campuseats.capture

import com.google.common.truth.Truth.assertThat
import org.junit.Test

/**
 * 「信号即开团」排除项表驱动判定：逐项覆盖撤回 / 系统提示 / 纯表情 / 红包转账 /
 * 自己发出 / 全局屏蔽词 / 本群屏蔽词。
 */
class SignalMessageEligibilityTest {

    private fun eligible(text: String, block: List<String> = emptyList(), source: List<String> = emptyList()) =
        SignalMessageEligibility.isEligible(
            SignalMessageContext(
                text = text,
                globalBlockedKeywords = block,
                sourceIgnoredKeywords = source,
            ),
        )

    @Test
    fun ownMessage_isExcluded() {
        val result = SignalMessageEligibility.evaluate(
            SignalMessageContext(text = "我在群里说：开团啦", isOwnMessage = true),
        )
        assertThat(result).isInstanceOf(SignalEligibility.Excluded::class.java)
        assertThat((result as SignalEligibility.Excluded).reason)
            .isEqualTo(SignalExclusionReason.OWN_MESSAGE)
    }

    @Test
    fun retractedMessage_isExcluded() {
        assertThat(eligible("你撤回了一条消息")).isFalse()
        assertThat(eligible("对方撤回了一条消息")).isFalse()
        assertThat(eligible("消息已撤回")).isFalse()
    }

    @Test
    fun systemNotice_isExcluded() {
        assertThat(eligible("张三 加入了群聊")).isFalse()
        assertThat(eligible("李四 退出了群聊")).isFalse()
        assertThat(eligible("群公告：本群禁止广告")).isFalse()
        assertThat(eligible("你被移出群聊")).isFalse()
        assertThat(eligible("邀请你加入群聊")).isFalse()
    }

    @Test
    fun pureEmoji_isExcluded() {
        assertThat(eligible("😄")).isFalse()
        assertThat(eligible("🎉 👍")).isFalse()
        assertThat(eligible("❤️✨")).isFalse()
    }

    @Test
    fun redPacketOrTransfer_isExcluded() {
        assertThat(eligible("[红包] 恭喜发财")).isFalse()
        assertThat(eligible("[转账] 已收款 20 元")).isFalse()
        assertThat(eligible("领取了红包")).isFalse()
    }

    @Test
    fun globalBlockedKeyword_isExcluded() {
        assertThat(eligible("好评返现，加群领取", block = listOf("好评返现"))).isFalse()
    }

    @Test
    fun sourceIgnoredKeyword_isExcluded() {
        assertThat(eligible("团购达人招募，兼职", source = listOf("招募"))).isFalse()
    }

    @Test
    fun normalGroupMessage_isEligible() {
        assertThat(eligible("今天中午的面包接龙，名单见群公告")).isTrue()
        assertThat(eligible("明天 12:00 截单，想参加的报名")).isTrue()
    }

    @Test
    fun blockedKeywordOrder_globalBeforeSource() {
        val result = SignalMessageEligibility.evaluate(
            SignalMessageContext(
                text = "招募代理",
                globalBlockedKeywords = listOf("招募代理"),
                sourceIgnoredKeywords = listOf("招募代理"),
            ),
        )
        assertThat((result as SignalEligibility.Excluded).reason)
            .isEqualTo(SignalExclusionReason.GLOBAL_BLOCKED_KEYWORD)
    }
}
