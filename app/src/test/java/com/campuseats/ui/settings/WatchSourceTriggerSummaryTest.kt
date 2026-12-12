package com.campuseats.ui.settings

import com.campuseats.parser.ParseMode
import com.campuseats.parser.TriggerAttachmentKind
import com.campuseats.parser.TriggerMode
import com.campuseats.parser.WatchSourceType
import com.campuseats.storage.WatchSource
import com.google.common.truth.Truth.assertThat
import org.junit.Test

/**
 * 来源行触发 / 解析摘要纯函数接缝：只核对摘要文案，不触达 Compose、Room 或通知端口。
 * 空条件来源的「未设置触发条件 · 暂不解析」红字由行内另行渲染，摘要行不能用命中词数误导。
 */
class WatchSourceTriggerSummaryTest {

    private fun source(
        triggerMode: TriggerMode,
        parseMode: ParseMode,
        triggerAtAll: Boolean = false,
        triggerSenders: List<String> = emptyList(),
        triggerAttachments: List<TriggerAttachmentKind> = emptyList(),
        triggerKeywords: List<String> = emptyList(),
    ) = WatchSource(
        id = "ws-summary",
        merchantId = "m-1",
        sourceName = "午团群",
        sourceType = WatchSourceType.GROUP_CHAT,
        enabled = true,
        triggerMode = triggerMode,
        parseMode = parseMode,
        triggerAtAll = triggerAtAll,
        triggerSenders = triggerSenders,
        triggerAttachments = triggerAttachments,
        triggerKeywords = triggerKeywords,
        createdAtEpochMillis = 1L,
    )

    @Test
    fun conditionalWithKeywords_localOnly_listsKeywordHitAndLocalParse() {
        val summary = source(
            triggerMode = TriggerMode.CONDITIONAL,
            parseMode = ParseMode.LOCAL_ONLY,
            triggerKeywords = List(21) { "词$it" },
        ).triggerParseSummary()

        assertThat(summary).isEqualTo("按条件 · 命中 21 词 · 纯本地")
    }

    @Test
    fun anyNotification_aiHosted_listsImmediateTriggerAndAiParse() {
        val summary = source(
            triggerMode = TriggerMode.ANY_NOTIFICATION,
            parseMode = ParseMode.AI_HOSTED,
        ).triggerParseSummary()

        assertThat(summary).isEqualTo("收到即触发 · AI 托管")
    }

    @Test
    fun conditionalWithEmptyCondition_doesNotClaimAnyHit() {
        val summary = source(
            triggerMode = TriggerMode.CONDITIONAL,
            parseMode = ParseMode.LOCAL_ONLY,
        ).triggerParseSummary()

        assertThat(summary).isEqualTo("按条件 · 条件未配置 · 纯本地")
    }

    @Test
    fun conditionalWithSendersAndAttachmentsButNoKeywords_listsNonKeywordConditions() {
        val summary = source(
            triggerMode = TriggerMode.CONDITIONAL,
            parseMode = ParseMode.LOCAL_ONLY,
            triggerSenders = listOf("客服小王", "阿莉"),
            triggerAttachments = listOf(TriggerAttachmentKind.MINI_PROGRAM),
            triggerKeywords = emptyList(),
        ).triggerParseSummary()

        assertThat(summary).isEqualTo("按条件 · 放行 2 人 · 附件 1 类 · 纯本地")
    }

    @Test
    fun conditionalWithAtAllCondition_listsAtAllSegment() {
        val summary = source(
            triggerMode = TriggerMode.CONDITIONAL,
            parseMode = ParseMode.AI_HOSTED,
            triggerAtAll = true,
        ).triggerParseSummary()

        assertThat(summary).isEqualTo("按条件 · @所有人 · AI 托管")
    }
}
