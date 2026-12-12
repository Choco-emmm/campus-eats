package com.campuseats.parser

import com.google.common.truth.Truth.assertThat
import org.junit.Test

/**
 * 触发闸门纯逻辑接缝：只测 [SourceTriggerPolicy] 对来源配置与通知上下文的判定，
 * 不触达 Room、通知端口或下游活动落库。
 */
class SourceTriggerPolicyTest {

    private fun context(
        body: String,
        sender: String? = null,
        attachments: Set<TriggerAttachmentKind> = emptySet(),
    ) = TriggerContext(body = body, senderName = sender, attachments = attachments)

    @Test
    fun anyNotification_passesWithoutKeywordOrAttachmentHit() {
        val result = SourceTriggerPolicy.shouldTrigger(
            mode = TriggerMode.ANY_NOTIFICATION,
            triggerAtAll = false,
            triggerSenders = emptyList(),
            triggerAttachments = emptyList(),
            triggerKeywords = emptyList(),
            context = context("群友闲聊：今天吃什么"),
        )

        assertThat(result).isTrue()
    }

    @Test
    fun conditionalWithNoConfiguredConditions_silentlyDrops() {
        // 一项条件都没勾选：显式关闭该来源，静默丢弃；纯本地与 AI 托管一视同仁，不存在放行豁免。
        val result = SourceTriggerPolicy.shouldTrigger(
            mode = TriggerMode.CONDITIONAL,
            triggerAtAll = false,
            triggerSenders = emptyList(),
            triggerAttachments = emptyList(),
            triggerKeywords = emptyList(),
            context = context("群友闲聊：今天吃什么"),
        )

        assertThat(result).isFalse()
    }

    @Test
    fun conditional_atAllHit_passes() {
        val result = SourceTriggerPolicy.shouldTrigger(
            mode = TriggerMode.CONDITIONAL,
            triggerAtAll = true,
            triggerSenders = emptyList(),
            triggerAttachments = emptyList(),
            triggerKeywords = emptyList(),
            context = context("@所有人 明天 11:30 开团"),
        )

        assertThat(result).isTrue()
    }

    @Test
    fun conditional_atAllNotHit_butNoOtherCondition_drops() {
        val result = SourceTriggerPolicy.shouldTrigger(
            mode = TriggerMode.CONDITIONAL,
            triggerAtAll = true,
            triggerSenders = emptyList(),
            triggerAttachments = emptyList(),
            triggerKeywords = emptyList(),
            context = context("客服小王：明天菜单发一下"),
        )

        assertThat(result).isFalse()
    }

    @Test
    fun conditional_senderHit_passesIgnoreCase() {
        val result = SourceTriggerPolicy.shouldTrigger(
            mode = TriggerMode.CONDITIONAL,
            triggerAtAll = false,
            triggerSenders = listOf("客服小王"),
            triggerAttachments = emptyList(),
            triggerKeywords = emptyList(),
            context = context("客服小王：明天 12:00 开团", sender = "客服小王"),
        )

        assertThat(result).isTrue()
    }

    @Test
    fun conditional_senderMismatch_drops() {
        val result = SourceTriggerPolicy.shouldTrigger(
            mode = TriggerMode.CONDITIONAL,
            triggerAtAll = false,
            triggerSenders = listOf("客服小王"),
            triggerAttachments = emptyList(),
            triggerKeywords = emptyList(),
            context = context("阿莉：明天菜单发一下", sender = "阿莉"),
        )

        assertThat(result).isFalse()
    }

    @Test
    fun conditional_attachmentKindHit_passes() {
        val result = SourceTriggerPolicy.shouldTrigger(
            mode = TriggerMode.CONDITIONAL,
            triggerAtAll = false,
            triggerSenders = emptyList(),
            triggerAttachments = listOf(TriggerAttachmentKind.MINI_PROGRAM),
            triggerKeywords = emptyList(),
            context = context(
                body = "老板发来小程序卡片",
                attachments = setOf(TriggerAttachmentKind.MINI_PROGRAM),
            ),
        )

        assertThat(result).isTrue()
    }

    @Test
    fun conditional_keywordHit_passes() {
        val result = SourceTriggerPolicy.shouldTrigger(
            mode = TriggerMode.CONDITIONAL,
            triggerAtAll = false,
            triggerSenders = emptyList(),
            triggerAttachments = emptyList(),
            triggerKeywords = listOf("接龙"),
            context = context("下午 4 点接龙开始"),
        )

        assertThat(result).isTrue()
    }

    @Test
    fun conditional_noConditionHit_silentlyDrops() {
        val result = SourceTriggerPolicy.shouldTrigger(
            mode = TriggerMode.CONDITIONAL,
            triggerAtAll = true,
            triggerSenders = listOf("客服小王"),
            triggerAttachments = listOf(TriggerAttachmentKind.IMAGE),
            triggerKeywords = listOf("接龙"),
            context = context("阿莉：这个多少钱", sender = "阿莉"),
        )

        assertThat(result).isFalse()
    }

    @Test
    fun detectAttachments_recognizesMiniProgramLinkAndImage() {
        assertThat(SourceTriggerPolicy.detectAttachments("[小程序] 本店精选好物"))
            .containsExactly(TriggerAttachmentKind.MINI_PROGRAM)
        assertThat(SourceTriggerPolicy.detectAttachments("下单链接 https://x.com/a"))
            .containsExactly(TriggerAttachmentKind.LINK)
        assertThat(SourceTriggerPolicy.detectAttachments("[图片]"))
            .containsExactly(TriggerAttachmentKind.IMAGE)
        assertThat(SourceTriggerPolicy.detectAttachments("纯文字闲聊")).isEmpty()
    }
}
