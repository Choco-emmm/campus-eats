package com.campuseats.parser

import com.campuseats.testutil.FakeClock
import com.google.common.truth.Truth.assertThat
import org.junit.Test

class L2ResultParserTest {

    private val clock = FakeClock()

    @Test
    fun parse_fullLabeledResponseFillsDraftAndReusesTimeParser() {
        val response = """
            商家：甜品商家A
            时间：明天 11:30—11:45
            实付：¥8.50
            优惠：总优惠2.5
            品名：招牌菜A、番茄辣松
            摘要：周二下午团
        """.trimIndent()

        val draft = L2ResultParser.parse(response, clock)

        assertThat(draft.merchantName).isEqualTo("甜品商家A")
        assertThat(draft.paidPriceCents).isEqualTo(850)
        assertThat(draft.couponNote).isEqualTo("总优惠2.5")
        assertThat(draft.itemNames).containsExactly("招牌菜A", "番茄辣松")
        assertThat(draft.summary).isEqualTo("周二下午团")
        assertThat(draft.slots).hasSize(1)
        val slot = draft.slots.first()
        assertThat(slot.openMinuteOfDay).isEqualTo(11 * 60 + 30)
        assertThat(slot.pickupMinuteOfDay).isEqualTo(11 * 60 + 45)
    }

    @Test
    fun parse_partialResponseKeepsMissingFieldsNullable() {
        val draft = L2ResultParser.parse("商家：陌生商家C", clock)

        assertThat(draft.merchantName).isEqualTo("陌生商家C")
        assertThat(draft.paidPriceCents).isNull()
        assertThat(draft.couponNote).isNull()
        assertThat(draft.itemNames).isEmpty()
        assertThat(draft.slots).isEmpty()
        assertThat(draft.summary).isNull()
    }

    @Test
    fun parse_amountAnchorWorksWithoutLabelLine() {
        val draft = L2ResultParser.parse("店铺：面包商家B\n实付 ¥12.3", clock)

        assertThat(draft.merchantName).isEqualTo("面包商家B")
        assertThat(draft.paidPriceCents).isEqualTo(1230)
    }

    @Test
    fun parse_blankResponseReturnsEmptyDraft() {
        val draft = L2ResultParser.parse("   ", clock)

        assertThat(draft).isEqualTo(L2Draft.EMPTY)
    }

    @Test
    fun parse_openCutoffPickupKeysFillThreeRoleFields() {
        val response = """
            商家：甜品商家A
            开团：今晚 21:00
            截单：明天中午 12:00
            取餐：13:30
            品名：招牌菜A
        """.trimIndent()

        val draft = L2ResultParser.parse(response, clock)

        assertThat(draft.slots).hasSize(1)
        val slot = draft.slots.first()
        assertThat(slot.openMinuteOfDay).isEqualTo(21 * 60)
        assertThat(slot.cutoffMinuteOfDay).isEqualTo(12 * 60)
        assertThat(slot.pickupMinuteOfDay).isEqualTo(13 * 60 + 30)
    }

    @Test
    fun parse_jsonQuotedValueIsTrimmed() {
        val draft = L2ResultParser.parse("商家：\"番茄辣松面包店\"", clock)

        assertThat(draft.merchantName).isEqualTo("番茄辣松面包店")
    }
}
