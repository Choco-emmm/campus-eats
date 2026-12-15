package com.campuseats.storage

import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

private val sampleTime = DateTimeFormatter.ofPattern("MM-dd (EEE) HH:mm", Locale.SIMPLIFIED_CHINESE)
private val whitespace = Regex("\\s+")

/** 在首条通知的时间位置标注频次；保留正文中的数字，避免把不同场次压成同一条。 */
fun formatNotificationSamples(entries: List<DurableInboxEntry>, zoneId: ZoneId): String =
    entries.sortedBy { it.receivedAt }
        .groupBy { it.rawBody.trim().replace(whitespace, " ") }
        .filterKeys { it.isNotEmpty() }
        .entries.joinToString("\n") { (body, rows) ->
            val received = Instant.ofEpochMilli(rows.first().receivedAt).atZone(zoneId)
            val frequency = if (rows.size == 1) "" else " ×${rows.size}"
            "${sampleTime.format(received)} $body$frequency"
        }
