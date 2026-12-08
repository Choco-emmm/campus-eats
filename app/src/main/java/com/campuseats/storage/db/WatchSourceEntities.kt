package com.campuseats.storage.db

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import com.campuseats.parser.WatchSourceType
import kotlinx.coroutines.flow.Flow

/**
 * 发团来源：把某个微信群 / 商家私聊名称绑定到商家，命中后放宽动作信号要求。
 */
@Entity(
    tableName = "watch_sources",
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
data class WatchSourceEntity(
    @PrimaryKey val id: String,
    val merchantId: String,
    /** 通知里的来源名（群名 / 好友名 / 客服名），按规范化后比较。 */
    val sourceName: String,
    val sourceType: WatchSourceType,
    val enabled: Boolean,
    /** 该来源的本地屏蔽词：命中即静默丢弃，不再进入关键词识别。 */
    val ignoredKeywords: List<String> = emptyList(),
    val createdAtEpochMillis: Long,
)

@Dao
interface WatchSourceDao {
    @Query("SELECT * FROM watch_sources ORDER BY createdAtEpochMillis ASC")
    fun observeAll(): Flow<List<WatchSourceEntity>>

    @Query("SELECT * FROM watch_sources WHERE enabled = 1")
    suspend fun listEnabled(): List<WatchSourceEntity>

    @Query("SELECT * FROM watch_sources")
    suspend fun getAll(): List<WatchSourceEntity>

    @Query("SELECT * FROM watch_sources WHERE id = :id")
    suspend fun get(id: String): WatchSourceEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: WatchSourceEntity)

    @Query("DELETE FROM watch_sources WHERE id = :id")
    suspend fun delete(id: String)
}
