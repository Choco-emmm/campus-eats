package com.campuseats.storage

import com.google.common.truth.Truth.assertThat
import org.junit.Assert.assertThrows
import org.junit.Test

/**
 * 入口层供给形态准入：只允许校园团餐 / 线上团购开团，常驻外卖与零售品牌在入口拒绝。
 * 仓库不做形态策略（见 [GroupBuyRepository.upsert] 注释），因此这条判定必须有独立断言。
 */
class GroupBuyActivityEntryGateTest {

    @Test
    fun campusGroupMeal_allowsGroupBuyEntry() {
        assertThat(SupplyMode.CAMPUS_GROUP_MEAL.groupBuyActivityEntry())
            .isEqualTo(GroupBuyActivityEntry.Allowed)
    }

    @Test
    fun onlineBakery_allowsGroupBuyEntry() {
        assertThat(SupplyMode.ONLINE_BAKERY.groupBuyActivityEntry())
            .isEqualTo(GroupBuyActivityEntry.Allowed)
    }

    @Test
    fun delivery_rejectsWithSupplyModeName() {
        val gate = SupplyMode.DELIVERY.groupBuyActivityEntry()
        assertThat(gate).isInstanceOf(GroupBuyActivityEntry.Rejected::class.java)
        assertThat((gate as GroupBuyActivityEntry.Rejected).reason)
            .isEqualTo("常驻外卖不支持开团活动，只能记订单 / 囤货")
    }

    @Test
    fun retailBrand_rejectsWithSupplyModeName() {
        val gate = SupplyMode.RETAIL_BRAND.groupBuyActivityEntry()
        assertThat(gate).isInstanceOf(GroupBuyActivityEntry.Rejected::class.java)
        assertThat((gate as GroupBuyActivityEntry.Rejected).reason)
            .isEqualTo("零售品牌不支持开团活动，只能记订单 / 囤货")
    }

    @Test
    fun requireEntry_throwsIllegalArgumentWhenRejected() {
        SupplyMode.CAMPUS_GROUP_MEAL.requireGroupBuyActivityEntry()
        SupplyMode.ONLINE_BAKERY.requireGroupBuyActivityEntry()

        val error = assertThrows(IllegalArgumentException::class.java) {
            SupplyMode.DELIVERY.requireGroupBuyActivityEntry()
        }
        assertThat(error.message).isEqualTo("常驻外卖不支持开团活动，只能记订单 / 囤货")
    }
}
