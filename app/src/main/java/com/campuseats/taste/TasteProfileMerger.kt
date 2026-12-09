package com.campuseats.taste

import com.campuseats.core.DAY_MILLIS
import com.campuseats.storage.AiInferredProfile
import com.campuseats.storage.AiInferredTag
import com.campuseats.storage.MealSlot
import com.campuseats.storage.TasteProfile

/**
 * 三区确定性合并：在客户端对模型候选做抗噪后处理，绝不回写我的固定偏好。
 *
 * 防线：① 已忽略标签硬拦截防复活；② 剔除与硬性忌口冲突的标签；
 * ③ 跨记录佐证不足的新标签不晋升；④ 超 90 天无新佐证的旧弱标签衰减淘汰；
 * 最后按容量硬截断。旧 AI 区入快照与原子替换由仓储事务负责。
 */
class TasteProfileMerger {

    fun merge(
        candidate: AiInferredProfile,
        current: TasteProfile,
        now: Long,
    ): AiInferredProfile {
        val blocked = current.suppressedTags + current.userLocked.hardTaboos

        val likes = mergeTags(
            candidateTags = candidate.inferredLikes,
            existingTags = current.aiInferred.inferredLikes,
            existingKeys = current.aiInferred.inferredLikes.map { normalize(it.tag) }.toSet(),
            blocked = blocked,
            now = now,
            max = TasteProfile.MAX_AI_LIKES,
        )
        val dislikes = mergeTags(
            candidateTags = candidate.softDislikes,
            existingTags = current.aiInferred.softDislikes,
            existingKeys = current.aiInferred.softDislikes.map { normalize(it.tag) }.toSet(),
            blocked = blocked,
            now = now,
            max = TasteProfile.MAX_AI_DISLIKES,
        )

        val habits = mutableMapOf<MealSlot, String>()
        habits.putAll(current.aiInferred.slotHabits)
        candidate.slotHabits.forEach { (slot, text) ->
            val cleaned = text.trim().take(TasteProfile.MAX_SLOT_HABIT_LENGTH)
            if (cleaned.isEmpty()) habits.remove(slot) else habits[slot] = cleaned
        }

        val summary = (candidate.summary.trim().ifEmpty { current.aiInferred.summary })
            .take(TasteProfile.MAX_AI_SUMMARY_LENGTH)

        return AiInferredProfile(
            inferredLikes = likes,
            softDislikes = dislikes,
            slotHabits = habits,
            summary = summary,
        )
    }

    private fun mergeTags(
        candidateTags: List<AiInferredTag>,
        existingTags: List<AiInferredTag>,
        existingKeys: Set<String>,
        blocked: List<String>,
        now: Long,
        max: Int,
    ): List<AiInferredTag> {
        val result = LinkedHashMap<String, AiInferredTag>()

        for (tag in existingTags) {
            val key = normalize(tag.tag)
            val reaffirmed = candidateTags.any { normalize(it.tag) == key }
            if (!reaffirmed && isStale(tag, now)) continue
            result[key] = if (reaffirmed) tag.copy(lastSeenEpochMillis = now) else tag
        }

        for (tag in candidateTags) {
            val key = normalize(tag.tag)
            if (key.isEmpty() || isBlocked(tag.tag, blocked)) continue
            val isNew = key !in existingKeys
            if (isNew && tag.evidenceCount < EVIDENCE_MIN) continue
            result[key] = tag.copy(lastSeenEpochMillis = now)
        }

        return result.values.take(max)
    }

    private fun isStale(tag: AiInferredTag, now: Long): Boolean {
        if (tag.lastSeenEpochMillis <= 0L) return true
        return now - tag.lastSeenEpochMillis > DECAY_DAYS * DAY_MILLIS
    }

    private fun isBlocked(tag: String, blocked: List<String>): Boolean {
        val target = tag.trim().lowercase()
        if (target.isEmpty()) return true
        return blocked.any { entry ->
            val needle = entry.trim().lowercase()
            if (needle.isEmpty()) return@any false
            when {
                target == needle -> true
                // 单字忌口只做整词命中；长度 ≥2 才做子串包含，避免子串误伤无关标签。
                needle.length >= 2 -> target.contains(needle)
                else -> false
            }
        }
    }

    private fun normalize(tag: String): String = tag.trim().lowercase()

    private companion object {
        const val EVIDENCE_MIN = 2
        const val DECAY_DAYS = 90
    }
}
