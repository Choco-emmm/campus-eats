package com.campuseats.storage

import androidx.room.withTransaction
import com.campuseats.core.Clock
import com.campuseats.parser.PickupPointNormalizer
import com.campuseats.storage.db.CampusEatsDatabase
import com.campuseats.storage.db.PickupPointEntity
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.util.UUID

/**
 * 常用取餐点仓库：维护名称 + 别名的用户自建取餐地点清单，按排序序号展示。
 * 仅覆盖校园团餐 / 线上团购自提点，不碰外卖收货地址簿。
 */
class PickupPointRepository(
    private val database: CampusEatsDatabase,
    private val clock: Clock,
) {
    private val dao = database.pickupPointDao()
    private val merchantPointLinkDao = database.merchantPickupPointDao()
    private val sourceLinkDao = database.sourcePickupPointDao()
    private val activityLinkDao = database.activityPickupPointDao()
    private val activityDao = database.groupBuyActivityDao()
    private val orderDao = database.groupBuyOrderDao()
    private val watchSourceDao = database.watchSourceDao()

    fun observeAll(): Flow<List<PickupPoint>> =
        dao.observeAll().map { rows -> rows.map { it.toDomain() } }

    suspend fun listAll(): List<PickupPoint> = dao.getAll().map { it.toDomain() }

    /**
     * 新增 / 编辑一条取餐点。名称不能为空；别名去空白、去空项、去重。
     * 命中同名既有记录时并入更新，避免清单重复列同一地点。
     */
    suspend fun upsert(draft: PickupPointDraft): PickupPoint {
        val name = draft.name.trim()
        require(name.isNotEmpty()) { "取餐点名称不能为空" }
        val aliases = normalizeAliases(draft.aliases)
        val now = clock.nowEpochMillis()

        val existing = draft.id?.takeIf { it.isNotBlank() }?.let { dao.getById(it) }
            ?: dao.getAll().firstOrNull {
                PickupPointNormalizer.normalize(it.name) == PickupPointNormalizer.normalize(name)
            }
        val nextSortOrder = existing?.sortOrder
            ?: (dao.getAll().maxOfOrNull { it.sortOrder } ?: -1) + 1
        val entity = PickupPointEntity.fromDraft(
            draft = draft.copy(name = name, aliases = aliases),
            existing = existing,
        ).copy(
            id = existing?.id ?: draft.id?.takeIf { it.isNotBlank() } ?: UUID.randomUUID().toString(),
            sortOrder = nextSortOrder,
            createdAtEpochMillis = existing?.createdAtEpochMillis ?: now,
            updatedAtEpochMillis = now,
        )
        if (existing == null) dao.insert(entity) else dao.update(entity)
        return entity.toDomain()
    }

    /**
     * 应用层「加入常用点」入口：从团购原文识别出的地点一键入库。
     * 同名既有记录并入别名，不另起重复行；新点追加到清单末尾。
     */
    suspend fun addFavoritePoint(name: String, aliases: List<String> = emptyList()): PickupPoint =
        upsert(PickupPointDraft(name = name.trim(), aliases = aliases))

    /**
     * 删除常用取餐点：同一事务内先清掉多对多关联与活动 / 订单 / 来源上指向该点的引用，
     * 再删父行。清理显式写在仓储层，不依赖数据库外键级联 / 置空在所有驱动与真机上必然开启。
     */
    suspend fun delete(id: String) {
        database.withTransaction {
            merchantPointLinkDao.deleteForPoint(id)
            sourceLinkDao.deleteForPoint(id)
            activityLinkDao.deleteForPoint(id)
            activityDao.clearPickupPointId(id)
            activityDao.clearActualPickupPointId(id)
            orderDao.clearPickupPointId(id)
            watchSourceDao.clearLastPickupPointId(id)
            dao.delete(id)
        }
    }

    /** 上移一位：与列表前一条交换排序序号；已在顶部时保持不变。 */
    suspend fun moveUp(id: String): List<PickupPoint> = move(id, direction = -1)

    /** 下移一位：与列表后一条交换排序序号；已在底部时保持不变。 */
    suspend fun moveDown(id: String): List<PickupPoint> = move(id, direction = 1)

    private suspend fun move(id: String, direction: Int): List<PickupPoint> {
        val ordered = dao.getAll().toMutableList()
        val index = ordered.indexOfFirst { it.id == id }
        if (index < 0) return ordered.map { it.toDomain() }
        val neighborIndex = index + direction
        if (neighborIndex < 0 || neighborIndex >= ordered.size) return ordered.map { it.toDomain() }

        val target = ordered[index]
        val neighbor = ordered[neighborIndex]
        val now = clock.nowEpochMillis()
        ordered[index] = target.copy(sortOrder = neighbor.sortOrder, updatedAtEpochMillis = now)
        ordered[neighborIndex] = neighbor.copy(sortOrder = target.sortOrder, updatedAtEpochMillis = now)
        dao.update(ordered[index])
        dao.update(ordered[neighborIndex])
        return dao.getAll().map { it.toDomain() }
    }

    private fun normalizeAliases(aliases: List<String>): List<String> =
        aliases.map { it.trim() }.filter { it.isNotEmpty() }.distinct()

    companion object {
        /** 供匹配层复用的归一化入口：与别名比对使用同一套大小写 / 空格 / 后缀规则。 */
        fun normalizeLabel(raw: String?): String = PickupPointNormalizer.normalize(raw)
    }
}
