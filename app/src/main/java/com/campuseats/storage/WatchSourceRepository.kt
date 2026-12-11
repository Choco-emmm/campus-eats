package com.campuseats.storage

import androidx.room.withTransaction
import com.campuseats.parser.StoredKeywordList
import com.campuseats.parser.WatchSourceType
import com.campuseats.storage.db.CampusEatsDatabase
import com.campuseats.storage.db.SourcePickupPointEntity
import com.campuseats.storage.db.WatchSourceEntity
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/**
 * 发团来源：把某个微信群 / 商家私聊名称绑定到商家，命中后放宽动作信号要求。
 * [keywordList] 为绑定时复制自全局词表的群词表；此后全局改动不跟随，可显式「恢复为当前全局词表」。
 * [pickupPointIds] 为该来源支持的常用取餐点集合；空集合表示来源未指定取餐点。
 */
data class WatchSource(
    val id: String,
    val merchantId: String,
    val sourceName: String,
    val sourceType: WatchSourceType,
    val enabled: Boolean,
    val keywordList: StoredKeywordList = StoredKeywordList(),
    val pickupPointIds: List<String> = emptyList(),
    /** 该来源上次选择的取餐点 id；预选时需仍在支持集合内才采用。 */
    val lastPickupPointId: String? = null,
    val createdAtEpochMillis: Long,
)

class WatchSourceRepository(
    private val database: CampusEatsDatabase,
    private val clock: com.campuseats.core.Clock,
) {
    private val dao = database.watchSourceDao()
    private val linkDao = database.sourcePickupPointDao()
    private val pickupDao = database.pickupPointDao()

    fun observeAll(): Flow<List<WatchSource>> = dao.observeAll().map { entities ->
        entities.map { it.toDomain(linkDao.listPointIdsForSource(it.id)) }
    }

    suspend fun listEnabled(): List<WatchSource> = dao.listEnabled()
        .map { it.toDomain(linkDao.listPointIdsForSource(it.id)) }

    suspend fun save(
        merchantId: String,
        sourceName: String,
        sourceType: WatchSourceType,
        keywordList: StoredKeywordList = StoredKeywordList(),
        pickupPointIds: List<String> = emptyList(),
    ): WatchSource {
        val normalized = sourceName.trim()
        val existing = dao.getAll().firstOrNull {
            it.merchantId == merchantId && normalizeName(it.sourceName) == normalizeName(normalized)
        }
        val entity = WatchSourceEntity(
            id = existing?.id ?: "ws-${clock.nowEpochMillis()}-${normalized.hashCode()}",
            merchantId = merchantId,
            sourceName = normalized,
            sourceType = sourceType,
            enabled = existing?.enabled ?: true,
            keywordList = existing?.keywordList ?: keywordList.normalized(),
            lastPickupPointId = existing?.lastPickupPointId,
            createdAtEpochMillis = existing?.createdAtEpochMillis ?: clock.nowEpochMillis(),
        )
        dao.upsert(entity)
        replaceSupportedPointIds(entity.id, pickupPointIds)
        return entity.toDomain(linkDao.listPointIdsForSource(entity.id))
    }

    suspend fun updateSource(
        id: String,
        sourceName: String,
        keywordList: StoredKeywordList,
        pickupPointIds: List<String> = emptyList(),
    ) {
        val existing = dao.get(id) ?: return
        dao.upsert(
            existing.copy(
                sourceName = sourceName.trim(),
                keywordList = keywordList.normalized(),
            ),
        )
        replaceSupportedPointIds(id, pickupPointIds)
    }

    suspend fun setEnabled(id: String, enabled: Boolean) {
        val existing = dao.get(id) ?: return
        dao.upsert(existing.copy(enabled = enabled))
    }

    /** 读取该来源上次选择的取餐点 id（未选择或已清除时为 null）。 */
    suspend fun getLastPickupPointId(sourceId: String): String? =
        dao.get(sourceId)?.lastPickupPointId

    /** 记录该来源上次选择的取餐点；传 null 清除记忆。 */
    suspend fun setLastPickupPointId(sourceId: String, pointId: String?) {
        val existing = dao.get(sourceId) ?: return
        dao.upsert(existing.copy(lastPickupPointId = pointId?.takeIf { it.isNotBlank() }))
    }

    /** 整体替换该来源的群词表。 */
    suspend fun updateKeywordList(id: String, keywordList: StoredKeywordList) {
        val existing = dao.get(id) ?: return
        dao.upsert(existing.copy(keywordList = keywordList.normalized()))
    }

    /** 显式「恢复为当前全局词表」：把群词表整体覆盖为全局词表快照。 */
    suspend fun restoreGlobalKeywords(id: String, global: StoredKeywordList) {
        updateKeywordList(id, global)
    }

    suspend fun delete(id: String) = dao.delete(id)

    /** 该来源当前支持的取餐点 id 集合（顺序无关）。 */
    suspend fun listSupportedPointIds(sourceId: String): List<String> =
        linkDao.listPointIdsForSource(sourceId)

    /** 该来源当前支持的取餐点（领域对象，按常用点排序顺序返回）。 */
    suspend fun listSupportedPoints(sourceId: String): List<PickupPoint> {
        val ids = linkDao.listPointIdsForSource(sourceId).toSet()
        return pickupDao.getAll().filter { it.id in ids }.map { it.toDomain() }
    }

    /**
     * 用 [pointIds] 整体替换来源支持的取餐点集合（集合语义、幂等）；
     * 删除旧关联与写入新关联在同一事务内完成，避免半更新。空集合即清空。
     */
    suspend fun replaceSupportedPointIds(sourceId: String, pointIds: List<String>) {
        val cleaned = pointIds.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        database.withTransaction {
            linkDao.deleteForSource(sourceId)
            if (cleaned.isNotEmpty()) {
                linkDao.insertAll(cleaned.map { SourcePickupPointEntity(sourceId, it) })
            }
        }
    }

    suspend fun match(groupKey: String): WatchSource? {
        val normalizedKey = normalizeName(groupKey)
        return listEnabled().firstOrNull { source ->
            normalizeName(source.sourceName) == normalizedKey ||
                normalizedKey.contains(normalizeName(source.sourceName))
        }
    }

    private fun normalizeName(raw: String): String =
        raw.trim().lowercase().replace(WHITESPACE_REGEX, "")

    private fun WatchSourceEntity.toDomain(pickupPointIds: List<String>): WatchSource = WatchSource(
        id = id,
        merchantId = merchantId,
        sourceName = sourceName,
        sourceType = sourceType,
        enabled = enabled,
        keywordList = keywordList,
        pickupPointIds = pickupPointIds,
        lastPickupPointId = lastPickupPointId,
        createdAtEpochMillis = createdAtEpochMillis,
    )

    private companion object {
        val WHITESPACE_REGEX = Regex("\\s+")
    }
}
