package com.campuseats.storage

/**
 * 供给形态 — 决定商家默认进入每日推荐池还是开团追踪池（GLOSSARY.md）。
 */
enum class SupplyMode(val displayName: String) {
    DELIVERY("常驻外卖"),
    CAMPUS_GROUP_MEAL("校园团餐"),
    ONLINE_BAKERY("线上面包"),
}

/**
 * 店铺立场 — 用户对某个商家的互斥态度判定（GLOSSARY.md）。
 */
enum class MerchantStance(val displayName: String) {
    TO_EXPLORE("待探"),
    FAVORITE("收藏"),
    AVOID("避雷"),
}

/**
 * 渠道入口平台类型（GLOSSARY.md / Spec #10）。
 */
enum class ChannelPlatform(
    val displayName: String,
    val targetPackage: String?,
) {
    MEITUAN("美团", "com.sankuai.meituan"),
    TAOBAO_SHANGOU("淘宝闪购", "com.taobao.taobao"),
    WECHAT_GROUP("微信群", "com.tencent.mm"),
    WEIDIAN("微店", "com.koudai.weidian.buyer"),
    KUAITUANTUAN("快团团", "com.tencent.mm"),
    QUNJIELONG("群接龙", "com.tencent.mm"),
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
    val groupIds: Set<String> = emptySet(),
    val channels: List<ChannelEntryDraft>,
)

/**
 * 三级商家匹配阶梯（Spec #16）：① 渠道入口精确绑定；② 主名 / 别名命中；③ 相似度模糊候选。
 */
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
