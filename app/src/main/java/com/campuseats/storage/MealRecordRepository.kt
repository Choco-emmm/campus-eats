package com.campuseats.storage

import com.campuseats.core.Clock
import com.campuseats.storage.db.CampusEatsDatabase
import com.campuseats.storage.db.MealRecordEntity
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import java.util.UUID

/**
 * 用餐记录仓库：写入前强制校验商家归属，杜绝孤儿记录（ADR-0003）。
 */
class MealRecordRepository(
    private val database: CampusEatsDatabase,
    private val clock: Clock,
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

    /** 带时间的记录按用餐时间倒序在前，不记时间的按录入时间倒序补在后。 */
    private fun latestRecord(records: List<MealRecord>): MealRecord? {
        val timed = records.filter { it.eatenAtEpochMillis != null }.sortedByDescending { it.eatenAtEpochMillis!! }
        val untimed = records.filter { it.eatenAtEpochMillis == null }.sortedByDescending { it.createdAtEpochMillis }
        return (timed + untimed).firstOrNull()
    }

    suspend fun latestRecord(merchantId: String): MealRecord? =
        mealDao.getLatestForMerchant(merchantId)?.toDomain()

    suspend fun hasRecordInWindow(fromEpochMillis: Long, toEpochMillis: Long): Boolean =
        mealDao.getBetween(fromEpochMillis, toEpochMillis).isNotEmpty()

    suspend fun recordsForMerchantSince(merchantId: String, fromEpochMillis: Long): List<MealRecord> =
        mealDao.getForMerchantSince(merchantId, fromEpochMillis).map { it.toDomain() }

    suspend fun upsert(draft: MealRecordDraft): MealRecord {
        val merchantId = draft.merchantId.trim()
        require(merchantId.isNotEmpty()) { "用餐记录必须归属一个商家" }
        requireNotNull(merchantDao.getMerchantWithRelations(merchantId)) { "商家不存在，无法记录用餐" }

        val now = clock.nowEpochMillis()
        val existing = draft.id?.takeIf { it.isNotBlank() }?.let { mealDao.getById(it) }
        if (draft.id != null && existing == null) {
            error("用餐记录不存在")
        }
        existing?.let { require(it.merchantId == merchantId) { "不支持把用餐记录迁移到其他商家" } }

        val photos = draft.photoPaths.map { it.trim() }.filter { it.isNotEmpty() }
        require(photos.size <= MealInsights.MAX_PHOTOS) {
            "最多保留 ${MealInsights.MAX_PHOTOS} 张回看图"
        }

        val entity = MealRecordEntity(
            id = existing?.id ?: draft.id?.takeIf { it.isNotBlank() } ?: UUID.randomUUID().toString(),
            merchantId = merchantId,
            channelEntryId = draft.channelEntryId?.takeIf { it.isNotBlank() },
            eatenAtEpochMillis = draft.eatenAtEpochMillis ?: existing?.eatenAtEpochMillis,
            mealSlot = draft.mealSlot ?: existing?.mealSlot,
            itemNames = normalizeItems(draft.itemNames),
            paidPriceCents = draft.paidPriceCents,
            couponNote = draft.couponNote?.trim()?.takeIf { it.isNotEmpty() },
            sentiment = draft.sentiment,
            reviewNote = draft.reviewNote?.trim()?.takeIf { it.isNotEmpty() },
            photoPaths = photos,
            createdAtEpochMillis = existing?.createdAtEpochMillis ?: now,
            updatedAtEpochMillis = now,
        )
        mealDao.upsert(entity)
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
        mealDao.delete(recordId)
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
