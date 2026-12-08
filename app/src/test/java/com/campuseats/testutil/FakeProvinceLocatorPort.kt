package com.campuseats.testutil

import com.campuseats.core.ProvinceLocatorPort

/** 测试替身：按固定结果返回一次性省份定位，记录调用次数以便校验定位路径被触发。 */
class FakeProvinceLocatorPort(
    private val result: String?,
) : ProvinceLocatorPort {

    var locateCalls: Int = 0
        private set

    override suspend fun locateProvince(): String? {
        locateCalls++
        return result
    }
}
