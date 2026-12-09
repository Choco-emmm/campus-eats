package com.campuseats.parser

import com.campuseats.core.Clock
import com.campuseats.core.Money

/**
 * 把 AI 识别返回的自由文本整理成待确认草稿（纯 Kotlin，零 Android 依赖）。
 *
 * 约定按标签行输出（系统提示词里约束）：
 * ```
 * 商家：甜品商家A
 * 开团：今晚 21:00
 * 截单：明天中午 12:00
 * 取餐：13:30
 * 实付：¥8.50
 * 品名：招牌菜A、番茄辣松
 * 摘要：...
 * ```
 * 时间表达式复用 [GroupBuyTimeParser]；金额按 `实付 / 合计` 锚定词抽取，避免被广告干扰价误导。
 * 开团 / 截单 / 取餐分别填入对应字段；AI 漏给的字段保持 null，绝不编造。
 */
object L2ResultParser {

    private val PAID_ANCHOR = Regex("""(?:实付|合计)\s*[¥￥:：]*\s*(\d+(?:\.\d{1,2})?)""")
    private val LABEL = Regex("""^\s*([^:：=]{1,12})[:：=]\s*(.*)$""")
    private val ITEM_SPLIT = Regex("[、，,；;/／]")

    private val MERCHANT_KEYS = setOf("商家", "商家候选", "商家名", "店铺", "merchant")
    private val COUPON_KEYS = setOf("优惠", "用券", "满减", "神券", "券", "discount", "coupon")
    private val ITEM_KEYS = setOf("品名", "商品", "菜品", "点单", "items")
    private val SUMMARY_KEYS = setOf("摘要", "简介", "备注", "summary", "note")
    private val TIME_KEYS = setOf("时间", "场次", "时段", "time")
    private val OPEN_TIME_KEYS = setOf("开团", "开团时间", "开团时刻", "open")
    private val CUTOFF_TIME_KEYS = setOf("截单", "截止", "截团", "停接", "截单时间", "cutoff")
    private val PICKUP_TIME_KEYS = setOf("取餐", "自取", "自提", "拿餐", "取货", "取餐时间", "pickup")

    fun parse(text: String, clock: Clock): L2Draft {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return L2Draft.EMPTY

        var merchant: String? = null
        var coupon: String? = null
        var items: List<String> = emptyList()
        var summary: String? = null
        val openLines = mutableListOf<String>()
        val cutoffLines = mutableListOf<String>()
        val pickupLines = mutableListOf<String>()
        val timeLines = mutableListOf<String>()

        for (line in trimmed.lines()) {
            val (key, value) = splitLabel(line) ?: continue
            when {
                key in MERCHANT_KEYS -> merchant = cleanValue(value)
                key in COUPON_KEYS -> coupon = cleanValue(value)
                key in ITEM_KEYS -> items = splitItems(value)
                key in SUMMARY_KEYS -> summary = cleanValue(value)
                key in OPEN_TIME_KEYS -> openLines += value
                key in CUTOFF_TIME_KEYS -> cutoffLines += value
                key in PICKUP_TIME_KEYS -> pickupLines += value
                key in TIME_KEYS -> timeLines += value
            }
        }

        val paidCents = PAID_ANCHOR.find(trimmed)?.groupValues?.get(1)
            ?.let { Money.parseYuanToCents(it) }

        val roleSlots = mergeRoleSlots(openLines, cutoffLines, pickupLines, clock)
        // 通用「时间」标签行单独解析；已识别出角色场次时不再回退整段文本重复抽取。
        val genericSlots = when {
            timeLines.isNotEmpty() -> GroupBuyTimeParser.parse(timeLines.joinToString("\n"), clock)
            roleSlots.isEmpty() -> GroupBuyTimeParser.parse(trimmed, clock)
            else -> emptyList()
        }

        return L2Draft(
            merchantName = merchant,
            paidPriceCents = paidCents,
            couponNote = coupon,
            itemNames = items,
            slots = roleSlots + genericSlots,
            summary = summary,
        )
    }

    /** 把开团 / 截单 / 取餐三组标签行合并成一个三字段场次；缺字段保留 null。 */
    private fun mergeRoleSlots(
        openLines: List<String>,
        cutoffLines: List<String>,
        pickupLines: List<String>,
        clock: Clock,
    ): List<ParsedSlot> {
        val roleLines = openLines + cutoffLines + pickupLines
        if (roleLines.isEmpty()) return emptyList()
        val anchor = GroupBuyTimeParser.parse(roleLines.joinToString("\n"), clock).firstOrNull()
            ?: return emptyList()
        val openMinute = roleMinute(openLines, clock) { it.openMinuteOfDay }
        val cutoffMinute = roleMinute(cutoffLines, clock) { it.cutoffMinuteOfDay }
        val pickupMinute = roleMinute(pickupLines, clock) { it.pickupMinuteOfDay }
        return listOf(
            anchor.copy(
                openMinuteOfDay = openMinute,
                cutoffMinuteOfDay = cutoffMinute,
                pickupMinuteOfDay = pickupMinute,
            ),
        )
    }

    private fun roleMinute(
        lines: List<String>,
        clock: Clock,
        role: (ParsedSlot) -> Int?,
    ): Int? {
        if (lines.isEmpty()) return null
        val slot = GroupBuyTimeParser.parse(lines.joinToString("\n"), clock).firstOrNull() ?: return null
        return role(slot) ?: slot.openMinuteOfDay ?: slot.cutoffMinuteOfDay ?: slot.pickupMinuteOfDay
    }

    private fun splitLabel(line: String): Pair<String, String>? {
        val match = LABEL.find(line) ?: return null
        val key = match.groupValues[1].trim().lowercase()
        val value = match.groupValues[2]
        if (key.isEmpty()) return null
        return key to value
    }

    private fun cleanValue(raw: String): String? {
        val value = raw.trim()
            .removeSurrounding("\"")
            .removeSurrounding("'")
            .removeSurrounding("`")
            .trim()
        return value.ifBlank { null }
    }

    private fun splitItems(raw: String): List<String> =
        raw.split(ITEM_SPLIT)
            .map { it.trim().removeSurrounding("\"").trim() }
            .filter { it.isNotEmpty() && it.length <= 20 }
            .distinct()
            .take(5)
}
