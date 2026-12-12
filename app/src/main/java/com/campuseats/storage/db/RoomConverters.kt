package com.campuseats.storage.db

import androidx.room.TypeConverter
import com.campuseats.storage.CaptureLeadSource
import com.campuseats.storage.CaptureLeadStatus
import com.campuseats.delivery.DistanceTier
import com.campuseats.parser.ParseMode
import com.campuseats.parser.StoredKeywordList
import com.campuseats.parser.TriggerMode
import com.campuseats.parser.WatchSourceType
import com.campuseats.storage.ChannelPlatform
import com.campuseats.storage.CourierType
import com.campuseats.storage.GroupBuyDisposition
import com.campuseats.storage.GroupBuyOrderItem
import com.campuseats.storage.LeadSlot
import com.campuseats.storage.MealSentiment
import com.campuseats.storage.MealSlot
import com.campuseats.storage.MerchantMatchTier
import com.campuseats.storage.MerchantSchedule
import com.campuseats.storage.MerchantStance
import com.campuseats.storage.BookingWindowRulesEnvelope
import com.campuseats.storage.CampusMealSlot
import com.campuseats.storage.MealBookingWindow
import com.campuseats.storage.toRule
import com.campuseats.storage.PantryStorageType
import com.campuseats.storage.SupplyMode
import com.campuseats.storage.TrackedItemTag
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject

class RoomConverters {
    private val json = Json { ignoreUnknownKeys = true }

    @TypeConverter
    fun fromSupplyMode(value: SupplyMode): String = value.code

    @TypeConverter
    fun toSupplyMode(raw: String): SupplyMode = SupplyMode.fromCode(raw)

    @TypeConverter
    fun fromPantryStorageType(value: PantryStorageType): String = value.name

    @TypeConverter
    fun toPantryStorageType(raw: String?): PantryStorageType = PantryStorageType.fromRaw(raw)

    @TypeConverter
    fun fromTrackedItemTag(value: TrackedItemTag): String = value.name

    @TypeConverter
    fun toTrackedItemTag(raw: String?): TrackedItemTag = TrackedItemTag.fromRaw(raw)

    @TypeConverter
    fun fromMerchantStance(value: MerchantStance): String = value.name

    @TypeConverter
    fun toMerchantStance(raw: String?): MerchantStance =
        runCatching { MerchantStance.valueOf(raw ?: "") }.getOrDefault(MerchantStance.TO_EXPLORE)

    @TypeConverter
    fun fromMerchantSchedule(value: MerchantSchedule): String = value.code

    @TypeConverter
    fun toMerchantSchedule(raw: String?): MerchantSchedule =
        raw?.let { runCatching { MerchantSchedule.fromCode(it) }.getOrNull() } ?: MerchantSchedule.PERMANENT

    @TypeConverter
    fun fromMealSlot(value: MealSlot?): String? = value?.name

    @TypeConverter
    fun toMealSlot(raw: String?): MealSlot? = MealSlot.fromRaw(raw)

    @TypeConverter
    fun fromChannelPlatform(value: ChannelPlatform): String = value.name

    @TypeConverter
    fun toChannelPlatform(raw: String): ChannelPlatform = ChannelPlatform.fromRaw(raw)

    @TypeConverter
    fun fromMealSentiment(value: MealSentiment?): String? = value?.name

    @TypeConverter
    fun toMealSentiment(raw: String?): MealSentiment? = raw?.let { MealSentiment.valueOf(it) }

    @TypeConverter
    fun fromGroupBuyDisposition(value: GroupBuyDisposition): String = value.name

    @TypeConverter
    fun toGroupBuyDisposition(raw: String): GroupBuyDisposition = GroupBuyDisposition.valueOf(raw)

    @TypeConverter
    fun fromLeadSource(value: CaptureLeadSource): String = value.name

    @TypeConverter
    fun toLeadSource(raw: String): CaptureLeadSource = CaptureLeadSource.valueOf(raw)

    @TypeConverter
    fun fromLeadStatus(value: CaptureLeadStatus): String = value.name

    @TypeConverter
    fun toLeadStatus(raw: String): CaptureLeadStatus = CaptureLeadStatus.valueOf(raw)

    @TypeConverter
    fun fromMatchTier(value: MerchantMatchTier?): String? = value?.name

    @TypeConverter
    fun toMatchTier(raw: String?): MerchantMatchTier? = raw?.let { MerchantMatchTier.valueOf(it) }

    @TypeConverter
    fun fromLeadSlots(slots: List<LeadSlot>): String = json.encodeToString(slots)

    @TypeConverter
    fun toLeadSlots(raw: String): List<LeadSlot> {
        if (raw.isBlank()) return emptyList()
        return json.decodeFromString(raw)
    }

    @TypeConverter
    fun fromStringList(values: List<String>): String = json.encodeToString(values)

    @TypeConverter
    fun toStringList(raw: String): List<String> {
        if (raw.isBlank()) return emptyList()
        return json.decodeFromString(raw)
    }

    @TypeConverter
    fun fromCourierType(value: CourierType?): String? = value?.name

    @TypeConverter
    fun toCourierType(raw: String?): CourierType? = raw?.let { CourierType.valueOf(it) }

    @TypeConverter
    fun fromDistanceTier(value: DistanceTier?): String? = value?.name

    @TypeConverter
    fun toDistanceTier(raw: String?): DistanceTier? = raw?.let { DistanceTier.valueOf(it) }

    @TypeConverter
    fun fromStoredKeywordList(value: StoredKeywordList): String = json.encodeToString(value)

    @TypeConverter
    fun toStoredKeywordList(raw: String?): StoredKeywordList {
        if (raw.isNullOrBlank()) return StoredKeywordList()
        return runCatching { json.decodeFromString<StoredKeywordList>(raw) }.getOrDefault(StoredKeywordList())
    }

    @TypeConverter
    fun fromWatchSourceType(value: WatchSourceType): String = value.name

    @TypeConverter
    fun toWatchSourceType(raw: String): WatchSourceType = WatchSourceType.valueOf(raw)

    @TypeConverter
    fun fromTriggerMode(value: TriggerMode): String = value.name

    @TypeConverter
    fun toTriggerMode(raw: String?): TriggerMode =
        runCatching { TriggerMode.valueOf(raw ?: "") }.getOrDefault(TriggerMode.CONDITIONAL)

    @TypeConverter
    fun fromParseMode(value: ParseMode): String = value.name

    @TypeConverter
    fun toParseMode(raw: String?): ParseMode =
        runCatching { ParseMode.valueOf(raw ?: "") }.getOrDefault(ParseMode.LOCAL_ONLY)

    @TypeConverter
    fun fromOrderItems(items: List<GroupBuyOrderItem>): String = json.encodeToString(items)

    @TypeConverter
    fun toOrderItems(raw: String): List<GroupBuyOrderItem> {
        if (raw.isBlank()) return emptyList()
        return json.decodeFromString(raw)
    }

    @TypeConverter
    fun fromBookingWindow(value: MealBookingWindow?): String? =
        value?.takeIf { it.isConfigured }?.let { json.encodeToString(it) }

    @TypeConverter
    fun toBookingWindow(raw: String?): MealBookingWindow? {
        val value = raw ?: return null
        if (value.isBlank()) return null
        return runCatching { json.decodeFromString<MealBookingWindow>(value) }.getOrNull()
    }

    @TypeConverter
    fun fromRulesEnvelope(value: BookingWindowRulesEnvelope?): String? =
        value?.takeIf { it.rules.isNotEmpty() }?.let { json.encodeToString(it) }

    @TypeConverter
    fun toRulesEnvelope(raw: String?): BookingWindowRulesEnvelope? {
        if (raw.isNullOrBlank()) return null
        // 先按 JsonObject 判键：旧单餐段窗口 JSON 没有 "rules" 字段。
        // 不能直接解信封——rules 带默认空列表，旧午餐 JSON 会被误判成空信封而静默消失。
        val root = runCatching { json.decodeFromString<JsonObject>(raw) }.getOrNull()
        val hasRulesKey = root?.containsKey("rules") == true
        if (hasRulesKey) {
            return runCatching { json.decodeFromString<BookingWindowRulesEnvelope>(raw) }.getOrNull()
        }
        val legacy = runCatching { json.decodeFromString<MealBookingWindow>(raw) }.getOrNull()
        return if (legacy != null && legacy.isConfigured) {
            BookingWindowRulesEnvelope(
                rules = listOf(legacy.toRule(CampusMealSlot.LUNCH, "legacy-lunch")),
            )
        } else {
            BookingWindowRulesEnvelope()
        }
    }
}
