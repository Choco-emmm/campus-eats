package com.campuseats.core

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** 一天的毫秒数；跨仓储、统计与推荐复用，避免散落字面量。 */
const val DAY_MILLIS: Long = 86_400_000L

/** Deterministic time source injected across repositories, parsers, and schedulers (ADR-0002). */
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
