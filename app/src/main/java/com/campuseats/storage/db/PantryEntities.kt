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
import com.campuseats.storage.PantryItem
import com.campuseats.storage.PantryItemDraft
import com.campuseats.storage.PantryStorageType
import kotlinx.coroutines.flow.Flow

@Entity(
    tableName = "pantry_items",
    foreignKeys = [
        ForeignKey(
            entity = MerchantEntity::class,
            parentColumns = ["id"],
            childColumns = ["merchantId"],
            onDelete = ForeignKey.CASCADE,
        )
    ],
    indices = [
        Index(value = ["merchantId"]),
        Index(value = ["expiresOnEpochDay"]),
    ],
)
data class PantryItemEntity(
    @PrimaryKey val id: String,
    val merchantId: String?,
    val itemName: String,
    val quantity: Int,
    val unit: String,
    val storageType: PantryStorageType,
    val producedOnEpochDay: Int?,
    val expiresOnEpochDay: Int?,
    val reminderDaysBefore: Int,
    val referencePriceCents: Long?,
    val sourceOrderId: String?,
    val note: String?,
    val sourceLabel: String?,
    val depletedAtEpochMillis: Long?,
    val createdAtEpochMillis: Long,
    val updatedAtEpochMillis: Long,
) {
    fun toDomain(): PantryItem = PantryItem(
        id = id,
        merchantId = merchantId,
        itemName = itemName,
        quantity = quantity,
        unit = unit,
        storageType = storageType,
        producedOnEpochDay = producedOnEpochDay,
        expiresOnEpochDay = expiresOnEpochDay,
        reminderDaysBefore = reminderDaysBefore,
        referencePriceCents = referencePriceCents,
        sourceOrderId = sourceOrderId,
        note = note,
        sourceLabel = sourceLabel,
        depletedAtEpochMillis = depletedAtEpochMillis,
        createdAtEpochMillis = createdAtEpochMillis,
        updatedAtEpochMillis = updatedAtEpochMillis,
    )

    companion object {
        fun fromDraft(draft: PantryItemDraft, existing: PantryItemEntity?): PantryItemEntity =
            PantryItemEntity(
                id = existing?.id ?: draft.id ?: "",
                merchantId = draft.merchantId,
                itemName = draft.itemName,
                quantity = draft.quantity,
                unit = draft.unit,
                storageType = draft.storageType,
                producedOnEpochDay = draft.producedOnEpochDay,
                expiresOnEpochDay = draft.expiresOnEpochDay,
                reminderDaysBefore = draft.reminderDaysBefore,
                referencePriceCents = draft.referencePriceCents,
                sourceOrderId = draft.sourceOrderId,
                note = draft.note,
                sourceLabel = draft.sourceLabel,
                depletedAtEpochMillis = existing?.depletedAtEpochMillis,
                createdAtEpochMillis = existing?.createdAtEpochMillis ?: 0L,
                updatedAtEpochMillis = existing?.updatedAtEpochMillis ?: 0L,
            )
    }
}

@Dao
interface PantryItemDao {

    @Query("SELECT * FROM pantry_items")
    fun observeAll(): Flow<List<PantryItemEntity>>

    @Query("SELECT * FROM pantry_items WHERE merchantId = :merchantId")
    fun observeForMerchant(merchantId: String): Flow<List<PantryItemEntity>>

    @Query("SELECT * FROM pantry_items WHERE id = :id")
    suspend fun getById(id: String): PantryItemEntity?

    @Query("SELECT * FROM pantry_items WHERE id = :id")
    fun observeById(id: String): Flow<PantryItemEntity?>

    @Query("SELECT DISTINCT sourceOrderId FROM pantry_items WHERE sourceOrderId IS NOT NULL")
    fun observeDistinctSourceOrderIds(): Flow<List<String>>

    @Query("SELECT * FROM pantry_items")
    suspend fun getAll(): List<PantryItemEntity>

    // 本实体自身没有级联子表；写入父表 merchants 时仍走 ABORT + 显式 update，
    // 避免 REPLACE 删子行的级联护栏风险。
    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(entity: PantryItemEntity)

    @Update
    suspend fun update(entity: PantryItemEntity)

    @Query("DELETE FROM pantry_items WHERE id = :id")
    suspend fun delete(id: String)
}
