package com.campuseats.storage.db

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Upsert
import androidx.room.PrimaryKey
import androidx.room.Query
import com.campuseats.parser.ParseMode
import com.campuseats.parser.StoredKeywordList
import com.campuseats.parser.TriggerMode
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
    /**
     * 该来源的本地屏蔽词（历史列，25→26 之后由 [keywordList].block 取代）。
     * 保留列与数据以免丢词：解析时并入群词表屏蔽词，待后续版本再回收该列。
     */
    val ignoredKeywords: List<String> = emptyList(),
    /** 该来源独立的群词表；绑定时复制自当时全局词表，此后全局改动不再跟随。 */
    val keywordList: StoredKeywordList = StoredKeywordList(),
    /** 信号即开团：打开后该来源任何通知都走自动成场，不要求关键词 / 日期时刻；默认关。 */
    val signalCreatesActivity: Boolean = false,
    /** 触发闸门：收到即触发 / 按条件触发；迁移旧来源默认按条件触发。 */
    val triggerMode: TriggerMode = TriggerMode.CONDITIONAL,
    /** 按条件触发时是否勾选「@所有人」。 */
    val triggerAtAll: Boolean = false,
    /** 按条件触发时放行的发送人昵称列表（精确匹配，忽略大小写）。 */
    val triggerSenders: List<String> = emptyList(),
    /** 按条件触发时放行的附件载体类型名（见 [com.campuseats.parser.TriggerAttachmentKind]）。 */
    val triggerAttachments: List<String> = emptyList(),
    /** 按条件触发时放行的自定义触发词列表。 */
    val triggerKeywords: List<String> = emptyList(),
    /** 解析方式：纯本地识别 / AI 托管；迁移旧来源默认纯本地，零外发。 */
    val parseMode: ParseMode = ParseMode.LOCAL_ONLY,
    /** 该来源上次选择的取餐点 id；仅作记忆，预选时需仍在支持集合内才采用。 */
    val lastPickupPointId: String? = null,
    val createdAtEpochMillis: Long,
)

/**
 * 发团来源 ↔ 常用取餐点多对多关联：一个来源支持 0..N 个取餐点。
 * 两侧父行删除时关联行级联清理，不保留悬空引用。
 */
@Entity(
    tableName = "source_pickup_points",
    primaryKeys = ["watchSourceId", "pickupPointId"],
    foreignKeys = [
        ForeignKey(
            entity = WatchSourceEntity::class,
            parentColumns = ["id"],
            childColumns = ["watchSourceId"],
            onDelete = ForeignKey.CASCADE,
        ),
        ForeignKey(
            entity = PickupPointEntity::class,
            parentColumns = ["id"],
            childColumns = ["pickupPointId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index("pickupPointId")],
)
data class SourcePickupPointEntity(
    val watchSourceId: String,
    val pickupPointId: String,
)

@Dao
interface WatchSourceDao {
    @Query("SELECT * FROM watch_sources ORDER BY createdAtEpochMillis ASC")
    fun observeAll(): Flow<List<WatchSourceEntity>>

    @Query("SELECT * FROM watch_sources WHERE enabled = 1")
    suspend fun listEnabled(): List<WatchSourceEntity>

    @Query("SELECT * FROM watch_sources WHERE merchantId = :merchantId")
    suspend fun listForMerchant(merchantId: String): List<WatchSourceEntity>

    @Query("SELECT * FROM watch_sources")
    suspend fun getAll(): List<WatchSourceEntity>

    @Query("SELECT * FROM watch_sources WHERE id = :id")
    suspend fun get(id: String): WatchSourceEntity?

    // 发团来源现已被多对多关联表引用为父表：不能用 REPLACE 先删父行（会级联清空关联），
    // 改用 @Upsert：既有行更新、缺失行插入，不删除父行。
    @Upsert
    suspend fun upsert(entity: WatchSourceEntity)

    @Query("DELETE FROM watch_sources WHERE id = :id")
    suspend fun delete(id: String)

    /** 取餐点被删除后，清空来源上指向它的上次记忆；不依赖数据库级联在所有驱动上生效。 */
    @Query("UPDATE watch_sources SET lastPickupPointId = NULL WHERE lastPickupPointId = :pointId")
    suspend fun clearLastPickupPointId(pointId: String)
}

@Dao
interface SourcePickupPointDao {
    @Query("SELECT pickupPointId FROM source_pickup_points WHERE watchSourceId = :sourceId")
    suspend fun listPointIdsForSource(sourceId: String): List<String>

    @Query("SELECT watchSourceId FROM source_pickup_points WHERE pickupPointId = :pointId")
    suspend fun listSourceIdsForPoint(pointId: String): List<String>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertAll(rows: List<SourcePickupPointEntity>)

    @Query("DELETE FROM source_pickup_points WHERE watchSourceId = :sourceId")
    suspend fun deleteForSource(sourceId: String)

    @Query("DELETE FROM source_pickup_points WHERE pickupPointId = :pointId")
    suspend fun deleteForPoint(pointId: String)

    @Query("SELECT COUNT(*) FROM source_pickup_points")
    suspend fun countAll(): Int
}
