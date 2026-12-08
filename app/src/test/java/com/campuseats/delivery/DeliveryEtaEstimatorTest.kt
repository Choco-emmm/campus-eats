package com.campuseats.delivery

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DeliveryEtaEstimatorTest {

    @Test
    fun sameProvinceCitiesMapToSameTier() {
        assertEquals(DistanceTier.SAME_PROVINCE, DeliveryEtaEstimator.tierOf("广州", "深圳"))
        assertEquals(DistanceTier.SAME_PROVINCE, DeliveryEtaEstimator.tierOf("杭州", "宁波"))
    }

    @Test
    fun crossProvinceCitiesMapToCrossTier() {
        assertEquals(DistanceTier.CROSS_PROVINCE, DeliveryEtaEstimator.tierOf("杭州", "广州"))
        assertEquals(DistanceTier.CROSS_PROVINCE, DeliveryEtaEstimator.tierOf("杭州", "上海"))
    }

    @Test
    fun remoteProvinceWinsEvenWhenOriginIsRemoteToo() {
        assertEquals(DistanceTier.REMOTE, DeliveryEtaEstimator.tierOf("杭州", "乌鲁木齐"))
        assertEquals(DistanceTier.REMOTE, DeliveryEtaEstimator.tierOf("拉萨", "乌鲁木齐"))
    }

    @Test
    fun unknownPlaceFallsBackToNullInsteadOfGuessing() {
        assertNull(DeliveryEtaEstimator.tierOf("火星基地", "广州"))
        assertNull(DeliveryEtaEstimator.tierOf(null, "广州"))
        assertNull(DeliveryEtaEstimator.tierOf("杭州", "   "))
    }

    @Test
    fun expressCourierAddsOneToTwoDaysOnShipDate() {
        val eta = DeliveryEtaEstimator.estimate(
            shipEpochDay = 100L,
            courier = com.campuseats.storage.CourierType.SF_EXPRESS_COLD,
            tier = DistanceTier.SAME_PROVINCE,
        )!!
        assertEquals(101L, eta.startEpochDay)
        assertEquals(102L, eta.endEpochDay)

        val cross = DeliveryEtaEstimator.estimate(
            shipEpochDay = 100L,
            courier = com.campuseats.storage.CourierType.SF_EXPRESS_COLD,
            tier = DistanceTier.CROSS_PROVINCE,
        )!!
        assertEquals(102L, cross.startEpochDay)
        assertEquals(103L, cross.endEpochDay)
    }

    @Test
    fun regularCourierIsSlowerAndRemoteIsSlowest() {
        val regular = DeliveryEtaEstimator.estimate(
            shipEpochDay = 100L,
            courier = com.campuseats.storage.CourierType.STANDARD,
            tier = DistanceTier.SAME_PROVINCE,
        )!!
        assertEquals(103L, regular.startEpochDay)
        assertEquals(104L, regular.endEpochDay)

        val remote = DeliveryEtaEstimator.estimate(
            shipEpochDay = 100L,
            courier = com.campuseats.storage.CourierType.STANDARD,
            tier = DistanceTier.REMOTE,
        )!!
        assertEquals(106L, remote.startEpochDay)
        assertEquals(109L, remote.endEpochDay)
    }
}


