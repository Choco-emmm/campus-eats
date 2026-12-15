package com.campuseats.storage

import androidx.room.withTransaction
import com.campuseats.core.Clock
import com.campuseats.storage.db.CampusEatsDatabase
import com.campuseats.storage.db.ChannelEntryEntity
import com.campuseats.storage.db.CustomGroupEntity
import com.campuseats.storage.db.MerchantEntity
import com.campuseats.storage.db.MerchantGroupCrossRef
import com.campuseats.storage.db.MerchantPickupPointEntity
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import java.util.UUID

/** 草稿规则优先；为空时退回旧午 / 晚窗口兼容转换。 */
private fun MerchantDraft.draftBookingRules(): List<BookingWindowRule> =
    bookingWindowRules.ifEmpty { legacyRules(lunchBookingWindow, dinnerBookingWindow) }

class MerchantRepository(
    private val database: CampusEatsDatabase,
    private val clock: Clock,
) {
    private val merchantDao = database.merchantDao()
    private val groupDao = database.customGroupDao()
    private val merchantPickupPointDao = database.merchantPickupPointDao()

    private fun MerchantProfile.withDefaultPickupPointIds(pointIds: List<String>): MerchantProfile =
        copy(merchant = merchant.copy(defaultPickupPointIds = pointIds))

    /**
     * 存在即更新、否则插入：商家是渠道入口 / 发团来源 / 开团活动 / 跟团订单等子表的
     * 级联父表，不能用 REPLACE 先删父行，否则会级联清空这些子表。
     */
    suspend fun upsertMerchantEntity(entity: MerchantEntity) {
        if (merchantDao.merchantExists(entity.id)) {
            merchantDao.updateMerchant(entity)
        } else {
            merchantDao.insertMerchant(entity)
        }
    }

    fun observeMerchant(merchantId: String): Flow<MerchantProfile?> {
        return combine(
            merchantDao.observeMerchantById(merchantId),
            merchantPickupPointDao.observeAll(),
        ) { profile, allDefaults ->
            profile?.let {
                val defaultIds = allDefaults
                    .filter { row -> row.merchantId == merchantId }
                    .map { row -> row.pickupPointId }
                it.toDomain().withDefaultPickupPointIds(defaultIds)
            }
        }
    }

    /** 快照直读：需要当前一份商家资料时用，不订阅后续变更；返回 null 表示未收录。 */
    suspend fun getMerchant(merchantId: String): MerchantProfile? =
        merchantDao.getMerchantWithRelations(merchantId)?.let { profile ->
            val defaultIds = merchantPickupPointDao.listPointIdsForMerchant(merchantId)
            profile.toDomain().withDefaultPickupPointIds(defaultIds)
        }

    fun observeMerchants(filter: MerchantFilter = MerchantFilter()): Flow<List<MerchantProfile>> {
        return observeAllMerchants().map { profiles ->
            profiles.filter { profile -> matchesFilter(profile, filter) }
        }
    }

    /**
     * 未做筛选的全部在册商家（**含已归档，排除已删除**）。
     *
     * 给「筛选控件与列表由同一份 filter 快照推导」的 UI 用：先取全量，再在 UI 侧用
     * [filterMerchants] 同步套用当前筛选。
     */
    fun observeAllMerchants(): Flow<List<MerchantProfile>> {
        return combine(
            merchantDao.observeAllActiveMerchants(),
            merchantPickupPointDao.observeAll(),
        ) { rows, allDefaults ->
            val defaultsByMerchant = allDefaults.groupBy { it.merchantId }
            rows.map { row ->
                val defaultIds = defaultsByMerchant[row.merchant.id].orEmpty().map { it.pickupPointId }
                row.toDomain().withDefaultPickupPointIds(defaultIds)
            }
        }
    }

    /**
     * 把当前筛选同步应用到已加载的列表。
     *
     * 与 [observeMerchants] 共用同一套 [matchesFilter] 判定，供 UI 在同一帧内由
     * 「已加载商家 + 当前筛选」推导可见列表：筛选控件与列表内容永远来自同一个 filter 快照，
     * 不会再出现 Chip 已选中、列表仍是上一次筛选结果的竞态（#165 / #178）。
     */
    fun filterMerchants(
        profiles: List<MerchantProfile>,
        filter: MerchantFilter,
    ): List<MerchantProfile> = profiles.filter { matchesFilter(it, filter) }

    /**
     * 历史回看用的商家名称索引：包含已归档商家（历史开团活动 / 跟团订单 / 用餐记录 /
     * 囤货条目仍需按原商家展示），但排除已删除商家。业务候选池请继续用 [observeMerchants]
     * 的默认筛选，不要把这个索引当成可选商家来源。
     */
    fun observeMerchantNameIndex(): Flow<Map<String, String>> {
        return merchantDao.observeAllActiveMerchants().map { rows ->
            rows.associate { it.merchant.id to it.merchant.name }
        }
    }

    fun observeGroups(): Flow<List<CustomGroup>> {
        return groupDao.observeAllGroups().map { list -> list.map { it.toDomain() } }
    }

    suspend fun createGroup(name: String): CustomGroup {
        val cleaned = name.trim()
        require(cleaned.isNotEmpty()) { "分组名称不能为空" }
        require(groupDao.getByName(cleaned) == null) { "已存在同名分组：$cleaned" }

        val entity = CustomGroupEntity(
            id = UUID.randomUUID().toString(),
            name = cleaned,
            sortOrder = groupDao.maxSortOrder() + 1,
            createdAtEpochMillis = clock.nowEpochMillis(),
        )
        groupDao.insertGroup(entity)
        return entity.toDomain()
    }

    suspend fun renameGroup(groupId: String, newName: String): CustomGroup {
        val cleaned = newName.trim()
        require(cleaned.isNotEmpty()) { "分组名称不能为空" }
        val existing = requireNotNull(groupDao.getById(groupId)) { "分组不存在" }
        val conflict = groupDao.getByName(cleaned)
        require(conflict == null || conflict.id == groupId) { "已存在同名分组：$cleaned" }

        val updated = existing.copy(name = cleaned)
        groupDao.updateGroup(updated)
        return updated.toDomain()
    }

    suspend fun deleteGroup(groupId: String) {
        groupDao.deleteGroup(groupId)
    }

    suspend fun updateMerchant(draft: MerchantDraft): MerchantProfile {
        val merchantId = requireNotNull(draft.id?.takeIf { it.isNotBlank() }) { "更新商家需要提供 ID" }
        val existing = requireNotNull(merchantDao.getMerchantWithRelations(merchantId)) { "商家不存在" }

        val cleanedName = draft.name.trim()
        require(cleanedName.isNotEmpty()) { "商家名称不能为空" }

        val validChannels = normalizeChannels(draft.channels)

        val now = clock.nowEpochMillis()
        val cleanedAliases = normalizeAliases(draft.aliases)
        val cleanedNoteUrl = draft.noteUrl?.trim()?.takeIf { it.isNotEmpty() }
        val cleanedNotes = draft.notes?.trim()?.takeIf { it.isNotEmpty() }
        // 发团规律说明：草稿为 null 时沿用既有值（捕获链路只改其他字段时不清空）；空串清空。
        val cleanedRuleNote = draft.ruleNote?.trim()?.takeIf { it.isNotEmpty() }
            ?: existing.merchant.ruleNote

        val incomingRules = draft.draftBookingRules()
        val existingRules = existing.toDomain().merchant.bookingWindowRules
        // 草稿按餐段替换：未覆盖餐段的既有规则保留；草稿整体为空时原样保留。
        val mergedRules = if (incomingRules.isEmpty()) {
            existingRules
        } else {
            val incomingSlots = incomingRules.map { it.slot }.toSet()
            existingRules.filterNot { it.slot in incomingSlots } + incomingRules
        }
        val updatedEntity = existing.merchant.copy(
            name = cleanedName,
            aliases = cleanedAliases,
            supplyMode = draft.supplyMode,
            stance = draft.stance,
            schedule = draft.schedule ?: existing.merchant.schedule,
            noteUrl = cleanedNoteUrl,
            notes = cleanedNotes,
            ruleNote = cleanedRuleNote,
            lunchBookingWindow = BookingWindowRulesEnvelope(mergedRules),
            dinnerBookingWindow = null,
            updatedAtEpochMillis = now,
        )

        val channelEntities = validChannels.mapIndexed { index, ch ->
            ChannelEntryEntity(
                id = ch.id?.takeIf { it.isNotBlank() } ?: UUID.randomUUID().toString(),
                merchantId = merchantId,
                platform = ch.platform,
                label = ch.label.trim().ifEmpty { ch.platform.displayName },
                rawTarget = ch.rawTarget.trim(),
                isPreferred = ch.isPreferred,
                createdAtEpochMillis = now + index,
            )
        }

        database.withTransaction {
            merchantDao.updateMerchant(updatedEntity)
            merchantDao.deleteChannelsForMerchant(merchantId)
            merchantDao.insertChannels(channelEntities)
            merchantDao.deleteGroupCrossRefsForMerchant(merchantId)
            if (draft.groupIds.isNotEmpty()) {
                merchantDao.insertGroupCrossRefs(
                    draft.groupIds.map { groupId -> MerchantGroupCrossRef(merchantId, groupId) }
                )
            }
        }

        return requireNotNull(getMerchant(merchantId))
    }

    /** 独立更新商家「发团规律说明」（锁定规则，供 AI 托管、AI 识图与智能配置参考）；传空白清空。 */
    suspend fun updateRuleNote(merchantId: String, ruleNote: String?): MerchantProfile? {
        val existing = merchantDao.getMerchantWithRelations(merchantId)?.merchant ?: return null
        val cleaned = ruleNote?.trim()?.takeIf { it.isNotEmpty() }
        merchantDao.updateMerchant(
            existing.copy(
                ruleNote = cleaned,
                updatedAtEpochMillis = clock.nowEpochMillis(),
            ),
        )
        return getMerchant(merchantId)
    }

    /**
     * 整体替换商家默认常用取餐点（去重并保留顺序）；
     * 删除旧关联与写入新关联在同一事务内完成，不影响商家其他锁定规则或子表。
     */
    suspend fun replaceDefaultPickupPointIds(merchantId: String, pointIds: List<String>) {
        require(merchantDao.merchantExists(merchantId)) { "商家不存在" }
        val cleaned = pointIds.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        database.withTransaction {
            merchantPickupPointDao.deleteForMerchant(merchantId)
            if (cleaned.isNotEmpty()) {
                merchantPickupPointDao.insertAll(
                    cleaned.mapIndexed { index, pointId ->
                        MerchantPickupPointEntity(
                            merchantId = merchantId,
                            pickupPointId = pointId,
                            sortOrder = index,
                        )
                    },
                )
            }
        }
    }

    suspend fun updateStance(merchantId: String, stance: MerchantStance) {
        val existing = requireNotNull(merchantDao.getMerchantWithRelations(merchantId)) { "商家不存在" }
        merchantDao.updateMerchant(
            existing.merchant.copy(
                stance = stance,
                updatedAtEpochMillis = clock.nowEpochMillis(),
            )
        )
    }

    /**
     * 「今天出摊了」：把临时出摊商家的在场标记写入今天的 epochDay；纯函数按天比较，
     * 次日标记日早于今天即自动失效，无需清理任务。常驻商家调用本方法不改变在场结果。
     */
    suspend fun markOpenToday(merchantId: String) {
        val existing = requireNotNull(merchantDao.getMerchantWithRelations(merchantId)) { "商家不存在" }
        val todayEpochDay = clock.today().toEpochDay().toInt()
        merchantDao.updateMerchant(
            existing.merchant.copy(
                openOnEpochDay = todayEpochDay,
                updatedAtEpochMillis = clock.nowEpochMillis(),
            )
        )
    }

    suspend fun setArchived(merchantId: String, archived: Boolean) {
        val existing = requireNotNull(merchantDao.getMerchantWithRelations(merchantId)) { "商家不存在" }
        merchantDao.updateMerchant(
            existing.merchant.copy(
                isArchived = archived,
                updatedAtEpochMillis = clock.nowEpochMillis(),
            )
        )
    }

    /**
     * 单独配置或清空某一餐段的常用预订窗口。[window] 未配置（空窗口）即清空该餐段规则；
     * 不动其他餐段规则与商家名称、别名、渠道等字段。
     */
    suspend fun updateBookingWindow(
        merchantId: String,
        slot: CampusMealSlot,
        window: MealBookingWindow,
    ) {
        val existing = requireNotNull(merchantDao.getMerchantWithRelations(merchantId)) { "商家不存在" }
        val existingRules = existing.toDomain().merchant.bookingWindowRules
        val nextRules = if (window.isConfigured) {
            existingRules.filterNot { it.slot == slot } +
                window.toRule(slot, UUID.randomUUID().toString())
        } else {
            existingRules.filterNot { it.slot == slot }
        }
        val updated = existing.merchant.copy(
            lunchBookingWindow = BookingWindowRulesEnvelope(nextRules),
            dinnerBookingWindow = null,
            updatedAtEpochMillis = clock.nowEpochMillis(),
        )
        merchantDao.updateMerchant(updated)
    }

    /** 整组替换常用预订窗口规则；规则由编辑表单增 / 改 / 删后整体回写。 */
    suspend fun updateBookingWindowRules(merchantId: String, rules: List<BookingWindowRule>) {
        val existing = requireNotNull(merchantDao.getMerchantWithRelations(merchantId)) { "商家不存在" }
        val updated = existing.merchant.copy(
            lunchBookingWindow = BookingWindowRulesEnvelope(rules),
            dinnerBookingWindow = null,
            updatedAtEpochMillis = clock.nowEpochMillis(),
        )
        merchantDao.updateMerchant(updated)
    }

    suspend fun softDeleteMerchant(merchantId: String) {
        val existing = requireNotNull(merchantDao.getMerchantWithRelations(merchantId)) { "商家不存在" }
        val now = clock.nowEpochMillis()
        merchantDao.updateMerchant(
            existing.merchant.copy(
                deletedAtEpochMillis = now,
                updatedAtEpochMillis = now,
            )
        )
    }

    suspend fun restoreMerchant(merchantId: String) {
        val existing = requireNotNull(merchantDao.getMerchantWithRelations(merchantId)) { "商家不存在" }
        merchantDao.updateMerchant(
            existing.merchant.copy(
                deletedAtEpochMillis = null,
                updatedAtEpochMillis = clock.nowEpochMillis(),
            )
        )
    }

    suspend fun permanentlyDeleteMerchant(merchantId: String) {
        merchantDao.hardDeleteMerchant(merchantId)
    }

    suspend fun createMerchant(draft: MerchantDraft): MerchantProfile {
        val cleanedName = draft.name.trim()
        require(cleanedName.isNotEmpty()) { "商家名称不能为空" }

        val validChannels = normalizeChannels(draft.channels)

        val now = clock.nowEpochMillis()
        val merchantId = draft.id?.takeIf { it.isNotBlank() } ?: UUID.randomUUID().toString()
        val cleanedAliases = normalizeAliases(draft.aliases)
        val cleanedNoteUrl = draft.noteUrl?.trim()?.takeIf { it.isNotEmpty() }
        val cleanedNotes = draft.notes?.trim()?.takeIf { it.isNotEmpty() }
        val cleanedRuleNote = draft.ruleNote?.trim()?.takeIf { it.isNotEmpty() }

        val merchantEntity = MerchantEntity(
            id = merchantId,
            name = cleanedName,
            aliases = cleanedAliases,
            supplyMode = draft.supplyMode,
            stance = draft.stance,
            noteUrl = cleanedNoteUrl,
            notes = cleanedNotes,
            ruleNote = cleanedRuleNote,
            lunchBookingWindow = BookingWindowRulesEnvelope(draft.draftBookingRules()),
            dinnerBookingWindow = null,
            schedule = draft.schedule ?: MerchantSchedule.PERMANENT,
            openOnEpochDay = null,
            isArchived = false,
            deletedAtEpochMillis = null,
            createdAtEpochMillis = now,
            updatedAtEpochMillis = now,
        )

        val channelEntities = validChannels.mapIndexed { index, ch ->
            ChannelEntryEntity(
                id = ch.id?.takeIf { it.isNotBlank() } ?: UUID.randomUUID().toString(),
                merchantId = merchantId,
                platform = ch.platform,
                label = ch.label.trim().ifEmpty { ch.platform.displayName },
                rawTarget = ch.rawTarget.trim(),
                isPreferred = ch.isPreferred,
                createdAtEpochMillis = now + index,
            )
        }

        database.withTransaction {
            upsertMerchantEntity(merchantEntity)
            merchantDao.deleteChannelsForMerchant(merchantId)
            merchantDao.insertChannels(channelEntities)
            merchantDao.deleteGroupCrossRefsForMerchant(merchantId)
            if (draft.groupIds.isNotEmpty()) {
                merchantDao.insertGroupCrossRefs(
                    draft.groupIds.map { groupId -> MerchantGroupCrossRef(merchantId, groupId) }
                )
            }
        }

        return requireNotNull(getMerchant(merchantId))
    }

    /**
     * 极简快建：只收名称 + 供给形态，先建档再在详情里补渠道入口。
     * 供「选择器面板内 3 秒新建商家」与收藏截图批量导入复用。
     */
    suspend fun createQuickMerchant(
        name: String,
        supplyMode: SupplyMode,
        stance: MerchantStance = MerchantStance.TO_EXPLORE,
    ): MerchantProfile {
        val cleanedName = name.trim()
        require(cleanedName.isNotEmpty()) { "商家名称不能为空" }
        val now = clock.nowEpochMillis()
        val merchantId = UUID.randomUUID().toString()
        val entity = MerchantEntity(
            id = merchantId,
            name = cleanedName,
            aliases = emptyList(),
            supplyMode = supplyMode,
            stance = stance,
            noteUrl = null,
            notes = null,
            ruleNote = null,
            lunchBookingWindow = null,
            dinnerBookingWindow = null,
            schedule = MerchantSchedule.PERMANENT,
            openOnEpochDay = null,
            isArchived = false,
            deletedAtEpochMillis = null,
            createdAtEpochMillis = now,
            updatedAtEpochMillis = now,
        )
        database.withTransaction {
            upsertMerchantEntity(entity)
        }
        return requireNotNull(getMerchant(merchantId))
    }

    private fun normalizeAliases(aliases: List<String>): List<String> {
        val seen = LinkedHashSet<String>()
        for (raw in aliases) {
            val trimmed = raw.trim()
            if (trimmed.isNotEmpty()) {
                seen.add(trimmed)
            }
        }
        return seen.toList()
    }

    private fun normalizeChannels(channels: List<ChannelEntryDraft>): List<ChannelEntryDraft> {
        val nonBlank = channels.filter { it.rawTarget.isNotBlank() }
        if (nonBlank.isEmpty()) return emptyList()
        val firstPreferredIndex = nonBlank.indexOfFirst { it.isPreferred }.let { if (it >= 0) it else 0 }
        return nonBlank.mapIndexed { index, item ->
            item.copy(isPreferred = index == firstPreferredIndex)
        }
    }

    private fun matchesFilter(profile: MerchantProfile, filter: MerchantFilter): Boolean {
        if (!filter.includeArchived && profile.merchant.isArchived) return false
        if (filter.supplyMode != null && profile.merchant.supplyMode != filter.supplyMode) return false
        if (filter.stance != null && profile.merchant.stance != filter.stance) return false
        if (filter.groupId != null && profile.groups.none { it.id == filter.groupId }) return false
        val q = filter.query.trim()
        if (q.isNotEmpty()) {
            val hitName = profile.merchant.name.contains(q, ignoreCase = true)
            val hitAlias = profile.merchant.aliases.any { it.contains(q, ignoreCase = true) }
            if (!hitName && !hitAlias) return false
        }
        return true
    }
}
