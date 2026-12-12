package com.campuseats.parser

import com.campuseats.storage.SupplyMode
import com.campuseats.testutil.FakeClock
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneId

class GroupBuyActiveAiParserTest {

    private val clock = FakeClock(zone = ZoneId.of("Asia/Shanghai"))

    @Test
    fun regression_case_extractsMerchantNamePriceAndCutoffWithoutTreatingPriceAsDate() {
        val raw = """
            {
              "merchantName": "酷奇KUQI",
              "supplyMode": "ONLINE_BAKERY",
              "cutoffAt": "2025-12-14 20:00",
              "items": ["栗子泥奶酪球"],
              "summary": "栗子泥奶酪球 特价 9.9",
              "priceYuan": "9.9"
            }
        """.trimIndent()

        val draft = GroupBuyActiveAiParser.parse(raw, clock)

        requireNotNull(draft)
        assertThat(draft.merchantName).isEqualTo("酷奇KUQI")
        assertThat(draft.supplyMode).isEqualTo(SupplyMode.ONLINE_BAKERY)
        assertThat(draft.priceCents).isEqualTo(990L)
        val cutoff = LocalDateTime.ofInstant(
            java.time.Instant.ofEpochMilli(draft.cutoffAtEpochMillis!!),
            clock.zoneId(),
        )
        assertThat(cutoff.monthValue).isEqualTo(12)
        assertThat(cutoff.dayOfMonth).isEqualTo(14)
        assertThat(cutoff.hour).isEqualTo(20)
        assertThat(cutoff.minute).isEqualTo(0)
        // 价格 9.9 不得被当成 9/9 日期：开团 / 取餐时间保持为空。
        assertThat(draft.openAtEpochMillis).isNull()
        assertThat(draft.pickupAtEpochMillis).isNull()
        assertThat(draft.itemNames).containsExactly("栗子泥奶酪球")
    }

    @Test
    fun unknownSupplyMode_fallsBackToNull() {
        val raw = """
            { "merchantName": "某店", "supplyMode": "外星外卖", "summary": "凑单" }
        """.trimIndent()

        val draft = GroupBuyActiveAiParser.parse(raw, clock)

        requireNotNull(draft)
        assertThat(draft.supplyMode).isNull()
    }

    @Test
    fun itemsAcceptPlainStringsAndNameObjects() {
        val raw = """
            {
              "merchantName": "某店",
              "items": ["吐司", { "name": "奶茶" }]
            }
        """.trimIndent()

        val draft = GroupBuyActiveAiParser.parse(raw, clock)

        requireNotNull(draft)
        assertThat(draft.itemNames).containsExactly("吐司", "奶茶")
    }

    @Test
    fun nonJsonBody_returnsNull() {
        assertThat(GroupBuyActiveAiParser.parse("老板朋友圈随便发的一段文字，没有任何结构", clock)).isNull()
    }

    @Test
    fun emptyDraft_returnsNull() {
        assertThat(GroupBuyActiveAiParser.parse("{}", clock)).isNull()
    }
}
