package com.campuseats.storage

/**
 * 备注 AI 可见性（ADR-0012）：随推荐上下文发给 AI，或只保留在本机。
 */
enum class NoteVisibility(val label: String) {
    /** 口味补充说明、关注单品备注：会随推荐上下文发给 AI。 */
    SHARED_WITH_AI("会发给 AI"),

    /** 商家私人备注：仅保存在本机，不进入任何 AI 上下文。 */
    LOCAL_ONLY("只在本机"),
}

/**
 * 备注来源分类：把每类备注绑定到对应的 AI 可见性标签。
 *
 * - [TASTE_SUPPLEMENT]：饮食偏好里的口味补充说明。
 * - [TRACKED_ITEM_NOTE]：关注单品的目标好价备注。
 * - [MERCHANT_PRIVATE]：商家档案里的私人备注。
 */
enum class NoteKind(val visibility: NoteVisibility) {
    TASTE_SUPPLEMENT(NoteVisibility.SHARED_WITH_AI),
    TRACKED_ITEM_NOTE(NoteVisibility.SHARED_WITH_AI),
    MERCHANT_PRIVATE(NoteVisibility.LOCAL_ONLY),
}
