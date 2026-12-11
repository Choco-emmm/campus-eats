package com.campuseats.storage

import com.campuseats.core.Clock
import com.campuseats.storage.db.CampusEatsDatabase
import com.campuseats.storage.db.PantryItemEntity
import androidx.room.withTransaction
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.util.UUID

/**
 * 囤货条目仓库：批次级独立管理，现货按到期日从近到远排序（过期 / 临期置顶，
 * 无到期日靠后），归零写入耗尽时间并移出现货，扣减前留快照支持撤销。
 */
class PantryRepository(
    private val database: CampusEatsDatabase,
    private val clock: Clock,
) : PantryStockSource, PantryContextSource {
    private val dao = database.pantryItemDao()
    private val merchantDao = database.merchantDao()

    /** 最近一次扣减的撤销快照，按批次 ID 留存；撤销后移除。 */
    private val undoSnapshots = mutableMapOf<String, PantryConsumeSnapshot>()

    fun observeAll(): Flow<List<PantryItem>> =
        dao.observeAll().map { rows -> rows.map { it.toDomain() } }

    /** 当前现货：未耗尽，按到期日从近到远，过期 / 临期置顶，无到期日靠后。 */
    fun observeStock(): Flow<List<PantryItem>> =
        observeAll().map { items ->
            val today = todayEpochDay()
            items.filterNot { it.isDepleted }.sortedWith(stockComparator(today))
        }

    /** 已耗尽批次：支持一键再次补货入库。 */
    fun observeDepleted(): Flow<List<PantryItem>> =
        observeAll().map { items ->
            items.filter { it.isDepleted }
                .sortedByDescending { it.depletedAtEpochMillis ?: 0L }
        }

    /** 商家详情页内嵌的当前库存（不含已耗尽）。 */
    fun observeForMerchant(merchantId: String): Flow<List<PantryItem>> =
        dao.observeForMerchant(merchantId).map { rows ->
            val today = todayEpochDay()
            rows.map { it.toDomain() }
                .filterNot { it.isDepleted }
                .sortedWith(stockComparator(today))
        }

    /** 首页轻量卡片：现货中已过期 / 临期的批次。 */
    fun observeUrgentStock(): Flow<List<PantryItem>> =
        observeStock().map { items ->
            val today = todayEpochDay()
            items.filter { it.freshness(today) == PantryFreshness.EXPIRED ||
                it.freshness(today) == PantryFreshness.EXPIRING }
        }

    override suspend fun urgentStock(): List<PantryItem> = observeUrgentStock().first()

    override suspend fun stockPantryItems(): List<PantryItem> = observeStock().first()

    /** 已被囤货条目引用过的来源跟团订单 ID 集合；订单「已入库」标记只据此判定。 */
    fun observeImportedOrderIds(): Flow<Set<String>> =
        dao.observeDistinctSourceOrderIds().map { it.toSet() }

    /**
     * 跟团订单单向一键入库：把订单商品清单一次性写入多条囤货条目，统一打上
     * 来源订单 ID。本方法只写囤货表，不回写、不更新、不删除原跟团订单记录。
     */
    suspend fun importOrderItems(
        sourceOrderId: String,
        drafts: List<PantryItemDraft>,
    ): List<PantryItem> {
        require(sourceOrderId.isNotBlank()) { "来源订单 ID 不能为空" }
        require(drafts.isNotEmpty()) { "请至少保留一个入库商品" }
        return drafts.map { draft ->
            upsert(draft.copy(sourceOrderId = sourceOrderId))
        }
    }

    suspend fun upsert(draft: PantryItemDraft): PantryItem {
        val boundMerchantId = draft.merchantId?.trim()?.takeIf { it.isNotEmpty() }
        if (boundMerchantId != null) {
            requireNotNull(merchantDao.getMerchantWithRelations(boundMerchantId)) { "商家不存在，无法入库" }
        }
        return persistDraft(validateAndNormalize(draft), clock.nowEpochMillis())
    }

    /**
     * 截图识别批量入库：先在事务外校验全部选中草稿，再在单个事务内整体写入。
     * 任一校验失败不写任何条目；事务中途异常整体回滚，不会留下部分入库。
     * 本方法只写囤货表，不关联、不新建开团活动与跟团订单。
     */
    suspend fun importPantryItems(drafts: List<PantryItemDraft>): List<PantryItem> {
        require(drafts.isNotEmpty()) { "请至少保留一个入库商品" }
        val normalized = drafts.map { validateAndNormalize(it) }
        val boundMerchantId = requireNotNull(normalized.first().merchantId) { "请先选择或创建归属商家" }
        normalized.forEach { draft ->
            require(draft.merchantId == boundMerchantId) { "批量入库必须归属同一商家" }
        }
        requireNotNull(merchantDao.getMerchantWithRelations(boundMerchantId)) { "商家不存在，无法入库" }
        val now = clock.nowEpochMillis()
        return database.withTransaction {
            normalized.map { persistDraft(it, now) }
        }
    }

    /** 校验并归一化草稿：商家归属、品名、数量与来源说明统一收口，事务内不再重复校验。 */
    private fun validateAndNormalize(draft: PantryItemDraft): PantryItemDraft {
        val boundMerchantId = draft.merchantId?.trim()?.takeIf { it.isNotEmpty() }
        // 仅无商家私人来源保留来源说明；绑定商家时一律置空，不随草稿残留。
        val sourceLabel = if (boundMerchantId != null) {
            null
        } else {
            draft.sourceLabel?.trim()?.takeIf { it.isNotEmpty() }
        }
        val itemName = draft.itemName.trim()
        require(itemName.isNotEmpty()) { "品名不能为空" }
        require(draft.quantity >= 0) { "数量不能为负" }
        val unit = draft.unit.trim().ifEmpty { "份" }
        return draft.copy(
            merchantId = boundMerchantId,
            sourceLabel = sourceLabel,
            itemName = itemName,
            unit = unit,
        )
    }

    /** 事务内持久化单条草稿；调用方需先完成校验与归一化。 */
    private suspend fun persistDraft(draft: PantryItemDraft, now: Long): PantryItem {
        val existing = draft.id?.takeIf { it.isNotBlank() }?.let { dao.getById(it) }
        val entity = PantryItemEntity.fromDraft(
            draft = draft,
            existing = existing,
        ).copy(
            id = existing?.id ?: draft.id?.takeIf { it.isNotBlank() } ?: UUID.randomUUID().toString(),
            // 再次入库数量大于 0 时清空耗尽状态；归零则写入耗尽时间。
            depletedAtEpochMillis = if (draft.quantity <= 0) now else null,
            createdAtEpochMillis = existing?.createdAtEpochMillis ?: now,
            updatedAtEpochMillis = now,
        )
        if (existing == null) dao.insert(entity) else dao.update(entity)
        return entity.toDomain()
    }

    /** 已耗尽批次再次补货入库：恢复现货并写入新数量。 */
    suspend fun restock(id: String, quantity: Int): PantryItem {
        val existing = requireNotNull(dao.getById(id)) { "囤货条目不存在" }
        val now = clock.nowEpochMillis()
        val updated = existing.copy(
            quantity = quantity.coerceAtLeast(1),
            depletedAtEpochMillis = null,
            updatedAtEpochMillis = now,
        )
        dao.update(updated)
        return updated.toDomain()
    }

    /** 扣减 1；归零时写入耗尽时间并移出现货。返回扣减前快照供撤销。 */
    suspend fun consumeOne(id: String): PantryConsumeSnapshot? {
        val existing = dao.getById(id) ?: return null
        val snapshot = PantryConsumeSnapshot(
            id = existing.id,
            previousQuantity = existing.quantity,
            previousDepletedAtEpochMillis = existing.depletedAtEpochMillis,
        )
        val next = (existing.quantity - 1).coerceAtLeast(0)
        val now = clock.nowEpochMillis()
        val updated = existing.copy(
            quantity = next,
            depletedAtEpochMillis = if (next == 0) now else null,
            updatedAtEpochMillis = now,
        )
        dao.update(updated)
        undoSnapshots[id] = snapshot
        return snapshot
    }

    /** 撤销指定批次最近一次扣减：恢复原数量与原耗尽状态。无快照时返回 false。 */
    suspend fun undoLastConsumption(id: String): Boolean {
        val snapshot = undoSnapshots.remove(id) ?: return false
        applySnapshot(snapshot)
        return true
    }

    /** 撤销上一次扣减：恢复原数量与原耗尽状态。 */
    suspend fun undoConsumption(snapshot: PantryConsumeSnapshot) {
        undoSnapshots.remove(snapshot.id)
        applySnapshot(snapshot)
    }

    private suspend fun applySnapshot(snapshot: PantryConsumeSnapshot) {
        val existing = dao.getById(snapshot.id) ?: return
        val updated = existing.copy(
            quantity = snapshot.previousQuantity,
            depletedAtEpochMillis = snapshot.previousDepletedAtEpochMillis,
            updatedAtEpochMillis = clock.nowEpochMillis(),
        )
        dao.update(updated)
    }

    suspend fun delete(id: String) {
        dao.delete(id)
    }

    private fun todayEpochDay(): Int = clock.today().toEpochDay().toInt()

    private fun stockComparator(today: Int): Comparator<PantryItem> =
        compareBy(
            { freshnessRank(it.freshness(today)) },
            { it.expiresOnEpochDay ?: Int.MAX_VALUE },
            { -it.createdAtEpochMillis },
        )

    private fun freshnessRank(freshness: PantryFreshness): Int = when (freshness) {
        PantryFreshness.EXPIRED -> 0
        PantryFreshness.EXPIRING -> 1
        PantryFreshness.FRESH -> 2
        PantryFreshness.NO_EXPIRY -> 3
    }
}
