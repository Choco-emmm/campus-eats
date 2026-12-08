package com.campuseats.storage

import com.campuseats.core.Clock
import com.campuseats.storage.db.CampusEatsDatabase
import com.campuseats.storage.db.PriceCheckPlanDao
import com.campuseats.storage.db.PriceCheckPlanEntity
import com.campuseats.storage.db.daysToDayMask
import com.campuseats.storage.db.toDomain
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.util.UUID

/**
 * 查价计划仓库：校验归属、启停与触发时刻，调度细节留给 `PriceCheckPlanScheduler`。
 */
class PriceCheckPlanRepository(
    private val database: CampusEatsDatabase,
    private val clock: Clock,
) {
    private val planDao: PriceCheckPlanDao = database.priceCheckPlanDao()
    private val merchantDao = database.merchantDao()
    private val groupDao = database.customGroupDao()

    fun observePlans(): Flow<List<PriceCheckPlan>> =
        planDao.observeAll().map { rows -> rows.map { it.toDomain() } }

    fun observeEnabledPlans(): Flow<List<PriceCheckPlan>> =
        planDao.observeEnabled().map { rows -> rows.map { it.toDomain() } }

    fun observePlan(planId: String): Flow<PriceCheckPlan?> =
        planDao.observeById(planId).map { it?.toDomain() }

    suspend fun getPlan(planId: String): PriceCheckPlan? = planDao.getById(planId)?.toDomain()

    suspend fun enabledPlans(): List<PriceCheckPlan> = planDao.getEnabled().map { it.toDomain() }

    suspend fun upsert(draft: PriceCheckPlanDraft): PriceCheckPlan {
        val name = draft.name.trim()
        require(name.isNotEmpty()) { "查价计划需要一个名字" }
        require(draft.triggerMinuteOfDay in 0..1439) { "触发时刻无效" }

        draft.groupId?.takeIf { it.isNotBlank() }?.let { groupId ->
            requireNotNull(groupDao.getById(groupId)) { "自定义分组不存在" }
        }
        val merchantIds = draft.merchantIds.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        merchantIds.forEach { merchantId ->
            requireNotNull(merchantDao.getMerchantWithRelations(merchantId)) { "商家不存在：$merchantId" }
        }

        val existing = draft.id?.takeIf { it.isNotBlank() }?.let { planDao.getById(it) }
        if (draft.id != null && existing == null) error("查价计划不存在")

        val now = clock.nowEpochMillis()
        val entity = PriceCheckPlanEntity(
            id = existing?.id ?: draft.id ?: UUID.randomUUID().toString(),
            name = name,
            triggerMinuteOfDay = draft.triggerMinuteOfDay,
            repeatDayMask = daysToDayMask(draft.repeatDays),
            groupId = draft.groupId?.takeIf { it.isNotBlank() },
            merchantIds = merchantIds,
            silentWhenLogged = draft.silentWhenLogged,
            enabled = draft.enabled,
            couponUrl = draft.couponUrl?.trim()?.takeIf { it.isNotEmpty() },
            createdAtEpochMillis = existing?.createdAtEpochMillis ?: now,
            updatedAtEpochMillis = now,
        )
        planDao.upsert(entity)
        return entity.toDomain()
    }

    suspend fun setEnabled(planId: String, enabled: Boolean): PriceCheckPlan {
        val existing = requireNotNull(planDao.getById(planId)) { "查价计划不存在" }
        val updated = existing.copy(enabled = enabled, updatedAtEpochMillis = clock.nowEpochMillis())
        planDao.upsert(updated)
        return updated.toDomain()
    }

    suspend fun delete(planId: String) {
        planDao.delete(planId)
    }
}
