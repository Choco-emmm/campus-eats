package com.campuseats.storage

import com.campuseats.delivery.DistanceTier
import com.campuseats.parser.ParsedSlot
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

/**
 * 快递类型 — 用于离线推演预计收货日期（GLOSSARY.md「跟团订单」）。
 */
enum class CourierType(val displayName: String) {
    SF_EXPRESS_COLD("顺丰特快/冷链"),
    SF_STANDARD_JD("顺丰标快/京东"),
    STANDARD("普通快递"),
}

/**
 * 跟团订单中的单个商品明细。
 */
@Serializable
data class GroupBuyOrderItem(
    val name: String,
    val quantity: Int = 1,
    val unitPriceCents: Long = 0L,
) {
    val subtotalCents: Long get() = unitPriceCents * quantity.coerceAtLeast(1)
}

/**
 * 跟团订单 — 归属一次开团活动的 0..N 笔实际下单记录（GLOSSARY.md）。
 */
data class GroupBuyOrder(
    val id: String,
    val activityId: String,
    val items: List<GroupBuyOrderItem>,
    /** 用户手改后的实付总价；null 表示跟随商品清单自动汇总。 */
    val totalPaidCents: Long?,
    val totalManuallyOverridden: Boolean,
    val shipDateEpochDay: Long?,
    val courier: CourierType?,
    val origin: String?,
    /** 离线推演用的收货省份与距离档位覆盖（null 表示自动判定）。 */
    val destinationProvince: String? = null,
    val distanceTierOverride: DistanceTier? = null,
    /** 预计收货区间与「手动覆盖」标记；写系统日历时只用开始日。 */
    val etaStartEpochDay: Long? = null,
    val etaEndEpochDay: Long? = null,
    val etaManuallyOverridden: Boolean = false,
    /** 已写入的系统日历事件 id；为空表示未同步。 */
    val calendarEventId: String? = null,
    val calendarSyncEnabled: Boolean = true,
    val notes: String? = null,
    /** 最多 6 张本地私有回看附图（下单截图 / 排单表），仅存应用私有目录引用。 */
    val orderImagePaths: List<String> = emptyList(),
    /** 选定的常用取餐点 id；null 表示未选择（含原文未匹配）。 */
    val pickupPointId: String? = null,
    /** 取餐点描述原文；未匹配时原样保留供卡片回显「未匹配」。 */
    val pickupPointRaw: String? = null,
    val createdAtEpochMillis: Long,
    val updatedAtEpochMillis: Long,
) {
    val autoTotalCents: Long get() = items.sumOf { it.subtotalCents }
    val effectiveTotalCents: Long get() = totalPaidCents ?: autoTotalCents
    val itemCount: Int get() = items.sumOf { it.quantity.coerceAtLeast(1) }
}

data class GroupBuyOrderDraft(
    val id: String? = null,
    val activityId: String,
    val items: List<GroupBuyOrderItem> = emptyList(),
    val totalPaidCents: Long? = null,
    val shipDateEpochDay: Long? = null,
    val courier: CourierType? = null,
    val origin: String? = null,
    val destinationProvince: String? = null,
    val distanceTierOverride: DistanceTier? = null,
    val etaStartEpochDay: Long? = null,
    val etaEndEpochDay: Long? = null,
    val etaManuallyOverridden: Boolean = false,
    val calendarSyncEnabled: Boolean = true,
    val notes: String? = null,
    val orderImagePaths: List<String> = emptyList(),
    /** 选定的常用取餐点 id；null 表示未选择（含原文未匹配）。 */
    val pickupPointId: String? = null,
    /** 取餐点描述原文；未匹配时原样保留供卡片回显「未匹配」。 */
    val pickupPointRaw: String? = null,
)

/** 每笔跟团订单最多保留的本地回看附图数。 */
const val MAX_ORDER_IMAGES = 6

/**
 * 开团处置 — 用户对某次开团活动的个人行动决定（GLOSSARY.md）。
 */
enum class GroupBuyDisposition(val displayName: String) {
    PENDING("未处理"),
    WATCHING("关注中"),
    JOINED("已跟团"),
    SKIPPED("已跳过"),
}

/**
 * 开团活动形态（ADR-0007）：显式字段，不再由商家供给形态隐式推断。
 */
enum class GroupBuyActivityMode(
    val displayName: String,
    val fulfillmentLabel: String,
) {
    CAMPUS_GROUP_MEAL("校园团餐", "到点自提"),
    ONLINE_GROUP_BUY("线上团购", "其他"),
    ;

    /** 卡片 / 详情页标题用的组合文案，例如「校园团餐·到点自提」。 */
    val title: String get() = "$displayName·$fulfillmentLabel"

    companion object {
        /** 新建活动时的默认形态：取自商家供给形态声明的默认活动形态。 */
        fun fromSupplyMode(supplyMode: SupplyMode): GroupBuyActivityMode =
            supplyMode.defaultActivityMode
    }
}

/**
 * 活动摘要 / 备注：合并为单字段后的长度约束。超长只在界面提示，不在保存路径静默截断。
 */
object ActivitySummary {
    const val MAX_LENGTH = 240

    fun fits(text: String): Boolean = text.trim().length <= MAX_LENGTH

    fun isTooLong(text: String): Boolean = !fits(text)
}

/**
 * 开团卡片主状态：待开团预告 / 正在接单 / 已跟团。每态只呈现一个主操作。
 */
enum class ActivityCardState {
    /** 已确认预告：开订时刻在未来，尚未接单。 */
    UPCOMING_PREVIEW,

    /** 正在接单，可下单跟团。 */
    BOOKABLE,

    /** 已跟团，主操作进入订单 / 取餐信息。 */
    JOINED,
}

/**
 * 本场专用入口：仅供这场活动使用，不写入商家渠道列表；复用既有 [ChannelPlatform] 平台类型。
 */
data class ActivityCustomEntry(
    val platform: ChannelPlatform,
    val label: String,
    val rawTarget: String,
)

/**
 * 活动渠道入口选择三态：
 * - [None]：无入口，卡片不显示跳转操作；
 * - [Referenced]：引用商家渠道入口（保存 id，跳转时取商家最新值）；
 * - [Custom]：本场专用入口，仅随活动保存，不写入商家渠道表。
 */
sealed interface ActivityChannelChoice {
    data object None : ActivityChannelChoice
    data class Referenced(val entryId: String) : ActivityChannelChoice
    data class Custom(val entry: ActivityCustomEntry) : ActivityChannelChoice
}

/** 专用入口备份 DTO：平台编码 / 别名 / 目标原文，旧备份缺字段时回退为无入口。 */
@Serializable
data class ActivityCustomEntryDto(
    val platform: String,
    val label: String,
    val rawTarget: String,
)

/**
 * 三态选择与既有 `channelEntryId` 文本列之间的编解码：引用态原样存 id，
 * 专用态以 `custom:` 前缀 + JSON 承载；历史裸 id 按引用态兼容读取。不新增数据库列。
 */
internal object ActivityChannelChoiceCodec {
    private const val CUSTOM_PREFIX = "custom:"
    private val json = Json { ignoreUnknownKeys = true }

    fun encode(choice: ActivityChannelChoice): String? = when (choice) {
        ActivityChannelChoice.None -> null
        is ActivityChannelChoice.Referenced -> choice.entryId
        is ActivityChannelChoice.Custom -> CUSTOM_PREFIX + json.encodeToString(
            ActivityCustomEntryDto(
                platform = choice.entry.platform.name,
                label = choice.entry.label,
                rawTarget = choice.entry.rawTarget,
            ),
        )
    }

    fun decode(raw: String?): ActivityChannelChoice {
        val text = raw?.trim().orEmpty()
        if (text.isEmpty()) return ActivityChannelChoice.None
        if (text.startsWith(CUSTOM_PREFIX)) {
            return runCatching {
                val dto = json.decodeFromString<ActivityCustomEntryDto>(text.removePrefix(CUSTOM_PREFIX))
                ActivityChannelChoice.Custom(
                    ActivityCustomEntry(
                        platform = runCatching { ChannelPlatform.fromRaw(dto.platform) }
                            .getOrDefault(ChannelPlatform.CUSTOM_LINK),
                        label = dto.label,
                        rawTarget = dto.rawTarget,
                    ),
                )
            }.getOrDefault(ActivityChannelChoice.None)
        }
        return ActivityChannelChoice.Referenced(text)
    }
}

/**
 * 活动标签：多选、可复用；保存前归一（去首尾空白、合并内部空白、转小写）并按归一结果去重。
 */
object ActivityTags {
    /** 单标签归一：去空白、压缩内部空格、转小写；空串归一为空串。 */
    fun normalizeKey(raw: String): String =
        raw.trim().replace(Regex("\\s+"), " ").lowercase()

    /** 整批标签归一并去重，保留首次出现顺序。 */
    fun normalize(raw: List<String>): List<String> =
        raw.mapNotNull { tag -> normalizeKey(tag).takeIf { it.isNotEmpty() } }.distinct()
}

/**
 * 开团活动列表筛选：形态为 null 表示「全部」；标签为 null / 空表示不限标签。
 * 形态按活动实际保存值计算，不回查商家供给形态。
 */
data class GroupBuyActivityFilter(
    val mode: GroupBuyActivityMode? = null,
    val tag: String? = null,
)

/**
 * 开团活动 — 由某个商家发起的一次限时供给事件（GLOSSARY.md）。
 */
data class GroupBuyActivity(
    val id: String,
    val merchantId: String,
    /** 显式活动形态；旧数据迁移时按商家供给形态回填。 */
    val activityMode: GroupBuyActivityMode = GroupBuyActivityMode.CAMPUS_GROUP_MEAL,
    /** 引用的商家渠道入口 id；专用态 / 无入口时为 null。 */
    val channelEntryId: String?,
    /** 本场专用入口；引用态 / 无入口时为 null。不写入商家渠道列表。 */
    val customEntry: ActivityCustomEntry? = null,
    val openAtEpochMillis: Long?,
    val cutoffAtEpochMillis: Long?,
    val cutoffIsEstimated: Boolean,
    val pickupAtEpochMillis: Long?,
    val summary: String,
    val isClosed: Boolean,
    val disposition: GroupBuyDisposition,
    val manuallyEdited: Boolean,
    /** 单活动覆写的「开团前」提前提醒分钟数；null 表示跟随全局默认。 */
    val openLeadMinutesOverride: Int? = null,
    /** 单活动覆写的「截单前」提前提醒分钟数；null 表示跟随全局默认。 */
    val cutoffLeadMinutesOverride: Int? = null,
    /** 已写入系统日历的事件 id；未同步或已删除时为 null。 */
    val calendarEventId: String? = null,
    /** 用户维护的活动标签（面包 / 甜品 / 饭团等），可多选、可复用。 */
    val tags: List<String> = emptyList(),
    /** 选定的常用取餐点 id；null 表示未选择（含原文未匹配）。作为主点 / 兼容单点保留。 */
    val pickupPointId: String? = null,
    /** 取餐点描述原文；未匹配时原样保留供卡片回显「未匹配」。 */
    val pickupPointRaw: String? = null,
    /** 这场活动提供的常用取餐点 id 集合（多对多关联）；主点 [pickupPointId] 是其中首个 / 兼容单点。 */
    val providedPickupPointIds: List<String> = emptyList(),
    /** 开团 / 截单 / 取餐时刻的可信度来源；人工锁定后不被自动来源覆盖。 */
    val timeSource: TimeSource = TimeSource.MANUAL,
    /** 用餐日（本地时区 epoch day）；null 表示归属含糊的历史活动，可人工补充，不强制归场。 */
    val mealDateEpochDay: Long? = null,
    /** 用餐段（午餐 / 晚餐）；null 表示归属含糊，待人工核实。 */
    val mealSlot: CampusMealSlot? = null,
    /** 同一接龙跨午夜的稳定标识；null 表示尚未解析到独立接龙标识。 */
    val bookingKey: String? = null,
    /** 接受预订状态；与 [disposition] 正交，供通知、首页与开团囤货页共用读取。 */
    val bookingState: BookingState = BookingState.UNKNOWN,
    /** 用户关注标记；关注状态随活动身份保留，按原排期开订时不被自动捕获覆盖。 */
    val followed: Boolean = false,
    /** 绝对提醒时刻；null 表示跟随相对提前分钟数（[openLeadMinutesOverride] / 全局默认）。 */
    val reminderAtEpochMillis: Long? = null,
    val createdAtEpochMillis: Long,
    val updatedAtEpochMillis: Long,
    /** 校园团餐「已跟团」时用户选定的本人实际取餐点 id；必须落在非空 [providedPickupPointIds] 内。 */
    val actualPickupPointId: String? = null,
    /** 校园团餐「已跟团」时的可选单行取餐速记。 */
    val pickupNote: String? = null,
) {
    /** 订单可选的实际取餐点：活动提供集合与主点归一并去重；取餐点不参与归场键。 */
    val offeredPickupPointIds: List<String>
        get() = (providedPickupPointIds + listOfNotNull(pickupPointId)).distinct()

    /** 三态渠道入口选择：专用态优先，其次引用态，无入口为 [ActivityChannelChoice.None]。 */
    val channelChoice: ActivityChannelChoice
        get() = when {
            customEntry != null -> ActivityChannelChoice.Custom(customEntry)
            !channelEntryId.isNullOrBlank() -> ActivityChannelChoice.Referenced(channelEntryId)
            else -> ActivityChannelChoice.None
        }

    /** 未停接且未被「已跟团 / 本期跳过」处置的活动才允许继续打扰用户。 */
    val acceptsReminders: Boolean
        get() = !isClosed && disposition != GroupBuyDisposition.JOINED && disposition != GroupBuyDisposition.SKIPPED

    /** 明确正在接单；状态待核实的旧活动不算确定可订，供首页 / 通知筛选复用。 */
    val isAccepting: Boolean get() = bookingState == BookingState.ACCEPTING

    /** 待开团预告：未停接、尚未接单，且开订时刻仍在未来。 */
    fun isUpcomingPreview(nowMillis: Long): Boolean =
        !isClosed && bookingState != BookingState.ACCEPTING &&
            openAtEpochMillis != null && openAtEpochMillis > nowMillis

    /** 卡片主状态：已跟团 > 正在接单 > 待开团预告。 */
    fun cardState(nowMillis: Long): ActivityCardState = when {
        disposition == GroupBuyDisposition.JOINED -> ActivityCardState.JOINED
        bookingState == BookingState.ACCEPTING -> ActivityCardState.BOOKABLE
        else -> ActivityCardState.UPCOMING_PREVIEW
    }

    /**
     * 履约文案：校园团餐固定「到点自提」；线上团购按物流 / 取餐证据判定
     * 「快递派送 / 自提 / 其他」，不再默认写成「派送到寝」。
     */
    fun fulfillmentLabel(orders: List<GroupBuyOrder>): String {
        if (activityMode == GroupBuyActivityMode.CAMPUS_GROUP_MEAL) return GroupBuyActivityMode.CAMPUS_GROUP_MEAL.fulfillmentLabel
        if (orders.any { it.courier != null }) return "快递派送"
        if (pickupAtEpochMillis != null) return "自提"
        return "其他"
    }

    /** 卡片 / 详情页标题组合文案，履约部分按实际物流 / 取餐证据计算。 */
    fun title(orders: List<GroupBuyOrder> = emptyList()): String =
        "${activityMode.displayName}·${fulfillmentLabel(orders)}"
}

data class GroupBuyActivityDraft(
    val id: String? = null,
    val merchantId: String,
    /** 为空表示跟随商家供给形态（新建）或沿用既有活动形态（编辑）。 */
    val activityMode: GroupBuyActivityMode? = null,
    val channelEntryId: String? = null,
    /** 本场专用入口；为 null 时跟随 [channelEntryId] 引用态。 */
    val customEntry: ActivityCustomEntry? = null,
    val openAtEpochMillis: Long? = null,
    val cutoffAtEpochMillis: Long? = null,
    val cutoffIsEstimated: Boolean = false,
    val pickupAtEpochMillis: Long? = null,
    val summary: String = "",
    val isClosed: Boolean = false,
    val disposition: GroupBuyDisposition = GroupBuyDisposition.PENDING,
    val openLeadMinutesOverride: Int? = null,
    val cutoffLeadMinutesOverride: Int? = null,
    /** 活动标签：保存时归一去重；空表示未打标签。 */
    val tags: List<String> = emptyList(),
    /** 自动捕获写入标记：人工编辑 / 既有处置不被自动捕获覆盖。 */
    val autoCaptured: Boolean = false,
    /** 选定的常用取餐点 id；null 表示未选择（含原文未匹配）。作为主点 / 兼容单点保留。 */
    val pickupPointId: String? = null,
    /** 取餐点描述原文；未匹配时原样保留供卡片回显「未匹配」。 */
    val pickupPointRaw: String? = null,
    /** 这场活动提供的常用取餐点 id 集合；空表示沿用既有关联，不覆盖历史多点。 */
    val providedPickupPointIds: List<String> = emptyList(),
    /** 开团 / 截单 / 取餐时刻的可信度来源；人工锁定后不被自动来源覆盖。 */
    val timeSource: TimeSource = TimeSource.MANUAL,
    /** 用餐日（本地时区 epoch day）；null 时由三段时刻推演，仍缺失则保留含糊。 */
    val mealDateEpochDay: Long? = null,
    /** 用餐段；null 时由锚点时刻推演，无法归类则保留 null。 */
    val mealSlot: CampusMealSlot? = null,
    /** 用餐日是否已核实；false 时不按时刻推演，保留 null 待人工补充。 */
    val mealDateResolved: Boolean = true,
    /** 用餐段是否已核实；false 时不按锚点时段推演，保留 null 待人工补充。 */
    val mealSlotResolved: Boolean = true,
    /** 同一接龙跨午夜的稳定标识；两条独立接龙各持不同标识分别成场。 */
    val bookingKey: String? = null,
    /** 接受预订状态；UNKNOWN 时仓储沿用既有活动状态，新建默认正在接单。 */
    val bookingState: BookingState = BookingState.UNKNOWN,
    /** 待核实标记：低置信度 / 缺关键时间的 AI 直落活动，持久化保留 UNKNOWN 待人工补全，不默认正在接单。 */
    val pendingVerification: Boolean = false,
    /** 关注标记；新建预告默认未关注，复用既有活动时沿用既有关注状态。 */
    val followed: Boolean = false,
    /** 绝对提醒时刻；null 表示跟随相对提前分钟数。 */
    val reminderAtEpochMillis: Long? = null,
    /** 校园团餐「已跟团」时选定的实选取餐点 id。 */
    val actualPickupPointId: String? = null,
    /** 校园团餐「已跟团」时的可选取餐速记。 */
    val pickupNote: String? = null,
) {
    /** 三态渠道入口选择：专用态优先，其次引用态，无入口为 None。 */
    val channelChoice: ActivityChannelChoice
        get() = when {
            customEntry != null -> ActivityChannelChoice.Custom(customEntry)
            !channelEntryId.isNullOrBlank() -> ActivityChannelChoice.Referenced(channelEntryId)
            else -> ActivityChannelChoice.None
        }
}

/**
 * 捕获线索来源。
 */
enum class CaptureLeadSource(val displayName: String) {
    NOTIFICATION("通知监听"),
    SCREENSHOT_OCR("截屏识别"),
    SHARE_TEXT("系统分享"),
    MANUAL("手动录入"),
}

enum class CaptureLeadStatus(val displayName: String) {
    PENDING("待核实"),
    /** 系统已按该线索身份自动建 / 并同场活动；保留原文与场次作为回溯证据，不再进收件箱。 */
    AUTO_CAPTURED("已自动捕获"),
    /** 对应自动建出的活动被用户删除；同场次进入一次性抑制，线索保留在线索历史，不回收件箱。 */
    SUPERSEDED("已抑制"),
    CONVERTED("已转化"),
    DISCARDED("已丢弃"),
}

/**
 * 线索中解析出的候选场次：日期 + 可选时刻（分钟数，0..1439）。
 */
@Serializable
data class LeadSlot(
    val dateEpochDay: Long,
    val openMinuteOfDay: Int? = null,
    val cutoffMinuteOfDay: Int? = null,
    val pickupMinuteOfDay: Int? = null,
    /** 用餐段候选；null 表示线索未明确午 / 晚，确认时可人工核实补录。 */
    val mealSlot: CampusMealSlot? = null,
    /** 产出该候选的原文分句片段，供 Chip 回溯来源文本。 */
    val rawText: String? = null,
) {
    fun openMillis(zoneId: ZoneId): Long? = openMinuteOfDay?.let { at(zoneId, it) }
    fun cutoffMillis(zoneId: ZoneId): Long? = cutoffMinuteOfDay?.let { at(zoneId, it) }
    fun pickupMillis(zoneId: ZoneId): Long? = pickupMinuteOfDay?.let { at(zoneId, it) }

    fun date(zoneId: ZoneId): LocalDate = LocalDate.ofEpochDay(dateEpochDay)

    private fun at(zoneId: ZoneId, minuteOfDay: Int): Long {
        val time = LocalTime.of((minuteOfDay / 60).coerceIn(0, 23), (minuteOfDay % 60).coerceIn(0, 59))
        return LocalDate.ofEpochDay(dateEpochDay).atTime(time).atZone(zoneId).toInstant().toEpochMilli()
    }
}

/**
 * 捕获线索 — 由通知监听或截屏离线 OCR 产生的待核实原始信息（GLOSSARY.md）。
 */
data class CaptureLead(
    val id: String,
    val source: CaptureLeadSource,
    val rawText: String?,
    val imageUri: String?,
    val merchantId: String?,
    val candidateMerchantName: String?,
    val matchTier: MerchantMatchTier? = null,
    val candidateMerchantIds: List<String> = emptyList(),
    val status: CaptureLeadStatus,
    val slots: List<LeadSlot>,
    val hitKeyword: String? = null,
    val hitOrigin: String? = null,
    val hitCategory: String? = null,
    /** 归入的活动 id：自动捕获 / 抑制 / 人工转化时写入。 */
    val activityId: String? = null,
    val createdAtEpochMillis: Long,
    val updatedAtEpochMillis: Long,
) {
    val isPending: Boolean get() = status == CaptureLeadStatus.PENDING
    val hasMultipleSlots: Boolean get() = slots.size > 1

    /** 线索卡片上的命中可解释文案，例如「命中「接龙」· 全局」。 */
    val hitExplanation: String?
        get() = hitKeyword?.let { keyword ->
            val originLabel = when (hitOrigin) {
                "GLOBAL" -> "全局"
                "GROUP" -> "本群"
                else -> return@let null
            }
            "命中「$keyword」· $originLabel"
        }

    /**
     * 收件箱展示用的待确认 / 触发依据概要；由既有字段派生，不新增持久化列。
     * 与捕获结果上的证据文案互补：线索落库后仍能看出是缺商家、缺场次还是多候选场次。
     */
    fun confirmationHint(): String = when {
        merchantId == null && candidateMerchantIds.isEmpty() -> "未匹配到商家，待核对发团来源"
        slots.isEmpty() -> "场次信息不足，待补用餐日 / 餐段"
        slots.size > 1 -> "${slots.size} 个候选场次，待确认归属"
        else -> "待核实"
    }
}

/**
 * 线索转化弹窗中可被人工改写的时间字段；开团 / 截单 / 取餐各自独立记录人工锁定。
 */
enum class LeadTimeField {
    OPEN,
    CUTOFF,
    PICKUP,
}

/**
 * 换算后的单场开团时间（供 1 键转化 / 一对多批量勾选使用）。
 */
data class LeadSlotSelection(
    val slot: LeadSlot,
    val createActivity: Boolean = true,
    /** 人工核实的用餐日；null 表示归属含糊（不清楚），转化后保留 null 待补充。 */
    val mealDateEpochDay: Long? = slot.dateEpochDay,
    /** 被人工改写过的时间字段；命中即整场来源记人工，后续规则更新与重新捕获不覆盖。 */
    val manualTimes: Set<LeadTimeField> = emptySet(),
    /** AI 草稿带出的来源覆盖；null 时由仓储按解析口径（本地规则 / 估算）推导。 */
    val timeSource: TimeSource? = null,
) {
    companion object {
        fun defaultsOf(slots: List<LeadSlot>): List<LeadSlotSelection> =
            slots.mapIndexed { index, slot ->
                LeadSlotSelection(
                    slot = slot,
                    createActivity = index == 0 || slots.size == 1,
                    mealDateEpochDay = slot.dateEpochDay,
                )
            }

        fun single(slot: LeadSlot): List<LeadSlotSelection> =
            listOf(LeadSlotSelection(slot, mealDateEpochDay = slot.dateEpochDay))
    }
}

/** 解析候选场次转换为线索场次；开团 / 截单 / 取餐三字段逐一保留，时段词归入午 / 晚候选。 */
internal fun ParsedSlot.toLeadSlot(): LeadSlot = LeadSlot(
    dateEpochDay = dateEpochDay,
    openMinuteOfDay = openMinuteOfDay,
    cutoffMinuteOfDay = cutoffMinuteOfDay,
    pickupMinuteOfDay = pickupMinuteOfDay,
    mealSlot = bucket.toMealSlot(),
    rawText = rawText.ifBlank { null },
)

internal fun com.campuseats.parser.TimeBucket.toMealSlot(): CampusMealSlot? = when (this) {
    com.campuseats.parser.TimeBucket.MORNING, com.campuseats.parser.TimeBucket.NOON -> CampusMealSlot.LUNCH
    com.campuseats.parser.TimeBucket.EVENING -> CampusMealSlot.DINNER
    com.campuseats.parser.TimeBucket.ALL_DAY -> null
}

internal object GroupBuyTimes {
    const val ESTIMATED_CUTOFF_LEAD_MINUTES = 30L

    /** 未解析到截单时间时的兜底文案：以群通知为准，界面不编造默认时间。 */
    const val CUTOFF_UNKNOWN_LABEL = "截单以群通知为准"

    /** 归属 / 状态待核实的旧活动缺截单时间时的提示：先补录再展示群通知口径。 */
    const val CUTOFF_PENDING_LABEL = "待补截单"

    /** 缺截单时刻时按可订状态选摘要文案：状态待核实用「待补截单」，其余用「以群通知为准」。 */
    fun cutoffMissingLabel(bookingState: BookingState): String =
        if (bookingState == BookingState.UNKNOWN) CUTOFF_PENDING_LABEL else CUTOFF_UNKNOWN_LABEL

    fun instantText(epochMillis: Long?, zoneId: ZoneId): String {
        if (epochMillis == null) return "—"
        return Instant.ofEpochMilli(epochMillis).atZone(zoneId)
            .let { "%d/%d %02d:%02d".format(it.monthValue, it.dayOfMonth, it.hour, it.minute) }
    }
}
