package com.campuseats.storage

import com.campuseats.core.Clock
import com.campuseats.parser.WatchSourceType
import com.campuseats.storage.db.CampusEatsDatabase
import com.campuseats.storage.db.WatchSourceDao
import com.campuseats.storage.db.WatchSourceEntity
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.util.UUID

/** 「特别关注」来源的领域模型。 */
data class WatchSource(
    val id: String,
    val merchantId: String,
    val sourceName: String,
    val sourceType: WatchSourceType,
    val enabled: Boolean,
    val ignoredKeywords: List<String> = emptyList(),
    val createdAtEpochMillis: Long,
) {
    fun toEntity(): WatchSourceEntity = WatchSourceEntity(
        id = id,
        merchantId = merchantId,
        sourceName = sourceName,
        sourceType = sourceType,
        enabled = enabled,
        ignoredKeywords = ignoredKeywords,
        createdAtEpochMillis = createdAtEpochMillis,
    )
}

private fun WatchSourceEntity.toDomain(): WatchSource = WatchSource(
    id = id,
    merchantId = merchantId,
    sourceName = sourceName,
    sourceType = sourceType,
    enabled = enabled,
    ignoredKeywords = ignoredKeywords,
    createdAtEpochMillis = createdAtEpochMillis,
)

/**
 * 特别关注来源仓库：来源名规范化后精确匹配通知里的群名 / 好友名。
 */
class WatchSourceRepository(
    database: CampusEatsDatabase,
    private val clock: Clock,
) {
    private val dao: WatchSourceDao = database.watchSourceDao()

    fun observeAll(): Flow<List<WatchSource>> = dao.observeAll().map { list -> list.map { it.toDomain() } }

    suspend fun listEnabled(): List<WatchSource> = dao.listEnabled().map { it.toDomain() }

    suspend fun save(
        merchantId: String,
        sourceName: String,
        sourceType: WatchSourceType,
        id: String? = null,
        enabled: Boolean = true,
        ignoredKeywords: List<String> = emptyList(),
    ): WatchSource {
        val cleaned = sourceName.trim()
        require(cleaned.isNotEmpty()) { "特别关注来源名不能为空" }
        val entity = WatchSourceEntity(
            id = id ?: UUID.randomUUID().toString(),
            merchantId = merchantId,
            sourceName = cleaned,
            sourceType = sourceType,
            enabled = enabled,
            ignoredKeywords = ignoredKeywords.map { it.trim() }.filter { it.isNotEmpty() }.distinct(),
            createdAtEpochMillis = clock.nowEpochMillis(),
        )
        dao.upsert(entity)
        return entity.toDomain()
    }

    suspend fun updateIgnoredKeywords(id: String, keywords: List<String>) {
        val existing = dao.get(id) ?: return
        dao.upsert(existing.copy(ignoredKeywords = keywords.map { it.trim() }.filter { it.isNotEmpty() }.distinct()))
    }

    suspend fun setEnabled(id: String, enabled: Boolean) {
        val existing = dao.get(id) ?: return
        dao.upsert(existing.copy(enabled = enabled))
    }

    suspend fun delete(id: String) = dao.delete(id)

    /** 命中当前通知来源的特别关注来源（忽略未启用项）。 */
    suspend fun match(sourceKey: String): WatchSource? {
        val normalized = normalize(sourceKey)
        if (normalized.isEmpty()) return null
        return dao.listEnabled()
            .map { it.toDomain() }
            .firstOrNull { normalize(it.sourceName) == normalized }
    }

    companion object {
        fun normalize(raw: String?): String =
            raw?.trim()?.lowercase()?.replace(Regex("\\s+"), "").orEmpty()
    }
}
