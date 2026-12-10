package com.campuseats.ui.groupbuy

import com.campuseats.parser.WatchSourceType
import com.campuseats.storage.BookingState
import com.campuseats.storage.GroupBuyActivity
import com.campuseats.storage.GroupBuyDisposition
import com.campuseats.storage.PickupPoint
import com.campuseats.storage.WatchSource
import com.google.common.truth.Truth.assertThat
import org.junit.Test

/**
 * 活动可选取餐点与「上次选点」记忆的定位规则：
 * 候选不越出活动可选集合，记忆只从活动能定位到的发团来源取。
 */
class OfferedPickupPointsAndMemoryTest {

    private fun point(id: String, name: String): PickupPoint =
        PickupPoint(id = id, name = name, aliases = emptyList(), sortOrder = 0, createdAtEpochMillis = 1, updatedAtEpochMillis = 1)

    private fun source(
        id: String,
        merchantId: String,
        name: String,
        pickupPointIds: List<String> = emptyList(),
        lastPickupPointId: String? = null,
    ): WatchSource = WatchSource(
        id = id,
        merchantId = merchantId,
        sourceName = name,
        sourceType = WatchSourceType.GROUP_CHAT,
        enabled = true,
        pickupPointIds = pickupPointIds,
        lastPickupPointId = lastPickupPointId,
        createdAtEpochMillis = 1,
    )

    private fun activity(
        id: String = "a-1",
        merchantId: String = "m-1",
        channelEntryId: String? = null,
        summary: String = "今日团餐",
        pickupPointId: String? = null,
        providedPickupPointIds: List<String> = emptyList(),
    ): GroupBuyActivity = GroupBuyActivity(
        id = id,
        merchantId = merchantId,
        channelEntryId = channelEntryId,
        openAtEpochMillis = 1_760_000_000_000L,
        cutoffAtEpochMillis = null,
        cutoffIsEstimated = false,
        pickupAtEpochMillis = null,
        summary = summary,
        isClosed = false,
        disposition = GroupBuyDisposition.PENDING,
        manuallyEdited = false,
        pickupPointId = pickupPointId,
        providedPickupPointIds = providedPickupPointIds,
        bookingState = BookingState.ACCEPTING,
        createdAtEpochMillis = 1,
        updatedAtEpochMillis = 1,
    )

    @Test
    fun offeredPointsDropSourceExtrasOutsideActivity() {
        val sourcePoints = listOf(point("pp-1", "三饭"), point("pp-2", "南门"), point("pp-3", "东门"))

        val offered = offeredPickupPointsFor(
            activity(pickupPointId = "pp-1", providedPickupPointIds = listOf("pp-1", "pp-2")),
            sourcePoints,
        )

        assertThat(offered.map { it.id }).containsExactly("pp-1", "pp-2")
    }

    @Test
    fun offeredPointsFallBackToSourceConfigWhenActivityHasNone() {
        // 旧数据 / 自动捕获的活动没有可选集合：沿用来源支持点，不因为过滤把候选清空。
        val sourcePoints = listOf(point("pp-1", "三饭"), point("pp-2", "南门"))

        val offered = offeredPickupPointsFor(activity(), sourcePoints)

        assertThat(offered.map { it.id }).containsExactly("pp-1", "pp-2")
    }

    @Test
    fun offeredPointsStayEmptyWhenActivityPointsLeftSourceConfig() {
        // 活动可选点都被来源配置移除后不再提供候选：给出空态引导，而不是给出保存必失败的候选。
        val sourcePoints = listOf(point("pp-1", "三饭"))

        val offered = offeredPickupPointsFor(
            activity(pickupPointId = "pp-9", providedPickupPointIds = listOf("pp-9")),
            sourcePoints,
        )

        assertThat(offered).isEmpty()
    }

    @Test
    fun memoryFollowsSingleSourceOfMerchant() {
        val sources = listOf(source("ws-1", "m-1", "一号群", listOf("pp-1"), lastPickupPointId = "pp-1"))

        val memory = activityPickupMemory(sources, "m-1", channelTexts = emptyList(), summary = "今日团餐")

        assertThat(memory?.sourceId).isEqualTo("ws-1")
        assertThat(memory?.lastPickupPointId).isEqualTo("pp-1")
    }

    @Test
    fun memoryMatchesSourceByChannelLabelWhenMerchantHasSeveralSources() {
        val sources = listOf(
            source("ws-1", "m-1", "三饭团餐群", listOf("pp-1"), lastPickupPointId = "pp-1"),
            source("ws-2", "m-1", "南门甜品群", listOf("pp-2"), lastPickupPointId = "pp-2"),
        )

        val memory = activityPickupMemory(
            sources,
            "m-1",
            channelTexts = listOf("南门甜品群"),
            summary = "今日团餐 18:00 前取",
        )

        // 按活动关联入口定位到第二群：不取商家首个来源的记忆，避免两群取餐点串味。
        assertThat(memory?.sourceId).isEqualTo("ws-2")
        assertThat(memory?.lastPickupPointId).isEqualTo("pp-2")
    }

    @Test
    fun memoryMatchesSourceBySummaryTextWhenNoChannelLabel() {
        val sources = listOf(
            source("ws-1", "m-1", "三饭团餐群", listOf("pp-1"), lastPickupPointId = "pp-1"),
            source("ws-2", "m-1", "南门甜品群", listOf("pp-2"), lastPickupPointId = "pp-2"),
        )

        val memory = activityPickupMemory(
            sources,
            "m-1",
            channelTexts = emptyList(),
            summary = "【南门甜品群】周五吐司团，19:00 南门取",
        )

        assertThat(memory?.lastPickupPointId).isEqualTo("pp-2")
    }

    @Test
    fun memoryWithheldWhenSeveralSourcesCannotBeToldApart() {
        val sources = listOf(
            source("ws-1", "m-1", "三饭团餐群", listOf("pp-1"), lastPickupPointId = "pp-1"),
            source("ws-2", "m-1", "南门甜品群", listOf("pp-2"), lastPickupPointId = "pp-2"),
        )

        val memory = activityPickupMemory(sources, "m-1", channelTexts = emptyList(), summary = "今日团餐")

        // 定位不到归属来源就不预填：宁可不预选，也不把别的群用过的点带进来。
        assertThat(memory).isNull()
    }

    @Test
    fun memoryWithheldWhenHintsMatchSeveralSources() {
        val sources = listOf(
            source("ws-1", "m-1", "团餐群", listOf("pp-1"), lastPickupPointId = "pp-1"),
            source("ws-2", "m-1", "甜品群", listOf("pp-2"), lastPickupPointId = "pp-2"),
        )

        val memory = activityPickupMemory(
            sources,
            "m-1",
            channelTexts = listOf("团餐群 / 甜品群"),
            summary = "团餐群与甜品群拼单",
        )

        assertThat(memory).isNull()
    }

    @Test
    fun memoryIgnoresSourcesOfOtherMerchant() {
        val sources = listOf(
            source("ws-1", "m-1", "三饭团餐群", listOf("pp-1"), lastPickupPointId = "pp-1"),
            source("ws-9", "m-2", "南门甜品群", listOf("pp-2"), lastPickupPointId = "pp-2"),
        )

        assertThat(activityPickupMemory(sources, "m-2", emptyList(), "南门甜品群吐司团")?.sourceId)
            .isEqualTo("ws-9")
        assertThat(activityPickupMemory(sources, "m-3", emptyList(), "南门甜品群吐司团")).isNull()
        assertThat(activityPickupMemory(sources, null, emptyList(), "南门甜品群吐司团")).isNull()
    }
}
