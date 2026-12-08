package com.campuseats.storage

import com.campuseats.core.PlatformPackages

enum class SupplyMode(val displayName: String) {
    DELIVERY("常驻外卖"),
    CAMPUS_GROUP_MEAL("校园团餐"),
    ONLINE_BAKERY("线上团购"),
}

enum class MerchantStance(val displayName: String) {
    TO_EXPLORE("待探"),
    FAVORITE("收藏"),
    AVOID("避雷"),
}

enum class ChannelPlatform(
    val displayName: String,
    val targetPackage: String?,
) {
    MEITUAN("美团", PlatformPackages.MEITUAN),
    TAOBAO_SHANGOU("淘宝闪购", PlatformPackages.TAOBAO),
    WECHAT_GROUP("微信群", PlatformPackages.WECHAT),
    WECHAT_MINI_PROGRAM("微信小程序", PlatformPackages.WECHAT),
    WEIDIAN("微店", PlatformPackages.WEIDIAN),
    KUAITUANTUAN("快团团", PlatformPackages.WECHAT),
    QUNJIELONG("群接龙", PlatformPackages.WECHAT),
    CUSTOM_LINK("自定义备注外链", null),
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
    val isArchived: Boolean,
    val deletedAtEpochMillis: Long?,
    val createdAtEpochMillis: Long,
    val updatedAtEpochMillis: Long,
)

/**
 * 渠道入口领域模型（强归属商家，1..N）。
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
 * 自定义分组领域模型（与店铺立场正交，可多选）。
 */
data class CustomGroup(
    val id: String,
    val name: String,
    val sortOrder: Int,
    val createdAtEpochMillis: Long,
)

/**
 * 聚合视图：商家 + 1..N 渠道入口 + 0..N 自定义分组。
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
)

data class MerchantDraft(
    val id: String? = null,
    val name: String,
    val aliases: List<String> = emptyList(),
    val supplyMode: SupplyMode,
    val stance: MerchantStance = MerchantStance.TO_EXPLORE,
    val noteUrl: String? = null,
    val notes: String? = null,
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

