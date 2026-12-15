package com.campuseats.storage

import com.campuseats.core.PlatformPackages
import com.campuseats.storage.ActivityChannelChoice

/**
 * 供给形态（GLOSSARY.md「供给形态」，ADR-0015）：四个形态各自声明能力边界。
 *
 * 池子归属与默认行为只在本模型内定义一次，其余代码读取属性，不再散落等值白名单。
 * 持久化编码沿用固定常量（DELIVERY / CAMPUS_GROUP_MEAL / ONLINE_BAKERY / RETAIL_BRAND），
 * 与历史枚举名一一对应；未知编码经 [fromCode] 直接失败，不回退到任何已知形态。
 */
sealed interface SupplyMode {
    /** 持久化 / 备份 / 模板导入使用的稳定编码，本次重构保持不变。 */
    val code: String

    val displayName: String

    /** 是否进入每日推荐池。 */
    val feedsDailyRecommendation: Boolean

    /** 是否进入采购建议池。 */
    val feedsPurchaseAdvice: Boolean

    /** 新建开团活动时的默认活动形态。 */
    val defaultActivityMode: GroupBuyActivityMode

    /** 是否具备餐段（午 / 晚）概念。 */
    val supportsMealSlot: Boolean

    /** 该供给形态是否允许新建 / 自动生成开团活动；常驻外卖与零售品牌只服务订单 / 囤货，不开团。 */
    val supportsGroupBuyActivity: Boolean

    /** 该形态新建活动时的默认履约标签。 */
    val defaultFulfillmentLabel: String

    data object DELIVERY : SupplyMode {
        override val code = "DELIVERY"
        override val displayName = "常驻外卖"
        override val feedsDailyRecommendation = true
        override val feedsPurchaseAdvice = false
        override val defaultActivityMode = GroupBuyActivityMode.ONLINE_GROUP_BUY
        override val supportsMealSlot = false
        override val supportsGroupBuyActivity = false
        override val defaultFulfillmentLabel = GroupBuyActivityMode.ONLINE_GROUP_BUY.fulfillmentLabel
    }

    data object CAMPUS_GROUP_MEAL : SupplyMode {
        override val code = "CAMPUS_GROUP_MEAL"
        override val displayName = "校园团餐"
        override val feedsDailyRecommendation = true
        override val feedsPurchaseAdvice = false
        override val defaultActivityMode = GroupBuyActivityMode.CAMPUS_GROUP_MEAL
        override val supportsMealSlot = true
        override val supportsGroupBuyActivity = true
        override val defaultFulfillmentLabel = GroupBuyActivityMode.CAMPUS_GROUP_MEAL.fulfillmentLabel
    }

    data object ONLINE_BAKERY : SupplyMode {
        override val code = "ONLINE_BAKERY"
        override val displayName = "线上团购"
        override val feedsDailyRecommendation = false
        override val feedsPurchaseAdvice = true
        override val defaultActivityMode = GroupBuyActivityMode.ONLINE_GROUP_BUY
        override val supportsMealSlot = false
        override val supportsGroupBuyActivity = true
        override val defaultFulfillmentLabel = GroupBuyActivityMode.ONLINE_GROUP_BUY.fulfillmentLabel
    }

    data object RETAIL_BRAND : SupplyMode {
        override val code = "RETAIL_BRAND"
        override val displayName = "零售品牌"
        override val feedsDailyRecommendation = false
        override val feedsPurchaseAdvice = true
        override val defaultActivityMode = GroupBuyActivityMode.ONLINE_GROUP_BUY
        override val supportsMealSlot = false
        override val supportsGroupBuyActivity = false
        override val defaultFulfillmentLabel = GroupBuyActivityMode.ONLINE_GROUP_BUY.fulfillmentLabel
    }

    companion object {
        /** 固定顺序的形态列表，供商家编辑 / 列表筛选 / 选择器 / 分享回填统一遍历。 */
        val all: List<SupplyMode> =
            listOf(DELIVERY, CAMPUS_GROUP_MEAL, ONLINE_BAKERY, RETAIL_BRAND)

        /**
         * 按持久化编码反序列化；编码未知时抛出 [IllegalArgumentException]，
         * 不回退到某个已知形态，避免静默掩盖数据问题。
         */
        fun fromCode(raw: String): SupplyMode =
            all.firstOrNull { it.code == raw }
                ?: throw IllegalArgumentException("未知供给形态编码: $raw")
    }
}

/**
 * 出摊节奏（GLOSSARY.md「出摊节奏」，ADR-0015）：与供给形态正交，回答「今天在不在场」。
 * 常驻（默认）始终在场；临时出摊默认不进当日推荐候选，需当日点「今天出摊了」才进入当天。
 */
enum class MerchantSchedule(val code: String, val displayName: String) {
    PERMANENT("PERMANENT", "常驻"),
    TEMPORARY("TEMPORARY", "临时出摊");

    companion object {
        /** 按持久化编码反序列化；未知编码抛 [IllegalArgumentException]，不静默回退默认节奏。 */
        fun fromCode(raw: String): MerchantSchedule =
            entries.firstOrNull { it.code == raw }
                ?: throw IllegalArgumentException("未知出摊节奏编码: $raw")
    }
}

/** 当日在场派生状态；常驻不进入「未出摊 / 已收摊」三态。 */
enum class OnSiteState {
    /** 常驻：始终在场。 */
    PERMANENT,
    /** 临时出摊、今日已点「今天出摊了」。 */
    ON_SITE,
    /** 临时出摊、今日尚未标记。 */
    NOT_ON_SITE,
    /** 临时出摊、标记日已过（已收摊）。 */
    CLOSED,
}

/**
 * 由节奏与标记日推导当日在场状态。纯函数：今天日期由调用方注入 [todayEpochDay]，
 * 不读取系统时钟；跨日比较按 epochDay 严格相等，标记日早于今天即视为已收摊。
 */
fun resolveOnSiteState(
    schedule: MerchantSchedule,
    markedEpochDay: Int?,
    todayEpochDay: Int,
): OnSiteState = when (schedule) {
    MerchantSchedule.PERMANENT -> OnSiteState.PERMANENT
    MerchantSchedule.TEMPORARY -> when {
        markedEpochDay == null -> OnSiteState.NOT_ON_SITE
        markedEpochDay == todayEpochDay -> OnSiteState.ON_SITE
        markedEpochDay < todayEpochDay -> OnSiteState.CLOSED
        else -> OnSiteState.NOT_ON_SITE
    }
}

/** 是否进入当日推荐候选池：常驻始终入选；临时出摊仅当日显式标记后入选。 */
fun OnSiteState.isEligibleForDailyPool(): Boolean =
    this == OnSiteState.PERMANENT || this == OnSiteState.ON_SITE

fun Merchant.onSiteState(todayEpochDay: Int): OnSiteState =
    resolveOnSiteState(schedule, openOnEpochDay, todayEpochDay)

fun Merchant.isEligibleForDailyPool(todayEpochDay: Int): Boolean =
    onSiteState(todayEpochDay).isEligibleForDailyPool()

/**
 * 商家印象（GLOSSARY.md「商家印象」）：互斥四档，仅「避雷」排除出日常推荐，「收藏」加权。
 */
enum class MerchantStance(val displayName: String) {
    TO_EXPLORE("待探"),
    NEUTRAL("一般"),
    FAVORITE("收藏"),
    AVOID("避雷"),
}

enum class ChannelPlatform(
    val displayName: String,
    val targetPackage: String?,
) {
    MEITUAN("美团", PlatformPackages.MEITUAN),
    TAOBAO_SHANGOU("淘宝闪购", PlatformPackages.TAOBAO),
    TAOBAO_TMALL("淘宝/天猫", PlatformPackages.TAOBAO),
    JD("京东", PlatformPackages.JD),
    PDD("拼多多", PlatformPackages.PDD),
    OFFLINE_MARKET("线下商超", null),
    WECHAT_GROUP("微信群", PlatformPackages.WECHAT),
    MINI_PROGRAM("小程序", PlatformPackages.WECHAT),
    WEIDIAN("微店", PlatformPackages.WEIDIAN),
    CUSTOM_LINK("自定义备注外链", null);

    companion object {
        /**
         * 旧版收拢为小程序的平台枚举原始值及其旧展示名：迁移回填、备份导入与
         * 枚举反序列化共用同一份映射，避免新增遗留值时两处不同步。
         */
        val LEGACY_MINI_PROGRAM: Map<String, String> = mapOf(
            "KUAITUANTUAN" to "快团团",
            "QUNJIELONG" to "群接龙",
            "WECHAT_MINI_PROGRAM" to "微信小程序",
        )

        /** 旧版枚举值平滑映射：群接龙 / 快团团 / 微信小程序统一收拢为 [MINI_PROGRAM]。 */
        fun fromRaw(raw: String): ChannelPlatform = when (raw) {
            in LEGACY_MINI_PROGRAM -> MINI_PROGRAM
            else -> ChannelPlatform.valueOf(raw)
        }

        /** 遗留小程序平台原始值对应的旧展示名；非遗留值返回 null。 */
        fun legacyDisplayName(raw: String): String? = LEGACY_MINI_PROGRAM[raw]
    }
}

/**
 * 商家领域模型（GLOSSARY.md / ADR-0003）。
 */
data class Merchant(
    val id: String,
    val name: String,
    val aliases: List<String>,
    val supplyMode: SupplyMode,
    val stance: MerchantStance,
    val noteUrl: String?,
    /** 纯文本商家备注（口味避坑 / 包邮门槛 / 上新规律）。 */
    val notes: String? = null,
    /** 发团规律说明（锁定规则，供 AI 托管、AI 识图与智能配置参考，不被提炼结果改写）。 */
    val ruleNote: String? = null,
    /** 午餐常用预订窗口；未配置时为空窗口，不参与场次推断。 */
    val lunchBookingWindow: MealBookingWindow = MealBookingWindow(),
    /** 晚餐常用预订窗口；未配置时为空窗口，不参与场次推断。 */
    val dinnerBookingWindow: MealBookingWindow = MealBookingWindow(),
    /** 常用预订窗口规则集合（日 / 周 / 月重复）；旧午 / 晚窗口由规则集合投影回填。 */
    val bookingWindowRules: List<BookingWindowRule> = emptyList(),
    /** 出摊节奏：常驻 / 临时出摊，默认常驻。 */
    val schedule: MerchantSchedule = MerchantSchedule.PERMANENT,
    /** 临时出摊「今天出摊了」标记日（epochDay）；为空表示今日未标记，跨日自动失效。 */
    val openOnEpochDay: Int? = null,
    val isArchived: Boolean,
    val deletedAtEpochMillis: Long?,
    val createdAtEpochMillis: Long,
    val updatedAtEpochMillis: Long,
    /** 商家锁定规则层默认的常用取餐点 ID 列表（按 sortOrder 排序）；未绑来源也可配置并由来源默认继承。 */
    val defaultPickupPointIds: List<String> = emptyList(),
)

/**
 * 渠道入口领域模型（强归属商家，0..N）。
 */
data class ChannelEntry(
    val id: String,
    val merchantId: String,
    val platform: ChannelPlatform,
    val label: String,
    val rawTarget: String,
    val isPreferred: Boolean,
    val createdAtEpochMillis: Long,
)

/**
 * 展示标题：别名与平台默认名一致时去重，避免出现「小程序 · 小程序」。
 * 别名保留群接龙 / 快团团等旧名称时仍以「平台名 · 别名」展示。
 */
fun ChannelEntry.displayTitle(): String {
    val alias = label.trim()
    return if (alias.isEmpty() || alias == platform.displayName) {
        platform.displayName
    } else {
        "${platform.displayName} · $alias"
    }
}

/**
 * 按活动三态选择解析可跳转入口：
 * - 引用态回查商家渠道列表；被引用入口已删除 / 缺失时回落 null（无入口）；
 * - 专用态就地构造一个不入库的临时入口；
 * - 无入口返回 null，卡片不显示跳转操作。
 */
fun GroupBuyActivity.resolveChannelEntry(channels: List<ChannelEntry>): ChannelEntry? =
    when (val choice = channelChoice) {
        ActivityChannelChoice.None -> null
        is ActivityChannelChoice.Referenced ->
            channels.firstOrNull { it.id == choice.entryId }
        is ActivityChannelChoice.Custom -> ChannelEntry(
            id = "custom-${id}",
            merchantId = merchantId,
            platform = choice.entry.platform,
            label = choice.entry.label,
            rawTarget = choice.entry.rawTarget,
            isPreferred = false,
            createdAtEpochMillis = 0L,
        )
    }

/**
 * 自定义分组领域模型（与商家印象正交，可多选）。
 */
data class CustomGroup(
    val id: String,
    val name: String,
    val sortOrder: Int,
    val createdAtEpochMillis: Long,
)

/**
 * 聚合视图：商家 + 0..N 渠道入口 + 0..N 自定义分组。
 */
data class MerchantProfile(
    val merchant: Merchant,
    val channels: List<ChannelEntry>,
    val groups: List<CustomGroup>,
) {
    val preferredChannel: ChannelEntry?
        get() = channels.firstOrNull { it.isPreferred } ?: channels.firstOrNull()
}

data class ChannelEntryDraft(
    val id: String? = null,
    val platform: ChannelPlatform,
    val label: String = "",
    val rawTarget: String,
    val isPreferred: Boolean = false,
    /** 保存时是否顺带把该纯群名微信群入口绑定为发团来源（仅 Kotlin 层，不落渠道表）。 */
    val bindAsWatchSource: Boolean = false,
)

data class MerchantDraft(
    val id: String? = null,
    val name: String,
    val aliases: List<String> = emptyList(),
    val supplyMode: SupplyMode,
    val stance: MerchantStance = MerchantStance.TO_EXPLORE,
    /** 出摊节奏；为空表示沿用既有值（捕获链路只改其他字段时不清空节奏）。 */
    val schedule: MerchantSchedule? = null,
    val noteUrl: String? = null,
    val notes: String? = null,
    /** 发团规律说明（锁定规则）；为空时沿用既有值（捕获链路只改其他字段时不清空）。 */
    val ruleNote: String? = null,
    val lunchBookingWindow: MealBookingWindow = MealBookingWindow(),
    val dinnerBookingWindow: MealBookingWindow = MealBookingWindow(),
    /** 常用预订窗口规则集合；为空时退回旧午 / 晚窗口兼容转换。 */
    val bookingWindowRules: List<BookingWindowRule> = emptyList(),
    val groupIds: Set<String> = emptySet(),
    val channels: List<ChannelEntryDraft>,
)

enum class MerchantMatchTier {
    CHANNEL_BINDING,
    NAME_ALIAS,
    FUZZY,
}

data class MerchantFilter(
    val query: String = "",
    val supplyMode: SupplyMode? = null,
    val stance: MerchantStance? = null,
    val groupId: String? = null,
    val includeArchived: Boolean = false,
)

