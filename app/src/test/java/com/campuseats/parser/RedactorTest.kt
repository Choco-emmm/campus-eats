package com.campuseats.parser

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class RedactorTest {

    @Test
    fun redact_replacesPhoneNumberAndKeepsBusinessText() {
        val raw = "甜品商家A 招牌菜A 明天11:30自取 联系电话 13812345678"

        val result = Redactor.redact(raw)

        assertThat(result.redactedText).doesNotContain("13812345678")
        assertThat(result.redactedText).contains(Redactor.PHONE_MASK)
        // 业务文本原样保留
        assertThat(result.redactedText).contains("甜品商家A")
        assertThat(result.redactedText).contains("招牌菜A")
        assertThat(result.redactedText).contains("明天11:30自取")
        assertThat(result.fields.map { it.category }).contains("phone")
    }

    @Test
    fun redact_replacesLongOrderNumber() {
        val raw = "订单号 2024120812345678901 实付 ¥12.30"

        val result = Redactor.redact(raw)

        assertThat(result.redactedText).doesNotContain("2024120812345678901")
        assertThat(result.redactedText).contains(Redactor.ORDER_MASK)
        assertThat(result.redactedText).contains("实付 ¥12.30")
        assertThat(result.fields.map { it.category }).contains("order")
    }

    @Test
    fun redact_masksRoomNumberButKeepsCampusBuildingPickupPoint() {
        val raw = "送到 3栋302室 楼下取餐"

        val result = Redactor.redact(raw)

        // 具体房间号隐藏；楼栋（校园取餐点）原样保留。
        assertThat(result.redactedText).doesNotContain("302室")
        assertThat(result.redactedText).contains("3栋")
        assertThat(result.redactedText).contains(Redactor.ADDRESS_MASK)
        assertThat(result.redactedText).contains("楼下取餐")
        assertThat(result.fields.map { it.category }).contains("address")
    }

    @Test
    fun redact_keepsBuildingDormitoryAndApartmentLabelsAsPickupPoints() {
        val raw = "面包商家B 宿舍A栋 自取；三饭3号楼；公寓2栋"

        val result = Redactor.redact(raw)

        // xx号楼 / xx栋 / 宿舍 / 公寓 这类校园取餐点不得再被抹成住址占位符。
        assertThat(result.redactedText).contains("宿舍A栋")
        assertThat(result.redactedText).contains("三饭3号楼")
        assertThat(result.redactedText).contains("公寓2栋")
        assertThat(result.redactedText).doesNotContain(Redactor.ADDRESS_MASK)
        assertThat(result.fields).isEmpty()
    }

    @Test
    fun redact_combinedSampleMasksPhoneOrderRoomKeepsBuilding() {
        val raw = "甜品商家A 招牌菜A 明天11:30自取 联系 13812345678；订单号 2024120812345678901；送到 3栋 302室"

        val result = Redactor.redact(raw)

        assertThat(result.redactedText).isEqualTo(
            "甜品商家A 招牌菜A 明天11:30自取 联系 [手机号已隐藏]；订单号 [订单号已隐藏]；送到 3栋 [住址已隐藏]",
        )
    }

    @Test
    fun redact_streetDoorplateAddressIsMaskedButOriginCityKept() {
        val raw = "收货 杭州市西湖区文三路100号 3号楼；发货地：杭州"

        val result = Redactor.redact(raw)

        assertThat(result.redactedText).doesNotContain("文三路100号")
        assertThat(result.redactedText).contains(Redactor.ADDRESS_MASK)
        // 校园楼栋取餐点保留；发货地只有城市，不是门牌，保留给 AI 判断距离档位。
        assertThat(result.redactedText).contains("3号楼")
        assertThat(result.redactedText).contains("发货地：杭州")
    }

    @Test
    fun redact_shortStreetNameWithUnitIsMasked() {
        val raw = "送到学苑路 12 号 5 层"

        val result = Redactor.redact(raw)

        assertThat(result.redactedText).doesNotContain("学苑路")
        assertThat(result.redactedText).doesNotContain("12 号")
        assertThat(result.redactedText).contains(Redactor.ADDRESS_MASK)
    }

    @Test
    fun redact_blankTextStaysBlank() {
        val result = Redactor.redact("   ")
        assertThat(result.redactedText.trim()).isEmpty()
        assertThat(result.fields).isEmpty()
    }

    @Test
    fun redact_doesNotMaskShortPricesOrTimes() {
        val raw = "招牌菜A ¥8.50 11:30—11:45 共1件"

        val result = Redactor.redact(raw)

        assertThat(result.redactedText).isEqualTo(raw)
        assertThat(result.fields).isEmpty()
    }
}
