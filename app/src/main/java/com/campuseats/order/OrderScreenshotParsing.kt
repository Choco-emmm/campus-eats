package com.campuseats.order

import com.campuseats.storage.CourierType
import kotlinx.serialization.json.contentOrNull
import java.time.LocalDate
import java.time.format.DateTimeFormatter

/** AI / 离线规则识别出的跟团订单预填内容；缺失字段保持 null，绝不编造。 */
data class OrderPrefill(
    val items: List<OrderPrefillItem> = emptyList(),
    val totalPaidCents: Long? = null,
    val shipDateEpochDay: Long? = null,
    val courier: CourierType? = null,
    val origin: String? = null,
) {
    val isEmpty: Boolean
        get() = items.isEmpty() && totalPaidCents == null && shipDateEpochDay == null &&
            courier == null && origin == null
}

data class OrderPrefillItem(
    val name: String,
    val quantity: Int,
    val unitPriceCents: Long,
)

/**
 * 本地离线订单截图解析（纯 Kotlin）：只抓显式出现的「商品 x 数量 单价」「实付 / 合计」，
 * 以及明确写出的发货日期 / 快递 / 发货地；找不到就不填。
 */
object OrderOfflineParser {

    private val totalRegex = Regex(
        """(?:实付|合计|总计|共付|合计金额)\s*[:：]?\s*[¥￥]?\s*(\d+(?:\.\d{1,2})?)""",
    )
    private val itemRegex = Regex(
        """([一-龥A-Za-z0-9（）()·\-]{2,20}?)\s*[x×*]\s*(\d{1,3})\s*[¥￥]?\s*(\d+(?:\.\d{1,2})?)""",
    )
    private val itemRegexAlt = Regex(
        """([一-龥A-Za-z0-9（）()·\-]{2,20}?)\s+(\d{1,3})\s*份\s*[¥￥]?\s*(\d+(?:\.\d{1,2})?)""",
    )
    private val dateRegex = Regex(
        """(?:发货|发出|寄出)?\s*(\d{4})[-/.年](\d{1,2})[-/.月](\d{1,2})""",
    )
    private val shortDateRegex = Regex("""(?:发货|发出|寄出)[^\d]{0,6}(\d{1,2})[-/.月](\d{1,2})""")
    private val originRegex = Regex("""(?:发货地|发出地|从)\s*[:：]?\s*([一-龥]{2,10})""")

    fun parse(text: String, today: LocalDate): OrderPrefill {
        val lines = text.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.toList()

        val items = lines.flatMap { line ->
            itemRegex.findAll(line).map { match ->
                OrderPrefillItem(
                    name = match.groupValues[1].trim(),
                    quantity = match.groupValues[2].toIntOrNull()?.coerceAtLeast(1) ?: 1,
                    unitPriceCents = yuanToCents(match.groupValues[3]) ?: 0L,
                )
            }.toList() + itemRegexAlt.findAll(line).map { match ->
                OrderPrefillItem(
                    name = match.groupValues[1].trim(),
                    quantity = match.groupValues[2].toIntOrNull()?.coerceAtLeast(1) ?: 1,
                    unitPriceCents = yuanToCents(match.groupValues[3]) ?: 0L,
                )
            }.toList()
        }.filter { it.unitPriceCents > 0 }.distinctBy { it.name to it.quantity }

        val total = totalRegex.find(text)?.groupValues?.get(1)?.let { yuanToCents(it) }

        val date = dateRegex.find(text)?.let { match ->
            runCatching {
                LocalDate.of(match.groupValues[1].toInt(), match.groupValues[2].toInt(), match.groupValues[3].toInt())
            }.getOrNull()
        } ?: shortDateRegex.find(text)?.let { match ->
            runCatching {
                val month = match.groupValues[1].toInt()
                val day = match.groupValues[2].toInt()
                var date = LocalDate.of(today.year, month, day)
                if (date.isBefore(today)) date = date.plusYears(1)
                date
            }.getOrNull()
        }

        val courier = when {
            text.contains("顺丰") && (text.contains("冷链") || text.contains("特快")) -> CourierType.SF_EXPRESS_COLD
            text.contains("顺丰") || text.contains("京东") -> CourierType.SF_STANDARD_JD
            text.contains("快递") || text.contains("中通") || text.contains("圆通") || text.contains("韵达") ->
                CourierType.STANDARD
            else -> null
        }

        return OrderPrefill(
            items = items,
            totalPaidCents = total,
            shipDateEpochDay = date?.toEpochDay(),
            courier = courier,
            origin = originRegex.find(text)?.groupValues?.get(1)?.trim()?.takeIf { it.isNotEmpty() },
        )
    }

    fun yuanToCents(raw: String): Long? =
        raw.trim().toBigDecimalOrNull()?.multiply(java.math.BigDecimal(100))?.toLong()
}

/**
 * AI 返回 JSON 的稳健解析：宽容缺失字段、未知快递类型；解析不出商品与总价视为失败。
 */
object OrderAiResultParser {

    private val json = kotlinx.serialization.json.Json { ignoreUnknownKeys = true; isLenient = true }

    fun parse(raw: String, today: LocalDate): OrderPrefill? {
        val body = extractJsonObject(raw) ?: return null
        val element = runCatching { json.parseToJsonElement(body) }.getOrNull() ?: return null
        val obj = element as? kotlinx.serialization.json.JsonObject ?: return null

        fun text(key: String): String? =
            (obj[key] as? kotlinx.serialization.json.JsonPrimitive)?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }

        fun long(key: String): Long? =
            (obj[key] as? kotlinx.serialization.json.JsonPrimitive)?.contentOrNull
                ?.trim()?.toBigDecimalOrNull()?.toLong()

        val itemsArray = obj["items"] as? kotlinx.serialization.json.JsonArray
        val items = itemsArray.orEmpty().mapNotNull { item ->
            val itemObj = item as? kotlinx.serialization.json.JsonObject ?: return@mapNotNull null
            val itemJson = kotlinx.serialization.json.JsonObject(itemObj)
            fun field(name: String): String? =
                (itemJson[name] as? kotlinx.serialization.json.JsonPrimitive)?.contentOrNull?.trim()
            val name = field("name")?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
            val quantity = field("quantity")?.toIntOrNull()?.coerceAtLeast(1) ?: 1
            val price = field("unitPriceCents")?.toLongOrNull()
                ?: field("unitPriceYuan")?.toBigDecimalOrNull()?.multiply(java.math.BigDecimal(100))?.toLong()
                ?: return@mapNotNull null
            OrderPrefillItem(name = name, quantity = quantity, unitPriceCents = price)
        }

        val ship = long("shipDateEpochDay")?.let { LocalDate.ofEpochDay(it) }
            ?: text("shipDate")?.let { rawDate ->
                listOf("yyyy-M-d", "yyyy/M/d", "M-d").firstNotNullOfOrNull { pattern ->
                    runCatching {
                        if (pattern == "M-d") {
                            var date = LocalDate.parse("${today.year}-$rawDate", DateTimeFormatter.ofPattern("yyyy-M-d"))
                            if (date.isBefore(today)) date = date.plusYears(1)
                            date
                        } else {
                            LocalDate.parse(rawDate, DateTimeFormatter.ofPattern(pattern))
                        }
                    }.getOrNull()
                }
            }

        val courier = text("courier")?.let { raw ->
            CourierType.entries.firstOrNull { it.name.equals(raw, ignoreCase = true) || it.displayName == raw }
                ?: when {
                    raw.contains("冷链") || raw.contains("特快") -> CourierType.SF_EXPRESS_COLD
                    raw.contains("顺丰") || raw.contains("京东") -> CourierType.SF_STANDARD_JD
                    raw.contains("中通") || raw.contains("圆通") || raw.contains("韵达") ||
                        raw.contains("申通") || raw.contains("极兔") || raw.contains("快递") ->
                        CourierType.STANDARD
                    else -> null
                }
        }

        val prefill = OrderPrefill(
            items = items,
            totalPaidCents = long("totalPaidCents")
                ?: text("totalYuan")?.toBigDecimalOrNull()
                    ?.multiply(java.math.BigDecimal(100))?.toLong(),
            shipDateEpochDay = ship?.toEpochDay(),
            courier = courier,
            origin = text("origin"),
        )
        return prefill.takeIf { it.items.isNotEmpty() || it.totalPaidCents != null }
    }

    private fun extractJsonObject(raw: String): String? {
        val start = raw.indexOf('{')
        val end = raw.lastIndexOf('}')
        if (start < 0 || end <= start) return null
        return raw.substring(start, end + 1)
    }
}

/** 订单截图识别结果：原文仅本机展示，[redactedText] 才是可外发载荷。 */
data class OrderRecognition(
    val imagePath: String,
    val rawText: String,
    val redactedText: String,
    val redactedFieldCount: Int,
    val offline: OrderPrefill,
    /** 直传 AI 成功解析出的预填；为空表示结果来自离线 OCR。 */
    val aiPrefill: OrderPrefill? = null,
    /** AI 不可用后回退离线识别的用户可见提示；直传成功时为空。 */
    val fallbackHint: String? = null,
)
