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
 * 商家 AI 推测规律表（ADR-0017）。
 *
 * 一行一条推测规律；`IGNORED` 为永久屏蔽项，后续提炼不得复活。
 * 商家删除时级联清理，不保留悬空引用。
 */
@Entity(
    tableName = "merchant_suspected_rules",
    foreignKeys = [
        ForeignKey(
            entity = MerchantEntity::class,
            parentColumns = ["id"],
            childColumns = ["merchantId"],
            onDelete = ForeignKey.CASCADE,
        )
    ],
    indices = [Index("merchantId")],
)
data class MerchantSuspectedRuleEntity(
    @PrimaryKey val id: String,
    val merchantId: String,
    val category: String,
    val text: String,
    val status: String,
    val watermarkEpochMillis: Long?,
    val createdAtEpochMillis: Long,
    val updatedAtEpochMillis: Long,
)

@Dao
interface MerchantSuspectedRuleDao {

    @Query("SELECT * FROM merchant_suspected_rules WHERE merchantId = :merchantId ORDER BY updatedAtEpochMillis ASC")
    fun observeForMerchant(merchantId: String): Flow<List<MerchantSuspectedRuleEntity>>

    @Query("SELECT * FROM merchant_suspected_rules WHERE merchantId = :merchantId ORDER BY updatedAtEpochMillis ASC")
    suspend fun listForMerchant(merchantId: String): List<MerchantSuspectedRuleEntity>

    @Query("SELECT * FROM merchant_suspected_rules WHERE merchantId = :merchantId AND status = :status")
    suspend fun listByStatus(merchantId: String, status: String): List<MerchantSuspectedRuleEntity>

    /** 屏蔽防复活：同商家同文本（去空白后忽略大小写）是否已被划掉。 */
    @Query(
        "SELECT EXISTS(SELECT 1 FROM merchant_suspected_rules " +
            "WHERE merchantId = :merchantId AND status = 'IGNORED' " +
            "AND TRIM(LOWER(text)) = TRIM(LOWER(:text)))"
    )
    suspend fun isIgnored(merchantId: String, text: String): Boolean

    @Query("SELECT * FROM merchant_suspected_rules WHERE id = :id AND merchantId = :merchantId")
    suspend fun get(merchantId: String, id: String): MerchantSuspectedRuleEntity?

    @Upsert
    suspend fun upsert(entity: MerchantSuspectedRuleEntity)

    @Query(
        "UPDATE merchant_suspected_rules SET status = :status, updatedAtEpochMillis = :now " +
            "WHERE id = :id AND merchantId = :merchantId"
    )
    suspend fun updateStatus(merchantId: String, id: String, status: String, now: Long)

    @Query("DELETE FROM merchant_suspected_rules WHERE id = :id AND merchantId = :merchantId")
    suspend fun delete(merchantId: String, id: String)
}
