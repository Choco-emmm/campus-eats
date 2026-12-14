package com.campuseats.storage

import com.campuseats.core.Clock
import com.campuseats.storage.db.CampusEatsDatabase
import com.campuseats.storage.db.MerchantSuspectedRuleEntity
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.util.UUID

/**
 * 商家 AI 推测规律仓库：响应式读取、屏蔽防复活与确定性合并写入入口。
 *
 * 锁定规则（手填发团规律说明 / 预订窗口 / 常用取餐点）不经过本仓库，只读参与上下文。
 */
class MerchantSuspectedRuleRepository(
    private val database: CampusEatsDatabase,
    private val clock: Clock,
) {
    private val dao = database.merchantSuspectedRuleDao()

    /** 生效中推测规律（ACTIVE），按最近佐证时间升序；IGNORED 不进入流。 */
    fun observeActive(merchantId: String): Flow<List<SuspectedRule>> =
        dao.observeForMerchant(merchantId).map { rows ->
            rows.map { it.toDomain() }.filter { it.status == SuspectedRuleStatus.ACTIVE }
        }

    /** 快照直读：生效中推测规律。 */
    suspend fun listActive(merchantId: String): List<SuspectedRule> =
        dao.listByStatus(merchantId, SuspectedRuleStatus.ACTIVE.name)
            .map { it.toDomain() }

    /** 快照直读：全部推测规律（含已屏蔽）。 */
    suspend fun listAll(merchantId: String): List<SuspectedRule> =
        dao.listForMerchant(merchantId).map { it.toDomain() }

    suspend fun get(merchantId: String, ruleId: String): SuspectedRule? =
        dao.get(merchantId, ruleId)?.toDomain()

    /** 划掉屏蔽：置为 IGNORED，后续提炼不得复活同一条。 */
    suspend fun ignore(merchantId: String, ruleId: String) {
        dao.get(merchantId, ruleId) ?: return
        dao.updateStatus(merchantId, ruleId, SuspectedRuleStatus.IGNORED.name, clock.nowEpochMillis())
    }

    /** 升格后移出推测区：规则已写入锁定字段，删除该行（不再保留 AI 推测副本）。 */
    suspend fun remove(merchantId: String, ruleId: String) {
        dao.delete(merchantId, ruleId)
    }

    /**
     * 一键清空该店全部生效中推测规律：仅删除 `ACTIVE` 行，`IGNORED` 永久屏蔽项原样保留，
     * 不写入新的屏蔽记录。
     */
    suspend fun clearActive(merchantId: String) {
        dao.listByStatus(merchantId, SuspectedRuleStatus.ACTIVE.name).forEach { row ->
            dao.delete(merchantId, row.id)
        }
    }

    /** 屏蔽防复活查询：同商家同文本是否已被划掉。 */
    suspend fun isIgnored(merchantId: String, text: String): Boolean {
        val key = normalize(text)
        if (key.isEmpty()) return false
        return dao.listForMerchant(merchantId).any {
            it.status == SuspectedRuleStatus.IGNORED.name && normalize(it.text) == key
        }
    }

    /**
     * 增量提炼合并写入入口（#246 编排层调用接缝）：
     * - 已 IGNORED 的同文本候选硬拦截，不复活；
     * - 同类别同文本既有 ACTIVE 规律刷新佐证水位线；
     * - 新候选去空白后插入为 ACTIVE。
     *
     * 本方法只做确定性合并，不发起任何网络 / 模型调用；返回合并后的生效规律。
     */
    suspend fun mergeCandidates(
        merchantId: String,
        candidates: List<SuspectedRuleCandidate>,
    ): List<SuspectedRule> {
        val now = clock.nowEpochMillis()
        val existing = dao.listForMerchant(merchantId)
        val existingByKey = existing.associateBy { ruleKey(it.category, it.text) }
        val ignoredKeys = existing
            .filter { it.status == SuspectedRuleStatus.IGNORED.name }
            .map { ruleKey(it.category, it.text) }
            .toSet()

        for (candidate in candidates) {
            val text = candidate.text.trim().take(MAX_RULE_TEXT_LENGTH)
            if (text.isEmpty()) continue
            val key = ruleKey(candidate.category.code, text)
            if (key in ignoredKeys) continue
            val current = existingByKey[key]
            if (current != null) {
                dao.upsert(
                    current.copy(
                        watermarkEpochMillis = candidate.watermarkEpochMillis ?: now,
                        updatedAtEpochMillis = now,
                    ),
                )
            } else {
                dao.upsert(
                    MerchantSuspectedRuleEntity(
                        id = UUID.randomUUID().toString(),
                        merchantId = merchantId,
                        category = candidate.category.code,
                        text = text,
                        status = SuspectedRuleStatus.ACTIVE.name,
                        watermarkEpochMillis = candidate.watermarkEpochMillis ?: now,
                        createdAtEpochMillis = now,
                        updatedAtEpochMillis = now,
                    ),
                )
            }
        }
        trimActiveToCap(merchantId)
        return listActive(merchantId)
    }

    /** 单店生效中规律超过上限时，按最近佐证时间从旧到新裁剪；`IGNORED` 不参与裁剪。 */
    private suspend fun trimActiveToCap(merchantId: String) {
        val active = dao.listByStatus(merchantId, SuspectedRuleStatus.ACTIVE.name)
        if (active.size <= MAX_ACTIVE_RULES) return
        val oldest = active
            .sortedWith(
                compareBy(
                    { it.watermarkEpochMillis ?: it.updatedAtEpochMillis },
                    { it.createdAtEpochMillis },
                ),
            )
            .take(active.size - MAX_ACTIVE_RULES)
        oldest.forEach { row -> dao.delete(merchantId, row.id) }
    }

    private fun ruleKey(category: String, text: String): String =
        category.trim().lowercase() + "§" + normalize(text)

    private fun normalize(text: String): String = text.trim().lowercase()

    private fun MerchantSuspectedRuleEntity.toDomain(): SuspectedRule {
        val category = SuspectedRuleCategory.fromCode(category) ?: SuspectedRuleCategory.OPEN_CUTOFF_PACE
        val status = runCatching { SuspectedRuleStatus.valueOf(status) }
            .getOrDefault(SuspectedRuleStatus.ACTIVE)
        return SuspectedRule(
            id = id,
            merchantId = merchantId,
            category = category,
            text = text,
            status = status,
            watermarkEpochMillis = watermarkEpochMillis,
            createdAtEpochMillis = createdAtEpochMillis,
            updatedAtEpochMillis = updatedAtEpochMillis,
        )
    }

    private companion object {
        const val MAX_RULE_TEXT_LENGTH = 80

        /** 单店生效中推测规律上限：超出后从最旧的一条开始裁剪。 */
        const val MAX_ACTIVE_RULES = 5
    }
}
