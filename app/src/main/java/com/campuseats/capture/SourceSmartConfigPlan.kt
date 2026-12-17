package com.campuseats.capture

import com.campuseats.parser.ParseMode
import com.campuseats.parser.StoredKeywordList
import com.campuseats.parser.TriggerMode
import com.campuseats.storage.BookingRepeat
import com.campuseats.storage.BookingWindowRule
import com.campuseats.storage.CampusMealSlot
import com.campuseats.storage.Merchant
import com.campuseats.storage.SupplyMode
import com.campuseats.storage.WatchSource
import kotlinx.serialization.json.*
import java.util.UUID

data class SourceSuggestion(
    val triggerMode: TriggerMode,
    val triggerAtAll: Boolean,
    val parseMode: ParseMode,
    val reason: String,
) {
    fun describe(): String = buildList {
        add(triggerMode.displayName)
        if (triggerMode == TriggerMode.CONDITIONAL && triggerAtAll) add("@所有人")
        add(parseMode.displayName)
    }.joinToString(" · ")
}

internal fun WatchSource.settings() = SourceSuggestion(triggerMode, triggerAtAll, parseMode, "")

data class SourceSmartConfigItem(
    val id: String,
    val title: String,
    val suggestion: String,
    val original: String? = null,
    val reason: String? = null,
) {
    val hasConflict: Boolean get() = original != null
    val defaultSelected: Boolean get() = !hasConflict
}

class SourceSmartConfigPlan internal constructor(
    internal val merchant: Merchant,
    internal val source: WatchSource,
    val bookingWindows: List<BookingWindowRule>,
    val sourceSuggestion: SourceSuggestion?,
    val addOpenKeywords: List<String>,
    val addBlockKeywords: List<String>,
    val ruleNote: String?,
) {
    val items: List<SourceSmartConfigItem> = buildList {
        bookingWindows.forEach { window ->
            val previous = merchant.bookingWindowRules.filter { it.slot == window.slot }
            val original = previous.takeIf { it.isNotEmpty() }?.joinToString("\n") {
                it.describeRule() + when (it.repeat) {
                    BookingRepeat.DAILY -> ""
                    BookingRepeat.WEEKLY -> " 每周 ${it.weekDays}"
                    BookingRepeat.MONTHLY -> " 每月 ${it.monthDays}"
                }
            }
            add(SourceSmartConfigItem(window.id, "预订窗口", window.describeRule(), original))
        }
        sourceSuggestion?.let {
            add(SourceSmartConfigItem("source", "触发与解析方式", it.describe(), source.settings().describe(), it.reason))
        }
        addOpenKeywords.forEach { add(SourceSmartConfigItem("open:$it", "新增开团词", it)) }
        addBlockKeywords.forEach { add(SourceSmartConfigItem("block:$it", "新增屏蔽词", it)) }
        ruleNote?.let {
            add(SourceSmartConfigItem("note", "发团规律说明", it, merchant.ruleNote?.takeIf(String::isNotBlank)))
        }
    }
}

private fun JsonElement?.text(): String? =
    (this as? JsonPrimitive)?.takeIf { it.isString }?.content?.trim()?.takeIf { it.isNotEmpty() }

private fun JsonObject.array(key: String) = (get(key) as? JsonArray).orEmpty()

private fun JsonObject.keywords(key: String, existing: List<String>) =
    array(key).mapNotNull { it.text() }.distinct().filterNot { it in existing }

private fun JsonObject.number(key: String) = (get(key) as? JsonPrimitive)?.intOrNull

private fun JsonObject.window(): BookingWindowRule? {
    val offset = if ("openDayOffset" in this) number("openDayOffset") ?: return null else 0
    val cutoffOffset = if ("cutoffDayOffset" in this) number("cutoffDayOffset") ?: return null else 0
    if (offset !in 0..14 || cutoffOffset !in 0..14) return null
    val pickup = number("pickupMinuteOfDay")
    if (this["pickupMinuteOfDay"] != null && this["pickupMinuteOfDay"] != JsonNull &&
        (pickup == null || pickup !in 0..1439)
    ) return null
    return BookingWindowRule(
        id = UUID.randomUUID().toString(),
        slot = CampusMealSlot.fromName(this["slot"].text()?.uppercase()) ?: return null,
        openMinuteOfDay = number("openMinuteOfDay")?.takeIf { it in 0..1439 } ?: return null,
        cutoffMinuteOfDay = number("cutoffMinuteOfDay")?.takeIf { it in 0..1439 } ?: return null,
        pickupMinuteOfDay = pickup,
        openDayOffset = offset,
        cutoffDayOffset = cutoffOffset,
    ).takeIf { it.validatePickupAfterCutoff() == null }
}

private fun JsonObject.sourceSuggestion(): SourceSuggestion? {
    val trigger = TriggerMode.entries.find { it.name == this["triggerMode"].text()?.uppercase() } ?: return null
    val parse = ParseMode.entries.find { it.name == this["parseMode"].text()?.uppercase() } ?: return null
    return SourceSuggestion(
        trigger, (this["triggerAtAll"] as? JsonPrimitive)?.booleanOrNull ?: return null,
        parse, this["reason"].text().orEmpty(),
    )
}

internal fun parseSourceSmartConfig(
    response: String,
    merchant: Merchant,
    source: WatchSource,
    existing: StoredKeywordList,
): SourceSmartConfigPlan? {
    val body = response.replace(Regex("(?is)<think>.*?</think>"), "")
    val start = body.indexOf('{')
    val end = body.lastIndexOf('}')
    if (start < 0 || end <= start) return null
    val json = runCatching { Json.parseToJsonElement(body.substring(start, end + 1)).jsonObject }.getOrNull()
        ?: return null
    val windows = if (merchant.supplyMode == SupplyMode.CAMPUS_GROUP_MEAL) {
        json.array("bookingWindows").mapNotNull { (it as? JsonObject)?.window() }.distinctBy { it.slot }
    } else emptyList()
    return SourceSmartConfigPlan(
        merchant, source, windows,
        (json["sourceSuggestion"] as? JsonObject)?.sourceSuggestion(),
        json.keywords("addOpenKeywords", existing.open),
        json.keywords("addBlockKeywords", existing.block),
        json["ruleNote"].text(),
    )
}
