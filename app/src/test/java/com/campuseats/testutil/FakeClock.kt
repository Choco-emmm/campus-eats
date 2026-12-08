package com.campuseats.testutil

import com.campuseats.core.Clock
import java.time.ZoneId

class FakeClock(
    private var currentMillis: Long = 1_760_000_000_000L,
    private val zone: ZoneId = ZoneId.of("Asia/Shanghai"),
) : Clock {
    override fun nowEpochMillis(): Long = currentMillis
    override fun zoneId(): ZoneId = zone

    fun advanceByMillis(deltaMillis: Long) {
        currentMillis += deltaMillis
    }

    fun setMillis(epochMillis: Long) {
        currentMillis = epochMillis
    }
}
