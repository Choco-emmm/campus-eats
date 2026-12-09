package com.campuseats.storage.backup

import com.campuseats.storage.AiInferredProfile
import com.campuseats.storage.PantryItem
import com.campuseats.storage.UserLockedProfile
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * 双模式 JSON 交换契约（ADR-0002）。
 *
 * 所有导出都通过这里的白名单 DTO 构造，绝不直接序列化 Room entity，
 * 这样未来实体新增敏感字段（例如 BYOK API Key）时不会意外泄漏到导出文件。
 */

/**
 * 「本地识别词表」定制：三类词的自定义新增词与被停用的内置词。
 *
 * 仅个人全量备份携带；同校清单模板不导出个人词表偏好。
 */
@Serializable
data class LocalKeywordDto(
    val customOpen: List<String> = emptyList(),
    val customStop: List<String> = emptyList(),
    /** 屏蔽词（设置页旧文案「自定义屏蔽词」的同一份数据）。 */
    val customBlock: List<String> = emptyList(),
    val disabledBuiltInOpen: List<String> = emptyList(),
    val disabledBuiltInStop: List<String> = emptyList(),
    val disabledBuiltInNoise: List<String> = emptyList(),
) {
    val isEmpty: Boolean
        get() = customOpen.isEmpty() && customStop.isEmpty() && customBlock.isEmpty() &&
            disabledBuiltInOpen.isEmpty() && disabledBuiltInStop.isEmpty() &&
            disabledBuiltInNoise.isEmpty()
}

/** 当前 JSON 契约版本；结构不兼容升级时递增。 */
const val BACKUP_SCHEMA_VERSION = 1

enum class BackupMode {
    /** 同校清单模板：仅商家 / 渠道入口 / 自定义分组，剥离立场、私人备注与全部用餐记录。 */
    TEMPLATE,

    /** 个人全量备份：全部结构化业务记录（不含本机回看配图、不含 API Key）。 */
    FULL,
}

@Serializable
data class MerchantDto(
    val id: String,
    val name: String,
    val aliases: List<String>,
    val supplyMode: String,
    /** 仅全量备份携带；模板模式固定为 null，剥离主观商家印象。 */
    val stance: String? = null,
    /** 仅全量备份携带；模板模式固定为 null，剥离私人备注外链。 */
    val noteUrl: String? = null,
    /** 仅全量备份携带；纯文本商家备注。 */
    val notes: String? = null,
    val groupIds: List<String> = emptyList(),
)

@Serializable
data class ChannelDto(
    val id: String,
    val merchantId: String,
    val platform: String,
    val label: String,
    val rawTarget: String,
    val isPreferred: Boolean,
)

@Serializable
data class GroupDto(
    val id: String,
    val name: String,
    val sortOrder: Int,
)

/**
 * 饮食偏好备份视图：只携带长期沉淀的三区内容，单步回滚快照属临时状态，不进入备份文件。
 */
@Serializable
data class TasteProfileDto(
    val userLocked: UserLockedProfile,
    val aiInferred: AiInferredProfile,
    val suppressedTags: List<String> = emptyList(),
)

@Serializable
data class MealDto(
    val id: String,
    val merchantId: String,
    val channelEntryId: String? = null,
    /** 用餐时间可选：null 表示「不记时间」；旧备份非空时间戳原样保留。 */
    val eatenAtEpochMillis: Long? = null,
    /** 可空餐段枚举名；旧备份缺该字段时按 null 处理。 */
    val mealSlot: String? = null,
    val itemNames: List<String>,
    val paidPriceCents: Long? = null,
    val couponNote: String? = null,
    val sentiment: String? = null,
    val reviewNote: String? = null,
    /** 是否不计入饮食偏好；旧备份缺该字段时按 false 处理。 */
    val excludeFromTasteProfile: Boolean = false,
    // 注意：photoPaths 故意不出现在契约里 —— 本机回看配图绝不进入 JSON（ADR-0003）。
)

@Serializable
data class PriceCheckPlanDto(
    val id: String,
    val name: String,
    val triggerMinuteOfDay: Int,
    val repeatDays: List<String>,
    val groupId: String? = null,
    val merchantIds: List<String>,
    val silentWhenLogged: Boolean,
    val enabled: Boolean,
    val couponUrl: String? = null,
)

@Serializable
data class GroupBuyActivityDto(
    val id: String,
    val merchantId: String,
    /** 旧备份没有该字段时按校园团餐处理，恢复后可手动改。 */
    val activityMode: String = "CAMPUS_GROUP_MEAL",
    val channelEntryId: String? = null,
    val openAtEpochMillis: Long? = null,
    val cutoffAtEpochMillis: Long? = null,
    val cutoffIsEstimated: Boolean = false,
    val pickupAtEpochMillis: Long? = null,
    val summary: String,
    val isClosed: Boolean,
    val disposition: String,
    /** 单活动覆写的「开团前」提前提醒分钟数（null 表示跟随全局默认）。 */
    val openLeadMinutesOverride: Int? = null,
    /** 单活动覆写的「截单前」提前提醒分钟数（null 表示跟随全局默认）。 */
    val cutoffLeadMinutesOverride: Int? = null,
    /** 已同步的系统日历事件 id（仅本机有效，恢复后按需重建）。 */
    val calendarEventId: String? = null,
    val createdAtEpochMillis: Long,
    val updatedAtEpochMillis: Long,
)

@Serializable
data class GroupBuyOrderItemDto(
    val name: String,
    val quantity: Int,
    val unitPriceCents: Long,
)

@Serializable
data class GroupBuyOrderDto(
    val id: String,
    val activityId: String,
    val items: List<GroupBuyOrderItemDto> = emptyList(),
    val totalPaidCents: Long? = null,
    val totalManuallyOverridden: Boolean = false,
    val shipDateEpochDay: Long? = null,
    val courier: String? = null,
    val origin: String? = null,
    /** 订单备注随全量备份保留；本机附图二进制不入 JSON。 */
    val notes: String? = null,
    val createdAtEpochMillis: Long,
    val updatedAtEpochMillis: Long,
)

/**
 * 囤货条目备份视图：批次级实物存货，仅个人全量备份携带；
 * 同校清单模板严格剥离私人库存，不导出本 DTO。
 */
@Serializable
data class PantryItemDto(
    val id: String,
    val merchantId: String? = null,
    val itemName: String,
    val quantity: Int,
    val unit: String,
    val storageType: String,
    val producedOnEpochDay: Int? = null,
    val expiresOnEpochDay: Int? = null,
    val reminderDaysBefore: Int = PantryItem.DEFAULT_REMINDER_DAYS_BEFORE,
    val referencePriceCents: Long? = null,
    val sourceOrderId: String? = null,
    val note: String? = null,
    val sourceLabel: String? = null,
    val depletedAtEpochMillis: Long? = null,
    val createdAtEpochMillis: Long,
    val updatedAtEpochMillis: Long,
)

/**
 * 关注单品备份视图：单品级偏好标记；全量备份与同校清单模板都携带，
 * 模板场景下作为同校可参考的单品线索，不附带任何库存数量信息。
 */
@Serializable
data class TrackedItemDto(
    val id: String,
    val merchantId: String,
    val itemName: String,
    val tag: String,
    val targetPriceNote: String? = null,
    val createdAtEpochMillis: Long,
    val updatedAtEpochMillis: Long,
)

/**
 * 常用取餐点备份视图：仅个人全量备份携带；同校清单模板剥离用户私人取餐点，不导出本 DTO。
 */
@Serializable
data class PickupPointDto(
    val id: String,
    val name: String,
    val aliases: List<String>,
    val sortOrder: Int,
    val createdAtEpochMillis: Long,
    val updatedAtEpochMillis: Long,
)

/**
 * 发团来源备份视图：仅个人全量备份携带；同校清单模板剥离私人来源绑定。
 * [supportedPickupPointIds] 为该来源支持的常用取餐点 id 集合（多对多）；
 * 空集合表示未指定取餐点。旧备份缺该字段时按空集合处理。
 */
@Serializable
data class WatchSourceDto(
    val id: String,
    val merchantId: String,
    val sourceName: String,
    val sourceType: String,
    val enabled: Boolean,
    val ignoredKeywords: List<String> = emptyList(),
    val supportedPickupPointIds: List<String> = emptyList(),
    val createdAtEpochMillis: Long,
)

@Serializable
data class BackupFile(
    val schemaVersion: Int,
    val mode: BackupMode,
    val exportedAtEpochMillis: Long,
    val merchants: List<MerchantDto> = emptyList(),
    val channels: List<ChannelDto> = emptyList(),
    val groups: List<GroupDto> = emptyList(),
    val meals: List<MealDto> = emptyList(),
    val priceCheckPlans: List<PriceCheckPlanDto> = emptyList(),
    val groupBuyActivities: List<GroupBuyActivityDto> = emptyList(),
    val groupBuyOrders: List<GroupBuyOrderDto> = emptyList(),
    /** 仅个人全量备份携带；模板导出固定为空，私人库存不随同校清单外泄。 */
    val pantryItems: List<PantryItemDto> = emptyList(),
    /** 关注单品：全量备份与模板均携带；旧备份缺该字段时按空列表处理。 */
    val trackedItems: List<TrackedItemDto> = emptyList(),
    /** 仅个人全量备份携带；缺省（旧备份或模板）表示「无画像数据」，导入时不覆盖本机画像。 */
    val tasteProfile: TasteProfileDto? = null,
    /** 仅个人全量备份携带；缺省（旧备份或模板）表示「无词表定制」，导入时不覆盖本机词表。 */
    val localKeywords: LocalKeywordDto? = null,
    /** 常用取餐点：仅全量备份携带；旧备份缺该字段时按空列表处理，模板导出固定为空。 */
    val pickupPoints: List<PickupPointDto> = emptyList(),
    /** 发团来源及其支持取餐点集合：仅全量备份携带；旧备份缺该字段时按空列表处理，模板导出固定为空。 */
    val watchSources: List<WatchSourceDto> = emptyList(),
)

val backupJson: Json = Json {
    ignoreUnknownKeys = true
    coerceInputValues = true
    prettyPrint = true
    // 模板模式下立场 / 备注等敏感可选字段为 null，直接不写出该键，
    // 保证导出文本里不会出现 `stance` / `noteUrl` 等私字段名。
    explicitNulls = false
}
