package com.campuseats.storage

import kotlinx.serialization.Serializable

/**
 * 探索欲档位（GLOSSARY.md「饮食偏好」）：仅用户手动切换，默认均衡。
 */
enum class ExplorationLevel(val displayName: String) {
    CAUTIOUS("偏稳妥"),
    BALANCED("均衡"),
    ADVENTUROUS("爱尝鲜"),
}

/**
 * 预算参考：可选默认单餐上限 + 稀疏可选分餐段覆盖；午晚餐吃法接近时不强制拆分。
 */
@Serializable
data class TasteBudget(
    val globalMaxCents: Long? = null,
    val slotOverrides: Map<MealSlot, Long> = emptyMap(),
) {
    /**
     * 取当前餐段生效预算：餐段覆盖优先，缺省回落默认；餐段未指定时只用默认值。
     * 两边都为空时返回 null，表示不设预算、不做金额约束。
     */
    fun effectiveFor(slot: MealSlot?): Long? = slot?.let { slotOverrides[it] } ?: globalMaxCents
}

/**
 * 阶段性临时状态：带可选自动过期；到期后自动退出生效状态，也可手动摘除。
 */
@Serializable
data class TemporaryStatus(
    val id: String,
    val label: String,
    /** 到期时间戳；null 表示不自动过期，仅手动摘除。 */
    val expiresAtEpochMillis: Long? = null,
)

/**
 * AI 推测标签：携带跨记录佐证数与最近一次出现时间，供后续提炼去重与衰减。
 */
@Serializable
data class AiInferredTag(
    val tag: String,
    val evidenceCount: Int = 0,
    val lastSeenEpochMillis: Long = 0L,
)

/**
 * 我的固定偏好（`userLocked`）：最高权威，AI 推测只读不可写（ADR-0009）。
 */
@Serializable
data class UserLockedProfile(
    val hardTaboos: List<String> = emptyList(),
    val lockedLikes: List<String> = emptyList(),
    val temporaryStatuses: List<TemporaryStatus> = emptyList(),
    val explorationLevel: ExplorationLevel = ExplorationLevel.BALANCED,
    val budget: TasteBudget = TasteBudget(),
    val note: String = "",
)

/**
 * AI 推测（`aiInferred`）：推测偏好、软避雷、稀疏餐段习惯、摘要与提炼水位线。
 */
@Serializable
data class AiInferredProfile(
    val inferredLikes: List<AiInferredTag> = emptyList(),
    val softDislikes: List<AiInferredTag> = emptyList(),
    val slotHabits: Map<MealSlot, String> = emptyMap(),
    val summary: String = "",
    val lastDistilledAtEpochMillis: Long? = null,
    val distilledRecordCount: Int = 0,
    val distilledWatermarkEpochMillis: Long? = null,
)

/**
 * 饮食偏好：我的固定偏好 + AI 推测 + 已忽略标签列表 + 上一版 AI 快照（单步撤销）。
 */
@Serializable
data class TasteProfile(
    val userLocked: UserLockedProfile = UserLockedProfile(),
    val aiInferred: AiInferredProfile = AiInferredProfile(),
    val suppressedTags: List<String> = emptyList(),
    val previousAiSnapshot: AiInferredProfile? = null,
) {
    companion object {
        const val MAX_HARD_TABOOS = 20
        const val MAX_LOCKED_LIKES = 20
        const val MAX_TEMPORARY_STATUSES = 5
        const val MAX_AI_LIKES = 10
        const val MAX_AI_DISLIKES = 6
        const val MAX_SUPPRESSED_TAGS = 50
        const val MAX_NOTE_LENGTH = 200
        const val MAX_AI_SUMMARY_LENGTH = 60
        const val MAX_SLOT_HABIT_LENGTH = 25

        /** 临时状态快捷预设文案。 */
        val PRESET_TEMPORARY_LABELS = listOf("最近减脂", "清淡少油", "忌辛辣", "预算紧张")

        /** 自动过期档位（天）；null 表示手动摘除。 */
        val TEMPORARY_EXPIRY_DAYS = listOf(3, 7, 14)
        const val DEFAULT_EXPIRY_DAYS = 7
    }
}
