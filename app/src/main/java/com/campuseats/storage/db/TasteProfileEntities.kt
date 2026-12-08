package com.campuseats.storage.db

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "taste_profile")
data class TasteProfileEntity(
    @PrimaryKey val id: String,
    val schemaVersion: Int,
    val userLockedJson: String,
    val aiInferredJson: String,
    val suppressedTagsJson: String,
    val previousAiSnapshotJson: String?,
    val updatedAtEpochMillis: Long,
)

@Dao
interface TasteProfileDao {
    @Query("SELECT * FROM taste_profile WHERE id = :id")
    fun observe(id: String): Flow<TasteProfileEntity?>

    @Query("SELECT * FROM taste_profile WHERE id = :id")
    suspend fun get(id: String): TasteProfileEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: TasteProfileEntity)
}
