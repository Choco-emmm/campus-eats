package com.campuseats.storage.db

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Upsert
import com.campuseats.storage.PriceCheckPlan
import kotlinx.coroutines.flow.Flow
import java.time.DayOfWeek

@Entity(
    tableName = "price_check_plans",
    indices = [
        Index(value = ["enabled"]),
        Index(value = ["triggerMinuteOfDay"]),
    ],
)
data class PriceCheckPlanEntity(
    @PrimaryKey val id: String,
    val name: String,
    /** 当天第几分钟（0..1439）。 */
    val triggerMinuteOfDay: Int,
    /** 重复星期的位掩码，bit0 = 周一；0 表示每天。 */
    val repeatDayMask: Int,
    val groupId: String?,
    val merchantIds: List<String>,
    val silentWhenLogged: Boolean,
    val enabled: Boolean,
    val couponUrl: String?,
    val createdAtEpochMillis: Long,
    val updatedAtEpochMillis: Long,
)

fun PriceCheckPlanEntity.toDomain(): PriceCheckPlan = PriceCheckPlan(
    id = id,
    name = name,
    triggerMinuteOfDay = triggerMinuteOfDay,
    repeatDays = dayMaskToDays(repeatDayMask),
    groupId = groupId,
    merchantIds = merchantIds,
    silentWhenLogged = silentWhenLogged,
    enabled = enabled,
    couponUrl = couponUrl,
    createdAtEpochMillis = createdAtEpochMillis,
    updatedAtEpochMillis = updatedAtEpochMillis,
)

fun daysToDayMask(days: Set<DayOfWeek>): Int = days.fold(0) { acc, day -> acc or (1 shl (day.value - 1)) }

fun dayMaskToDays(mask: Int): Set<DayOfWeek> =
    DayOfWeek.entries.filter { mask and (1 shl (it.value - 1)) != 0 }.toSet()

@Dao
interface PriceCheckPlanDao {
    @Query("SELECT * FROM price_check_plans ORDER BY triggerMinuteOfDay ASC, name ASC")
    fun observeAll(): Flow<List<PriceCheckPlanEntity>>

    @Query("SELECT * FROM price_check_plans")
    suspend fun getAllPlans(): List<PriceCheckPlanEntity>

    @Query("SELECT * FROM price_check_plans WHERE enabled = 1 ORDER BY triggerMinuteOfDay ASC")
    fun observeEnabled(): Flow<List<PriceCheckPlanEntity>>

    @Query("SELECT * FROM price_check_plans WHERE enabled = 1")
    suspend fun getEnabled(): List<PriceCheckPlanEntity>

    @Query("SELECT * FROM price_check_plans WHERE id = :id")
    suspend fun getById(id: String): PriceCheckPlanEntity?

    @Query("SELECT * FROM price_check_plans WHERE id = :id")
    fun observeById(id: String): Flow<PriceCheckPlanEntity?>

    @Upsert
    suspend fun upsert(entity: PriceCheckPlanEntity)

    @Query("DELETE FROM price_check_plans WHERE id = :id")
    suspend fun delete(id: String)
}
