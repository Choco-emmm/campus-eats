package com.campuseats.storage

import com.campuseats.capture.MealPhotoFilePort
import com.campuseats.core.Clock
import com.campuseats.storage.db.CampusEatsDatabase
import com.campuseats.storage.db.MealRecordEntity
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import java.util.UUID

/**
 * 用餐记录仓库：已归属餐写入前校验商家存在；未归属餐只保留纯文本商家名快照。
 * 已归属记录不允许改挂其他商家，未归属餐可在保存时补绑（ADR-0003 / #208）。
 * 回看图文件按引用计数清理：仅删除不再被任何记录引用的本地文件，不误删共享图。
 */
class MealRecordRepository(
    private val database: CampusEatsDatabase,
    private val clock: Clock,
    private val photoFilePort: MealPhotoFilePort? = null,
) {
    private val mealDao = database.mealRecordDao()
    private val merchantDao = database.merchantDao()

    fun observeAllRecords(): Flow<List<MealRecord>> =
        mealDao.observeAll().map { rows -> rows.map { it.toDomain() } }

    fun observeRecords(merchantId: String): Flow<List<MealRecord>> =
        mealDao.observeForMerchant(merchantId).map { rows -> rows.map { it.toDomain() } }

    fun observeInsights(merchantId: String): Flow<MealInsights> =
        observeRecords(merchantId).map { records -> MealInsights.from(merchantId, records) }

    fun observeRecord(recordId: String): Flow<MealRecord?> =
        mealDao.observeById(recordId).map { it?.toDomain() }

    fun observeStanceSuggestion(merchantId: String): Flow<StanceSuggestion?> =
        combine(merchantDao.observeMerchantById(merchantId), observeRecords(merchantId)) { merchantRow, records ->
            val stance = merchantRow?.merchant?.stance ?: return@combine null
            StanceSuggestion.from(stance, latestRecord(records))
        }

    /** 最近一条记录：带时间的按用餐时间在前，不记时间的按录入时间补后。 */
    private fun latestRecord(records: List<MealRecord>): MealRecord? =
        records.orderedTimedThenUntimed().firstOrNull()

    suspend fun allRecords(): List<MealRecord> =
        mealDao.getAllRecords().map { it.toDomain() }

    suspend fun latestRecord(merchantId: String): MealRecord? =
        mealDao.getLatestForMerchant(merchantId)?.toDomain()

    suspend fun hasRecordInWindow(fromEpochMillis: Long, toEpochMillis: Long): Boolean =
        mealDao.getBetween(fromEpochMillis, toEpochMillis).isNotEmpty()

    suspend fun recordsForMerchantSince(merchantId: String, fromEpochMillis: Long): List<MealRecord> =
        mealDao.getForMerchantSince(merchantId, fromEpochMillis).map { it.toDomain() }

    suspend fun upsert(draft: MealRecordDraft): MealRecord {
        val boundMerchantId = draft.merchantId?.trim()?.takeIf { it.isNotEmpty() }
        var snapshot = draft.merchantNameSnapshot?.trim()?.takeIf { it.isNotEmpty() }
        if (boundMerchantId != null) {
            requireNotNull(merchantDao.getMerchantWithRelations(boundMerchantId)) { "商家不存在，无法记录用餐" }
        }

        val now = clock.nowEpochMillis()
        val existing = draft.id?.takeIf { it.isNotBlank() }?.let { mealDao.getById(it) }
        if (draft.id != null && existing == null) {
            error("用餐记录不存在")
        }
        when {
            existing != null && existing.merchantId != null && existing.merchantId != boundMerchantId ->
                error("不支持把已归属餐记录迁移到其他商家")
            existing != null && existing.merchantId == null -> Unit // 未归属餐：允许保持未归属或补绑商家
            else -> Unit
        }
        // 补绑到商家后身份以商家为准；未归属餐才保留纯文本快照。
        if (boundMerchantId != null) snapshot = null else snapshot = snapshot ?: existing?.merchantNameSnapshot

        val photos = draft.photoPaths.map { it.trim() }.filter { it.isNotEmpty() }
        require(photos.size <= MealInsights.MAX_PHOTOS) {
            "最多保留 ${MealInsights.MAX_PHOTOS} 张回看图"
        }
        val oldPhotos = existing?.photoPaths.orEmpty()

        val entity = MealRecordEntity(
            id = existing?.id ?: draft.id?.takeIf { it.isNotBlank() } ?: UUID.randomUUID().toString(),
            merchantId = boundMerchantId,
            channelEntryId = draft.channelEntryId?.takeIf { boundMerchantId != null && it.isNotBlank() },
            eatenAtEpochMillis = draft.eatenAtEpochMillis ?: existing?.eatenAtEpochMillis,
            mealSlot = draft.mealSlot ?: existing?.mealSlot,
            itemNames = normalizeItems(draft.itemNames),
            paidPriceCents = draft.paidPriceCents,
            couponNote = draft.couponNote?.trim()?.takeIf { it.isNotEmpty() },
            sentiment = draft.sentiment,
            reviewNote = draft.reviewNote?.trim()?.takeIf { it.isNotEmpty() },
            photoPaths = photos,
            excludeFromTasteProfile = draft.excludeFromTasteProfile,
            merchantNameSnapshot = snapshot,
            createdAtEpochMillis = existing?.createdAtEpochMillis ?: now,
            updatedAtEpochMillis = now,
        )
        mealDao.upsert(entity)
        sweepUnreferenced(oldPhotos - photos.toSet())
        return entity.toDomain()
    }

    suspend fun updateSentiment(recordId: String, sentiment: MealSentiment?): MealRecord {
        val existing = requireNotNull(mealDao.getById(recordId)) { "用餐记录不存在" }
        val updated = existing.copy(
            sentiment = sentiment,
            updatedAtEpochMillis = clock.nowEpochMillis(),
        )
        mealDao.upsert(updated)
        return updated.toDomain()
    }

    suspend fun delete(recordId: String) {
        val existing = mealDao.getById(recordId)
        mealDao.delete(recordId)
        if (existing != null) sweepUnreferenced(existing.photoPaths)
    }

    /** 删除不再被任何记录引用的本地回看图；仍被其它记录引用的文件一律保留。 */
    private suspend fun sweepUnreferenced(removed: List<String>) {
        val port = photoFilePort ?: return
        val candidates = removed.map { it.trim() }.filter { it.isNotEmpty() }
        if (candidates.isEmpty()) return
        val referenced = mealDao.getAllRecords().flatMap { it.photoPaths }.toSet()
        candidates.forEach { path ->
            if (path !in referenced) port.deleteLocalPhoto(path)
        }
    }

    private fun normalizeItems(items: List<String>): List<String> {
        val seen = LinkedHashSet<String>()
        for (raw in items) {
            val cleaned = raw.trim()
            if (cleaned.isNotEmpty()) seen.add(cleaned)
        }
        return seen.toList()
    }
}
