package com.campuseats.parser

import com.campuseats.core.Clock
import com.campuseats.core.Money

/**
 * 把 L2 返回的自由文本整理成待确认草稿（纯 Kotlin，零 Android 依赖）。
 *
 * 约定 L2 按标签行输出（系统提示词里约束）：
 * ```
 * 商家：甜品商家A
 * 时间：明天 11:30—11:45
 * 实付：¥8.50
 * 优惠：总优惠2.5
 * 品名：招牌菜A、番茄辣松
 * 摘要：...
 * ```
 * 时间表达式复用 #16 的 [GroupBuyTimeParser]；金额按 `实付 / 合计` 锚定词抽取，避免被广告干扰价误导。
 * L2 漏给的字段保持 null / 空，绝不编造。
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

    fun parse(text: String, clock: Clock): L2Draft {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return L2Draft.EMPTY

        var merchant: String? = null
        var coupon: String? = null
        var items: List<String> = emptyList()
        var summary: String? = null
        val timeLines = mutableListOf<String>()

        for (line in trimmed.lines()) {
            val (key, value) = splitLabel(line) ?: continue
            when {
                key in MERCHANT_KEYS -> merchant = cleanValue(value)
                key in COUPON_KEYS -> coupon = cleanValue(value)
                key in ITEM_KEYS -> items = splitItems(value)
                key in SUMMARY_KEYS -> summary = cleanValue(value)
                key in TIME_KEYS -> timeLines += value
            }
        }

        val paidCents = PAID_ANCHOR.find(trimmed)?.groupValues?.get(1)
            ?.let { Money.parseYuanToCents(it) }
        // 场次只从「时间」标签行抽取；无标签行时才回退整段文本，避免摘要里的星期被误判成场次。
        val slots = if (timeLines.isEmpty()) {
            GroupBuyTimeParser.parse(trimmed, clock)
        } else {
            GroupBuyTimeParser.parse(timeLines.joinToString("\n"), clock)
        }

        return L2Draft(
            merchantName = merchant,
            paidPriceCents = paidCents,
            couponNote = coupon,
            itemNames = items,
            slots = slots,
            summary = summary,
        )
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
