package com.campuseats.storage

import com.campuseats.core.Clock
import com.campuseats.parser.WatchSourceType
import com.campuseats.storage.db.CampusEatsDatabase
import com.campuseats.storage.db.WatchSourceDao
import com.campuseats.storage.db.WatchSourceEntity
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.util.UUID

/** 发团来源的领域模型：归属于某个商家的微信群 / 商家私聊·客服通知绑定配置。 */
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
 * 发团来源仓库：来源名规范化后精确匹配通知里的群名 / 好友名。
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
        require(cleaned.isNotEmpty()) { "发团来源名不能为空" }
        val keywords = normalizeWatchKeywords(ignoredKeywords)
        // 同一商家 + 规范化同名来源视为重复绑定：更新既有行，避免重复保存产生多条。
        val existing = dao.listEnabled().firstOrNull {
            it.merchantId == merchantId && normalize(it.sourceName) == normalize(cleaned)
        } ?: dao.getAll().firstOrNull {
            it.merchantId == merchantId && normalize(it.sourceName) == normalize(cleaned)
        }
        // 命中既有行时只同步名称 / 类型，保留既有启停态与专属屏蔽词，不被默认值覆盖。
        val entity = existing?.copy(
            sourceName = cleaned,
            sourceType = sourceType,
        ) ?: WatchSourceEntity(
            id = id ?: UUID.randomUUID().toString(),
            merchantId = merchantId,
            sourceName = cleaned,
            sourceType = sourceType,
            enabled = enabled,
            ignoredKeywords = keywords,
            createdAtEpochMillis = clock.nowEpochMillis(),
        )
        dao.upsert(entity)
        return entity.toDomain()
    }

    suspend fun updateIgnoredKeywords(id: String, keywords: List<String>) {
        val existing = dao.get(id) ?: return
        dao.upsert(existing.copy(ignoredKeywords = normalizeWatchKeywords(keywords)))
    }

    /** 编辑弹窗内改名并更新专属屏蔽词。 */
    suspend fun updateSource(id: String, name: String, ignoredKeywords: List<String>) {
        val existing = dao.get(id) ?: return
        val cleaned = name.trim()
        require(cleaned.isNotEmpty()) { "发团来源名不能为空" }
        dao.upsert(
            existing.copy(
                sourceName = cleaned,
                ignoredKeywords = normalizeWatchKeywords(ignoredKeywords),
            )
        )
    }

    suspend fun setEnabled(id: String, enabled: Boolean) {
        val existing = dao.get(id) ?: return
        dao.upsert(existing.copy(enabled = enabled))
    }

    suspend fun delete(id: String) = dao.delete(id)

    /** 命中当前通知来源的发团来源（忽略未启用项）。 */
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
