package com.campuseats.storage

import com.campuseats.core.PlatformPackages

/**
 * 供给形态（GLOSSARY.md「供给形态」）：四个形态各自声明能力边界。
 *
 * 池子归属与默认行为只在本枚举内定义一次，其余代码读取属性，不再散落等值白名单。
 * 持久化编码沿用枚举名（DELIVERY / CAMPUS_GROUP_MEAL / ONLINE_BAKERY / RETAIL_BRAND），不随属性调整。
 */
enum class SupplyMode(
    val displayName: String,
    /** 是否进入每日推荐池。 */
    val feedsDailyRecommendation: Boolean,
    /** 是否进入采购建议池。 */
    val feedsPurchaseAdvice: Boolean,
    /** 新建开团活动时的默认活动形态。 */
    val defaultActivityMode: GroupBuyActivityMode,
    /** 是否具备餐段（午 / 晚）概念。 */
    val supportsMealSlot: Boolean,
    /** 该形态新建活动时的默认履约标签。 */
    val defaultFulfillmentLabel: String,
) {
    DELIVERY(
        "常驻外卖",
        feedsDailyRecommendation = true,
        feedsPurchaseAdvice = false,
        defaultActivityMode = GroupBuyActivityMode.ONLINE_GROUP_BUY,
        supportsMealSlot = false,
        defaultFulfillmentLabel = GroupBuyActivityMode.ONLINE_GROUP_BUY.fulfillmentLabel,
    ),
    CAMPUS_GROUP_MEAL(
        "校园团餐",
        feedsDailyRecommendation = true,
        feedsPurchaseAdvice = false,
        defaultActivityMode = GroupBuyActivityMode.CAMPUS_GROUP_MEAL,
        supportsMealSlot = true,
        defaultFulfillmentLabel = GroupBuyActivityMode.CAMPUS_GROUP_MEAL.fulfillmentLabel,
    ),
    ONLINE_BAKERY(
        "线上团购",
        feedsDailyRecommendation = false,
        feedsPurchaseAdvice = true,
        defaultActivityMode = GroupBuyActivityMode.ONLINE_GROUP_BUY,
        supportsMealSlot = false,
        defaultFulfillmentLabel = GroupBuyActivityMode.ONLINE_GROUP_BUY.fulfillmentLabel,
    ),
    RETAIL_BRAND(
        "零售品牌",
        feedsDailyRecommendation = false,
        feedsPurchaseAdvice = true,
        defaultActivityMode = GroupBuyActivityMode.ONLINE_GROUP_BUY,
        supportsMealSlot = false,
        defaultFulfillmentLabel = GroupBuyActivityMode.ONLINE_GROUP_BUY.fulfillmentLabel,
    ),
    ;

    companion object {
        /** 固定顺序的形态列表，供商家编辑 / 列表筛选 / 选择器 / 分享回填统一遍历。 */
        val all: List<SupplyMode> = entries
    }
}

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
    /** 午餐常用预订窗口；未配置时为空窗口，不参与场次推断。 */
    val lunchBookingWindow: MealBookingWindow = MealBookingWindow(),
    /** 晚餐常用预订窗口；未配置时为空窗口，不参与场次推断。 */
    val dinnerBookingWindow: MealBookingWindow = MealBookingWindow(),
    val isArchived: Boolean,
    val deletedAtEpochMillis: Long?,
    val createdAtEpochMillis: Long,
    val updatedAtEpochMillis: Long,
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
    val noteUrl: String? = null,
    val notes: String? = null,
    val lunchBookingWindow: MealBookingWindow = MealBookingWindow(),
    val dinnerBookingWindow: MealBookingWindow = MealBookingWindow(),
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

