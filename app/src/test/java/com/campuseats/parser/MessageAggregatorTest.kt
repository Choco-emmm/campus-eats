package com.campuseats.parser

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class MessageAggregatorTest {

    private val aggregator = MessageAggregator()
    private val base = 1_760_000_000_000L

    @Test
    fun mergesCardAndBodyWithinNinetySecondsIntoSinglePayload() {
        val card = MessageAggregator.IncomingMessage(
            groupKey = "group-campus",
            messageId = "m1",
            text = "本店精选55件口碑好物，快来进店选购吧！",
            epochMillis = base,
        )
        val body = MessageAggregator.IncomingMessage(
            groupKey = "group-campus",
            messageId = "m2",
            text = "@所有人\n明天❗午餐11:30—11:45左右",
            epochMillis = base + 40_000L,
        )

        aggregator.ingest(card)
        val merged = aggregator.ingest(body)

        assertThat(merged.merged).isTrue()
        assertThat(merged.messageIds).containsExactly("m1", "m2")
        assertThat(merged.text).contains("本店精选55件")
        assertThat(merged.text).contains("11:30—11:45")
    }

    @Test
    fun messagesBeyondWindowStaySeparatePayloads() {
        val first = MessageAggregator.IncomingMessage("g", "m1", "第一场团", base)
        val second = MessageAggregator.IncomingMessage("g", "m2", "第二场团", base + 91_000L)

        aggregator.ingest(first)
        val result = aggregator.ingest(second)

        assertThat(result.merged).isFalse()
        assertThat(result.messageIds).containsExactly("m2")
        assertThat(result.text).isEqualTo("第二场团")
    }

    @Test
    fun differentGroupsNeverMerge() {
        val a = MessageAggregator.IncomingMessage("g-a", "m1", "A 群消息", base)
        val b = MessageAggregator.IncomingMessage("g-b", "m2", "B 群消息", base + 5_000L)

        aggregator.ingest(a)
        val result = aggregator.ingest(b)

        assertThat(result.merged).isFalse()
        assertThat(result.groupKey).isEqualTo("g-b")
    }

    @Test
    fun drainExpiredClearsStalePendingPayloads() {
        aggregator.ingest(MessageAggregator.IncomingMessage("g", "m1", "旧消息", base))

        val expired = aggregator.drainExpired(base + 90_001L)

        assertThat(expired).hasSize(1)
        assertThat(aggregator.drainExpired(base + 90_001L)).isEmpty()
    }

    @Test
    fun foldedPayloadRepeatingHistoryLines_doesNotDuplicateExistingLines() {
        // 折叠通知把此前若干条消息整段带回：聚合载荷保留历史行，只追加本次新增行，历史行不重复写入。
        val first = MessageAggregator.IncomingMessage(
            groupKey = "group-campus",
            messageId = "m1",
            text = "张三: 12.16 周二午餐｜黄焖鸡 11:10 取餐\n李四: 昨天那个团还有吗",
            epochMillis = base,
        )
        val foldedRepeat = MessageAggregator.IncomingMessage(
            groupKey = "group-campus",
            messageId = "m2",
            text = "张三: 12.16 周二午餐｜黄焖鸡 11:10 取餐\n李四: 今天天气不错哈哈哈",
            epochMillis = base + 14_000L,
        )

        aggregator.ingest(first)
        val merged = aggregator.ingest(foldedRepeat)

        assertThat(merged.text.lineSequence().toList())
            .containsExactly(
                "张三: 12.16 周二午餐｜黄焖鸡 11:10 取餐",
                "李四: 昨天那个团还有吗",
                "李四: 今天天气不错哈哈哈",
            ).inOrder()
    }

    @Test
    fun evict_dropsPendingPayloadSoNextMessageStartsFresh() {
        aggregator.ingest(MessageAggregator.IncomingMessage("g", "m1", "噪声回执", base))
        aggregator.evict("g")

        val next = aggregator.ingest(
            MessageAggregator.IncomingMessage("g", "m2", "开团正文", base + 5_000L),
        )

        assertThat(next.merged).isFalse()
        assertThat(next.messageIds).containsExactly("m2")
        assertThat(next.text).isEqualTo("开团正文")
    }
}
