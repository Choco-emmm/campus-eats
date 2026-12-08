package com.campuseats.order

import com.campuseats.storage.CourierType
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import java.time.LocalDate

class OrderScreenshotParsingTest {

    @Test
    fun offlineParserReadsItemsTotalDateCourierAndOrigin() {
        val text = """
            吐司 x2 ¥13.80
            碱水结 3份 ¥8.5
            实付 ¥44.00
            发货 2025-10-12
            顺丰冷链
            发货地：杭州
        """.trimIndent()

        val prefill = OrderOfflineParser.parse(text, today = LocalDate.of(2025, 10, 1))

        assertThat(prefill.items).hasSize(2)
        assertThat(prefill.items[0].name).isEqualTo("吐司")
        assertThat(prefill.items[0].quantity).isEqualTo(2)
        assertThat(prefill.items[0].unitPriceCents).isEqualTo(1380L)
        assertThat(prefill.items[1].name).isEqualTo("碱水结")
        assertThat(prefill.items[1].quantity).isEqualTo(3)
        assertThat(prefill.items[1].unitPriceCents).isEqualTo(850L)
        assertThat(prefill.totalPaidCents).isEqualTo(4400L)
        assertThat(prefill.shipDateEpochDay).isEqualTo(LocalDate.of(2025, 10, 12).toEpochDay())
        assertThat(prefill.courier).isEqualTo(CourierType.SF_EXPRESS_COLD)
        assertThat(prefill.origin).isEqualTo("杭州")
    }

    @Test
    fun offlineParserRollsShortShipDateIntoNextYear() {
        val prefill = OrderOfflineParser.parse(
            "可颂 x1 ¥9.9\n发货 3-2",
            today = LocalDate.of(2025, 12, 20),
        )

        assertThat(prefill.shipDateEpochDay).isEqualTo(LocalDate.of(2026, 3, 2).toEpochDay())
    }

    @Test
    fun offlineParserReturnsEmptyWhenNothingRecognizable() {
        val prefill = OrderOfflineParser.parse("今晚八点前截单，记得私聊我", today = LocalDate.of(2025, 10, 1))

        assertThat(prefill.items).isEmpty()
        assertThat(prefill.totalPaidCents).isNull()
        assertThat(prefill.shipDateEpochDay).isNull()
        assertThat(prefill.courier).isNull()
        assertThat(prefill.origin).isNull()
        assertThat(prefill.isEmpty).isTrue()
    }

    @Test
    fun aiParserAcceptsFencedJsonAndConvertsYuanTotal() {
        val raw = """
            好的，结果如下：
            ```json
            {"items":[{"name":"吐司","unitPriceCents":1380}],"totalYuan":27.6,
             "shipDate":"10-12","courier":"顺丰冷链","origin":"杭州"}
            ```
        """.trimIndent()

        val prefill = OrderAiResultParser.parse(raw, today = LocalDate.of(2025, 10, 1))

        assertThat(prefill).isNotNull()
        requireNotNull(prefill)
        assertThat(prefill.items.single().quantity).isEqualTo(1)
        assertThat(prefill.items.single().unitPriceCents).isEqualTo(1380L)
        assertThat(prefill.totalPaidCents).isEqualTo(2760L)
        assertThat(prefill.shipDateEpochDay).isEqualTo(LocalDate.of(2025, 10, 12).toEpochDay())
        assertThat(prefill.courier).isEqualTo(CourierType.SF_EXPRESS_COLD)
        assertThat(prefill.origin).isEqualTo("杭州")
    }

    @Test
    fun aiParserMapsBareCourierCompanyNames() {
        val raw = """{"items":[{"name":"盐可颂","quantity":1,"unitPriceCents":1200}],"courier":"中通"}"""

        val prefill = OrderAiResultParser.parse(raw, today)

        assertThat(prefill).isNotNull()
        assertThat(requireNotNull(prefill).courier).isEqualTo(CourierType.STANDARD)
    }

    @Test
    fun aiParserRejectsJsonWithoutItemsOrTotal() {
        assertThat(OrderAiResultParser.parse("""{"courier":"顺丰"}""", today)).isNull()
        assertThat(OrderAiResultParser.parse("抱歉我不确定这张图", today)).isNull()
    }

    private val today: LocalDate = LocalDate.of(2025, 10, 1)
}
