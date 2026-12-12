package com.campuseats.parser

import com.campuseats.core.Clock
import com.campuseats.core.Money
import com.campuseats.storage.SupplyMode
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException

/**
 * 主动导入 AI 结构化契约解析（纯 Kotlin，零 Android 依赖）。
 *
 * 模型返回宽容 JSON：缺字段 / 未知供给形态都不报错；解析不出任何可用线索时返回 null。
 * 时间字段接受 `yyyy-M-d HH:mm`、`yyyy/M/d HH:mm`、ISO `yyyy-MM-dd'T'HH:mm` 或 epoch 毫秒数，
 * 按注入时钟的本地时区落到 epoch millis；不再把 AI 文本交回本地时间规则二次抽取。
 */
object GroupBuyActiveAiParser {

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    private val dateTimeFormatters = listOf(
        DateTimeFormatter.ofPattern("yyyy-M-d HH:mm"),
        DateTimeFormatter.ofPattern("yyyy/M/d HH:mm"),
        DateTimeFormatter.ISO_LOCAL_DATE_TIME,
    )

    /** 解析 AI 原始返回为结构化草稿；内容不可用（非 JSON / 全空）时返回 null。 */
    fun parse(raw: String, clock: Clock): GroupBuyActiveDraft? {
        val body = extractJsonObject(raw) ?: return null
        val element = runCatching { json.parseToJsonElement(body) }.getOrNull() ?: return null
        val obj = element as? JsonObject ?: return null

        fun text(vararg keys: String): String? = keys.firstNotNullOfOrNull { key ->
            (obj[key] as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }
        }

        fun epochMillis(vararg keys: String): Long? = keys.firstNotNullOfOrNull { key ->
            val primitive = obj[key] as? JsonPrimitive ?: return@firstNotNullOfOrNull null
            val content = primitive.contentOrNull?.trim().orEmpty()
            content.toBigDecimalOrNull()?.let { it.toLong() }
                ?: parseTimeText(content, clock.zoneId())
        }

        val merchantName = text("merchantName", "merchant", "shopName", "name")
        val supplyMode = text("supplyMode", "supply")?.let { resolveSupplyMode(it) }

        val itemsArray = obj["items"] as? JsonArray
        val itemNames = itemsArray.orEmpty().mapNotNull { item ->
            when (item) {
                is JsonPrimitive -> item.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }
                is JsonObject -> {
                    val name = item["name"] as? JsonPrimitive
                    name?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }
                }
                else -> null
            }
        }.filter { it.length <= 20 }.distinct().take(8)

        val summary = text("summary", "note", "description", "remark")
        val priceCents = text("priceYuan", "unitPriceYuan", "price")
            ?.let { Money.parseYuanToCents(it) }
            ?: text("priceCents", "unitPriceCents")?.trim()?.toLongOrNull()

        val draft = GroupBuyActiveDraft(
            merchantName = merchantName,
            supplyMode = supplyMode,
            openAtEpochMillis = epochMillis("openAt", "openTime"),
            cutoffAtEpochMillis = epochMillis("cutoffAt", "cutoffTime", "deadlineAt"),
            pickupAtEpochMillis = epochMillis("pickupAt", "pickupTime"),
            itemNames = itemNames,
            summary = summary,
            priceCents = priceCents,
        )
        return draft.takeIf { !it.isEmpty }
    }

    private fun resolveSupplyMode(raw: String): SupplyMode? {
        val cleaned = raw.trim()
        return SupplyMode.all.firstOrNull { mode ->
            mode.code.equals(cleaned, ignoreCase = true) ||
                mode.displayName == cleaned
        }
    }

    private fun parseTimeText(content: String, zone: ZoneId): Long? {
        if (content.isBlank()) return null
        dateTimeFormatters.firstNotNullOfOrNull { formatter ->
            runCatching { LocalDateTime.parse(content, formatter) }.getOrNull()
        }?.let { return it.atZone(zone).toInstant().toEpochMilli() }

        // 仅日期（无时刻）：不编造当天时刻，返回 null。
        runCatching { LocalDate.parse(content, DateTimeFormatter.ISO_LOCAL_DATE) }.getOrNull()
            ?: runCatching { LocalDate.parse(content, DateTimeFormatter.ofPattern("yyyy-M-d")) }.getOrNull()
            ?: return null
        return null
    }

    private fun extractJsonObject(raw: String): String? {
        val start = raw.indexOf('{')
        val end = raw.lastIndexOf('}')
        if (start < 0 || end <= start) return null
        return raw.substring(start, end + 1)
    }
}
