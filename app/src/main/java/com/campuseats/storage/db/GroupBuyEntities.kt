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
import com.campuseats.storage.CaptureLead
import com.campuseats.storage.CaptureLeadSource
import com.campuseats.storage.GroupBuyActivityMode
import com.campuseats.storage.CaptureLeadStatus
import com.campuseats.delivery.DistanceTier
import com.campuseats.storage.CampusMealSlot
import com.campuseats.storage.BookingState
import com.campuseats.storage.CourierType
import com.campuseats.storage.GroupBuyActivity
import com.campuseats.storage.GroupBuyDisposition
import com.campuseats.storage.GroupBuyOrder
import com.campuseats.storage.GroupBuyOrderItem
import com.campuseats.storage.LeadSlot
import com.campuseats.storage.TimeSource
import com.campuseats.storage.MerchantMatchTier
import kotlinx.coroutines.flow.Flow

@Entity(
    tableName = "group_buy_activities",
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
            onDelete = ForeignKey.SET_NULL,
        ),
    ],
    indices = [
        Index(value = ["merchantId"]),
        Index(value = ["cutoffAtEpochMillis"]),
        Index(value = ["openAtEpochMillis"]),
        Index(value = ["pickupPointId"]),
        Index(value = ["merchantId", "mealDateEpochDay", "mealSlot"]),
    ],
)
data class GroupBuyActivityEntity(
    @PrimaryKey val id: String,
    val merchantId: String,
    val activityMode: GroupBuyActivityMode,
    val channelEntryId: String?,
    val openAtEpochMillis: Long?,
    val cutoffAtEpochMillis: Long?,
    val cutoffIsEstimated: Boolean,
    val pickupAtEpochMillis: Long?,
    val summary: String,
    val isClosed: Boolean,
    val disposition: GroupBuyDisposition,
    val manuallyEdited: Boolean,
    val openLeadMinutesOverride: Int?,
    val cutoffLeadMinutesOverride: Int?,
    val calendarEventId: String?,
    val tags: List<String> = emptyList(),
    val pickupPointId: String? = null,
    val pickupPointRaw: String? = null,
    val timeSource: TimeSource = TimeSource.MANUAL,
    val mealDateEpochDay: Long? = null,
    val mealSlot: CampusMealSlot? = null,
    val bookingKey: String? = null,
    val bookingState: BookingState = BookingState.UNKNOWN,
    val followed: Boolean = false,
    val reminderAtEpochMillis: Long? = null,
    val createdAtEpochMillis: Long,
    val updatedAtEpochMillis: Long,
    val actualPickupPointId: String? = null,
    val pickupNote: String? = null,
) {
    fun toDomain(): GroupBuyActivity = GroupBuyActivity(
        id = id,
        merchantId = merchantId,
        activityMode = activityMode,
        channelEntryId = channelEntryId,
        openAtEpochMillis = openAtEpochMillis,
        cutoffAtEpochMillis = cutoffAtEpochMillis,
        cutoffIsEstimated = cutoffIsEstimated,
        pickupAtEpochMillis = pickupAtEpochMillis,
        summary = summary,
        isClosed = isClosed,
        disposition = disposition,
        manuallyEdited = manuallyEdited,
        openLeadMinutesOverride = openLeadMinutesOverride,
        cutoffLeadMinutesOverride = cutoffLeadMinutesOverride,
        calendarEventId = calendarEventId,
        tags = tags,
        pickupPointId = pickupPointId,
        pickupPointRaw = pickupPointRaw,
        timeSource = timeSource,
        mealDateEpochDay = mealDateEpochDay,
        mealSlot = mealSlot,
        bookingKey = bookingKey,
        bookingState = bookingState,
        followed = followed,
        reminderAtEpochMillis = reminderAtEpochMillis,
        createdAtEpochMillis = createdAtEpochMillis,
        updatedAtEpochMillis = updatedAtEpochMillis,
        actualPickupPointId = actualPickupPointId,
        pickupNote = pickupNote,
    )
}

@Entity(
    tableName = "capture_leads",
    indices = [Index(value = ["status"]), Index(value = ["createdAtEpochMillis"])],
)
data class CaptureLeadEntity(
    @PrimaryKey val id: String,
    val source: CaptureLeadSource,
    val rawText: String?,
    val imageUri: String?,
    val merchantId: String?,
    val candidateMerchantName: String?,
    val matchTier: MerchantMatchTier?,
    val candidateMerchantIds: List<String>,
    val status: CaptureLeadStatus,
    val slots: List<LeadSlot>,
    /** 命中的词（可解释线索）；未命中为 null。 */
    val hitKeyword: String? = null,
    /** 命中词来源词表：GLOBAL / GROUP。 */
    val hitOrigin: String? = null,
    /** 命中词类别：OPEN / STOP / BLOCK。 */
    val hitCategory: String? = null,
    /** 线索归入的活动 id：自动捕获 / 抑制 / 人工转化时写入，重启后仍可回溯所归场次。 */
    val activityId: String? = null,
    val createdAtEpochMillis: Long,
    val updatedAtEpochMillis: Long,
) {
    fun toDomain(): CaptureLead = CaptureLead(
        id = id,
        source = source,
        rawText = rawText,
        imageUri = imageUri,
        merchantId = merchantId,
        candidateMerchantName = candidateMerchantName,
        matchTier = matchTier,
        candidateMerchantIds = candidateMerchantIds,
        status = status,
        slots = slots,
        hitKeyword = hitKeyword,
        hitOrigin = hitOrigin,
        hitCategory = hitCategory,
        activityId = activityId,
        createdAtEpochMillis = createdAtEpochMillis,
        updatedAtEpochMillis = updatedAtEpochMillis,
    )
}

@Entity(
    tableName = "group_buy_orders",
    foreignKeys = [
        ForeignKey(
            entity = GroupBuyActivityEntity::class,
            parentColumns = ["id"],
            childColumns = ["activityId"],
            onDelete = ForeignKey.CASCADE,
        ),
        ForeignKey(
            entity = PickupPointEntity::class,
            parentColumns = ["id"],
            childColumns = ["pickupPointId"],
            onDelete = ForeignKey.SET_NULL,
        ),
    ],
    indices = [
        Index(value = ["activityId"]),
        Index(value = ["shipDateEpochDay"]),
        Index(value = ["pickupPointId"]),
    ],
)
data class GroupBuyOrderEntity(
    @PrimaryKey val id: String,
    val activityId: String,
    val items: List<GroupBuyOrderItem>,
    val totalPaidCents: Long?,
    val totalManuallyOverridden: Boolean,
    val shipDateEpochDay: Long?,
    val courier: CourierType?,
    val origin: String?,
    val destinationProvince: String? = null,
    val distanceTierOverride: DistanceTier? = null,
    val etaStartEpochDay: Long? = null,
    val etaEndEpochDay: Long? = null,
    val etaManuallyOverridden: Boolean = false,
    val calendarEventId: String? = null,
    val calendarSyncEnabled: Boolean = true,
    val notes: String?,
    val orderImagePaths: List<String> = emptyList(),
    val pickupPointId: String? = null,
    val pickupPointRaw: String? = null,
    val createdAtEpochMillis: Long,
    val updatedAtEpochMillis: Long,
) {
    fun toDomain(): GroupBuyOrder = GroupBuyOrder(
        id = id,
        activityId = activityId,
        items = items,
        totalPaidCents = totalPaidCents,
        totalManuallyOverridden = totalManuallyOverridden,
        shipDateEpochDay = shipDateEpochDay,
        courier = courier,
        origin = origin,
        destinationProvince = destinationProvince,
        distanceTierOverride = distanceTierOverride,
        etaStartEpochDay = etaStartEpochDay,
        etaEndEpochDay = etaEndEpochDay,
        etaManuallyOverridden = etaManuallyOverridden,
        calendarEventId = calendarEventId,
        calendarSyncEnabled = calendarSyncEnabled,
        notes = notes,
        orderImagePaths = orderImagePaths,
        pickupPointId = pickupPointId,
        pickupPointRaw = pickupPointRaw,
        createdAtEpochMillis = createdAtEpochMillis,
        updatedAtEpochMillis = updatedAtEpochMillis,
    )
}

/**
 * 活动 ↔ 常用取餐点多对多关联：一场团餐可提供 0..N 个可选取餐点。
 * 两侧父行删除时关联行级联清理；仓储层删除常用点时也显式清关联，不依赖级联在所有驱动上生效。
 */
@Entity(
    tableName = "activity_pickup_points",
    primaryKeys = ["activityId", "pickupPointId"],
    foreignKeys = [
        ForeignKey(
            entity = GroupBuyActivityEntity::class,
            parentColumns = ["id"],
            childColumns = ["activityId"],
            onDelete = ForeignKey.CASCADE,
        ),
        ForeignKey(
            entity = PickupPointEntity::class,
            parentColumns = ["id"],
            childColumns = ["pickupPointId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index(value = ["pickupPointId"])],
)
data class ActivityPickupPointEntity(
    val activityId: String,
    val pickupPointId: String,
)

@Dao
interface ActivityPickupPointDao {

    @Query("SELECT pickupPointId FROM activity_pickup_points WHERE activityId = :activityId")
    suspend fun listPointIdsForActivity(activityId: String): List<String>

    @Query("SELECT activityId, pickupPointId FROM activity_pickup_points")
    suspend fun listAll(): List<ActivityPickupPointEntity>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertAll(rows: List<ActivityPickupPointEntity>)

    @Query("DELETE FROM activity_pickup_points WHERE activityId = :activityId")
    suspend fun deleteForActivity(activityId: String)

    @Query("DELETE FROM activity_pickup_points WHERE pickupPointId = :pointId")
    suspend fun deleteForPoint(pointId: String)
}

@Dao
interface GroupBuyOrderDao {

    @Query("SELECT * FROM group_buy_orders ORDER BY createdAtEpochMillis ASC")
    fun observeAll(): Flow<List<GroupBuyOrderEntity>>

    @Query("SELECT * FROM group_buy_orders WHERE activityId = :activityId ORDER BY createdAtEpochMillis ASC")
    fun observeByActivity(activityId: String): Flow<List<GroupBuyOrderEntity>>

    @Query("SELECT * FROM group_buy_orders WHERE activityId = :activityId ORDER BY createdAtEpochMillis ASC")
    suspend fun listByActivity(activityId: String): List<GroupBuyOrderEntity>

    @Query("SELECT * FROM group_buy_orders")
    suspend fun getAllOrders(): List<GroupBuyOrderEntity>

    @Query("SELECT * FROM group_buy_orders WHERE id = :orderId")
    suspend fun getById(orderId: String): GroupBuyOrderEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: GroupBuyOrderEntity)

    @Query("DELETE FROM group_buy_orders WHERE id = :orderId")
    suspend fun delete(orderId: String)

    /** 取餐点被删除后，把引用它的跟团订单记忆置空；不依赖数据库级联在所有驱动上生效。 */
    @Query("UPDATE group_buy_orders SET pickupPointId = NULL WHERE pickupPointId = :pointId")
    suspend fun clearPickupPointId(pointId: String)

    @Query("UPDATE group_buy_orders SET calendarEventId = :eventId, updatedAtEpochMillis = :updatedAt WHERE id = :orderId")
    suspend fun updateCalendarEventId(orderId: String, eventId: String?, updatedAt: Long)
}

@Dao
interface GroupBuyActivityDao {

    @Query("SELECT * FROM group_buy_activities ORDER BY COALESCE(openAtEpochMillis, cutoffAtEpochMillis) ASC")
    fun observeAll(): Flow<List<GroupBuyActivityEntity>>

    @Query("SELECT * FROM group_buy_activities")
    suspend fun getAllActivities(): List<GroupBuyActivityEntity>

    @Query("SELECT * FROM group_buy_activities WHERE merchantId = :merchantId")
    suspend fun listByMerchant(merchantId: String): List<GroupBuyActivityEntity>

    @Query("SELECT * FROM group_buy_activities WHERE id = :activityId")
    suspend fun getById(activityId: String): GroupBuyActivityEntity?

    @Query("SELECT * FROM group_buy_activities WHERE id = :activityId")
    fun observeById(activityId: String): Flow<GroupBuyActivityEntity?>

    // 开团活动是跟团订单的级联父表：新增走 ABORT 插入，既有记录走 @Update，
    // 由仓库层判断存在性，避免 REPLACE 先删父行级联清空活动下的跟团订单。
    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertActivity(entity: GroupBuyActivityEntity)

    @Update
    suspend fun updateActivity(entity: GroupBuyActivityEntity)

    @Query("SELECT EXISTS(SELECT 1 FROM group_buy_activities WHERE id = :id)")
    suspend fun activityExists(id: String): Boolean

    /**
     * 局部字段更新：不走 REPLACE 先删后插，避免外键级联误删该活动下的跟团订单。
     */
    @Query(
        """
        UPDATE group_buy_activities
        SET disposition = :disposition, isClosed = :isClosed, manuallyEdited = :manuallyEdited,
            updatedAtEpochMillis = :updatedAtEpochMillis
        WHERE id = :activityId
        """
    )
    suspend fun updateDisposition(
        activityId: String,
        disposition: GroupBuyDisposition,
        isClosed: Boolean,
        manuallyEdited: Boolean,
        updatedAtEpochMillis: Long,
    )

    @Query("DELETE FROM group_buy_activities WHERE id = :activityId")
    suspend fun delete(activityId: String)

    /** 取餐点被删除后，把引用它的活动记忆置空；不依赖数据库级联在所有驱动上生效。 */
    @Query("UPDATE group_buy_activities SET pickupPointId = NULL WHERE pickupPointId = :pointId")
    suspend fun clearPickupPointId(pointId: String)

    /** 取餐点被删除后，把已跟团活动上的实选取餐点引用置空。 */
    @Query("UPDATE group_buy_activities SET actualPickupPointId = NULL WHERE actualPickupPointId = :pointId")
    suspend fun clearActualPickupPointId(pointId: String)
}

@Dao
interface CaptureLeadDao {

    @Query("SELECT * FROM capture_leads WHERE status = 'PENDING' ORDER BY createdAtEpochMillis DESC")
    fun observePending(): Flow<List<CaptureLeadEntity>>

    @Query("SELECT * FROM capture_leads WHERE status = 'AUTO_CAPTURED' ORDER BY createdAtEpochMillis ASC")
    suspend fun listAutoCaptured(): List<CaptureLeadEntity>

    @Query("SELECT * FROM capture_leads ORDER BY createdAtEpochMillis DESC")
    fun observeAll(): Flow<List<CaptureLeadEntity>>

    @Query("SELECT * FROM capture_leads WHERE id = :leadId")
    suspend fun getById(leadId: String): CaptureLeadEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: CaptureLeadEntity)

    @Query("DELETE FROM capture_leads WHERE id = :leadId")
    suspend fun delete(leadId: String)
}
