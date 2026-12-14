package com.campuseats.capture

import com.campuseats.storage.BookingRepeat
import com.campuseats.storage.BookingWindowRule
import com.campuseats.storage.ChannelEntryDraft
import com.campuseats.storage.Merchant
import com.campuseats.storage.MerchantDraft
import com.campuseats.storage.MerchantProfile
import com.campuseats.storage.MerchantRepository
import com.campuseats.storage.MerchantStance
import com.campuseats.storage.MerchantSuspectedRuleRepository
import com.campuseats.storage.PickupPoint
import com.campuseats.storage.PickupPointRepository
import com.campuseats.storage.SupplyMode
import com.campuseats.storage.SuspectedRule
import com.campuseats.storage.SuspectedRuleCandidate
import com.campuseats.storage.SuspectedRuleCategory
import com.campuseats.storage.SuspectedRuleStatus
import com.campuseats.storage.WatchSource
import com.campuseats.storage.WatchSourceRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine

/**
 * 一条锁定规则（只读、最高权威，AI 推测不得覆盖或改写）。
 *
 * @param label 规则类别名（发团规律说明 / 预订窗口 / 常用取餐点）。
 * @param text 可读规则文本。
 */
data class LockedRuleEntry(
    val label: String,
    val text: String,
)

/**
 * 商家运行画像双区视图（ADR-0017）：上方锁定规则区 + 下方 AI 推测规律区。
 */
data class MerchantOperatingProfile(
    val merchant: Merchant,
    val lockedRules: List<LockedRuleEntry>,
    val suspectedRules: List<SuspectedRule>,
)

/**
 * 商家运行画像编排：锁定规则读取、推测规律升格 / 屏蔽、双区上下文组装。
 *
 * 锁定规则（手填发团规律说明、预订窗口、常用取餐点）只读参与上下文，永不被提炼结果改写；
 * 本服务不发起任何网络 / 模型调用，增量提炼编排由 #246 接 `mergeCandidates` 接缝落地。
 */
class MerchantOperatingProfileService(
    private val merchants: MerchantRepository,
    private val watchSources: WatchSourceRepository,
    private val suspectedRules: MerchantSuspectedRuleRepository,
    private val pickupPoints: PickupPointRepository,
) {

    /** 双区画像响应式流：锁定规则随商家资料与来源取餐点变化，推测规律仅取 ACTIVE。 */
    fun observeProfile(merchantId: String): Flow<MerchantOperatingProfile> = combine(
        merchants.observeMerchant(merchantId),
        suspectedRules.observeActive(merchantId),
        watchSources.observeAll(),
    ) { profile, active, sources ->
        if (profile == null) {
            emptyProfile(merchantId)
        } else {
            buildProfile(profile, active, sources.filter { it.merchantId == merchantId })
        }
    }

    /** 快照直读：当前双区画像。 */
    suspend fun profile(merchantId: String): MerchantOperatingProfile {
        val profile = merchants.getMerchant(merchantId) ?: return emptyProfile(merchantId)
        val sources = watchSources.listForMerchant(merchantId)
        return buildProfile(profile, suspectedRules.listActive(merchantId), sources)
    }

    /** 生效中推测规律（供 AI 托管 / AI 识图上下文读取）。 */
    suspend fun activeRules(merchantId: String): List<SuspectedRule> =
        suspectedRules.listActive(merchantId)

    /**
     * 划掉屏蔽：把该推测规律置为 `IGNORED`，后续提炼不得复活同文本。
     * 已屏蔽 / 不存在的条目直接忽略，不报错。
     */
    suspend fun ignoreRule(merchantId: String, ruleId: String) {
        suspectedRules.ignore(merchantId, ruleId)
    }

    /**
     * 升格为锁定规则：
     * - 惯用取餐点：命中已有常用取餐点名称 / 别名时，挂到该商家全部来源的常用取餐点；
     *   未命中则把文本追加进发团规律说明；
     * - 其余类别（开截团节奏 / 出摊星期 / 口令与噪音特征）：追加进发团规律说明。
     *
     * 升格后该推测规律移出推测区；锁定字段后续只读，不被 AI 改写。
     */
    suspend fun promoteRule(merchantId: String, ruleId: String) {
        val rule = suspectedRules.get(merchantId, ruleId) ?: return
        if (rule.status != SuspectedRuleStatus.ACTIVE) return

        val profile = merchants.getMerchant(merchantId) ?: return
        val sources = watchSources.listForMerchant(merchantId)
        val matchedPoint = matchPickupPoint(rule, pickupPoints.listAll())
        if (matchedPoint != null) {
            // 命中既有取餐点：写入常用取餐点锁定字段，不再重复追加进发团规律说明。
            attachPointToMerchantSources(sources, matchedPoint.id)
            updateMerchantRuleNote(profile, profile.merchant.ruleNote)
        } else {
            updateMerchantRuleNote(
                profile,
                appendRuleNote(profile.merchant.ruleNote, rule.text),
            )
        }
        suspectedRules.remove(merchantId, ruleId)
    }

    /**
     * #261：编辑并升格锁定——把用户修改后的文案（或选中的常用取餐点）直接写入锁定规则区，
     * 同时将原 AI 推测条目置为 `IGNORED`，确保原误判文案后续提炼不会复活。
     */
    suspend fun editAndPromoteRule(
        merchantId: String,
        ruleId: String,
        editedText: String,
        pickupPointId: String? = null,
    ) {
        val rule = suspectedRules.get(merchantId, ruleId) ?: return
        if (rule.status != SuspectedRuleStatus.ACTIVE) return

        val profile = merchants.getMerchant(merchantId) ?: return
        val sources = watchSources.listForMerchant(merchantId)
        val cleaned = editedText.trim()
        val resolvedPointId = pickupPointId?.takeIf { it.isNotBlank() }
            ?: if (rule.category == SuspectedRuleCategory.PICKUP_POINT && cleaned.isNotEmpty()) {
                matchPickupPoint(rule.copy(text = cleaned), pickupPoints.listAll())?.id
            } else {
                null
            }

        if (resolvedPointId != null && sources.isNotEmpty()) {
            attachPointToMerchantSources(sources, resolvedPointId)
            updateMerchantRuleNote(profile, profile.merchant.ruleNote)
        } else {
            val textToLock = cleaned.ifEmpty { rule.text }
            updateMerchantRuleNote(
                profile,
                appendRuleNote(profile.merchant.ruleNote, textToLock),
            )
        }
        // 原推测条目保留为 IGNORED，防止后续增量提炼复活旧的误判表述。
        suspectedRules.ignore(merchantId, ruleId)
    }

    /**
     * #246 编排层写入接缝：确定性合并增量提炼候选（屏蔽防复活 / 去重 / 水位线刷新），
     * 本服务不直接构造推测规律行。
     */
    suspend fun mergeCandidates(
        merchantId: String,
        candidates: List<SuspectedRuleCandidate>,
    ): List<SuspectedRule> = suspectedRules.mergeCandidates(merchantId, candidates)

    /**
     * 组装 AI 托管 / AI 识图共用的双区上下文文本：锁定规则在前并标注最高优先级，
     * 生效中推测规律在后；离线 / 未配置大模型时本方法仍可纯本地读取，不报错。
     */
    suspend fun buildContextText(merchantId: String): String = buildContextText(profile(merchantId))

    /** 纯函数版上下文组装，便于单测直接喂画像快照。 */
    fun buildContextText(snapshot: MerchantOperatingProfile): String {
        val lockedLines = snapshot.lockedRules.map { entry -> "· ${entry.label}：${entry.text}" }
        val suspectedByCategory = snapshot.suspectedRules.groupBy { it.category }
        val suspectedLines = SuspectedRuleCategory.entries.mapNotNull { category ->
            val rules = suspectedByCategory[category].orEmpty()
            if (rules.isEmpty()) return@mapNotNull null
            "· ${category.displayName}：" + rules.joinToString("、") { it.text }
        }

        return buildString {
            append("【锁定规则（最高权威，AI 不得覆盖或改写；推测规律与之冲突时以锁定规则为准）】\n")
            if (lockedLines.isEmpty()) {
                append("· 无\n")
            } else {
                lockedLines.forEach { append(it).append("\n") }
            }
            append("\n【AI 推测规律（仅供参考，可能被锁定规则修正）】\n")
            if (suspectedLines.isEmpty()) {
                append("· 无\n")
            } else {
                suspectedLines.forEach { append(it).append("\n") }
            }
        }.trimEnd()
    }

    private suspend fun buildProfile(
        profile: MerchantProfile,
        active: List<SuspectedRule>,
        sources: List<WatchSource>,
    ): MerchantOperatingProfile {
        val locked = mutableListOf<LockedRuleEntry>()
        profile.merchant.ruleNote?.trim()?.takeIf { it.isNotEmpty() }?.let {
            locked += LockedRuleEntry("发团规律说明", it)
        }
        formatBookingWindowRules(profile.merchant).let { text ->
            if (text.isNotEmpty()) locked += LockedRuleEntry("预订窗口", text)
        }
        formatPickupPoints(resolvePoints(sources)).let { text ->
            if (text.isNotEmpty()) locked += LockedRuleEntry("常用取餐点", text)
        }
        return MerchantOperatingProfile(
            merchant = profile.merchant,
            lockedRules = locked,
            suspectedRules = active,
        )
    }

    private suspend fun resolvePoints(sources: List<WatchSource>): List<PickupPoint> =
        sources.flatMap { watchSources.listSupportedPoints(it.id) }
            .distinctBy { it.id }

    private fun emptyProfile(merchantId: String): MerchantOperatingProfile = MerchantOperatingProfile(
        merchant = Merchant(
            id = merchantId,
            name = "",
            aliases = emptyList(),
            supplyMode = SupplyMode.ONLINE_BAKERY,
            stance = MerchantStance.TO_EXPLORE,
            noteUrl = null,
            notes = null,
            ruleNote = null,
            isArchived = false,
            deletedAtEpochMillis = null,
            createdAtEpochMillis = 0L,
            updatedAtEpochMillis = 0L,
        ),
        lockedRules = emptyList(),
        suspectedRules = emptyList(),
    )

    private fun formatBookingWindowRules(merchant: Merchant): String {
        val rules = merchant.bookingWindowRules
        if (rules.isEmpty()) return ""
        return rules.joinToString("；") { rule ->
            val slotName = rule.slot.displayName
            val open = MealBookingWindowFormat.minute(rule.openMinuteOfDay)
            val cutoff = MealBookingWindowFormat.minute(rule.cutoffMinuteOfDay)
            val repeat = repeatLabel(rule)
            buildString {
                append(slotName)
                if (repeat.isNotEmpty()) append("（").append(repeat).append("）")
                append("：")
                if (open != null) append("当天 ").append(open).append(" 开订")
                if (cutoff != null) {
                    if (open != null) append("、")
                    append(cutoff).append(" 截单")
                }
                if (rule.openDayOffset > 0) append("（提前 ${rule.openDayOffset} 天开订）")
            }
        }
    }

    private fun repeatLabel(rule: BookingWindowRule): String = when (rule.repeat) {
        BookingRepeat.DAILY -> "每天"
        BookingRepeat.WEEKLY -> "周" + rule.weekDays.joinToString("/") { weekdayName(it) }
        BookingRepeat.MONTHLY -> "每月 " + rule.monthDays.joinToString("/") + " 号"
    }

    private fun weekdayName(isoDay: Int): String = when (isoDay) {
        1 -> "一"
        2 -> "二"
        3 -> "三"
        4 -> "四"
        5 -> "五"
        6 -> "六"
        7 -> "日"
        else -> "?"
    }

    private fun formatPickupPoints(points: List<PickupPoint>): String =
        points.joinToString("、") { it.name }

    /** 推测取餐点文本命中已有取餐点（名称 / 别名归一化包含匹配）。 */
    private fun matchPickupPoint(rule: SuspectedRule, allPoints: List<PickupPoint>): PickupPoint? {
        if (rule.category != SuspectedRuleCategory.PICKUP_POINT) return null
        val needle = normalize(rule.text)
        if (needle.isEmpty()) return null
        return allPoints.firstOrNull { point ->
            normalize(point.name) == needle ||
                point.aliases.any { normalize(it) == needle } ||
                normalize(point.name).contains(needle) ||
                point.aliases.any { normalize(it).contains(needle) }
        }
    }

    private suspend fun attachPointToMerchantSources(sources: List<WatchSource>, pointId: String) {
        sources.forEach { source ->
            val nextIds = (source.pickupPointIds + pointId).distinct()
            watchSources.replaceSupportedPointIds(source.id, nextIds)
        }
    }

    private suspend fun updateMerchantRuleNote(profile: MerchantProfile, ruleNote: String?) {
        merchants.updateMerchant(
            MerchantDraft(
                id = profile.merchant.id,
                name = profile.merchant.name,
                aliases = profile.merchant.aliases,
                supplyMode = profile.merchant.supplyMode,
                stance = profile.merchant.stance,
                schedule = profile.merchant.schedule,
                noteUrl = profile.merchant.noteUrl,
                notes = profile.merchant.notes,
                ruleNote = ruleNote,
                bookingWindowRules = profile.merchant.bookingWindowRules,
                groupIds = profile.groups.map { it.id }.toSet(),
                channels = profile.channels.map { entry ->
                    ChannelEntryDraft(
                        id = entry.id,
                        platform = entry.platform,
                        label = entry.label,
                        rawTarget = entry.rawTarget,
                        isPreferred = entry.isPreferred,
                    )
                },
            ),
        )
    }

    private fun appendRuleNote(existing: String?, ruleText: String): String? {
        val cleaned = ruleText.trim()
        if (cleaned.isEmpty()) return existing
        val current = existing?.trim().orEmpty()
        if (current.isEmpty()) return cleaned
        if (current.split('\n').any { it.trim().equals(cleaned, ignoreCase = true) }) return existing
        return "$current\n$cleaned"
    }

    private fun normalize(text: String): String =
        text.trim().lowercase().replace(Regex("\\s+"), "")
}

private object MealBookingWindowFormat {
    fun minute(minute: Int?): String? =
        minute?.let { "%02d:%02d".format(it / 60, it % 60) }
}
