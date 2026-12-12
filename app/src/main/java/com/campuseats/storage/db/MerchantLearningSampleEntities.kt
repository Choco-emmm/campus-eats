package com.campuseats.storage.db

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

/**
 * 商家学习反馈样本表（ADR-0017 T4 / #246）。
 *
 * 一行一条用户反馈 / 落库佐证；`consumed` 标记该样本是否已进入一次提炼。
 * 商家删除时级联清理，不保留悬空引用。样本只做累积与消费记录，不承载规律结论——
 * 规律结论统一写入 `merchant_suspected_rules`。
 */
@Entity(
    tableName = "merchant_learning_samples",
    foreignKeys = [
        ForeignKey(
            entity = MerchantEntity::class,
            parentColumns = ["id"],
            childColumns = ["merchantId"],
            onDelete = ForeignKey.CASCADE,
        )
    ],
    indices = [Index("merchantId"), Index("consumed")],
)
data class MerchantLearningSampleEntity(
    @PrimaryKey val id: String,
    val merchantId: String,
    val eventType: String,
    /** AI 原始快照 JSON（[com.campuseats.storage.ActivitySnapshot]）。 */
    val aiSnapshotJson: String,
    val finalSummary: String?,
    val diffSummary: String?,
    val highWeight: Boolean,
    val consumed: Boolean,
    val createdAtEpochMillis: Long,
    val updatedAtEpochMillis: Long,
)

@Dao
interface MerchantLearningSampleDao {

    @Query("SELECT * FROM merchant_learning_samples WHERE merchantId = :merchantId ORDER BY createdAtEpochMillis ASC")
    fun observeForMerchant(merchantId: String): Flow<List<MerchantLearningSampleEntity>>

    @Query("SELECT * FROM merchant_learning_samples WHERE merchantId = :merchantId AND consumed = 0 ORDER BY createdAtEpochMillis ASC")
    suspend fun listUnconsumed(merchantId: String): List<MerchantLearningSampleEntity>

    @Query("SELECT COUNT(*) FROM merchant_learning_samples WHERE merchantId = :merchantId AND consumed = 0")
    suspend fun unconsumedCount(merchantId: String): Int

    @Query("SELECT * FROM merchant_learning_samples WHERE id = :id AND merchantId = :merchantId")
    suspend fun get(merchantId: String, id: String): MerchantLearningSampleEntity?

    @Upsert
    suspend fun upsert(entity: MerchantLearningSampleEntity)

    @Query(
        "UPDATE merchant_learning_samples SET consumed = 1, updatedAtEpochMillis = :now " +
            "WHERE merchantId = :merchantId AND id IN (:ids)"
    )
    suspend fun markConsumed(merchantId: String, ids: List<String>, now: Long)
}
