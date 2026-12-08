package com.campuseats.storage.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface MerchantDao {

    @Transaction
    @Query("SELECT * FROM merchants WHERE deletedAtEpochMillis IS NULL ORDER BY updatedAtEpochMillis DESC")
    fun observeAllActiveMerchants(): Flow<List<MerchantWithRelations>>

    @Transaction
    @Query("SELECT * FROM merchants WHERE id = :merchantId AND deletedAtEpochMillis IS NULL")
    fun observeMerchantById(merchantId: String): Flow<MerchantWithRelations?>

    @Transaction
    @Query("SELECT * FROM merchants WHERE id = :merchantId")
    suspend fun getMerchantWithRelations(merchantId: String): MerchantWithRelations?

    @Query("SELECT * FROM merchants")
    suspend fun getAllMerchants(): List<MerchantEntity>

    @Query("SELECT * FROM channel_entries")
    suspend fun getAllChannels(): List<ChannelEntryEntity>

    @Query("SELECT * FROM merchant_group_cross_ref")
    suspend fun getAllCrossRefs(): List<MerchantGroupCrossRef>

    // 商家是渠道入口 / 发团来源 / 开团活动 / 跟团订单等子表的级联父表；
    // 不能用 REPLACE 先删父行再插入，否则会级联清空这些子表。新增走 ABORT 插入，
    // 既有记录走 @Update，由仓库层统一做存在性判断。
    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertMerchant(entity: MerchantEntity)

    @Update
    suspend fun updateMerchant(entity: MerchantEntity)

    @Query("SELECT EXISTS(SELECT 1 FROM merchants WHERE id = :id)")
    suspend fun merchantExists(id: String): Boolean

    @Query("DELETE FROM merchants WHERE id = :merchantId")
    suspend fun hardDeleteMerchant(merchantId: String)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertChannels(channels: List<ChannelEntryEntity>)

    @Query("DELETE FROM channel_entries WHERE merchantId = :merchantId")
    suspend fun deleteChannelsForMerchant(merchantId: String)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertGroupCrossRefs(refs: List<MerchantGroupCrossRef>)

    @Query("DELETE FROM merchant_group_cross_ref WHERE merchantId = :merchantId")
    suspend fun deleteGroupCrossRefsForMerchant(merchantId: String)
}

@Dao
interface CustomGroupDao {

    @Query("SELECT * FROM custom_groups ORDER BY sortOrder ASC, createdAtEpochMillis ASC")
    fun observeAllGroups(): Flow<List<CustomGroupEntity>>

    @Query("SELECT * FROM custom_groups")
    suspend fun getAllGroups(): List<CustomGroupEntity>

    @Query("SELECT * FROM custom_groups WHERE id = :groupId")
    suspend fun getById(groupId: String): CustomGroupEntity?

    @Query("SELECT * FROM custom_groups WHERE name = :name LIMIT 1")
    suspend fun getByName(name: String): CustomGroupEntity?

    @Query("SELECT COALESCE(MAX(sortOrder), -1) FROM custom_groups")
    suspend fun maxSortOrder(): Int

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertGroup(entity: CustomGroupEntity)

    @Update
    suspend fun updateGroup(entity: CustomGroupEntity)

    @Query("DELETE FROM custom_groups WHERE id = :groupId")
    suspend fun deleteGroup(groupId: String)
}
