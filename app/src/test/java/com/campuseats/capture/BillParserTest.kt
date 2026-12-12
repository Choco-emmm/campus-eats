package com.campuseats.capture

import com.google.common.truth.Truth.assertThat
import org.junit.Test

/**
 * 账单解析规则（Spec #15）：锚定词取价、广告干扰价、用券备注、已取消 / 非餐饮过滤、
 * 多单列表与重复分店后缀清洗。文本均来自 `docs/samples/device-capture-samples.md` 的脱敏结构。
 */
class BillParserTest {

    private val meituanDetail = """
        17:32
        订单已完成
        商品费用
        甜品商家A(分店A) >
        共1件
        招牌菜A
        合计 ¥11
        实付 ¥8.5
        总优惠 ¥2.5
    """.trimIndent()

    private val taobaoDetailWithAd = """
        闪购外卖
        淘金币限时领取
        可抵3.0元
        ¥20
        ¥7.8
        订单已送达
        闪购 商家X(分店A)(分店A) >
        共3件
        总优惠 ¥20.9
        实付 ¥12.3
        招牌菜A
        汤品C
    """.trimIndent()

    private val taobaoListPage = """
        全部订单
        甜品商家A(分店A) >
        已完成
        招牌菜A
        ¥12.8
        商家X >
        已完成
        骑行套餐(单车)
        ¥3.5
        商家Y >
        已取消
        招牌菜B
        ¥15
        没有更多了
    """.trimIndent()

    @Test
    fun meituanDetail_usesPaidAnchorAndKeepsCouponNote() {
        val bill = BillParser.parse(meituanDetail)

        assertThat(bill.orders).hasSize(1)
        val order = bill.orders.single()
        assertThat(order.merchantName).isEqualTo("甜品商家A(分店A)")
        assertThat(order.paidPriceCents).isEqualTo(850)
        assertThat(order.paidPriceText).isEqualTo("¥8.50")
        assertThat(order.couponNote).contains("总优惠")
        assertThat(order.itemNames).contains("招牌菜A")
        assertThat(order.selectable).isTrue()
    }

    @Test
    fun taobaoDetail_ignoresTaobaoCoinAdPricesAndCleansDuplicateBranch() {
        val bill = BillParser.parse(taobaoDetailWithAd)

        val order = bill.orders.single()
        // 广告卡的 ¥20 / ¥7.8 / 可抵3.0元 都不能成为实付价
        assertThat(order.merchantName).isEqualTo("商家X(分店A)")
        assertThat(order.paidPriceCents).isEqualTo(1230)
        assertThat(order.couponNote).contains("总优惠20.9")
        assertThat(order.itemNames).containsExactly("招牌菜A", "汤品C").inOrder()
    }

    @Test
    fun listPage_returnsEveryCardAndFiltersCancelledAndNonFood() {
        val bill = BillParser.parse(taobaoListPage)

        assertThat(bill.orders).hasSize(3)
        assertThat(bill.selectableOrders).hasSize(1)

        val cancelled = bill.orders[2]
        assertThat(cancelled.cancelled).isTrue()
        assertThat(cancelled.selectable).isFalse()

        val bike = bill.orders[1]
        assertThat(bike.nonFood).isTrue()
        assertThat(bike.selectable).isFalse()

        assertThat(bill.selectableOrders.single().paidPriceCents).isEqualTo(1280)
    }

    @Test
    fun amountFallsBackToFirstYenWhenNoAnchorPresent() {
        val bill = BillParser.parse(
            """
                商家Z >
                已送达
                招牌菜D
                ¥9.9
            """.trimIndent()
        )

        assertThat(bill.orders.single().paidPriceCents).isEqualTo(990)
    }

    @Test
    fun missingMerchantStillYieldsEditableOrderWithWarning() {
        val bill = BillParser.parse(
            """
                招牌菜A
                ¥12
                完成时间 2025-10-08 12:10
            """.trimIndent()
        )

        assertThat(bill.orders).hasSize(1)
        assertThat(bill.orders.single().merchantName).isEmpty()
        assertThat(bill.orders.single().paidPriceCents).isEqualTo(1200)
        assertThat(bill.warnings).isNotEmpty()
    }

    @Test
    fun aiLabeledOutput_fillsMerchantPaidAndItems() {
        val bill = BillParser.parse(
            """
            商家名：陈开心面包厨房
            实付：3.9
            品名：荷笠带斜阳春面、快递包装（必选）
            数量：1件
            """.trimIndent(),
        )

        val order = bill.orders.single()
        assertThat(order.merchantName).isEqualTo("陈开心面包厨房")
        assertThat(order.paidPriceCents).isEqualTo(390)
        assertThat(order.itemNames).containsExactly("荷笠带斜阳春面", "快递包装（必选）")
        assertThat(order.selectable).isTrue()
        assertThat(bill.warnings).isEmpty()
    }

    @Test
    fun aiLabeledOutput_withoutPrice_warnsAndLeavesPaidNull() {
        val bill = BillParser.parse(
            """
            商家：陈开心面包厨房
            品名：荷笠带斜阳春面
            """.trimIndent(),
        )

        assertThat(bill.orders.single().merchantName).isEqualTo("陈开心面包厨房")
        assertThat(bill.orders.single().paidPriceCents).isNull()
        assertThat(bill.warnings).contains("有订单没识别到金额，请在表单里补全")
    }

    @Test
    fun cleanMerchantName_collapsesRepeatedBranchSuffixesOnly() {
        assertThat(BillParser.cleanMerchantName("商家X(分店A)(分店A)")).isEqualTo("商家X(分店A)")
        assertThat(BillParser.cleanMerchantName("商家X（分店A）（分店A）")).isEqualTo("商家X（分店A）")
        assertThat(BillParser.cleanMerchantName("商家X(分店A)(分店B)")).isEqualTo("商家X(分店A)(分店B)")
        assertThat(BillParser.cleanMerchantName("甜品商家A")).isEqualTo("甜品商家A")
    }

    @Test
    fun yuanTextToCents_handlesOneAndTwoDecimals() {
        assertThat(BillParser.yuanTextToCents("8.5")).isEqualTo(850)
        assertThat(BillParser.yuanTextToCents("12.30")).isEqualTo(1230)
        assertThat(BillParser.yuanTextToCents("11")).isEqualTo(1100)
        assertThat(BillParser.yuanTextToCents("")).isNull()
    }
}
