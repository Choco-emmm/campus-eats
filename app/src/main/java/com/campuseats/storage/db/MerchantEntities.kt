package com.campuseats.storage.db

import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.Junction
import androidx.room.PrimaryKey
import androidx.room.Relation
import com.campuseats.storage.ChannelEntry
import com.campuseats.storage.ChannelPlatform
import com.campuseats.storage.CustomGroup
import com.campuseats.storage.MealBookingWindow
import com.campuseats.storage.Merchant
import com.campuseats.storage.MerchantProfile
import com.campuseats.storage.MerchantSchedule
import com.campuseats.storage.MerchantStance
import com.campuseats.storage.SupplyMode

@Entity(tableName = "merchants")
data class MerchantEntity(
    @PrimaryKey val id: String,
    val name: String,
    val aliases: List<String>,
    val supplyMode: SupplyMode,
    val stance: MerchantStance,
    val noteUrl: String?,
    val notes: String?,
    val lunchBookingWindow: MealBookingWindow?,
    val dinnerBookingWindow: MealBookingWindow?,
    val schedule: MerchantSchedule,
    val openOnEpochDay: Int?,
    val isArchived: Boolean,
    val deletedAtEpochMillis: Long?,
    val createdAtEpochMillis: Long,
    val updatedAtEpochMillis: Long,
) {
    fun toDomain(): Merchant = Merchant(
        id = id,
        name = name,
        aliases = aliases,
        supplyMode = supplyMode,
        stance = stance,
        noteUrl = noteUrl,
        notes = notes,
        lunchBookingWindow = lunchBookingWindow ?: MealBookingWindow(),
        dinnerBookingWindow = dinnerBookingWindow ?: MealBookingWindow(),
        schedule = schedule,
        openOnEpochDay = openOnEpochDay,
        isArchived = isArchived,
        deletedAtEpochMillis = deletedAtEpochMillis,
        createdAtEpochMillis = createdAtEpochMillis,
        updatedAtEpochMillis = updatedAtEpochMillis,
    )
}

@Entity(
    tableName = "channel_entries",
    foreignKeys = [
        ForeignKey(
            entity = MerchantEntity::class,
            parentColumns = ["id"],
            childColumns = ["merchantId"],
            onDelete = ForeignKey.CASCADE,
        )
    ],
    indices = [Index(value = ["merchantId"])],
)
data class ChannelEntryEntity(
    @PrimaryKey val id: String,
    val merchantId: String,
    val platform: ChannelPlatform,
    val label: String,
    val rawTarget: String,
    val isPreferred: Boolean,
    val createdAtEpochMillis: Long,
) {
    fun toDomain(): ChannelEntry = ChannelEntry(
        id = id,
        merchantId = merchantId,
        platform = platform,
        label = label,
        rawTarget = rawTarget,
        isPreferred = isPreferred,
        createdAtEpochMillis = createdAtEpochMillis,
    )
}

@Entity(
    tableName = "custom_groups",
    indices = [Index(value = ["name"], unique = true)],
)
data class CustomGroupEntity(
    @PrimaryKey val id: String,
    val name: String,
    val sortOrder: Int,
    val createdAtEpochMillis: Long,
) {
    fun toDomain(): CustomGroup = CustomGroup(
        id = id,
        name = name,
        sortOrder = sortOrder,
        createdAtEpochMillis = createdAtEpochMillis,
    )
}

@Entity(
    tableName = "merchant_group_cross_ref",
    primaryKeys = ["merchantId", "groupId"],
    foreignKeys = [
        ForeignKey(
            entity = MerchantEntity::class,
            parentColumns = ["id"],
            childColumns = ["merchantId"],
            onDelete = ForeignKey.CASCADE,
        ),
        ForeignKey(
            entity = CustomGroupEntity::class,
            parentColumns = ["id"],
            childColumns = ["groupId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [
        Index(value = ["merchantId"]),
        Index(value = ["groupId"]),
    ],
)
data class MerchantGroupCrossRef(
    val merchantId: String,
    val groupId: String,
)

data class MerchantWithRelations(
    @Embedded val merchant: MerchantEntity,
    @Relation(
        parentColumn = "id",
        entityColumn = "merchantId",
    )
    val channels: List<ChannelEntryEntity>,
    @Relation(
        parentColumn = "id",
        entityColumn = "id",
        associateBy = Junction(
            value = MerchantGroupCrossRef::class,
            parentColumn = "merchantId",
            entityColumn = "groupId",
        ),
    )
    val groups: List<CustomGroupEntity>,
) {
    fun toDomain(): MerchantProfile = MerchantProfile(
        merchant = merchant.toDomain(),
        channels = channels
            .sortedWith(compareByDescending<ChannelEntryEntity> { it.isPreferred }.thenBy { it.createdAtEpochMillis })
            .map { it.toDomain() },
        groups = groups.sortedBy { it.sortOrder }.map { it.toDomain() },
    )
}
