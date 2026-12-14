package com.campuseats.storage.db

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Update
import com.campuseats.storage.PickupPoint
import com.campuseats.storage.PickupPointDraft
import kotlinx.coroutines.flow.Flow

@Entity(
    tableName = "pickup_points",
    indices = [
        Index(value = ["sortOrder"]),
    ],
)
data class PickupPointEntity(
    @PrimaryKey val id: String,
    val name: String,
    val aliases: List<String>,
    val sortOrder: Int,
    val createdAtEpochMillis: Long,
    val updatedAtEpochMillis: Long,
) {
    fun toDomain(): PickupPoint = PickupPoint(
        id = id,
        name = name,
        aliases = aliases,
        sortOrder = sortOrder,
        createdAtEpochMillis = createdAtEpochMillis,
        updatedAtEpochMillis = updatedAtEpochMillis,
    )

    companion object {
        fun fromDraft(draft: PickupPointDraft, existing: PickupPointEntity?): PickupPointEntity =
            PickupPointEntity(
                id = existing?.id ?: draft.id ?: "",
                name = draft.name,
                aliases = draft.aliases,
                sortOrder = existing?.sortOrder ?: 0,
                createdAtEpochMillis = existing?.createdAtEpochMillis ?: 0L,
                updatedAtEpochMillis = existing?.updatedAtEpochMillis ?: 0L,
            )
    }
}

@Dao
interface PickupPointDao {

    @Query("SELECT * FROM pickup_points ORDER BY sortOrder ASC")
    fun observeAll(): Flow<List<PickupPointEntity>>

    @Query("SELECT * FROM pickup_points ORDER BY sortOrder ASC")
    suspend fun getAll(): List<PickupPointEntity>

    @Query("SELECT * FROM pickup_points WHERE id = :id")
    suspend fun getById(id: String): PickupPointEntity?

    // 本实体自身没有级联子表；写入父表时仍走 ABORT + 显式 update，避免 REPLACE 删子行的级联护栏风险。
    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(entity: PickupPointEntity)

    @Update
    suspend fun update(entity: PickupPointEntity)

    @Query("DELETE FROM pickup_points WHERE id = :id")
    suspend fun delete(id: String)
}

/**
 * 商家 ↔ 常用取餐点默认配置多对多关联：商家锁定规则层维护 0..N 个默认常用取餐点，
 * 供未单独配置取餐点的发团来源默认继承（ADR-0019）。
 */
@Entity(
    tableName = "merchant_pickup_points",
    primaryKeys = ["merchantId", "pickupPointId"],
    foreignKeys = [
        ForeignKey(
            entity = MerchantEntity::class,
            parentColumns = ["id"],
            childColumns = ["merchantId"],
            onDelete = ForeignKey.CASCADE,
        ),
        ForeignKey(
            entity = PickupPointEntity::class,
            parentColumns = ["id"],
            childColumns = ["pickupPointId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [
        Index(value = ["merchantId"]),
        Index(value = ["pickupPointId"]),
    ],
)
data class MerchantPickupPointEntity(
    val merchantId: String,
    val pickupPointId: String,
    val sortOrder: Int = 0,
)

@Dao
interface MerchantPickupPointDao {

    @Query("SELECT * FROM merchant_pickup_points ORDER BY merchantId ASC, sortOrder ASC")
    fun observeAll(): Flow<List<MerchantPickupPointEntity>>

    @Query("SELECT pickupPointId FROM merchant_pickup_points WHERE merchantId = :merchantId ORDER BY sortOrder ASC")
    suspend fun listPointIdsForMerchant(merchantId: String): List<String>

    @Query("SELECT * FROM merchant_pickup_points ORDER BY merchantId ASC, sortOrder ASC")
    suspend fun listAll(): List<MerchantPickupPointEntity>

    @Query("DELETE FROM merchant_pickup_points WHERE merchantId = :merchantId")
    suspend fun deleteForMerchant(merchantId: String)

    @Query("DELETE FROM merchant_pickup_points WHERE pickupPointId = :pointId")
    suspend fun deleteForPoint(pointId: String)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertAll(items: List<MerchantPickupPointEntity>)
}
