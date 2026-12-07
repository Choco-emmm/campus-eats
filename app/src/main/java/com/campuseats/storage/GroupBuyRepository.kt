package com.campuseats.storage

import com.campuseats.core.Clock
import com.campuseats.storage.db.CampusEatsDatabase
import com.campuseats.storage.db.CaptureLeadDao
import com.campuseats.storage.db.CaptureLeadEntity
import com.campuseats.storage.db.GroupBuyActivityDao
import com.campuseats.storage.db.GroupBuyActivityEntity
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.util.UUID

/**
 * 开团活动仓库：处置流转、停接标记与「30 分钟内临期」判定都收敛在这里。
 */
class GroupBuyRepository(
    private val database: CampusEatsDatabase,
    private val clock: Clock,
) {
    private val activityDao: GroupBuyActivityDao = database.groupBuyActivityDao()
    private val merchantDao = database.merchantDao()

    companion object {
        const val URGENT_WINDOW_MILLIS = 30 * 60 * 1000L
    }

    fun observeActivities(): Flow<List<GroupBuyActivity>> =
        activityDao.observeAll().map { rows -> rows.map { it.toDomain() } }

    fun observeActivity(activityId: String): Flow<GroupBuyActivity?> =
        activityDao.observeById(activityId).map { it?.toDomain() }

    suspend fun getActivity(activityId: String): GroupBuyActivity? =
        activityDao.getById(activityId)?.toDomain()

    suspend fun getAllActivities(): List<GroupBuyActivity> =
        activityDao.observeAll().first().map { it.toDomain() }

    /**
     * 临期校园团餐：30 分钟内即将截单、未停接、且处置不是「已跟团 / 本期跳过」。
     */
    fun observeUrgentActivities(): Flow<List<GroupBuyActivity>> =
        combine(activityDao.observeAll(), merchantDao.observeAllActiveMerchants()) { activities, merchants ->
            val campusIds = merchants
                .filter { it.merchant.supplyMode == SupplyMode.CAMPUS_GROUP_MEAL }
                .map { it.merchant.id }
                .toSet()
            val now = clock.nowEpochMillis()
            activities
                .map { it.toDomain() }
                .filter { it.isUrgentAt(now, campusIds) }
                .sortedBy { it.cutoffAtEpochMillis }
        }

    fun GroupBuyActivity.isUrgentAt(now: Long, campusMerchantIds: Set<String>): Boolean {
        if (merchantId !in campusMerchantIds) return false
        if (!acceptsReminders) return false
        val cutoff = cutoffAtEpochMillis ?: return false
        return cutoff > now && cutoff <= now + URGENT_WINDOW_MILLIS
    }

    suspend fun upsert(draft: GroupBuyActivityDraft): GroupBuyActivity {
        val merchantId = draft.merchantId.trim()
        require(merchantId.isNotEmpty()) { "开团活动必须归属一个商家" }
        requireNotNull(merchantDao.getMerchantWithRelations(merchantId)) { "商家不存在，无法创建开团活动" }

        val existing = draft.id?.takeIf { it.isNotBlank() }?.let { activityDao.getById(it) }
        if (draft.id != null && existing == null) error("开团活动不存在")

        val now = clock.nowEpochMillis()
        val entity = GroupBuyActivityEntity(
            id = existing?.id ?: draft.id ?: UUID.randomUUID().toString(),
            merchantId = merchantId,
            channelEntryId = draft.channelEntryId?.takeIf { it.isNotBlank() },
            openAtEpochMillis = draft.openAtEpochMillis,
            cutoffAtEpochMillis = draft.cutoffAtEpochMillis,
            cutoffIsEstimated = draft.cutoffIsEstimated,
            pickupAtEpochMillis = draft.pickupAtEpochMillis,
            summary = draft.summary.trim(),
            isClosed = draft.isClosed,
            disposition = draft.disposition,
            manuallyEdited = true,
            openLeadMinutesOverride = draft.openLeadMinutesOverride?.coerceIn(0, 120),
            cutoffLeadMinutesOverride = draft.cutoffLeadMinutesOverride?.coerceIn(0, 120),
            calendarEventId = existing?.calendarEventId,
            createdAtEpochMillis = existing?.createdAtEpochMillis ?: now,
            updatedAtEpochMillis = now,
        )
        activityDao.upsert(entity)
        return entity.toDomain()
    }

    suspend fun setDisposition(activityId: String, disposition: GroupBuyDisposition): GroupBuyActivity {
        val existing = requireNotNull(activityDao.getById(activityId)) { "开团活动不存在" }
        val updated = existing.copy(
            disposition = disposition,
            // 「本期跳过 / 已跟团」等价于不再打扰，同时把活动标记为已结束。
            isClosed = existing.isClosed ||
                disposition == GroupBuyDisposition.SKIPPED ||
                disposition == GroupBuyDisposition.JOINED,
            manuallyEdited = true,
            updatedAtEpochMillis = clock.nowEpochMillis(),
        )
        activityDao.upsert(updated)
        return updated.toDomain()
    }

    suspend fun setClosed(activityId: String, closed: Boolean): GroupBuyActivity {
        val existing = requireNotNull(activityDao.getById(activityId)) { "开团活动不存在" }
        val updated = existing.copy(
            isClosed = closed,
            manuallyEdited = true,
            updatedAtEpochMillis = clock.nowEpochMillis(),
        )
        activityDao.upsert(updated)
        return updated.toDomain()
    }

    suspend fun delete(activityId: String) {
        activityDao.delete(activityId)
    }

    /** 持久化系统日历事件 id（同步成功写入；移除事件时传 null）。 */
    suspend fun setCalendarEventId(activityId: String, eventId: String?) {
        val existing = activityDao.getById(activityId) ?: return
        activityDao.upsert(existing.copy(calendarEventId = eventId, updatedAtEpochMillis = clock.nowEpochMillis()))
    }

    /**
     * 恢复一场已停接的活动：同时撤销「已跟团 / 本期跳过」这类不再打扰的处置。
     */
    suspend fun reopen(activityId: String): GroupBuyActivity {
        val existing = requireNotNull(activityDao.getById(activityId)) { "开团活动不存在" }
        val updated = existing.copy(
            isClosed = false,
            disposition = if (existing.disposition == GroupBuyDisposition.JOINED ||
                existing.disposition == GroupBuyDisposition.SKIPPED
            ) {
                GroupBuyDisposition.PENDING
            } else {
                existing.disposition
            },
            manuallyEdited = true,
            updatedAtEpochMillis = clock.nowEpochMillis(),
        )
        activityDao.upsert(updated)
        return updated.toDomain()
    }
}

/**
 * 捕获线索仓库：收件箱 + 1 键转正式活动 / 一对多批量转化 / 丢弃。
 */
class CaptureLeadRepository(
    private val database: CampusEatsDatabase,
    private val clock: Clock,
    private val groupBuyRepository: GroupBuyRepository,
) {
    private val leadDao: CaptureLeadDao = database.captureLeadDao()
    private val merchantDao = database.merchantDao()

    fun observePendingLeads(): Flow<List<CaptureLead>> =
        leadDao.observePending().map { rows -> rows.map { it.toDomain() } }

    fun observeAllLeads(): Flow<List<CaptureLead>> =
        leadDao.observeAll().map { rows -> rows.map { it.toDomain() } }

    suspend fun getLead(leadId: String): CaptureLead? = leadDao.getById(leadId)?.toDomain()

    suspend fun createLead(
        source: CaptureLeadSource,
        rawText: String? = null,
        imageUri: String? = null,
        merchantId: String? = null,
        candidateMerchantName: String? = null,
        slots: List<LeadSlot> = emptyList(),
    ): CaptureLead {
        val now = clock.nowEpochMillis()
        val entity = CaptureLeadEntity(
            id = UUID.randomUUID().toString(),
            source = source,
            rawText = rawText?.trim()?.takeIf { it.isNotEmpty() },
            imageUri = imageUri,
            merchantId = merchantId?.takeIf { it.isNotBlank() },
            candidateMerchantName = candidateMerchantName?.trim()?.takeIf { it.isNotEmpty() },
            status = CaptureLeadStatus.PENDING,
            slots = slots,
            createdAtEpochMillis = now,
            updatedAtEpochMillis = now,
        )
        leadDao.upsert(entity)
        return entity.toDomain()
    }

    suspend fun discard(leadId: String): CaptureLead {
        val existing = requireNotNull(leadDao.getById(leadId)) { "捕获线索不存在" }
        val updated = existing.copy(
            status = CaptureLeadStatus.DISCARDED,
            updatedAtEpochMillis = clock.nowEpochMillis(),
        )
        leadDao.upsert(updated)
        return updated.toDomain()
    }

    /**
     * 1 键补全转化：仅当线索已能确定归属商家时直接生成一场正式开团活动。
     */
    suspend fun convertSingle(leadId: String, merchantId: String? = null): GroupBuyActivity {
        val lead = requireNotNull(leadDao.getById(leadId)) { "捕获线索不存在" }
        val targetMerchantId = (merchantId ?: lead.merchantId)?.takeIf { it.isNotBlank() }
            ?: error("请先为这条线索指定商家")
        val selections = lead.slots.firstOrNull()
            ?.let { LeadSlotSelection.single(it) }
            ?: listOf(LeadSlotSelection(LeadSlot(dateEpochDay = clock.today().toEpochDay())))
        return convert(leadId, targetMerchantId, selections).first()
    }

    /**
     * 一对多批量转化：仅生成勾选的场次，允许逐项微调时间。
     */
    suspend fun convert(
        leadId: String,
        merchantId: String,
        selections: List<LeadSlotSelection>,
        summaryOverride: String? = null,
    ): List<GroupBuyActivity> {
        val lead = requireNotNull(leadDao.getById(leadId)) { "捕获线索不存在" }
        val chosen = selections.filter { it.createActivity }
        require(chosen.isNotEmpty()) { "请至少勾选一个场次" }
        requireNotNull(merchantDao.getMerchantWithRelations(merchantId)) { "商家不存在，无法转化线索" }

        val zone = clock.zoneId()
        val summary = summaryOverride?.trim()?.takeIf { it.isNotEmpty() }
            ?: lead.rawText?.lineSequence()?.firstOrNull()?.take(40)
            ?: lead.candidateMerchantName.orEmpty()

        val created = chosen.map { selection ->
            val slot = selection.slot
            val pickup = slot.pickupMillis(zone)
            val explicitCutoff = slot.cutoffMillis(zone)
            val cutoff = explicitCutoff
                ?: pickup?.minus(GroupBuyTimes.ESTIMATED_CUTOFF_LEAD_MINUTES * 60_000L)
            groupBuyRepository.upsert(
                GroupBuyActivityDraft(
                    merchantId = merchantId,
                    openAtEpochMillis = slot.openMillis(zone),
                    cutoffAtEpochMillis = cutoff,
                    cutoffIsEstimated = explicitCutoff == null && cutoff != null,
                    pickupAtEpochMillis = pickup,
                    summary = summary,
                )
            )
        }

        leadDao.upsert(
            lead.copy(
                merchantId = merchantId,
                status = CaptureLeadStatus.CONVERTED,
                updatedAtEpochMillis = clock.nowEpochMillis(),
            )
        )
        return created
    }
}
