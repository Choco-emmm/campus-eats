package com.campuseats.storage

import androidx.room.withTransaction
import com.campuseats.core.Clock
import com.campuseats.storage.db.CampusEatsDatabase
import com.campuseats.storage.db.TasteProfileEntity
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/**
 * 口味画像仓库：单行表持久化、响应式读取与事务级原子写入。
 * 用户锁定区为最高权威；AI 提炼区的替换保留上一版快照以支持单步撤销。
 */
class TasteProfileRepository(
    private val database: CampusEatsDatabase,
    private val clock: Clock,
) {
    private val dao = database.tasteProfileDao()
    private val json = Json {
        ignoreUnknownKeys = true
        coerceInputValues = true
    }

    fun observeProfile(): Flow<TasteProfile> = dao.observe(ROW_ID).map { entity ->
        val decoded = entity?.let { decode(it) } ?: TasteProfile()
        val now = clock.nowEpochMillis()
        val locked = decoded.userLocked.copy(
            temporaryStatuses = decoded.userLocked.temporaryStatuses.filterNot { isExpired(it, now) },
        )
        decoded.copy(userLocked = locked)
    }

    suspend fun profile(): TasteProfile = observeProfile().first()

    /** 覆写用户锁定区；容量截断、过期状态清理与去重由仓库统一完成。 */
    suspend fun updateUserLocked(locked: UserLockedProfile) {
        val now = clock.nowEpochMillis()
        database.withTransaction {
            val current = readCurrent()
            write(current.copy(userLocked = normalizeUserLocked(locked, now)))
        }
    }

    /** 写入新一版 AI 提炼区；旧版 AI 区进入快照，供单步撤销。 */
    suspend fun replaceAiInferred(next: AiInferredProfile) {
        database.withTransaction {
            val current = readCurrent()
            write(
                current.copy(
                    aiInferred = normalizeAi(next),
                    previousAiSnapshot = current.aiInferred,
                ),
            )
        }
    }

    /** 单步撤销：回到上一版 AI 提炼区，快照随之清空。 */
    suspend fun undoAiInferred() {
        database.withTransaction {
            val current = readCurrent()
            val snapshot = current.previousAiSnapshot ?: return@withTransaction
            write(current.copy(aiInferred = snapshot, previousAiSnapshot = null))
        }
    }

    /** 重置 AI 提炼区与水位线；保留用户锁定区全部手改内容。 */
    suspend fun resetAiInferred() {
        database.withTransaction {
            val current = readCurrent()
            write(current.copy(aiInferred = AiInferredProfile(), previousAiSnapshot = null))
        }
    }

    /** 忽略某个 AI 标签：移出 AI 区并加入已忽略列表，后续提炼硬拦截不复活。 */
    suspend fun dismissAiTag(tag: String) {
        val key = tag.trim()
        if (key.isEmpty()) return
        database.withTransaction {
            val current = readCurrent()
            val ai = removeTag(current.aiInferred, key)
            val suppressed = (current.suppressedTags.filterNot { it.equals(key, ignoreCase = true) } + key)
                .take(TasteProfile.MAX_SUPPRESSED_TAGS)
            write(current.copy(aiInferred = ai, suppressedTags = suppressed))
        }
    }

    /** 升格某个 AI 标签到用户锁定偏好：移出 AI 区，进入锁定偏好且不随衰减失效。 */
    suspend fun promoteAiTag(tag: String) {
        val key = tag.trim()
        if (key.isEmpty()) return
        database.withTransaction {
            val current = readCurrent()
            val lockedLikes = normalizeTags(
                current.userLocked.lockedLikes + key,
                TasteProfile.MAX_LOCKED_LIKES,
            )
            write(
                current.copy(
                    userLocked = current.userLocked.copy(lockedLikes = lockedLikes),
                    aiInferred = removeTag(current.aiInferred, key),
                ),
            )
        }
    }

    /** 恢复某个已忽略标签：仅移出已忽略列表，不自动回灌 AI 提炼区。 */
    suspend fun restoreSuppressedTag(tag: String) {
        val key = tag.trim()
        if (key.isEmpty()) return
        database.withTransaction {
            val current = readCurrent()
            write(
                current.copy(
                    suppressedTags = current.suppressedTags.filterNot {
                        it.equals(key, ignoreCase = true)
                    },
                ),
            )
        }
    }

    private fun removeTag(ai: AiInferredProfile, key: String): AiInferredProfile = ai.copy(
        inferredLikes = ai.inferredLikes.filterNot { it.tag.equals(key, ignoreCase = true) },
        softDislikes = ai.softDislikes.filterNot { it.tag.equals(key, ignoreCase = true) },
    )

    /**
     * 备份恢复整行覆写画像；由备份服务在恢复事务内调用，不经过手改归一化流程。
     */
    suspend fun persistRestored(profile: TasteProfile) {
        write(profile)
    }

    /** 清空用户锁定区；属独立的二次确认动作，不触碰 AI 提炼区。 */
    suspend fun resetUserLocked() {
        database.withTransaction {
            val current = readCurrent()
            write(current.copy(userLocked = UserLockedProfile()))
        }
    }

    /** 生效中的阶段性临时状态（已过期的不计入）。 */
    fun activeStatuses(profile: TasteProfile): List<TemporaryStatus> {
        val now = clock.nowEpochMillis()
        return profile.userLocked.temporaryStatuses.filterNot { isExpired(it, now) }
    }

    /** 按选定有效期构造临时状态；expiryDays 为 null 表示仅手动摘除。 */
    fun newTemporaryStatus(label: String, expiryDays: Int?): TemporaryStatus {
        val trimmed = label.trim()
        val expiresAt = expiryDays?.let {
            clock.nowEpochMillis() + it * DAY_MILLIS
        }
        return TemporaryStatus(
            id = java.util.UUID.randomUUID().toString(),
            label = trimmed,
            expiresAtEpochMillis = expiresAt,
        )
    }

    private suspend fun readCurrent(): TasteProfile =
        dao.get(ROW_ID)?.let { decode(it) } ?: TasteProfile()

    private suspend fun write(profile: TasteProfile) {
        dao.upsert(encode(profile))
    }

    private fun decode(entity: TasteProfileEntity): TasteProfile {
        val locked = runCatching {
            json.decodeFromString(UserLockedProfile.serializer(), entity.userLockedJson)
        }.getOrDefault(UserLockedProfile())
        val ai = runCatching {
            json.decodeFromString(AiInferredProfile.serializer(), entity.aiInferredJson)
        }.getOrDefault(AiInferredProfile())
        val suppressed = runCatching {
            json.decodeFromString<List<String>>(entity.suppressedTagsJson)
        }.getOrDefault(emptyList())
        val previous = entity.previousAiSnapshotJson?.let { raw ->
            runCatching { json.decodeFromString(AiInferredProfile.serializer(), raw) }.getOrNull()
        }
        return TasteProfile(
            userLocked = locked,
            aiInferred = ai,
            suppressedTags = suppressed.take(TasteProfile.MAX_SUPPRESSED_TAGS),
            previousAiSnapshot = previous,
        )
    }

    private fun encode(profile: TasteProfile): TasteProfileEntity = TasteProfileEntity(
        id = ROW_ID,
        schemaVersion = SCHEMA_VERSION,
        userLockedJson = json.encodeToString(UserLockedProfile.serializer(), profile.userLocked),
        aiInferredJson = json.encodeToString(AiInferredProfile.serializer(), profile.aiInferred),
        suppressedTagsJson = json.encodeToString(
            profile.suppressedTags.take(TasteProfile.MAX_SUPPRESSED_TAGS),
        ),
        previousAiSnapshotJson = profile.previousAiSnapshot?.let {
            json.encodeToString(AiInferredProfile.serializer(), it)
        },
        updatedAtEpochMillis = clock.nowEpochMillis(),
    )

    private fun normalizeUserLocked(locked: UserLockedProfile, now: Long): UserLockedProfile {
        val statuses = locked.temporaryStatuses
            .filterNot { isExpired(it, now) }
            .distinctBy { it.id }
            .take(TasteProfile.MAX_TEMPORARY_STATUSES)
        return locked.copy(
            hardTaboos = normalizeTags(locked.hardTaboos, TasteProfile.MAX_HARD_TABOOS),
            lockedLikes = normalizeTags(locked.lockedLikes, TasteProfile.MAX_LOCKED_LIKES),
            temporaryStatuses = statuses,
            budget = normalizeBudget(locked.budget),
            note = locked.note.trim().take(TasteProfile.MAX_NOTE_LENGTH),
        )
    }

    private fun normalizeAi(ai: AiInferredProfile): AiInferredProfile {
        val habits = ai.slotHabits.mapNotNull { (slot, text) ->
            text.trim().take(TasteProfile.MAX_SLOT_HABIT_LENGTH).takeIf { it.isNotEmpty() }
                ?.let { slot to it }
        }.toMap()
        return ai.copy(
            inferredLikes = ai.inferredLikes.take(TasteProfile.MAX_AI_LIKES),
            softDislikes = ai.softDislikes.take(TasteProfile.MAX_AI_DISLIKES),
            slotHabits = habits,
            summary = ai.summary.trim().take(TasteProfile.MAX_AI_SUMMARY_LENGTH),
        )
    }

    private fun normalizeTags(raw: List<String>, max: Int): List<String> {
        val seen = LinkedHashSet<String>()
        for (item in raw) {
            val trimmed = item.trim()
            if (trimmed.isEmpty()) continue
            val key = trimmed.lowercase()
            if (seen.none { it.lowercase() == key }) seen.add(trimmed)
            if (seen.size == max) break
        }
        return seen.toList()
    }

    private fun normalizeBudget(budget: TasteBudget): TasteBudget {
        val global = budget.globalMaxCents?.takeIf { it >= 0 }
        val overrides = budget.slotOverrides.mapNotNull { (slot, cents) ->
            cents.takeIf { it >= 0 }?.let { slot to it }
        }.toMap()
        return TasteBudget(global, overrides)
    }

    private fun isExpired(status: TemporaryStatus, now: Long): Boolean =
        status.expiresAtEpochMillis != null && status.expiresAtEpochMillis <= now

    private companion object {
        const val ROW_ID = "default"
        const val SCHEMA_VERSION = 1
        const val DAY_MILLIS = 86_400_000L
    }
}
