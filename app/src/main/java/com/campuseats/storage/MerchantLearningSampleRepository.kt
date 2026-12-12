package com.campuseats.storage

import com.campuseats.core.Clock
import com.campuseats.parser.ModelResponseCleaner
import com.campuseats.storage.db.CampusEatsDatabase
import com.campuseats.storage.db.MerchantLearningSampleEntity
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.util.UUID

/**
 * 商家学习反馈样本仓库：样本入队、未消费读取与消费标记。
 *
 * 本仓库只做确定性读写，不发起任何网络 / 模型调用；提炼合并出口仍是
 * [MerchantSuspectedRuleRepository.mergeCandidates]。
 */
class MerchantLearningSampleRepository(
    private val database: CampusEatsDatabase,
    private val clock: Clock,
) {
    private val dao = database.merchantLearningSampleDao()
    private val json = ModelResponseCleaner.LenientJson

    /** 入队一条反馈 / 落库佐证样本，返回落盘后的样本。 */
    suspend fun enqueue(
        merchantId: String,
        eventType: LearningSampleEvent,
        aiSnapshot: ActivitySnapshot,
        finalSummary: String?,
        diffSummary: String?,
        highWeight: Boolean,
    ): MerchantLearningSample {
        val now = clock.nowEpochMillis()
        val entity = MerchantLearningSampleEntity(
            id = UUID.randomUUID().toString(),
            merchantId = merchantId,
            eventType = eventType.name,
            aiSnapshotJson = json.encodeToString(ActivitySnapshot.serializer(), aiSnapshot),
            finalSummary = finalSummary,
            diffSummary = diffSummary,
            highWeight = highWeight,
            consumed = false,
            createdAtEpochMillis = now,
            updatedAtEpochMillis = now,
        )
        dao.upsert(entity)
        return entity.toDomain()
    }

    /** 未消费样本（按入队时间升序），供门控与提炼读取。 */
    suspend fun listUnconsumed(merchantId: String): List<MerchantLearningSample> =
        dao.listUnconsumed(merchantId).map { it.toDomain() }

    /** 未消费样本条数（水位线门控）。 */
    suspend fun unconsumedCount(merchantId: String): Int = dao.unconsumedCount(merchantId)

    /** 响应式读取某商家全部样本。 */
    fun observeForMerchant(merchantId: String): Flow<List<MerchantLearningSample>> =
        dao.observeForMerchant(merchantId).map { rows -> rows.map { it.toDomain() } }

    /** 标记一批样本已被本次提炼消费；只标记，不改写规律结论。 */
    suspend fun markConsumed(merchantId: String, ids: List<String>) {
        if (ids.isEmpty()) return
        dao.markConsumed(merchantId, ids, clock.nowEpochMillis())
    }

    private fun MerchantLearningSampleEntity.toDomain(): MerchantLearningSample {
        val snapshot = runCatching {
            json.decodeFromString(ActivitySnapshot.serializer(), aiSnapshotJson)
        }.getOrDefault(ActivitySnapshot())
        return MerchantLearningSample(
            id = id,
            merchantId = merchantId,
            eventType = LearningSampleEvent.fromName(eventType),
            aiSnapshot = snapshot,
            finalSummary = finalSummary,
            diffSummary = diffSummary,
            highWeight = highWeight,
            consumed = consumed,
            createdAtEpochMillis = createdAtEpochMillis,
            updatedAtEpochMillis = updatedAtEpochMillis,
        )
    }
}
