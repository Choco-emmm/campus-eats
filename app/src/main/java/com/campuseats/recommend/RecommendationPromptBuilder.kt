package com.campuseats.recommend

import com.campuseats.core.Money
import com.campuseats.storage.MealRecord
import com.campuseats.storage.MealSlot
import com.campuseats.storage.TasteProfile
import com.campuseats.storage.TemporaryStatus
import com.campuseats.storage.expiryRelativeLabel

/**
 * 低 Token 推荐 Prompt 装配：候选池用内存短码 `M1..M16` 映射并压成单行管道表；
 * 我的固定偏好、生效中临时状态、AI 推测、近期滑窗与可选单次当下需求分段内联。
 */
class RecommendationPromptBuilder {

    /** 囤货现货上下文行：商家名已由编排层解析，装配层只负责内联成文。 */
    data class PantryContextRow(
        val merchantName: String,
        val itemName: String,
        val quantity: Int,
        val unit: String,
        val storageLabel: String,
        val freshnessLabel: String,
        val daysUntilExpiry: Int?,
    )

    /** 关注单品上下文行：三档状态与可选好价备注。 */
    data class TrackedContextRow(
        val merchantName: String,
        val itemName: String,
        val tagLabel: String,
        val note: String?,
    )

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
        pantryItems: List<PantryContextRow> = emptyList(),
        trackedItems: List<TrackedContextRow> = emptyList(),
        knownItems: List<String> = emptyList(),
        /** #237：由全局「允许将商家备注用于 AI 推荐与采购」控制；发团规律说明永不进入推荐上下文。 */
        includeMerchantNotes: Boolean = true,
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
            val noteCell = if (includeMerchantNotes) {
                candidate.profile.merchant.notes?.trim()?.replace('\n', ' ')?.takeIf { it.isNotEmpty() }
            } else {
                null
            }
            buildList {
                add(code)
                add(candidate.profile.merchant.name)
                add(candidate.profile.merchant.stance.displayName)
                add(price)
                add(days)
                add(liked)
                add(disliked)
                add(cutoff)
                noteCell?.let { add("备注:$it") }
            }.joinToString(" | ")
        }

        val sections = buildList {
            profileSection(profile, activeStatuses, slot)?.let { add(it) }
            recentRecordsSection(recentRecords, slot)?.let { add(it) }
            knownItemsSection(knownItems)?.let { add(it) }
            pantryTrackedSection(pantryItems, trackedItems)?.let { add(it) }
            oneShotDemand?.takeIf { it.isNotBlank() }?.let { add("【这一顿当下需求】\n$it") }
            add("【候选池（只能从下表短码中选择）】\n$poolTable")
            add(
                "【槽位合同】\n" +
                    "稳妥 / 贴合 ${ratio.safe} 个，待探尝鲜 ${ratio.explore} 个；" +
                    "今日临期校园团餐优先占用贴合位。" +
                    "稳妥复购只给收藏或有正向历史的一般商家；待探尝鲜只给待探或冷门新店；" +
                    "贴合当下可与任意印象并存。",
            )
        }

        return Assembly(
            systemPrompt = SYSTEM_PROMPT + "\n" + KNOWN_ITEMS_GUARD,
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
        locked.lockedLikes.takeIf { it.isNotEmpty() }?.let { lines += "手动偏好：${it.joinToString("、")}" }
        val budget = locked.budget
        // 预算上下文只带当前餐段的一个有效值：餐段覆盖优先，缺省回落默认，其余覆盖值不出现。
        budget.effectiveFor(slot)?.let { lines += "参考预算：${Money.formatYuan(it)} 以内" }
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
        return "【我的饮食偏好】\n" + lines.joinToString("\n")
    }

    private fun pantryTrackedSection(
        pantryItems: List<PantryContextRow>,
        trackedItems: List<TrackedContextRow>,
    ): String? {
        if (pantryItems.isEmpty() && trackedItems.isEmpty()) return null
        val lines = mutableListOf<String>()
        pantryItems.forEach { item ->
            val expiry = item.daysUntilExpiry
                ?.let { "，${expiryRelativeLabel(it)}" } ?: ""
            lines += "- 囤货：[${item.merchantName}] ${item.itemName} ×${item.quantity}${item.unit}" +
                "（存放：${item.storageLabel}；${item.freshnessLabel}$expiry）"
        }
        trackedItems.forEach { item ->
            val note = item.note?.takeIf { it.isNotBlank() }?.let { "，备注：$it" } ?: ""
            lines += "- 关注：[${item.merchantName}] ${item.itemName}（${item.tagLabel}）$note"
        }
        return "【当前囤货现货与关注单品（补充参考，不挤占主推位）】\n" + lines.joinToString("\n")
    }

    private fun knownItemsSection(items: List<String>): String? {
        if (items.isEmpty()) return null
        return "【我吃过 / 关注过的菜品】\n" + items.joinToString("、")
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

        private const val KNOWN_ITEMS_GUARD =
            "已知菜品规则：理由中出现的菜品必须出自「我吃过 / 关注过的菜品」清单；" +
                "清单为空时不要猜菜品，理由只写「还没吃过，去试试」，" +
                "不得根据店名、品类或备注臆测、扩展具体菜品。"

        private val SYSTEM_PROMPT = """
            你是本地餐饮推荐助手，只根据给定候选池与用户偏好推荐这一顿吃什么。
            只能从候选池短码 M1..M16 中选择，不得编造池外商家、价格或菜品；不要复述忌口以外的隐私信息。
            囤货现货与关注单品只是补充上下文：常规正餐优先常驻外卖 / 校园团餐店，囤货与单品不挤占主推位；
            只有在临期或已过期需优先消耗、下午加餐或夜宵、需要省预算或处于特殊阶段状态、或用户当下明确需要时，才把对应单品灵活穿插进推荐。
            输出 JSON 数组，每个元素：{"code":"M1","slot":"SAFE|FIT|EXPLORE","reason":"一到两句自然理由"}。
            slot 取值：SAFE 稳妥复购，FIT 贴合当下 / 今日团餐，EXPLORE 待探尝鲜。
            理由基于口味、餐段、近期好评与今日团餐截单情况，简短自然，不要罗列原始字段。
        """.trimIndent()
    }
}
