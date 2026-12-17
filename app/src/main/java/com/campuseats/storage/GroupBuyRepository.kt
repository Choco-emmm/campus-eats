package com.campuseats.storage

import com.campuseats.core.Clock
import com.campuseats.capture.AutoCaptureSuppressionPort
import com.campuseats.capture.BookingIdentityKey
import com.campuseats.capture.NoOpAutoCaptureSuppressionPort
import com.campuseats.parser.MessageLineDedupe
import com.campuseats.storage.ActivityChannelChoice
import com.campuseats.storage.ActivityChannelChoiceCodec
import com.campuseats.storage.db.ActivityPickupPointEntity
import com.campuseats.storage.db.CampusEatsDatabase
import com.campuseats.storage.db.CaptureLeadDao
import com.campuseats.storage.db.CaptureLeadEntity
import com.campuseats.storage.db.GroupBuyActivityDao
import com.campuseats.storage.db.GroupBuyActivityEntity
import androidx.room.withTransaction
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.transformLatest
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.time.Instant
import java.util.UUID

/**
 * 开团活动仓库：处置流转、停接标记与「30 分钟内临期」判定都收敛在这里。
 */
class GroupBuyRepository(
    private val database: CampusEatsDatabase,
    private val clock: Clock,
    private val suppressionPort: AutoCaptureSuppressionPort = NoOpAutoCaptureSuppressionPort,
) {
    private val activityDao: GroupBuyActivityDao = database.groupBuyActivityDao()
    private val activityLinkDao = database.activityPickupPointDao()
    private val merchantDao = database.merchantDao()
    private val watchSourceDao = database.watchSourceDao()

    /**
     * 存在即更新、否则插入：活动是跟团订单的级联父表，不能用 REPLACE 先删父行，
     * 否则会级联清空该活动下的跟团订单。
     */
    private suspend fun upsertActivity(entity: GroupBuyActivityEntity) {
        if (activityDao.activityExists(entity.id)) {
            activityDao.updateActivity(entity)
        } else {
            activityDao.insertActivity(entity)
        }
    }

    companion object {
        const val URGENT_WINDOW_MILLIS = 30 * 60 * 1000L
    }

    fun observeActivities(
        filter: GroupBuyActivityFilter = GroupBuyActivityFilter(),
    ): Flow<List<GroupBuyActivity>> =
        activityDao.observeAll().map { rows ->
            val links = activityLinkDao.listAll().groupBy { it.activityId }
            rows.map { row ->
                row.toActivityDomain().copy(
                    providedPickupPointIds = links[row.id].orEmpty().map { it.pickupPointId },
                )
            }.filter { matchesFilter(it, filter) }
        }

    private fun matchesFilter(activity: GroupBuyActivity, filter: GroupBuyActivityFilter): Boolean {
        if (filter.mode != null && activity.activityMode != filter.mode) return false
        val tag = filter.tag?.takeIf { it.isNotBlank() } ?: return true
        val key = ActivityTags.normalizeKey(tag)
        return activity.tags.any { ActivityTags.normalizeKey(it) == key }
    }

    fun observeActivity(activityId: String): Flow<GroupBuyActivity?> =
        activityDao.observeById(activityId).map { it?.toDomainWithLinks() }

    suspend fun getActivity(activityId: String): GroupBuyActivity? =
        activityDao.getById(activityId)?.toDomainWithLinks()

    suspend fun getAllActivities(): List<GroupBuyActivity> =
        activityDao.observeAll().first().map { it.toDomainWithLinks() }

    /** 实体三态编码串还原为领域选择；引用态取 id，专用态取入口，缺失回落无入口。 */
    private fun GroupBuyActivityEntity.toActivityDomain(): GroupBuyActivity {
        val choice = ActivityChannelChoiceCodec.decode(channelEntryId)
        return toDomain().copy(
            channelEntryId = (choice as? ActivityChannelChoice.Referenced)?.entryId,
            customEntry = (choice as? ActivityChannelChoice.Custom)?.entry,
        )
    }

    private suspend fun GroupBuyActivityEntity.toDomainWithLinks(): GroupBuyActivity =
        toActivityDomain().copy(providedPickupPointIds = activityLinkDao.listPointIdsForActivity(id))

    private suspend fun List<GroupBuyActivityEntity>.toDomainWithLinks(): List<GroupBuyActivity> {
        val links = activityLinkDao.listAll().groupBy { it.activityId }
        return map { row ->
            row.toActivityDomain().copy(
                providedPickupPointIds = links[row.id].orEmpty().map { it.pickupPointId },
            )
        }
    }

    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    private fun observeTimedActivities(
        select: (List<GroupBuyActivity>, Long) -> List<GroupBuyActivity>,
    ): Flow<List<GroupBuyActivity>> = activityDao.observeAll().transformLatest { rows ->
        val activities = rows.toDomainWithLinks()
        while (true) {
            val now = clock.nowEpochMillis()
            emit(select(activities, now))
            delay((nextActivityChange(activities, clock, now) - clock.nowEpochMillis()).coerceAtLeast(1L))
        }
    }.distinctUntilChanged()

    fun observeUrgentActivities(): Flow<List<GroupBuyActivity>> =
        observeTimedActivities { activities, now ->
            activities.filter { it.isUrgentAt(now) }.sortedBy { it.cutoffAtEpochMillis }
        }

    fun observeBookableActivities(): Flow<List<GroupBuyActivity>> =
        observeTimedActivities { activities, now ->
            activities.filter { ActivityStageRules.derive(it, now, clock.zoneId()) == ActivityStage.BOOKABLE }
        }

    internal fun displayMealDay(activity: GroupBuyActivity) =
        HomeGroupSummary.displayMealDate(activity, clock.zoneId())?.toEpochDay()

    fun GroupBuyActivity.isUrgentAt(now: Long): Boolean {
        if (activityMode != GroupBuyActivityMode.CAMPUS_GROUP_MEAL) return false
        if (!acceptsReminders) return false
        val cutoff = cutoffAtEpochMillis ?: return false
        return cutoff > now && cutoff <= now + URGENT_WINDOW_MILLIS
    }

    /**
     * 待处理线上团购：线上团购形态、未停接，且处置仍为「未处理 / 关注中」，
     * 供采购建议引导条与决策现场复用同一口径。
     */
    fun observePendingOnlineActivities(): Flow<List<GroupBuyActivity>> =
        activityDao.observeAll().map { rows ->
            rows.toDomainWithLinks().filter {
                it.activityMode == GroupBuyActivityMode.ONLINE_GROUP_BUY &&
                    !it.isClosed &&
                    (it.disposition == GroupBuyDisposition.PENDING ||
                        it.disposition == GroupBuyDisposition.WATCHING)
            }
        }

    suspend fun upsert(draft: GroupBuyActivityDraft): GroupBuyActivity {
        val merchantId = draft.merchantId.trim()
        require(merchantId.isNotEmpty()) { "开团活动必须归属一个商家" }
        val merchantProfile = requireNotNull(merchantDao.getMerchantWithRelations(merchantId)) {
            "商家不存在，无法创建开团活动"
        }

        val existing = draft.id?.takeIf { it.isNotBlank() }?.let { activityDao.getById(it) }
        if (draft.id != null && existing == null) error("开团活动不存在")

        // 仓储是持久化边界，不做供给形态策略：是否允许「从某个入口开团」由入口层判定
        // （手动开团 / 线索转化 / 采集晋升 / 来源开关各自问 `groupBuyActivityEntry()`）。
        // 这里只保证写入的数据完整，日程建议与程序化补建等直接调用方不被形态策略打断。

        // 显式形态优先；编辑既有活动时沿用其形态，避免改商家把类型静默改掉。
        val activityMode = draft.activityMode
            ?: existing?.activityMode
            ?: GroupBuyActivityMode.fromSupplyMode(merchantProfile.merchant.supplyMode)

        val now = clock.nowEpochMillis()
        val zone = clock.zoneId()
        val isCampusMeal = activityMode == GroupBuyActivityMode.CAMPUS_GROUP_MEAL
        // 线上团购无午 / 晚餐段与用餐日概念（GLOSSARY.md「开团活动」）：任何草稿、既有脏记录
        // 或时刻推演都不得为其回填用餐日 / 餐段；仅校园团餐允许保留或按锚点时刻推演。
        val mealDate = if (isCampusMeal) {
            draft.mealDateEpochDay
                ?: existing?.mealDateEpochDay
                ?: draft.takeIf { it.mealDateResolved }?.let {
                    MealIdentity.mealDateEpochDay(
                        draft.openAtEpochMillis, draft.cutoffAtEpochMillis, draft.pickupAtEpochMillis, zone,
                    )
                }
        } else {
            null
        }
        val mealSlot = if (isCampusMeal) {
            draft.mealSlot
                ?: existing?.mealSlot?.takeIf { draft.mealSlotResolved }
                ?: draft.takeIf { it.mealSlotResolved }?.let {
                    MealIdentity.mealSlot(
                        draft.openAtEpochMillis, draft.cutoffAtEpochMillis, draft.pickupAtEpochMillis, zone,
                    )
                }
        } else {
            null
        }
        // 预告（开订时刻在未来）在确认接单前保持 UNKNOWN，不默认成正在接单；
        // 待核实活动（低置信度 / 缺关键时间）同样保留 UNKNOWN，交人工补全。
        val isFuturePreview = draft.openAtEpochMillis != null &&
            draft.openAtEpochMillis > now &&
            draft.bookingState != BookingState.ACCEPTING
        val bookingState = draft.bookingState.takeIf { it != BookingState.UNKNOWN }
            ?: existing?.bookingState
            ?: when {
                draft.pendingVerification -> BookingState.UNKNOWN
                isFuturePreview -> BookingState.UNKNOWN
                else -> BookingState.ACCEPTING
            }
        val providedIds = draft.providedPickupPointIds
            .mapNotNull { it.trim().ifEmpty { null } }
            .distinct()
        val primaryPointId = draft.pickupPointId?.takeIf { it.isNotBlank() }
            ?: existing?.pickupPointId
            ?: providedIds.firstOrNull()
        val actualPointId = draft.actualPickupPointId?.trim()?.takeIf { it.isNotEmpty() }
        val pickupNote = draft.pickupNote?.trim()?.takeIf { it.isNotEmpty() }
        val effectiveProvidedIds = if (providedIds.isNotEmpty()) {
            (providedIds + listOfNotNull(primaryPointId)).distinct()
        } else if (existing != null) {
            activityLinkDao.listPointIdsForActivity(existing.id)
        } else {
            emptyList()
        }
        val offered = effectiveProvidedIds + listOfNotNull(primaryPointId)
        if (activityMode == GroupBuyActivityMode.CAMPUS_GROUP_MEAL &&
            actualPointId != null && offered.isNotEmpty() && actualPointId !in offered
        ) {
            throw IllegalArgumentException("实选取餐点不在本场活动提供取餐点范围内")
        }
        val entity = GroupBuyActivityEntity(
            id = existing?.id ?: draft.id ?: UUID.randomUUID().toString(),
            merchantId = merchantId,
            activityMode = activityMode,
            channelEntryId = ActivityChannelChoiceCodec.encode(draft.channelChoice),
            openAtEpochMillis = draft.openAtEpochMillis,
            cutoffAtEpochMillis = draft.cutoffAtEpochMillis,
            cutoffIsEstimated = draft.cutoffIsEstimated,
            pickupAtEpochMillis = draft.pickupAtEpochMillis,
            summary = draft.summary.trim(),
            isClosed = draft.isClosed,
            disposition = draft.disposition,
            manuallyEdited = !draft.autoCaptured,
            openLeadMinutesOverride = draft.openLeadMinutesOverride?.coerceIn(0, 120),
            cutoffLeadMinutesOverride = draft.cutoffLeadMinutesOverride?.coerceIn(0, 120),
            calendarEventId = existing?.calendarEventId,
            tags = ActivityTags.normalize(draft.tags),
            pickupPointId = primaryPointId,
            pickupPointRaw = draft.pickupPointRaw?.trim()?.takeIf { it.isNotEmpty() },
            timeSource = draft.timeSource,
            mealDateEpochDay = mealDate,
            mealSlot = mealSlot,
            bookingKey = draft.bookingKey?.takeIf { it.isNotBlank() } ?: existing?.bookingKey,
            bookingState = bookingState,
            followed = existing?.followed ?: draft.followed,
            reminderAtEpochMillis = existing?.reminderAtEpochMillis ?: draft.reminderAtEpochMillis,
            createdAtEpochMillis = existing?.createdAtEpochMillis ?: now,
            updatedAtEpochMillis = now,
            actualPickupPointId = actualPointId,
            pickupNote = pickupNote,
        )
        database.withTransaction {
            upsertActivity(entity)
            syncProvidedPoints(entity.id, providedIds, primaryPointId)
        }
        return entity.toDomainWithLinks()
    }

    /**
     * 写一场活动提供的取餐点集合；草稿未显式给集合（空）时沿用既有关联，不清空历史多点。
     * 主点始终纳入关联集合，避免主点脱离提供集合后订单选点校验落空。
     */
    private suspend fun syncProvidedPoints(
        activityId: String,
        providedIds: List<String>,
        primaryPointId: String?,
    ) {
        if (providedIds.isEmpty()) return
        activityLinkDao.deleteForActivity(activityId)
        val rows = (providedIds + listOfNotNull(primaryPointId))
            .distinct()
            .filter { it.isNotBlank() }
        if (rows.isNotEmpty()) {
            activityLinkDao.insertAll(rows.map { ActivityPickupPointEntity(activityId, it) })
        }
    }

    suspend fun setDisposition(activityId: String, disposition: GroupBuyDisposition): GroupBuyActivity {
        val existing = requireNotNull(activityDao.getById(activityId)) { "开团活动不存在" }
        // 已跟团仅停止提醒，履约和结团独立于个人处置。
        val closed = existing.isClosed || disposition == GroupBuyDisposition.SKIPPED
        activityDao.updateDisposition(
            activityId = activityId,
            disposition = disposition,
            isClosed = closed,
            manuallyEdited = true,
            updatedAtEpochMillis = clock.nowEpochMillis(),
        )
        return requireNotNull(activityDao.getById(activityId)).toDomainWithLinks()
    }

    suspend fun setClosed(activityId: String, closed: Boolean): GroupBuyActivity {
        val existing = requireNotNull(activityDao.getById(activityId)) { "开团活动不存在" }
        val updated = existing.copy(
            isClosed = closed,
            bookingState = if (closed) BookingState.CLOSED else BookingState.ACCEPTING,
            manuallyEdited = true,
            updatedAtEpochMillis = clock.nowEpochMillis(),
        )
        upsertActivity(updated)
        return requireNotNull(activityDao.getById(activityId)).toDomainWithLinks()
    }

    /**
     * 「已收到货」结单：以当下作为收货时刻，时间来源记为人工，接单状态置为已停接，
     * 同时结束这场活动；人工锁定后的收货时刻不被后续自动捕获覆盖。
     */
    suspend fun confirmReceipt(activityId: String): GroupBuyActivity {
        val existing = requireNotNull(activityDao.getById(activityId)) { "开团活动不存在" }
        val now = clock.nowEpochMillis()
        val updated = existing.copy(
            isClosed = true,
            pickupAtEpochMillis = now,
            timeSource = TimeSource.MANUAL,
            bookingState = BookingState.CLOSED,
            manuallyEdited = true,
            updatedAtEpochMillis = now,
        )
        upsertActivity(updated)
        return requireNotNull(activityDao.getById(activityId)).toDomainWithLinks()
    }

    suspend fun delete(activityId: String) {
        val existing = activityDao.getById(activityId)
        // 只抑制自动建出的场次：人工编辑 / 已跟团 / 已跳过的场次删除后不拦截后续捕获。
        if (existing != null && !existing.manuallyEdited) {
            val domain = existing.toActivityDomain()
            suppressionPort.suppressSession(sessionKeyOf(domain))
            // 同场已自动捕获的线索转 SUPERSEDED：保留在线索历史，不回收件箱；抑制凭据落在此行。
            val leadDao = database.captureLeadDao()
            val now = clock.nowEpochMillis()
            leadDao.listAutoCaptured()
                .filter {
                    CaptureSessionKey.leadMatchesActivity(
                        it.merchantId, it.slots, domain, leadActivityId = it.activityId,
                    )
                }
                .forEach {
                    leadDao.upsert(
                        it.copy(status = CaptureLeadStatus.SUPERSEDED, updatedAtEpochMillis = now)
                    )
                }
        }
        activityDao.delete(activityId)
    }

    private fun sessionKeyOf(activity: GroupBuyActivity): String =
        CaptureSessionKey.of(
            activity.activityMode,
            activity.merchantId,
            activity.mealDateEpochDay,
            activity.mealSlot,
            activity.bookingKey,
        )

    private fun draftSessionKey(
        draft: GroupBuyActivityDraft,
        mode: GroupBuyActivityMode,
        zone: java.time.ZoneId,
    ): String {
        val date = draft.mealDateEpochDay ?: MealIdentity.mealDateEpochDay(
            draft.openAtEpochMillis, draft.cutoffAtEpochMillis, draft.pickupAtEpochMillis, zone,
        )
        val slot = draft.mealSlot ?: MealIdentity.mealSlot(
            draft.openAtEpochMillis, draft.cutoffAtEpochMillis, draft.pickupAtEpochMillis, zone,
        )
        return CaptureSessionKey.of(mode, draft.merchantId, date, slot, draft.bookingKey)
    }

    /**
     * 关注 / 取消关注：关注态与既有「关注中」处置对齐，取消关注回到未处理；
     * 关注标记随活动身份保留，自动捕获不覆盖。
     */
    suspend fun setFollowed(activityId: String, followed: Boolean): GroupBuyActivity {
        val existing = requireNotNull(activityDao.getById(activityId)) { "开团活动不存在" }
        val disposition = if (followed) {
            GroupBuyDisposition.WATCHING
        } else if (existing.disposition == GroupBuyDisposition.WATCHING) {
            GroupBuyDisposition.PENDING
        } else {
            existing.disposition
        }
        val updated = existing.copy(
            followed = followed,
            disposition = disposition,
            updatedAtEpochMillis = clock.nowEpochMillis(),
        )
        upsertActivity(updated)
        return updated.toActivityDomain()
    }

    /**
     * 设置开团提醒：相对提前分钟数与绝对时刻二选一；绝对时刻非空时优先绝对时刻。
     * 传 null 清空对应覆写，回到全局默认 / 无绝对提醒。
     */
    suspend fun setReminder(
        activityId: String,
        leadMinutes: Int?,
        reminderAtEpochMillis: Long?,
    ): GroupBuyActivity {
        val existing = requireNotNull(activityDao.getById(activityId)) { "开团活动不存在" }
        val updated = existing.copy(
            openLeadMinutesOverride = leadMinutes?.coerceIn(0, 120),
            reminderAtEpochMillis = reminderAtEpochMillis,
            updatedAtEpochMillis = clock.nowEpochMillis(),
        )
        upsertActivity(updated)
        return updated.toActivityDomain()
    }

    /**
     * 到点预告转正：开订时刻已到且仍为待开团的活动，转为正在接单；
     * 活动 id、关注状态与渠道入口原样保留。
     */
    suspend fun promoteDuePreviews(nowMillis: Long): List<GroupBuyActivity> {
        val targets = getAllActivities().filter { activity ->
            !activity.isClosed &&
                activity.bookingState != BookingState.ACCEPTING &&
                activity.openAtEpochMillis != null &&
                activity.openAtEpochMillis!! <= nowMillis
        }
        return targets.map { activity ->
            val updated = activity.copy(
                bookingState = BookingState.ACCEPTING,
                updatedAtEpochMillis = nowMillis,
            )
            upsertActivity(entityOf(updated))
            updated
        }
    }

    /** 持久化系统日历事件 id（同步成功写入；移除事件时传 null）。 */
    suspend fun setCalendarEventId(activityId: String, eventId: String?) {
        val existing = activityDao.getById(activityId) ?: return
        upsertActivity(existing.copy(calendarEventId = eventId, updatedAtEpochMillis = clock.nowEpochMillis()))
    }

    suspend fun listActivitiesForMerchant(merchantId: String): List<GroupBuyActivity> =
        activityDao.listByMerchant(merchantId).toDomainWithLinks()

    /**
     * 按作用域定位未结束活动；[mealDateEpochDay] / [mealSlot] / [bookingKey] 为 null 时不约束该维度。
     * 已停接、已跟团、本期跳过的活动不作为倒计时 / 停接联动的目标。
     */
    /** 今日已截团或已结束的活动列表（供 #238 AI 托管上下文与截团后分流判断）。 */
    suspend fun listTodayClosedOrCutoffActivities(merchantId: String): List<GroupBuyActivity> {
        val zone = clock.zoneId()
        val now = clock.nowEpochMillis()
        val today = clock.today().toEpochDay()
        return activityDao.listByMerchant(merchantId)
            .map { it.toActivityDomain() }
            .filter { activity ->
                val activityDay = activity.mealDateEpochDay
                    ?: activity.openAtEpochMillis?.let {
                        java.time.Instant.ofEpochMilli(it).atZone(zone).toLocalDate().toEpochDay()
                    }
                val isToday = activityDay == today
                val isCutoffPassed = activity.cutoffAtEpochMillis != null && activity.cutoffAtEpochMillis <= now
                isToday && (activity.isClosed || isCutoffPassed)
            }
    }

    suspend fun locateOpenActivities(
        merchantId: String,
        mealDateEpochDay: Long?,
        mealSlot: CampusMealSlot?,
        bookingKey: String?,
    ): List<GroupBuyActivity> {
        val zone = clock.zoneId()
        return activityDao.listByMerchant(merchantId)
            .map { it.toActivityDomain() }
            .filter { activity ->
                !activity.isClosed &&
                    activity.disposition != GroupBuyDisposition.JOINED &&
                    activity.disposition != GroupBuyDisposition.SKIPPED &&
                    scopeMatches(activity, mealDateEpochDay, mealSlot, bookingKey, zone)
            }
    }

    /**
     * 倒计时更新截单时间：仍记为正在接单；人工确认 / 已跟团 / 已跳过的受保护场次不被覆盖，
     * 返回 null 由编排层落待确认线索。
     */
    suspend fun applyCountdownCutoff(
        activityId: String,
        cutoffAtEpochMillis: Long,
    ): GroupBuyActivity? {
        val existing = activityDao.getById(activityId)?.toActivityDomain() ?: return null
        if (existing.isCutoffProtected()) return null
        val updated = existing.copy(
            cutoffAtEpochMillis = cutoffAtEpochMillis,
            cutoffIsEstimated = false,
            timeSource = TimeSource.LOCAL_RULE,
            bookingState = BookingState.ACCEPTING,
            updatedAtEpochMillis = clock.nowEpochMillis(),
        )
        upsertActivity(entityOf(updated))
        return updated
    }

    /**
     * 明确停接联动：唯一定位后关闭该场；已跟团 / 本期跳过的场次不在候选内（见定位过滤）。
     * 自动停接不把活动标为人工编辑。
     */
    suspend fun autoCloseActivity(activityId: String): GroupBuyActivity? {
        val existing = activityDao.getById(activityId)?.toActivityDomain() ?: return null
        if (existing.disposition == GroupBuyDisposition.JOINED ||
            existing.disposition == GroupBuyDisposition.SKIPPED
        ) return null
        val updated = existing.copy(
            isClosed = true,
            bookingState = BookingState.CLOSED,
            updatedAtEpochMillis = clock.nowEpochMillis(),
        )
        upsertActivity(entityOf(updated))
        return updated
    }

    /** 截单时间保护：人工编辑、已跟团 / 本期跳过的场次不被自动倒计时改写。 */
    private fun GroupBuyActivity.isCutoffProtected(): Boolean =
        manuallyEdited ||
            disposition == GroupBuyDisposition.JOINED ||
            disposition == GroupBuyDisposition.SKIPPED

    private fun scopeMatches(
        activity: GroupBuyActivity,
        mealDateEpochDay: Long?,
        mealSlot: CampusMealSlot?,
        bookingKey: String?,
        zone: java.time.ZoneId,
    ): Boolean {
        val activityKey = activity.bookingKey?.takeIf { it.isNotBlank() }
        if (bookingKey != null && activityKey != null && bookingKey != activityKey) return false

        // 线上团购只按商家 + 未结束状态（+ 接龙标识）定位，用餐日与餐段都不参与归场。
        if (activity.activityMode != GroupBuyActivityMode.CAMPUS_GROUP_MEAL) return true

        if (mealDateEpochDay != null) {
            val activityDate = activity.mealDateEpochDay ?: activityDateEpochDay(activity, zone)
            if (activityDate != null && activityDate != mealDateEpochDay) return false
        }
        if (mealSlot != null) {
            val activitySlot = activity.mealSlot ?: MealIdentity.mealSlot(
                activity.openAtEpochMillis, activity.cutoffAtEpochMillis, activity.pickupAtEpochMillis, zone,
            )
            if (activitySlot != null && activitySlot != mealSlot) return false
        }
        return true
    }

    /**
     * 最近一次同场次历史活动：校园团餐无时刻消息沿用上次同场次开团 / 截单 / 取餐时刻。
     */
    suspend fun latestActivityForMerchantInSession(
        merchantId: String,
        session: MealSession,
    ): GroupBuyActivity? {
        val zone = clock.zoneId()
        return listActivitiesForMerchant(merchantId)
            .filter { activity ->
                val anchor = MealSession.anchorOf(activity) ?: return@filter false
                activity.mealSlot != CampusMealSlot.BREAKFAST && MealSession.sessionOf(anchor, zone) == session
            }
            .maxByOrNull { MealSession.anchorOf(it) ?: 0L }
    }

    /**
     * 停接联动：命中「停接 / 截单 / 满员 / 截团」且当日存在该商家未结束活动时，
     * 将这些活动标为已停接；已跟团 / 本期跳过的活动保持原处置不动。不新建活动。
     */
    suspend fun closeOpenActivitiesForMerchantOnDate(
        merchantId: String,
        dateEpochDay: Long,
    ): List<GroupBuyActivity> {
        val zone = clock.zoneId()
        val targets = activityDao.listByMerchant(merchantId)
            .toDomainWithLinks()
            .filter { activity ->
                !activity.isClosed &&
                    activity.disposition != GroupBuyDisposition.JOINED &&
                    activity.disposition != GroupBuyDisposition.SKIPPED &&
                    activityDateEpochDay(activity, zone) == dateEpochDay
            }
        return targets.map { activity ->
            val updated = activity.copy(
                isClosed = true,
                bookingState = BookingState.CLOSED,
                updatedAtEpochMillis = clock.nowEpochMillis(),
            )
            upsertActivity(updated.let { entityOf(it) })
            updated
        }
    }

    /**
     * 自动捕获写入：先按供给形态的作用域软去重；
     * 既有活动若被人工编辑或已是「已跟团 / 本期跳过」，绝不被自动捕获覆盖。
     */
    suspend fun upsertAutoCaptured(draft: GroupBuyActivityDraft): GroupBuyActivity? {
        require(draft.merchantId.trim().isNotEmpty()) { "开团活动必须归属一个商家" }
        val profile = requireNotNull(merchantDao.getMerchantWithRelations(draft.merchantId)) {
            "商家不存在，无法创建开团活动"
        }
        val mode = draft.activityMode ?: GroupBuyActivityMode.fromSupplyMode(profile.merchant.supplyMode)

        // 人工编辑或已有「已跟团 / 本期跳过」处置的同范围活动，任何情况下都不被自动捕获覆盖。
        findProtected(draft, mode)?.let { return it }

        val existing = findMergeable(draft, mode)
        if (existing != null) return mergeCaptured(existing, draft)
        return upsert(draft.copy(autoCaptured = true, activityMode = mode))
    }

    /**
     * 已绑定发团来源的自动写入：作用域与普通自动捕获一致——校园团餐限同场次，
     * 线上团购及常驻外卖按同日合并；群消息可能整天多次补发，不另设时段桶 / 时间窗限制。
     */
    suspend fun upsertWatchCaptured(draft: GroupBuyActivityDraft): GroupBuyActivity? {
        require(draft.merchantId.trim().isNotEmpty()) { "开团活动必须归属一个商家" }
        val profile = requireNotNull(merchantDao.getMerchantWithRelations(draft.merchantId)) {
            "商家不存在，无法创建开团活动"
        }
        val mode = draft.activityMode ?: GroupBuyActivityMode.fromSupplyMode(profile.merchant.supplyMode)

        findProtected(draft, mode)?.let { return it }
        findMergeable(draft, mode)?.let { return mergeCaptured(it, draft) }

        // 该场次曾被用户删除：一次性抑制自动重建，标记命中即释放，不再落活动。
        if (suppressionPort.consumeSuppression(draftSessionKey(draft, mode, clock.zoneId()))) return null

        return upsert(draft.copy(autoCaptured = true, activityMode = mode))
    }

    /**
     * 正式预告自动写入：作用域与发团来源自动捕获一致；预告固定按线上团购形态落库，
     * 确认接单前保持待开团状态；关注状态与提醒设置不被自动捕获覆盖。
     */
    suspend fun upsertPreviewCaptured(draft: GroupBuyActivityDraft): GroupBuyActivity? {
        require(draft.merchantId.trim().isNotEmpty()) { "开团活动必须归属一个商家" }
        findProtected(draft, GroupBuyActivityMode.ONLINE_GROUP_BUY)?.let { return it }
        findMergeable(draft, GroupBuyActivityMode.ONLINE_GROUP_BUY)?.let { return mergeCaptured(it, draft) }
        return upsert(
            draft.copy(
                autoCaptured = true,
                activityMode = GroupBuyActivityMode.ONLINE_GROUP_BUY,
                bookingState = BookingState.UNKNOWN,
            )
        )
    }

    /**
     * 托管合并更新：目标不存在 / 跨商家 / 跨场次作用域返回 null；命中人工保护
     * （manuallyEdited / JOINED / SKIPPED）的既有活动原样返回，不改动手工字段；
     * 其余按场次归并补缺规则合并，模型未回传的时刻不被覆写。
     *
     * 作用域校验不可省：模型可能把明晚的新团指到明午的既有活动上，只校验商家会让
     * 错误 target 直接污染另一场次（覆盖摘要、把取餐点并到别的餐段）。与去重 / 人工保护
     * 共用 [matchesScope]，保证「合并目标」和「归场规则」是同一套判定。
     */
    suspend fun mergeCapturedActivity(targetId: String, draft: GroupBuyActivityDraft): GroupBuyActivity? {
        val existing = activityDao.getById(targetId)?.toDomainWithLinks() ?: return null
        if (existing.merchantId != draft.merchantId) return null
        val mode = draft.activityMode ?: existing.activityMode
        if (!matchesScope(draft, mode, existing, clock.zoneId())) return null
        return mergeCaptured(existing, draft)
    }

    private suspend fun mergeCaptured(existing: GroupBuyActivity, draft: GroupBuyActivityDraft): GroupBuyActivity {
        // 锁定以用户显式编辑（manuallyEdited）或已结束处置为准；缺省 / 旧数据默认 MANUAL
        // 不代表人工手改，不能据此拦截后续精确时刻的合并升级。
        val protectedByUser = existing.manuallyEdited ||
            existing.disposition == GroupBuyDisposition.JOINED ||
            existing.disposition == GroupBuyDisposition.SKIPPED
        if (protectedByUser) return existing
        // 非保护活动：新捕获的明确时刻可补缺；既有推算（模糊）截单时刻可被后续精确截单时刻升级，
        // 但已有明确时刻不被反向覆盖，人工值在上面的保护分支已先行拦截。
        val draftHasPreciseCutoff = draft.cutoffAtEpochMillis != null && !draft.cutoffIsEstimated
        val cutoffUpgraded = existing.cutoffIsEstimated && draftHasPreciseCutoff
        // 两个明确截单时刻并存时取最早截单作为保守值；估算值被明确值单向覆盖。
        val mergedCutoff = when {
            cutoffUpgraded -> draft.cutoffAtEpochMillis
            existing.cutoffAtEpochMillis != null && draft.cutoffAtEpochMillis != null ->
                minOf(existing.cutoffAtEpochMillis, draft.cutoffAtEpochMillis)
            else -> existing.cutoffAtEpochMillis ?: draft.cutoffAtEpochMillis
        }
        val merged = existing.copy(
            channelEntryId = existing.channelEntryId ?: draft.channelEntryId,
            customEntry = existing.customEntry ?: draft.customEntry,
            openAtEpochMillis = existing.openAtEpochMillis ?: draft.openAtEpochMillis,
            cutoffAtEpochMillis = mergedCutoff,
            cutoffIsEstimated = if (cutoffUpgraded) false else {
                existing.cutoffIsEstimated && draft.cutoffIsEstimated
            },
            pickupAtEpochMillis = existing.pickupAtEpochMillis ?: draft.pickupAtEpochMillis,
            summary = existing.summary.ifBlank { draft.summary },
            pickupPointRaw = existing.pickupPointRaw ?: draft.pickupPointRaw,
            // 归场键不含取餐点：同一场不同捕获候选点并集保留，主点不被新候选反向覆盖。
            providedPickupPointIds = (existing.providedPickupPointIds +
                draft.providedPickupPointIds +
                listOfNotNull(draft.pickupPointId))
                .distinct(),
            timeSource = mergeTimeSource(existing.timeSource, draft.timeSource),
            updatedAtEpochMillis = clock.nowEpochMillis(),
        )
        upsertActivity(entityOf(merged))
        syncProvidedPoints(merged.id, merged.providedPickupPointIds, merged.pickupPointId)
        return requireNotNull(activityDao.getById(merged.id)).toDomainWithLinks()
    }

    private suspend fun findProtected(
        draft: GroupBuyActivityDraft,
        mode: GroupBuyActivityMode,
    ): GroupBuyActivity? {
        val zone = clock.zoneId()
        val now = clock.nowEpochMillis()
        val todayEpochDay = clock.today().toEpochDay()
        return activityDao.listByMerchant(draft.merchantId)
            .toDomainWithLinks()
            .firstOrNull { activity ->
                // 线上团购作用域跨天匹配，但已结束（已关单或已过截单）的历史活动绝不能吞掉新一期开团；
                // 仅在同一天内刚刚结单 / 跳过 / 确认收货时做同日防刷保护，次日起一律正常建新团。
                if (mode == GroupBuyActivityMode.ONLINE_GROUP_BUY) {
                    val closedOrEnded = activity.isClosed || isCutoffPassedForPostCutoffSplit(activity, mode, now)
                    if (closedOrEnded) {
                        val activityDay = activityDateEpochDay(activity, zone)
                        val updatedDay = Instant.ofEpochMilli(activity.updatedAtEpochMillis)
                            .atZone(zone).toLocalDate().toEpochDay()
                        val closedSameDay = activityDay == todayEpochDay || updatedDay == todayEpochDay
                        if (!closedSameDay) return@firstOrNull false
                    }
                }
                val protectedByUser = activity.manuallyEdited ||
                    activity.disposition == GroupBuyDisposition.JOINED ||
                    activity.disposition == GroupBuyDisposition.SKIPPED
                val splitAfterCutoff = !activity.isClosed &&
                    isCutoffPassedForPostCutoffSplit(activity, mode, now) &&
                    activity.disposition == GroupBuyDisposition.PENDING
                matchesScope(draft, mode, activity, zone) && protectedByUser && !splitAfterCutoff
            }
    }

    private suspend fun findMergeable(
        draft: GroupBuyActivityDraft,
        mode: GroupBuyActivityMode,
    ): GroupBuyActivity? {
        val zone = clock.zoneId()
        val now = clock.nowEpochMillis()
        return activityDao.listByMerchant(draft.merchantId)
            .toDomainWithLinks()
            .firstOrNull { activity ->
                !activity.isClosed &&
                    !isCutoffPassedForPostCutoffSplit(activity, mode, now) &&
                    matchesScope(draft, mode, activity, zone)
            }
    }

    /** 判定活动是否已过截单：线上团购过截单即不合并；校园团餐仅对截单前创建的活动在截单后分流新场。 */
    private fun isCutoffPassedForPostCutoffSplit(
        activity: GroupBuyActivity,
        mode: GroupBuyActivityMode,
        now: Long,
    ): Boolean {
        val cutoff = activity.cutoffAtEpochMillis ?: return false
        if (cutoff > now) return false
        return mode == GroupBuyActivityMode.ONLINE_GROUP_BUY || activity.createdAtEpochMillis < cutoff
    }

    /** 线上团购进行中：未关闭，且未过截单；截单时刻为空视为仍在接单。 */
    private fun onlineInProgress(activity: GroupBuyActivity, now: Long): Boolean {
        val cutoff = activity.cutoffAtEpochMillis ?: return true
        return cutoff > now
    }

    /**
     * 去重 / 人工保护作用域：校园团餐按「同一商家 + 同一用餐日 + 同一用餐段 + 同一接龙」；
     * 两条独立接龙各持不同 [GroupBuyActivityDraft.bookingKey] 时分别成场，不合并。
     * 线上团购及常驻外卖按「同一商家 + 同一日期」合并。归属含糊（用餐日 / 用餐段为 null）
     * 的旧记录不参与精确归场拦截，保留待人工核实。
     */
    private fun matchesScope(
        draft: GroupBuyActivityDraft,
        mode: GroupBuyActivityMode,
        activity: GroupBuyActivity,
        zone: java.time.ZoneId,
    ): Boolean {
        val draftKey = draft.bookingKey?.takeIf { it.isNotBlank() }
        val activityKey = activity.bookingKey?.takeIf { it.isNotBlank() }
        // 草稿带明确预订标识时，只并入持同一标识的场次；标识缺失的旧活动不被静默归并，留待人工核实。
        if (draftKey != null && draftKey != activityKey) return false

        // 线上团购按「该商家是否有进行中活动」跨天合并，不再要求同一天；
        // 校园团餐仍按同一用餐日归场。
        if (mode == GroupBuyActivityMode.CAMPUS_GROUP_MEAL) {
            val draftDate = draft.mealDateEpochDay ?: MealIdentity.mealDateEpochDay(
                draft.openAtEpochMillis, draft.cutoffAtEpochMillis, draft.pickupAtEpochMillis, zone,
            )
            val activityDate = activity.mealDateEpochDay ?: MealIdentity.mealDateEpochDay(
                activity.openAtEpochMillis, activity.cutoffAtEpochMillis, activity.pickupAtEpochMillis, zone,
            )
            if (draftDate != null && activityDate != null && draftDate != activityDate) return false
            val draftSlot = draft.mealSlot ?: MealIdentity.mealSlot(
                draft.openAtEpochMillis, draft.cutoffAtEpochMillis, draft.pickupAtEpochMillis, zone,
            )
            val activitySlot = activity.mealSlot ?: MealIdentity.mealSlot(
                activity.openAtEpochMillis, activity.cutoffAtEpochMillis, activity.pickupAtEpochMillis, zone,
            )
            if (draftSlot != null && activitySlot != null && draftSlot != activitySlot) return false
        }
        return true
    }

    private fun activityDateEpochDay(activity: GroupBuyActivity, zone: java.time.ZoneId): Long? {
        val anchor = activity.openAtEpochMillis
            ?: activity.cutoffAtEpochMillis ?: activity.pickupAtEpochMillis ?: return null
        return Instant.ofEpochMilli(anchor).atZone(zone).toLocalDate().toEpochDay()
    }

    private fun entityOf(activity: GroupBuyActivity): GroupBuyActivityEntity = GroupBuyActivityEntity(
        id = activity.id,
        merchantId = activity.merchantId,
        activityMode = activity.activityMode,
        channelEntryId = ActivityChannelChoiceCodec.encode(activity.channelChoice),
        openAtEpochMillis = activity.openAtEpochMillis,
        cutoffAtEpochMillis = activity.cutoffAtEpochMillis,
        cutoffIsEstimated = activity.cutoffIsEstimated,
        pickupAtEpochMillis = activity.pickupAtEpochMillis,
        summary = activity.summary,
        isClosed = activity.isClosed,
        disposition = activity.disposition,
        manuallyEdited = activity.manuallyEdited,
        openLeadMinutesOverride = activity.openLeadMinutesOverride,
        cutoffLeadMinutesOverride = activity.cutoffLeadMinutesOverride,
        calendarEventId = activity.calendarEventId,
        tags = ActivityTags.normalize(activity.tags),
        pickupPointId = activity.pickupPointId,
        pickupPointRaw = activity.pickupPointRaw,
        timeSource = activity.timeSource,
        mealDateEpochDay = activity.mealDateEpochDay,
        mealSlot = activity.mealSlot,
        bookingKey = activity.bookingKey,
        bookingState = activity.bookingState,
        followed = activity.followed,
        reminderAtEpochMillis = activity.reminderAtEpochMillis,
        createdAtEpochMillis = activity.createdAtEpochMillis,
        updatedAtEpochMillis = activity.updatedAtEpochMillis,
        actualPickupPointId = activity.actualPickupPointId,
        pickupNote = activity.pickupNote,
    )

    /** 快速记跟团仅选商家时，建活动与选点记忆同一事务提交。 */
    suspend fun quickJoinCampusActivity(
        merchantId: String,
        actualPickupPointId: String?,
        pickupNote: String?,
    ): GroupBuyActivity = database.withTransaction {
        val activity = upsert(GroupBuyActivityDraft(merchantId = merchantId, openAtEpochMillis = clock.nowEpochMillis()))
        joinCampusActivity(activity.id, actualPickupPointId, pickupNote)
    }

    /**
     * 校园团餐极轻「已跟团」：置位已跟团并保持未结束（驱动首页待取餐），
     * 记录可选实选取餐点（校验落在非空提供点集合内）与单行取餐速记，
     * 同步更新对应发团来源的上次选点记忆；不创建任何跟团订单。
     */
    suspend fun joinCampusActivity(
        activityId: String,
        actualPickupPointId: String?,
        pickupNote: String?,
        watchSourceId: String? = null,
    ): GroupBuyActivity = database.withTransaction {
        val existing = requireNotNull(activityDao.getById(activityId)?.toDomainWithLinks()) {
            "开团活动不存在"
        }
        require(existing.activityMode == GroupBuyActivityMode.CAMPUS_GROUP_MEAL) { "线上团购请记录跟团订单" }
        val cleanPointId = actualPickupPointId?.trim()?.takeIf { it.isNotEmpty() }
        val cleanNote = pickupNote?.trim()?.takeIf { it.isNotEmpty() }
        if (cleanPointId != null &&
            existing.offeredPickupPointIds.isNotEmpty() &&
            cleanPointId !in existing.offeredPickupPointIds
        ) {
            throw IllegalArgumentException("实选取餐点不在本场活动提供取餐点范围内")
        }
        val now = clock.nowEpochMillis()
        val updated = existing.copy(
            disposition = GroupBuyDisposition.JOINED,
            isClosed = if (existing.disposition == GroupBuyDisposition.JOINED) existing.isClosed else false,
            manuallyEdited = true,
            actualPickupPointId = cleanPointId,
            pickupNote = cleanNote,
            updatedAtEpochMillis = now,
        )
        upsertActivity(entityOf(updated))
        if (cleanPointId != null) {
            val resolvedSourceId = watchSourceId?.takeIf { it.isNotBlank() }
                ?: watchSourceDao.listForMerchant(existing.merchantId).singleOrNull()?.id
            if (resolvedSourceId != null) {
                watchSourceDao.get(resolvedSourceId)?.let { source ->
                    watchSourceDao.upsert(source.copy(lastPickupPointId = cleanPointId))
                }
            }
        }
        requireNotNull(activityDao.getById(activityId)).toDomainWithLinks()
    }

    /** 校园团餐「已取餐 / 结束」：置为已结束，立即退出首页待取餐。 */
    suspend fun completeCampusActivity(activityId: String): GroupBuyActivity {
        val existing = requireNotNull(activityDao.getById(activityId)) { "开团活动不存在" }
        require(existing.activityMode == GroupBuyActivityMode.CAMPUS_GROUP_MEAL) { "仅校园团餐可标记已取餐" }
        val updated = existing.copy(
            isClosed = true,
            bookingState = BookingState.CLOSED,
            updatedAtEpochMillis = clock.nowEpochMillis(),
        )
        upsertActivity(updated)
        return requireNotNull(activityDao.getById(activityId)).toDomainWithLinks()
    }

    /**
     * 详情页「确认无误」：在不改动阶段派生规则的前提下退出待核实阶段；
     * 置为正在接单并标记人工已核实，缺开订与截单时刻（或仅取餐时刻）时回填创建时刻作为开订时刻。
     */
    suspend fun confirmWithoutEditing(activityId: String): GroupBuyActivity {
        val existing = requireNotNull(activityDao.getById(activityId)) { "开团活动不存在" }
        val now = clock.nowEpochMillis()
        val needsOpenBackfill = existing.openAtEpochMillis == null &&
            (existing.cutoffAtEpochMillis == null || existing.pickupAtEpochMillis != null)
        val updated = existing.copy(
            bookingState = BookingState.ACCEPTING,
            manuallyEdited = true,
            openAtEpochMillis = existing.openAtEpochMillis
                ?: if (needsOpenBackfill) minOf(existing.createdAtEpochMillis, now) else null,
            updatedAtEpochMillis = now,
        )
        upsertActivity(updated)
        return requireNotNull(activityDao.getById(activityId)).toDomainWithLinks()
    }

    /** 某商家同餐段最近已确认的历史活动（排除待核实与已跳过），按用餐日倒序、创建时间倒序排列。 */
    suspend fun listRecentConfirmedByMerchantAndSlot(
        merchantId: String,
        slot: CampusMealSlot,
        limit: Int = 3,
    ): List<GroupBuyActivity> {
        if (limit <= 0) return emptyList()
        val now = clock.nowEpochMillis()
        val zone = clock.zoneId()
        return activityDao.listByMerchant(merchantId)
            .toDomainWithLinks()
            .filter {
                it.mealSlot == slot &&
                    ActivityStageRules.derive(it, now, zone) != ActivityStage.PENDING_VERIFICATION &&
                    it.disposition != GroupBuyDisposition.SKIPPED
            }
            .sortedWith(
                compareByDescending<GroupBuyActivity> { it.mealDateEpochDay ?: Long.MIN_VALUE }
                    .thenByDescending { it.createdAtEpochMillis },
            )
            .take(limit)
    }

    /** 某商家最近已确认的历史活动（跨餐段兜底，排除待核实与已跳过），按用餐日倒序、创建时间倒序排列。 */
    suspend fun listRecentConfirmedByMerchant(
        merchantId: String,
        limit: Int = 3,
    ): List<GroupBuyActivity> {
        if (limit <= 0) return emptyList()
        val now = clock.nowEpochMillis()
        val zone = clock.zoneId()
        return activityDao.listByMerchant(merchantId)
            .toDomainWithLinks()
            .filter {
                ActivityStageRules.derive(it, now, zone) != ActivityStage.PENDING_VERIFICATION &&
                    it.disposition != GroupBuyDisposition.SKIPPED
            }
            .sortedWith(
                compareByDescending<GroupBuyActivity> { it.mealDateEpochDay ?: Long.MIN_VALUE }
                    .thenByDescending { it.createdAtEpochMillis },
            )
            .take(limit)
    }

    /**
     * 解析上次选定的取餐点 id：
     * 1. 若指定 [watchSourceId] 且其 `lastPickupPointId` 非空且匹配 [candidateIds]（或候选集为空），优先返回；
     * 2. 否则回退到该商家最近一次校园团餐活动记录的 `actualPickupPointId`（或兼容旧 `pickupPointId`）。
     */
    suspend fun resolveLastPickedPointId(
        merchantId: String,
        watchSourceId: String?,
        candidateIds: Set<String> = emptySet(),
    ): String? {
        fun matchesCandidate(pointId: String?): String? =
            pointId?.takeIf { it.isNotBlank() }?.takeIf {
                candidateIds.isEmpty() || it in candidateIds
            }

        if (!watchSourceId.isNullOrBlank()) {
            matchesCandidate(watchSourceDao.get(watchSourceId)?.lastPickupPointId)?.let { return it }
        }

        return activityDao.listByMerchant(merchantId)
            .sortedWith(
                compareByDescending<GroupBuyActivityEntity> { it.updatedAtEpochMillis }
                    .thenByDescending { it.createdAtEpochMillis },
            )
            .filter { it.activityMode == GroupBuyActivityMode.CAMPUS_GROUP_MEAL }
            .firstNotNullOfOrNull { entity ->
                matchesCandidate(entity.actualPickupPointId) ?: matchesCandidate(entity.pickupPointId)
            }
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
            bookingState = BookingState.ACCEPTING,
            manuallyEdited = true,
            updatedAtEpochMillis = clock.nowEpochMillis(),
        )
        upsertActivity(updated)
        return requireNotNull(activityDao.getById(activityId)).toDomainWithLinks()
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
        matchTier: MerchantMatchTier? = null,
        candidateMerchantIds: List<String> = emptyList(),
        slots: List<LeadSlot> = emptyList(),
        hitKeyword: String? = null,
        hitOrigin: String? = null,
        hitCategory: String? = null,
    ): CaptureLead {
        val now = clock.nowEpochMillis()
        val cleanedName = candidateMerchantName?.trim()?.takeIf { it.isNotEmpty() }
        val cleanedText = rawText?.trim()?.takeIf { it.isNotEmpty() }
        val pending = leadDao.observePending().first().map { it.toDomain() }

        // #212 同源线索按线程键归并：仅在 PENDING 候选集内，按
        // merchantId + 用餐日 + 餐段 + bookingKey 判定同线程；任一维度有明确取值且不一致即分叉。
        val duplicate = pending.firstOrNull { existing ->
            sameLeadThread(existing, merchantId, cleanedName, slots, cleanedText)
        }
        if (duplicate != null) {
            val merged = duplicate.copy(
                rawText = mergeRawText(duplicate.rawText, cleanedText),
                merchantId = duplicate.merchantId ?: merchantId?.takeIf { it.isNotBlank() },
                candidateMerchantName = duplicate.candidateMerchantName ?: cleanedName,
                matchTier = duplicate.matchTier ?: matchTier,
                candidateMerchantIds = (duplicate.candidateMerchantIds + candidateMerchantIds).distinct(),
                slots = mergeLeadSlots(duplicate.slots, slots),
                hitKeyword = duplicate.hitKeyword ?: hitKeyword,
                hitOrigin = duplicate.hitOrigin ?: hitOrigin,
                hitCategory = duplicate.hitCategory ?: hitCategory,
                updatedAtEpochMillis = now,
            )
            leadDao.upsert(merged.toEntity())
            return merged
        }

        val entity = CaptureLeadEntity(
            id = UUID.randomUUID().toString(),
            source = source,
            rawText = cleanedText,
            imageUri = imageUri,
            merchantId = merchantId?.takeIf { it.isNotBlank() },
            candidateMerchantName = cleanedName,
            matchTier = matchTier,
            candidateMerchantIds = candidateMerchantIds,
            status = CaptureLeadStatus.PENDING,
            slots = slots,
            hitKeyword = hitKeyword,
            hitOrigin = hitOrigin,
            hitCategory = hitCategory,
            createdAtEpochMillis = now,
            updatedAtEpochMillis = now,
        )
        leadDao.upsert(entity)
        return entity.toDomain()
    }

    /**
     * #212 线索线程键：同一未处理（PENDING）线索的归并 / 分叉边界。
     *
     * 候选集已经 [leadDao.observePending] 过滤：CONVERTED / DISCARDED / AUTO_CAPTURED /
     * SUPERSEDED 等已处置线索不参与再次归并。线程键为
     * `merchantId + 用餐日 + 餐段 + bookingKey`：
     * - 身份：任一侧已绑定商家时按 merchantId 归属，不同商家（跨来源）不合并；两侧都未绑定时
     *   才保留候选名归一化后的同名兜底归并；
     * - 用餐日相同（任一侧无场次日期时不约束该维度）；
     * - 餐段：两侧都有明确午 / 晚取值且不一致即分叉，缺省不约束；
     * - bookingKey：取自线索正文（小程序链接 / 接龙 token），两侧都有明确取值且不一致即分叉；
     *   缺省不约束该维度（同日同餐段仍视为同一场）。
     */
    private fun sameLeadThread(
        existing: CaptureLead,
        merchantId: String?,
        cleanedName: String?,
        slots: List<LeadSlot>,
        cleanedText: String?,
    ): Boolean =
        sameLeadIdentity(existing, merchantId, cleanedName) &&
            sameLeadDay(existing.slots, slots) &&
            sameMealSlot(existing.slots, slots) &&
            sameBookingKey(existing.rawText, cleanedText)

    private fun sameLeadIdentity(
        existing: CaptureLead,
        merchantId: String?,
        candidateName: String?,
    ): Boolean {
        val existingMerchant = existing.merchantId
        val incomingMerchant = merchantId?.takeIf { it.isNotBlank() }
        // 任一侧已绑定商家：必须同 merchantId，跨来源 / 跨商家不合并。
        if (existingMerchant != null || incomingMerchant != null) {
            return existingMerchant != null && existingMerchant == incomingMerchant
        }
        val a = normalizeLeadName(existing.candidateMerchantName)
        val b = normalizeLeadName(candidateName)
        return a.isNotEmpty() && a == b
    }

    private fun sameLeadDay(existing: List<LeadSlot>, incoming: List<LeadSlot>): Boolean {
        if (existing.isEmpty() || incoming.isEmpty()) return true
        val existingDays = existing.map { it.dateEpochDay }.toSet()
        return incoming.any { it.dateEpochDay in existingDays }
    }

    private fun sameMealSlot(existingSlots: List<LeadSlot>, incomingSlots: List<LeadSlot>): Boolean {
        val existingSlot = existingSlots.firstNotNullOfOrNull { it.mealSlot }
        val incomingSlot = incomingSlots.firstNotNullOfOrNull { it.mealSlot }
        if (existingSlot != null && incomingSlot != null) return existingSlot == incomingSlot
        return true
    }

    private fun sameBookingKey(existingRawText: String?, incomingText: String?): Boolean {
        val existingKey = BookingIdentityKey.fromText(existingRawText)
        val incomingKey = BookingIdentityKey.fromText(incomingText)
        if (existingKey != null && incomingKey != null) return existingKey == incomingKey
        return true
    }

    private fun normalizeLeadName(raw: String?): String =
        raw?.trim()?.lowercase()?.replace(Regex("\\s+"), "").orEmpty()

    private fun mergeRawText(existing: String?, incoming: String?): String? =
        MessageLineDedupe.mergeDistinct(existing, incoming)

    /** 同一天互补场次合并（如一条给截单、一条给取餐），不同时刻保留为多个场次。 */
    internal fun mergeLeadSlots(existing: List<LeadSlot>, incoming: List<LeadSlot>): List<LeadSlot> {
        val merged = existing.toMutableList()
        incoming.forEach { candidate ->
            val index = merged.indexOfFirst { mergeSlot(it, candidate) != null }
            if (index >= 0) {
                merged[index] = mergeSlot(merged[index], candidate)!!
            } else {
                merged += candidate
            }
        }
        return merged
    }

    private fun mergeSlot(a: LeadSlot, b: LeadSlot): LeadSlot? {
        if (a.dateEpochDay != b.dateEpochDay) return null
        fun conflict(x: Int?, y: Int?): Boolean = x != null && y != null && x != y
        if (conflict(a.openMinuteOfDay, b.openMinuteOfDay)) return null
        if (conflict(a.cutoffMinuteOfDay, b.cutoffMinuteOfDay)) return null
        if (conflict(a.pickupMinuteOfDay, b.pickupMinuteOfDay)) return null
        return LeadSlot(
            dateEpochDay = a.dateEpochDay,
            openMinuteOfDay = a.openMinuteOfDay ?: b.openMinuteOfDay,
            cutoffMinuteOfDay = a.cutoffMinuteOfDay ?: b.cutoffMinuteOfDay,
            pickupMinuteOfDay = a.pickupMinuteOfDay ?: b.pickupMinuteOfDay,
            mealSlot = a.mealSlot ?: b.mealSlot,
            rawText = a.rawText ?: b.rawText,
        )
    }

    private fun CaptureLead.toEntity(): CaptureLeadEntity = CaptureLeadEntity(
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

    /**
     * 自动建 / 并同场成功后，把同身份、同用餐日的待核实线索转为 [CaptureLeadStatus.AUTO_CAPTURED]：
     * 离开收件箱但保留原文 / 附图 / 场次候选作为回溯证据，并记下所归场次 id。
     */
    suspend fun markAutoCaptured(activity: GroupBuyActivity) {
        val now = clock.nowEpochMillis()
        leadDao.observePending().first()
            .filter {
                CaptureSessionKey.leadMatchesActivity(
                    it.merchantId, it.slots, activity, leadActivityId = it.activityId,
                )
            }
            .forEach {
                leadDao.upsert(
                    it.copy(
                        status = CaptureLeadStatus.AUTO_CAPTURED,
                        activityId = activity.id,
                        updatedAtEpochMillis = now,
                    )
                )
            }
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
     * 人工确认停接归属：只关闭所选场次，同商家其他场次与独立接龙保持原状态；
     * 线索记为已处理离开收件箱。所选场次已跟团 / 跳过 / 已停接时拒绝关闭并返回 null。
     */
    suspend fun confirmStopClosure(leadId: String, activityId: String): GroupBuyActivity? {
        val lead = requireNotNull(leadDao.getById(leadId)) { "捕获线索不存在" }
        val closed = groupBuyRepository.autoCloseActivity(activityId) ?: return null
        leadDao.upsert(
            lead.copy(
                status = CaptureLeadStatus.CONVERTED,
                activityId = activityId,
                updatedAtEpochMillis = clock.nowEpochMillis(),
            )
        )
        return closed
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
        val merchant = requireNotNull(merchantDao.getMerchantWithRelations(merchantId)) {
            "商家不存在，无法转化线索"
        }
        // 线索转化是手动开团入口：在这里判供给形态，仓储保持宽松。
        merchant.merchant.supplyMode.requireGroupBuyActivityEntry()
        // 线索语义优先：带取餐 / 自提时刻的按校园团餐转，其余跟随商家供给形态。
        val activityMode = if (lead.slots.any { it.pickupMinuteOfDay != null }) {
            GroupBuyActivityMode.CAMPUS_GROUP_MEAL
        } else {
            GroupBuyActivityMode.fromSupplyMode(merchant.merchant.supplyMode)
        }

        val zone = clock.zoneId()
        val summary = summaryOverride?.trim()?.takeIf { it.isNotEmpty() }
            ?: lead.rawText?.lineSequence()?.firstOrNull()
            ?: lead.candidateMerchantName.orEmpty()

        val created = chosen.map { selection ->
            val slot = selection.slot
            val pickup = slot.pickupMillis(zone)
            val explicitCutoff = slot.cutoffMillis(zone)
            val cutoff = explicitCutoff
                ?: pickup?.minus(GroupBuyTimes.ESTIMATED_CUTOFF_LEAD_MINUTES * 60_000L)
            val cutoffEstimated = explicitCutoff == null && cutoff != null
            // 人工改写过任一字段即固定为人工来源；未改写时沿用解析 / AI 草稿带来的来源，
            // 缺明确截单才记估算。人工锁定的场次后续规则更新与重新捕获不覆盖。
            val timeSource = when {
                selection.manualTimes.isNotEmpty() -> TimeSource.MANUAL
                selection.timeSource != null -> selection.timeSource!!
                cutoffEstimated -> TimeSource.ESTIMATE
                else -> TimeSource.LOCAL_RULE
            }
            groupBuyRepository.upsert(
                GroupBuyActivityDraft(
                    merchantId = merchantId,
                    activityMode = activityMode,
                    openAtEpochMillis = slot.openMillis(zone),
                    cutoffAtEpochMillis = cutoff,
                    cutoffIsEstimated = cutoffEstimated,
                    pickupAtEpochMillis = pickup,
                    summary = summary,
                    mealDateEpochDay = selection.mealDateEpochDay,
                    mealSlot = slot.mealSlot,
                    mealDateResolved = selection.mealDateEpochDay != null,
                    mealSlotResolved = slot.mealSlot != null,
                    bookingState = BookingState.ACCEPTING,
                    timeSource = timeSource,
                    bookingKey = BookingIdentityKey.fromText(lead.rawText),
                    autoCaptured = selection.manualTimes.isEmpty(),
                )
            )
        }

        leadDao.upsert(
            lead.copy(
                merchantId = merchantId,
                status = CaptureLeadStatus.CONVERTED,
                activityId = created.first().id,
                updatedAtEpochMillis = clock.nowEpochMillis(),
            )
        )
        return created
    }
}
