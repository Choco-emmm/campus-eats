package com.campuseats.storage.db

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import com.campuseats.storage.MealRecord
import com.campuseats.storage.MealSentiment
import com.campuseats.storage.MealSlot
import kotlinx.coroutines.flow.Flow

@Entity(
    tableName = "meal_records",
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
        Index(value = ["eatenAtEpochMillis"]),
    ],
)
data class MealRecordEntity(
    @PrimaryKey val id: String,
    val merchantId: String?,
    val channelEntryId: String?,
    val eatenAtEpochMillis: Long?,
    val mealSlot: MealSlot?,
    val itemNames: List<String>,
    val paidPriceCents: Long?,
    val couponNote: String?,
    val sentiment: MealSentiment?,
    val reviewNote: String?,
    val photoPaths: List<String>,
    val excludeFromTasteProfile: Boolean = false,
    val merchantNameSnapshot: String? = null,
    val createdAtEpochMillis: Long,
    val updatedAtEpochMillis: Long,
) {
    fun toDomain(): MealRecord = MealRecord(
        id = id,
        merchantId = merchantId,
        channelEntryId = channelEntryId,
        eatenAtEpochMillis = eatenAtEpochMillis,
        mealSlot = mealSlot,
        itemNames = itemNames,
        paidPriceCents = paidPriceCents,
        couponNote = couponNote,
        sentiment = sentiment,
        reviewNote = reviewNote,
        photoPaths = photoPaths,
        excludeFromTasteProfile = excludeFromTasteProfile,
        merchantNameSnapshot = merchantNameSnapshot,
        createdAtEpochMillis = createdAtEpochMillis,
        updatedAtEpochMillis = updatedAtEpochMillis,
    )
}

@Dao
interface MealRecordDao {

    @Query("SELECT * FROM meal_records ORDER BY eatenAtEpochMillis DESC")
    fun observeAll(): Flow<List<MealRecordEntity>>

    @Query("SELECT * FROM meal_records")
    suspend fun getAllRecords(): List<MealRecordEntity>

    @Query("SELECT * FROM meal_records WHERE merchantId = :merchantId ORDER BY eatenAtEpochMillis DESC")
    fun observeForMerchant(merchantId: String): Flow<List<MealRecordEntity>>

    @Query("SELECT * FROM meal_records WHERE merchantId = :merchantId ORDER BY eatenAtEpochMillis DESC LIMIT 1")
    suspend fun getLatestForMerchant(merchantId: String): MealRecordEntity?

    @Query("SELECT * FROM meal_records WHERE merchantId = :merchantId AND eatenAtEpochMillis >= :fromEpochMillis ORDER BY eatenAtEpochMillis DESC")
    suspend fun getForMerchantSince(merchantId: String, fromEpochMillis: Long): List<MealRecordEntity>

    @Query("SELECT * FROM meal_records WHERE merchantId = :merchantId AND eatenAtEpochMillis >= :fromEpochMillis AND eatenAtEpochMillis <= :toEpochMillis ORDER BY eatenAtEpochMillis DESC")
    suspend fun getForMerchantBetween(merchantId: String, fromEpochMillis: Long, toEpochMillis: Long): List<MealRecordEntity>

    @Query("SELECT * FROM meal_records WHERE eatenAtEpochMillis >= :fromEpochMillis AND eatenAtEpochMillis <= :toEpochMillis ORDER BY eatenAtEpochMillis DESC")
    suspend fun getBetween(fromEpochMillis: Long, toEpochMillis: Long): List<MealRecordEntity>

    @Query("SELECT * FROM meal_records WHERE id = :recordId")
    suspend fun getById(recordId: String): MealRecordEntity?

    @Query("SELECT * FROM meal_records WHERE id = :recordId")
    fun observeById(recordId: String): Flow<MealRecordEntity?>

    @Query("SELECT COUNT(*) FROM meal_records WHERE merchantId = :merchantId")
    suspend fun countForMerchant(merchantId: String): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: MealRecordEntity)

    @Query("DELETE FROM meal_records WHERE id = :recordId")
    suspend fun delete(recordId: String)
}
