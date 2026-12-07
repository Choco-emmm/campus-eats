package com.campuseats.core

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/**
 * Outer test seam #1 (ADR-0002 / Spec #10): deterministic time source.
 */
interface Clock {
    fun nowEpochMillis(): Long
    fun zoneId(): ZoneId

    fun nowInstant(): Instant = Instant.ofEpochMilli(nowEpochMillis())
    fun today(): LocalDate = nowInstant().atZone(zoneId()).toLocalDate()
}

class SystemClock(
    private val zone: ZoneId = ZoneId.systemDefault(),
) : Clock {
    override fun nowEpochMillis(): Long = System.currentTimeMillis()
    override fun zoneId(): ZoneId = zone
}
