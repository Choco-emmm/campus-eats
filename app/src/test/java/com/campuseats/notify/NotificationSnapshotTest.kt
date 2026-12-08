package com.campuseats.notify

import com.google.common.truth.Truth.assertThat
import org.junit.Test

/**
 * 展示文本匹配口径：扩展长文本比基础摘要更完整时纳入关键词 / 源渠道匹配；
 * 更短或缺失时保持基础摘要降噪行为不变。
 */
class NotificationSnapshotTest {

    private fun snapshot(
        title: String? = "甜品团",
        text: String? = "上新通知",
        expandedText: String? = null,
    ) = NotificationSnapshot(
        packageName = "com.tencent.mm",
        channelId = "message_channel_1751631527047",
        category = "msg",
        title = title,
        text = text,
        key = "0|com.tencent.mm|1|null|10001",
        tag = null,
        id = 1,
        postTimeMillis = 1_760_000_000_000L,
        expandedText = expandedText,
    )

    @Test
    fun displayText_usesLongerExpandedTextSoMerchantKeywordIsNotLost() {
        val snapshot = snapshot(
            expandedText = "甜品商家A：明天 11:40 开团下单",
        )

        assertThat(snapshot.displayText).contains("甜品商家A")
        assertThat(snapshot.displayText).contains("开团")
        assertThat(snapshot.displayText).doesNotContain("上新通知")
    }

    @Test
    fun displayText_fallsBackToBaseWhenExpandedIsShorter() {
        val snapshot = snapshot(
            text = "甜品商家A：明天 11:40 开团下单",
            expandedText = "上新通知",
        )

        assertThat(snapshot.displayText).isEqualTo("甜品团 甜品商家A：明天 11:40 开团下单")
    }

    @Test
    fun displayText_fallsBackToBaseWhenExpandedIsAbsent() {
        val snapshot = snapshot(text = "甜品商家A：明天 11:40 开团下单")

        assertThat(snapshot.displayText).isEqualTo("甜品团 甜品商家A：明天 11:40 开团下单")
    }
}
