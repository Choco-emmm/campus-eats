package com.campuseats.capture

import com.google.common.truth.Truth.assertThat
import org.junit.Test

/**
 * AI 识图输出 → [BillParser] 的契约用例。
 *
 * 提示词要求模型按「商家：/ 实付：/ 品名：」标签逐行返回；解析器同时要兼容用户从相册选原始票据截图。
 * 这两条链路任一漂移，界面就会重新出现「商家空 / 金额空 / 品名空」，因此用固定样例锁住。
 */
class MealCaptureContractTest {

    @Test
    fun labeledAiOutput_parsesMerchantPaidPriceAndItems() {
        val bill = BillParser.parse(
            """
            商家：陈开心面包厨房
            实付：3.90
            品名：荷笠带斜阳春面
            """.trimIndent(),
        )

        val order = bill.orders.single()
        assertThat(order.merchantName).isEqualTo("陈开心面包厨房")
        assertThat(order.paidPriceCents).isEqualTo(390L)
        assertThat(order.itemNames).containsExactly("荷笠带斜阳春面")
        assertThat(order.selectable).isTrue()
        assertThat(bill.warnings).isEmpty()
    }

    @Test
    fun labeledAiOutput_keepsDiscountAndCleansDuplicateBranchSuffix() {
        val bill = BillParser.parse(
            """
            商家：麦香园(大学城店)(大学城店)
            实付：¥28.50
            品名：香辣鸡腿堡、薯条
            总优惠：¥5
            """.trimIndent(),
        )

        val order = bill.orders.single()
        assertThat(order.merchantName).isEqualTo("麦香园(大学城店)")
        assertThat(order.paidPriceCents).isEqualTo(2850L)
        assertThat(order.itemNames).containsExactly("香辣鸡腿堡", "薯条").inOrder()
        assertThat(order.couponNote).isEqualTo("总优惠5")
    }

    @Test
    fun rawReceiptScreenshot_stillParsesMerchantAndPaidPrice() {
        val bill = BillParser.parse(
            """
            陈开心面包厨房 >
            订单已完成
            荷笠带斜阳春面
            配送费 ¥1.50
            实付 ¥3.90
            """.trimIndent(),
        )

        val order = bill.orders.single()
        assertThat(order.merchantName).isEqualTo("陈开心面包厨房")
        // 只锚定「实付」后的金额，不被配送费干扰。
        assertThat(order.paidPriceCents).isEqualTo(390L)
        assertThat(order.itemNames).containsExactly("荷笠带斜阳春面")
    }

    @Test
    fun labeledOutputWithoutMerchantOrPrice_reportsActionableWarnings() {
        val bill = BillParser.parse(
            """
            品名：荷笠带斜阳春面
            """.trimIndent(),
        )

        val order = bill.orders.single()
        assertThat(order.merchantName).isEmpty()
        assertThat(order.paidPriceCents).isNull()
        assertThat(bill.warnings).containsExactly(
            "没有识别到商家名，请在表单里补全",
            "有订单没识别到金额，请在表单里补全",
        )
    }
}
