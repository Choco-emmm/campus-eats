package com.campuseats.recommend

import com.campuseats.core.Money
import com.campuseats.storage.MealRecord
import com.campuseats.storage.MealSentiment
import com.campuseats.storage.MealSlot
import com.campuseats.storage.TasteProfile
import com.campuseats.storage.TemporaryStatus

/**
 * 低 Token 推荐 Prompt 装配：候选池用内存短码 `M1..M16` 映射并压成单行管道表；
 * 用户区、生效中临时状态、AI 提炼区、近期滑窗与可选单次当下需求分段内联。
 */
class RecommendationPromptBuilder {

    data class Assembly(
        val systemPrompt: String,
        val userText: String,
        val codeToMerchantId: Map<String, String>,
        val merchantIdToCode: Map<String, String>,
    )

    fun build(
        candidates: List<RecalledCandidate>,
        profile: TasteProfile,
        activeStatuses: List<TemporaryStatus>,
        recentRecords: List<MealRecord>,
        oneShotDemand: String?,
        slot: MealSlot?,
        ratio: SlotContract.Ratio,
    ): Assembly {
        val codeToMerchant = LinkedHashMap<String, String>()
        val merchantToCode = LinkedHashMap<String, String>()
        candidates.take(MAX_CODES).forEachIndexed { index, candidate ->
            val code = "M${index + 1}"
            codeToMerchant[code] = candidate.profile.merchant.id
            merchantToCode[candidate.profile.merchant.id] = code
        }

        val poolTable = candidates.take(MAX_CODES).joinToString("\n") { candidate ->
            val code = merchantToCode[candidate.profile.merchant.id] ?: ""
            val price = candidate.referencePriceCents?.let { Money.formatYuan(it) } ?: "-"
            val days = candidate.daysSinceLastEaten?.let { "$it 天前" } ?: "没吃过"
            val liked = candidate.likedItems.joinToString("、").ifEmpty { "-" }
            val disliked = candidate.dislikedItems.joinToString("、").ifEmpty { "-" }
            val cutoff = candidate.urgentCutoffAtEpochMillis?.let { "今日团餐" } ?: "-"
            listOf(
                code,
                candidate.profile.merchant.name,
                candidate.profile.merchant.stance.displayName,
                price,
                days,
                liked,
                disliked,
                cutoff,
            ).joinToString(" | ")
        }

        val sections = buildList {
            profileSection(profile, activeStatuses, slot)?.let { add(it) }
            recentRecordsSection(recentRecords, slot)?.let { add(it) }
            oneShotDemand?.takeIf { it.isNotBlank() }?.let { add("【这一顿当下需求】\n$it") }
            add("【候选池（只能从下表短码中选择）】\n$poolTable")
            add(
                "【槽位合同】\n" +
                    "稳妥 / 贴合 ${ratio.safe} 个，待探尝鲜 ${ratio.explore} 个；" +
                    "今日临期校园团餐优先占用贴合位。",
            )
        }

        return Assembly(
            systemPrompt = SYSTEM_PROMPT,
            userText = sections.joinToString("\n\n"),
            codeToMerchantId = codeToMerchant,
            merchantIdToCode = merchantToCode,
        )
    }

    private fun profileSection(
        profile: TasteProfile,
        activeStatuses: List<TemporaryStatus>,
        slot: MealSlot?,
    ): String? {
        val locked = profile.userLocked
        val lines = mutableListOf<String>()
        locked.hardTaboos.takeIf { it.isNotEmpty() }?.let { lines += "硬性忌口：${it.joinToString("、")}" }
        locked.lockedLikes.takeIf { it.isNotEmpty() }?.let { lines += "锁定偏好：${it.joinToString("、")}" }
        val budget = locked.budget
        budget.globalMaxCents?.let { lines += "参考预算：${Money.formatYuan(it)} 以内" }
        slotOverrideBudget(budget.slotOverrides)?.let { lines += it }
        locked.note.takeIf { it.isNotBlank() }?.let { lines += "备注：$it" }
        activeStatuses.takeIf { it.isNotEmpty() }?.let {
            lines += "阶段性临时状态：${it.joinToString("、") { s -> s.label }}"
        }

        val ai = profile.aiInferred
        ai.inferredLikes.map { it.tag }.takeIf { it.isNotEmpty() }?.let {
            lines += "AI 推测偏好：${it.joinToString("、")}"
        }
        ai.softDislikes.map { it.tag }.takeIf { it.isNotEmpty() }?.let {
            lines += "AI 软性避雷：${it.joinToString("、")}"
        }
        slot?.let { s ->
            ai.slotHabits[s]?.takeIf { it.isNotBlank() }?.let { lines += "本餐段习惯：$it" }
        }
        ai.summary.takeIf { it.isNotBlank() }?.let { lines += "一句话摘要：$it" }

        if (lines.isEmpty()) return null
        return "【我的口味画像】\n" + lines.joinToString("\n")
    }

    private fun slotOverrideBudget(overrides: Map<MealSlot, Long>): String? {
        if (overrides.isEmpty()) return null
        return overrides.entries.joinToString("、") { (slot, cents) ->
            "${slot.displayName} ${Money.formatYuan(cents)}"
        }
    }

    private fun recentRecordsSection(records: List<MealRecord>, slot: MealSlot?): String? {
        if (records.isEmpty()) return null
        val lines = records.map { record ->
            val items = record.itemNames.joinToString("、").ifEmpty { "-" }
            val sentiment = record.sentiment?.displayName ?: "未标体感"
            val price = record.paidPriceCents?.let { Money.formatYuan(it) } ?: "-"
            val slotLabel = record.mealSlot?.displayName ?: "未分餐段"
            "[$slotLabel] $items | $sentiment | ¥$price"
        }
        val heading = if (records.size <= COLD_START_INLINE_MAX) {
            "【近期用餐记录（冷启动，全部内联）】"
        } else {
            "【近 14 天用餐记录（压缩滑窗）】"
        }
        return heading + "\n" + lines.joinToString("\n")
    }

    companion object {
        const val MAX_CODES = 16
        const val COLD_START_INLINE_MAX = 9
        const val WINDOW_RECORDS_MAX = 10

        private val SYSTEM_PROMPT = """
            你是本地餐饮推荐助手，只根据给定候选池与用户偏好推荐这一顿吃什么。
            只能从候选池短码 M1..M16 中选择，不得编造池外商家、价格或菜品；不要复述忌口以外的隐私信息。
            输出 JSON 数组，每个元素：{"code":"M1","slot":"SAFE|FIT|EXPLORE","reason":"一到两句自然理由"}。
            slot 取值：SAFE 稳妥复购，FIT 贴合当下 / 今日团餐，EXPLORE 待探尝鲜。
            理由基于口味、餐段、近期好评与今日团餐截单情况，简短自然，不要罗列原始字段。
        """.trimIndent()
    }
}
