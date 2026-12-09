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
import com.campuseats.storage.TrackedItem
import com.campuseats.storage.TrackedItemDraft
import com.campuseats.storage.TrackedItemTag
import kotlinx.coroutines.flow.Flow

@Entity(
    tableName = "tracked_items",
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
    ],
)
data class TrackedItemEntity(
    @PrimaryKey val id: String,
    val merchantId: String,
    val itemName: String,
    val tag: TrackedItemTag,
    val targetPriceNote: String?,
    val createdAtEpochMillis: Long,
    val updatedAtEpochMillis: Long,
) {
    fun toDomain(): TrackedItem = TrackedItem(
        id = id,
        merchantId = merchantId,
        itemName = itemName,
        tag = tag,
        targetPriceNote = targetPriceNote,
        createdAtEpochMillis = createdAtEpochMillis,
        updatedAtEpochMillis = updatedAtEpochMillis,
    )

    companion object {
        fun fromDraft(draft: TrackedItemDraft, existing: TrackedItemEntity?): TrackedItemEntity =
            TrackedItemEntity(
                id = existing?.id ?: draft.id ?: "",
                merchantId = draft.merchantId,
                itemName = draft.itemName,
                tag = draft.tag,
                targetPriceNote = draft.targetPriceNote,
                createdAtEpochMillis = existing?.createdAtEpochMillis ?: 0L,
                updatedAtEpochMillis = existing?.updatedAtEpochMillis ?: 0L,
            )
    }
}

@Dao
interface TrackedItemDao {

    @Query("SELECT * FROM tracked_items")
    fun observeAll(): Flow<List<TrackedItemEntity>>

    @Query("SELECT * FROM tracked_items WHERE merchantId = :merchantId")
    fun observeForMerchant(merchantId: String): Flow<List<TrackedItemEntity>>

    @Query("SELECT * FROM tracked_items WHERE id = :id")
    suspend fun getById(id: String): TrackedItemEntity?

    @Query("SELECT * FROM tracked_items WHERE merchantId = :merchantId AND itemName = :itemName")
    suspend fun getByMerchantAndName(merchantId: String, itemName: String): TrackedItemEntity?

    @Query("SELECT * FROM tracked_items")
    suspend fun getAll(): List<TrackedItemEntity>

    // 本实体自身没有级联子表；写入父表 merchants 时仍走 ABORT + 显式 update，
    // 避免 REPLACE 删子行的级联护栏风险。
    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(entity: TrackedItemEntity)

    @Update
    suspend fun update(entity: TrackedItemEntity)

    @Query("DELETE FROM tracked_items WHERE id = :id")
    suspend fun delete(id: String)
}
