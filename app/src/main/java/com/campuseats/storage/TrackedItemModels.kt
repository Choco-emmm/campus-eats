package com.campuseats.storage

/**
 * 关注单品状态（GLOSSARY.md「关注单品」）：想买 / 常回购 / 单品避雷三档，
 * 不强制维护完整菜单，仅标记单品级偏好。
 */
enum class TrackedItemTag(val displayName: String) {
    WANT_TO_TRY("想买"),
    STAPLE("常回购"),
    AVOID("单品避雷"),
    ;

    companion object {
        /** 备份 / 旧数据回退：未知枚举值回退到「想买」，不抛异常。 */
        fun fromRaw(raw: String?): TrackedItemTag =
            runCatching { valueOf(raw ?: "") }.getOrDefault(WANT_TO_TRY)
    }
}

/**
 * 关注单品：归属于某个商家（不限供给形态）的轻量单品级偏好记录，
 * 仅维护品名、三档状态与可选目标好价备注。
 */
data class TrackedItem(
    val id: String,
    val merchantId: String,
    val itemName: String,
    val tag: TrackedItemTag,
    val targetPriceNote: String?,
    val createdAtEpochMillis: Long,
    val updatedAtEpochMillis: Long,
)

/** 关注单品录入 / 编辑草稿。 */
data class TrackedItemDraft(
    val id: String? = null,
    val merchantId: String,
    val itemName: String,
    val tag: TrackedItemTag,
    val targetPriceNote: String? = null,
)

/** 待补货 / 想买清单条目：关注单品与其所属商家档案的聚合视图。 */
data class ReplenishmentEntry(
    val tracked: TrackedItem,
    val profile: MerchantProfile?,
    val reason: ReplenishmentReason,
)

/** 清单项入选原因：无现货的常回购，或想买。 */
enum class ReplenishmentReason(val displayName: String) {
    STAPLE_OUT_OF_STOCK("待补货"),
    WANT_TO_TRY("想买"),
}
