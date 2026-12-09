package com.campuseats.storage

import com.campuseats.core.Clock
import com.campuseats.storage.db.CampusEatsDatabase
import com.campuseats.storage.db.TrackedItemEntity
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.util.UUID

/**
 * 关注单品仓库：跨全形态归属任意商家，维护品名、三档状态与可选目标好价备注。
 * 同一商家、同品名只保留一条记录，重复录入时并入既有记录并刷新状态与备注。
 */
class TrackedItemRepository(
    database: CampusEatsDatabase,
    private val clock: Clock,
) : TrackedItemContextSource {
    private val dao = database.trackedItemDao()
    private val merchantDao = database.merchantDao()

    fun observeAll(): Flow<List<TrackedItem>> =
        dao.observeAll().map { rows -> rows.map { it.toDomain() } }

    override suspend fun trackedItems(): List<TrackedItem> = observeAll().first()

    /** 商家详情页内嵌的关注单品列表，按记录时间倒序。 */
    fun observeForMerchant(merchantId: String): Flow<List<TrackedItem>> =
        dao.observeForMerchant(merchantId).map { rows ->
            rows.map { it.toDomain() }
                .sortedByDescending { it.updatedAtEpochMillis }
        }

    suspend fun upsert(draft: TrackedItemDraft): TrackedItem {
        val merchantId = draft.merchantId.trim()
        require(merchantId.isNotEmpty()) { "关注单品必须归属一个商家" }
        requireNotNull(merchantDao.getMerchantWithRelations(merchantId)) { "商家不存在，无法记录关注单品" }
        val itemName = draft.itemName.trim()
        require(itemName.isNotEmpty()) { "品名不能为空" }

        val now = clock.nowEpochMillis()
        // 同商家同品名并入既有记录，避免清单重复列同一单品。
        val existing = draft.id?.takeIf { it.isNotBlank() }?.let { dao.getById(it) }
            ?: dao.getByMerchantAndName(merchantId, itemName)
        val note = draft.targetPriceNote?.trim().orEmpty().ifEmpty { null }
        val entity = TrackedItemEntity.fromDraft(
            draft = draft.copy(merchantId = merchantId, itemName = itemName, targetPriceNote = note),
            existing = existing,
        ).copy(
            id = existing?.id ?: draft.id?.takeIf { it.isNotBlank() } ?: UUID.randomUUID().toString(),
            createdAtEpochMillis = existing?.createdAtEpochMillis ?: now,
            updatedAtEpochMillis = now,
        )
        if (existing == null) dao.insert(entity) else dao.update(entity)
        return entity.toDomain()
    }

    /** 切换单品状态（想买 / 常回购 / 单品避雷）。 */
    suspend fun setTag(id: String, tag: TrackedItemTag): TrackedItem {
        val existing = requireNotNull(dao.getById(id)) { "关注单品不存在" }
        val updated = existing.copy(tag = tag, updatedAtEpochMillis = clock.nowEpochMillis())
        dao.update(updated)
        return updated.toDomain()
    }

    /** 编辑目标好价备注；传 null 清空备注。 */
    suspend fun updateTargetPriceNote(id: String, note: String?): TrackedItem {
        val existing = requireNotNull(dao.getById(id)) { "关注单品不存在" }
        val cleaned = note?.trim().orEmpty().ifEmpty { null }
        val updated = existing.copy(
            targetPriceNote = cleaned,
            updatedAtEpochMillis = clock.nowEpochMillis(),
        )
        dao.update(updated)
        return updated.toDomain()
    }

    /** 已耗尽囤货一键加入常回购：同商家同品名已有记录则升格为常回购，不另起重复行。 */
    suspend fun stapleFromPantry(merchantId: String, itemName: String): TrackedItem {
        requireNotNull(merchantDao.getMerchantWithRelations(merchantId)) { "商家不存在，无法加入常回购" }
        val cleanedName = itemName.trim()
        require(cleanedName.isNotEmpty()) { "品名不能为空" }
        val now = clock.nowEpochMillis()
        val existing = dao.getByMerchantAndName(merchantId, cleanedName)
        val entity = if (existing == null) {
            TrackedItemEntity(
                id = UUID.randomUUID().toString(),
                merchantId = merchantId,
                itemName = cleanedName,
                tag = TrackedItemTag.STAPLE,
                targetPriceNote = null,
                createdAtEpochMillis = now,
                updatedAtEpochMillis = now,
            ).also { dao.insert(it) }
        } else {
            existing.copy(tag = TrackedItemTag.STAPLE, updatedAtEpochMillis = now)
                .also { dao.update(it) }
        }
        return entity.toDomain()
    }

    suspend fun delete(id: String) {
        dao.delete(id)
    }
}
