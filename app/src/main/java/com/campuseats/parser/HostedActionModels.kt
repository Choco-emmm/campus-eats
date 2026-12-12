package com.campuseats.parser

import com.campuseats.core.Clock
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

/**
 * 来源级 AI 托管动作：新建活动 / 合并更新 / 纯停接关单 / 跳过。
 */
enum class HostedActionType { CREATE, MERGE_UPDATE, STOP_CLOSE, SKIP }

/**
 * 模型对本次动作结论的置信度：[HIGH] 字段与时间判断可靠；[LOW] 存疑或缺关键时间，
 * 落地时直落「待核实」开团活动，不再分流捕获线索。
 */
enum class HostedConfidence { HIGH, LOW }

/**
 * 模型严格结构化返回：动作 + 回填字段。字段缺失为 null，落地时回退商家既有值与本地规则。
 *
 * @param targetActivityId [MERGE_UPDATE] / [STOP_CLOSE] 指向的既有活动 id；为空时按商家与作用域定位。
 * @param supplyMode AI 推断的供给形态；推断不出为 null，沿用商家默认形态。
 * @param openAtEpochMillis 开团时刻（本地时区 epoch 毫秒）；未识别到为 null。
 * @param cutoffAtEpochMillis 截单时刻；未识别到为 null。
 * @param pickupAtEpochMillis 取餐时刻；未识别到为 null。
 * @param pickupPointId 命中的常用取餐点 id；未命中为 null。
 * @param pickupPointRaw 原文取餐点描述；未识别到为 null。
 * @param summary 一句话摘要；未识别到为 null。
 * @param confidence 结论置信度；缺省按 [HIGH] 处理。
 */
data class HostedAction(
    val type: HostedActionType,
    val targetActivityId: String? = null,
    val supplyMode: SupplyMode? = null,
    val openAtEpochMillis: Long? = null,
    val cutoffAtEpochMillis: Long? = null,
    val pickupAtEpochMillis: Long? = null,
    val pickupPointId: String? = null,
    val pickupPointRaw: String? = null,
    val summary: String? = null,
    val confidence: HostedConfidence = HostedConfidence.HIGH,
)

/**
 * 托管动作契约解析（纯 Kotlin，零 Android 依赖）：宽容 JSON，缺字段 / 未知形态不报错；
 * 解析不出可用动作时返回 null，由编排层降级本地兜底，通知不丢失。
 */
object HostedActionParser {

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    private val dateTimeFormatters = listOf(
        DateTimeFormatter.ofPattern("yyyy-M-d HH:mm"),
        DateTimeFormatter.ofPattern("yyyy/M/d HH:mm"),
        DateTimeFormatter.ISO_LOCAL_DATE_TIME,
    )

    /** 解析 AI 原始返回为结构化动作列表；内容不可用（非 JSON / 全空）时返回空列表。 */
    fun parseActions(raw: String?, clock: Clock): List<HostedAction> {
        val body = extractJsonObject(raw) ?: return emptyList()
        val element = runCatching { json.parseToJsonElement(body) }.getOrNull() ?: return emptyList()
        val root = element as? JsonObject ?: return emptyList()

        val actionsArray = root["actions"] as? JsonArray
        if (actionsArray != null) {
            return actionsArray.mapNotNull { item ->
                (item as? JsonObject)?.let { parseActionObject(it, clock) }
            }
        }
        return listOfNotNull(parseActionObject(root, clock))
    }

    /** 兼容单动作返回：取动作列表首条；不可用时返回 null。 */
    fun parse(raw: String?, clock: Clock): HostedAction? = parseActions(raw, clock).firstOrNull()

    private fun parseActionObject(obj: JsonObject, clock: Clock): HostedAction? {
        val actionText = obj.text("action") ?: return null
        val type = runCatching { HostedActionType.valueOf(actionText.trim().uppercase()) }
            .getOrNull() ?: return null
        if (type == HostedActionType.SKIP) return HostedAction(HostedActionType.SKIP)

        val targetId = obj.text("targetActivityId", "activityId")?.takeIf { it.isNotBlank() }
        val supplyMode = obj.text("supplyMode", "supply")?.let(::resolveSupplyMode)
        val openAt = obj.epochMillis("openAt", "openTime", zone = clock.zoneId())
        val cutoffAt = obj.epochMillis("cutoffAt", "cutoffTime", "deadlineAt", zone = clock.zoneId())
        val pickupAt = obj.epochMillis("pickupAt", "pickupTime", zone = clock.zoneId())
        val pickupPointId = obj.text("pickupPointId")?.takeIf { it.isNotBlank() }
        val pickupPointRaw = obj.text("pickupPointRaw", "pickupPoint")?.takeIf { it.isNotBlank() }
        val summary = obj.text("summary", "note", "description", "remark")
        val confidence = obj.text("confidence")?.let { label ->
            runCatching { HostedConfidence.valueOf(label.trim().uppercase()) }.getOrNull()
        } ?: HostedConfidence.HIGH

        return HostedAction(
            type = type,
            targetActivityId = targetId,
            supplyMode = supplyMode,
            openAtEpochMillis = openAt,
            cutoffAtEpochMillis = cutoffAt,
            pickupAtEpochMillis = pickupAt,
            pickupPointId = pickupPointId,
            pickupPointRaw = pickupPointRaw,
            summary = summary,
            confidence = confidence,
        )
    }

    private fun JsonObject.text(vararg keys: String): String? = keys.firstNotNullOfOrNull { key ->
        (this[key] as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }
    }

    private fun JsonObject.epochMillis(vararg keys: String, zone: ZoneId): Long? =
        keys.firstNotNullOfOrNull { key ->
            val primitive = this[key] as? JsonPrimitive ?: return@firstNotNullOfOrNull null
            val content = primitive.contentOrNull?.trim().orEmpty()
            content.toBigDecimalOrNull()?.let { it.toLong() }
                ?: parseTimeText(content, zone)
        }

    private fun resolveSupplyMode(raw: String): SupplyMode? {
        val cleaned = raw.trim()
        return SupplyMode.all.firstOrNull { mode ->
            mode.code.equals(cleaned, ignoreCase = true) || mode.displayName == cleaned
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

    private fun extractJsonObject(raw: String?): String? {
        if (raw.isNullOrBlank()) return null
        val start = raw.indexOf('{')
        val end = raw.lastIndexOf('}')
        if (start < 0 || end <= start) return null
        return raw.substring(start, end + 1)
    }
}
