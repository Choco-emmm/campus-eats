package com.campuseats.taste

import com.campuseats.core.ByokConfigResolver
import com.campuseats.core.Clock
import com.campuseats.core.Money
import com.campuseats.parser.L2ParserClient
import com.campuseats.parser.ParseInput
import com.campuseats.parser.SecretStore
import com.campuseats.storage.AiInferredProfile
import com.campuseats.storage.MealRecord
import com.campuseats.storage.MealRecordRepository
import com.campuseats.storage.MerchantRepository
import com.campuseats.storage.TasteProfile
import com.campuseats.storage.TasteProfileRepository
import com.campuseats.storage.UserPreferencesRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first

/** 画像页所需的本地视图模型：画像、实时统计快照与冷启动 / 水位线判断。 */
data class TasteDashboard(
    val profile: TasteProfile,
    val stats: TasteStatsSnapshot,
    val gate: DistillGate,
)

/** 提炼结果：失败时保留原画像，由界面给出克制提示。 */
sealed interface DistillOutcome {
    data object SkippedColdStart : DistillOutcome
    data object NotConfigured : DistillOutcome
    data object Success : DistillOutcome
    data class Failed(val message: String) : DistillOutcome
}

/**
 * 饮食偏好编排：本地统计、冷启动 / 水位线判断、前台触发的增量提炼与三区合并。
 * 不发起任何后台静默调用；提炼只在用户手动确认或点击「立即更新」时发生。
 */
class TasteProfileService(
    private val profileRepository: TasteProfileRepository,
    private val mealRecordRepository: MealRecordRepository,
    private val merchantRepository: MerchantRepository,
    private val preferences: UserPreferencesRepository,
    private val secretStore: SecretStore,
    private val l2Client: L2ParserClient,
    private val clock: Clock,
    private val statsCalculator: TasteStatsCalculator = TasteStatsCalculator(clock),
    private val merger: TasteProfileMerger = TasteProfileMerger(),
) {
    private val configResolver = ByokConfigResolver(preferences, secretStore)

    fun observeDashboard(): Flow<TasteDashboard> = combine(
        profileRepository.observeProfile(),
        mealRecordRepository.observeAllRecords(),
        merchantRepository.observeMerchants(),
    ) { profile, records, merchants ->
        val nameById = merchants.associate { it.merchant.id to it.merchant.name }
        val validCount = records.count { !it.excludeFromTasteProfile && it.isAssigned }
        val stats = statsCalculator.compute(records) { nameById[it] }
        val gate = TasteDistillGate.evaluate(validCount, profile.aiInferred, clock.nowEpochMillis())
        TasteDashboard(profile = profile, stats = stats, gate = gate)
    }

    /** 用户在前台触发的增量提炼；冷启动或未配置 BYOK 时不发起网络请求。 */
    suspend fun distill(): DistillOutcome {
        val profile = profileRepository.profile()
        val records = mealRecordRepository.allRecords()
        val valid = records.filter { !it.excludeFromTasteProfile && it.isAssigned }
        val gate = TasteDistillGate.evaluate(valid.size, profile.aiInferred, clock.nowEpochMillis())
        if (gate.coldStart) return DistillOutcome.SkippedColdStart

        val config = currentConfig()
        if (!config.isConfigured) return DistillOutcome.NotConfigured

        val merchants = merchantRepository.observeMerchants().first()
        val includeNotes = preferences.observePreferences().first().aiIncludeMerchantNotes
        val nameById = merchants.associate { it.merchant.id to it.merchant.name }
        val stats = statsCalculator.compute(records) { nameById[it] }
        val undistilled = undistilledRecords(valid, profile.aiInferred)

        val merchantNotesSection = if (includeNotes) {
            val referencedIds = valid.mapNotNull { it.merchantId }.toSet()
            merchants.filter { it.merchant.id in referencedIds }
                .mapNotNull { m ->
                    val note = m.merchant.notes?.trim()?.replace('\n', ' ')?.takeIf { it.isNotEmpty() }
                    note?.let { "- ${m.merchant.name}：$it" }
                }
        } else {
            emptyList()
        }

        val result = l2Client.parse(
            ParseInput(
                text = buildUserPrompt(profile, stats, undistilled, merchantNotesSection),
                systemPrompt = SYSTEM_PROMPT,
            ),
        )
        val content = result.getOrElse {
            return DistillOutcome.Failed("AI 提炼暂时不可用，已保留原有画像")
        }
        val candidate = TasteProfileResponseParser.parse(content)
            ?: return DistillOutcome.Failed("AI 返回内容无法识别，已保留原有画像")

        val merged = merger.merge(candidate, profile, clock.nowEpochMillis())
        val next = merged.copy(
            lastDistilledAtEpochMillis = clock.nowEpochMillis(),
            distilledRecordCount = valid.size,
            distilledWatermarkEpochMillis = clock.nowEpochMillis(),
        )
        profileRepository.replaceAiInferred(next)
        return DistillOutcome.Success
    }

    suspend fun dismissAiTag(tag: String) = profileRepository.dismissAiTag(tag)

    suspend fun promoteAiTag(tag: String) = profileRepository.promoteAiTag(tag)

    suspend fun restoreSuppressedTag(tag: String) = profileRepository.restoreSuppressedTag(tag)

    suspend fun undoAiInferred() = profileRepository.undoAiInferred()

    suspend fun resetAiZone() = profileRepository.resetAiInferred()

    private suspend fun currentConfig() = configResolver.resolve()

    private fun undistilledRecords(
        valid: List<MealRecord>,
        ai: AiInferredProfile,
    ): List<MealRecord> {
        val watermark = ai.distilledWatermarkEpochMillis
        val after = valid.filter { watermark == null || effectiveTime(it) >= watermark }
        return after.sortedByDescending { effectiveTime(it) }.take(MAX_UNDISTILLED_RECORDS)
    }

    private fun effectiveTime(record: MealRecord): Long =
        record.eatenAtEpochMillis ?: record.createdAtEpochMillis

    private fun buildUserPrompt(
        profile: TasteProfile,
        stats: TasteStatsSnapshot,
        records: List<MealRecord>,
        merchantNoteLines: List<String> = emptyList(),
    ): String {
        val locked = profile.userLocked
        val ai = profile.aiInferred
        val sections = mutableListOf<String>()

        sections += "【既有 AI 画像】"
        sections += "推测偏好：${ai.inferredLikes.joinToString("、") { it.tag }.ifEmpty { "无" }}"
        sections += "软避雷：${ai.softDislikes.joinToString("、") { it.tag }.ifEmpty { "无" }}"
        sections += "餐段习惯：${ai.slotHabits.entries.joinToString("、") { "${it.key.displayName} ${it.value}" }.ifEmpty { "无" }}"
        sections += "摘要：${ai.summary.ifEmpty { "无" }}"

        sections += "\n【我的固定偏好（只读，禁止修改或新增）】"
        sections += "硬性忌口：${locked.hardTaboos.joinToString("、").ifEmpty { "无" }}"
        sections += "手动偏好：${locked.lockedLikes.joinToString("、").ifEmpty { "无" }}"
        sections += "阶段性状态：${locked.temporaryStatuses.joinToString("、") { it.label }.ifEmpty { "无" }}"
        sections += "备注：${locked.note.ifEmpty { "无" }}"

        sections += "\n【本地统计快照】"
        sections += "全局参考均价：${Money.formatYuanPlain(stats.globalAverageCents).ifEmpty { "无" }}"
        if (stats.slotAverageCents.isNotEmpty()) {
            sections += stats.slotAverageCents.entries.joinToString("\n") {
                "餐段均价·${it.key.displayName}：${Money.formatYuanPlain(it.value)}"
            }
        }
        if (stats.favoriteMerchants.isNotEmpty()) {
            sections += "高频好评商家：" + stats.favoriteMerchants.joinToString("；") {
                val items = it.likedItems.joinToString("、")
                "${it.name ?: it.merchantId}（${it.goodRecordCount} 次）$items"
            }
        }
        if (merchantNoteLines.isNotEmpty()) {
            sections += "\n【商家备注参考】"
            sections += merchantNoteLines.joinToString("\n")
        }
        if (stats.favoriteItems.isNotEmpty()) {
            sections += "高频好评品名：" + stats.favoriteItems.joinToString("、") { "${it.name}×${it.count}" }
        }
        if (stats.avoidItemsByMerchant.isNotEmpty()) {
            sections += "单店避坑品（仅限该商家，勿外推全局）：" +
                stats.avoidItemsByMerchant.entries.joinToString("；") { "${it.key}：${it.value.joinToString("、")}" }
        }

        sections += "\n【近期未提炼有效记录（最多 ${records.size} 条）】"
        if (records.isEmpty()) {
            sections += "无"
        } else {
            records.forEach { record ->
                val slot = record.mealSlot?.displayName ?: "未记餐段"
                val sentiment = record.sentiment?.displayName ?: "未评"
                val price = Money.formatYuanPlain(record.paidPriceCents).ifEmpty { "未记价" }
                val items = record.itemNames.joinToString("、").ifEmpty { "未记品名" }
                sections += "- $slot｜$items｜$sentiment｜实付 $price"
            }
        }
        return sections.joinToString("\n")
    }

    private companion object {
        const val MAX_UNDISTILLED_RECORDS = 30

        val SYSTEM_PROMPT = """
            你是端侧饮食偏好推测助手。基于下列本地用餐记录、本地统计与既有偏好，输出结构化 JSON。
            规则：
            1. 「我的固定偏好」只读参考，不要新增、修改或复述其中的忌口与偏好。
            2. 推测偏好与软避雷必须有跨记录佐证，证据不足不要写入。
            3. 餐段习惯仅在确实存在稳定差异时填写；午晚餐等吃法接近时 slotHabits 留空，不要编造差异。
            4. 单店单次踩雷只归属于该商家，不得外推为全局忌口或长期避雷。
            5. 仅输出 JSON：inferredLikes 与 softDislikes 为 [{"tag": "口味", "evidenceCount": 佐证记录数}]，
               slotHabits 为 {"餐段": "习惯"}，summary 不超过 60 字。
            餐段取值：BREAKFAST、BRUNCH、LUNCH、SNACK、DINNER、LATE_NIGHT。
        """.trimIndent()
    }
}
