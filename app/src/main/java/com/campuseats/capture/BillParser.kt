package com.campuseats.capture

/**
 * 从一张美团 / 淘宝闪购截屏里解析出的一张订单卡片。
 */
data class ParsedBillOrder(
    val merchantName: String,
    val paidPriceCents: Long?,
    val couponNote: String?,
    val itemNames: List<String>,
    val cancelled: Boolean,
    val nonFood: Boolean,
) {
    val selectable: Boolean get() = !cancelled && !nonFood

    val paidPriceText: String?
        get() = paidPriceCents?.let { cents ->
            "¥%d.%02d".format(cents / 100, cents % 100)
        }
}

data class ParsedBill(
    val orders: List<ParsedBillOrder>,
    val warnings: List<String>,
) {
    val selectableOrders: List<ParsedBillOrder> get() = orders.filter { it.selectable }
}

/**
 * 纯 Kotlin 账单解析引擎（规则严格对齐 `docs/samples/device-capture-samples.md` §4.3）：
 * 1. 金额优先锚定 `实付 / 合计` 后的 `¥` 金额，抵御淘金币广告卡里的干扰价；未命中锚定词才回退首个 `¥`；
 * 2. `总优惠 / 满减 / 神券` 记入用券备注；
 * 3. 过滤 `已取消` 订单与骑行 / 单车 / 电影 / 门票等非餐饮项；
 * 4. 清洗重复括号分店后缀：`商家X(分店A)(分店A)` → `商家X(分店A)`；
 * 5. 单张截屏多张订单时逐张返回，交由界面勾选，绝不盲取第一条。
 */
object BillParser {

    private val NOISE_HINTS = listOf(
        "淘金币", "限时领取", "立即领取", "可抵", "广告", "推荐给你", "猜你喜欢", "领红包",
    )
    private val DONE_STATUSES = listOf(
        "订单已完成", "已完成", "已送达", "订单已送达", "交易成功", "待评价", "已评价",
    )
    private val CANCELLED_STATUSES = listOf("已取消", "订单已取消", "退款成功", "已退款", "退款中")
    private val NON_FOOD_HINTS = listOf(
        "骑行", "单车", "电影", "门票", "酒店", "打车", "加油", "火车", "机票", "景点",
    )
    private val SKIP_LINES = listOf(
        "商品费用", "费用明细", "价格明细", "共", "配送费", "打包费", "红包", "实付", "合计", "总优惠",
        "满减", "神券", "优惠", "订单号", "下单时间", "消费时间", "收货地址", "联系商家", "再来一单",
        "没有更多", "全部订单", "完成时间",
    )

    private val LABELED_MERCHANT = Regex("""^\s*(?:商家|商家名|店铺|店名)\s*[:：]\s*(.*)$""")
    private val LABELED_ITEMS = Regex("""^\s*(?:品名|商品|菜品|点单)\s*[:：]\s*(.*)$""")
    private val LABELED_PAID = Regex("""(?:实付|实付款|合计|到手价|价格|金额)\s*[:：]?\s*[¥￥]?\s*(\d+(?:\.\d{1,2})?)""")
    private val PAID_ANCHOR = Regex("""实付\s*[¥￥:：]?\s*(\d+(?:\.\d{1,2})?)""")
    private val TOTAL_ANCHOR = Regex("""合计\s*[¥￥:：]?\s*(\d+(?:\.\d{1,2})?)""")
    private val DISCOUNT = Regex("""(总优惠|满减|神券)\s*[:：]?\s*[¥￥]?\s*(\d+(?:\.\d{1,2})?)""")
    private val ANY_AMOUNT = Regex("""[¥￥]\s*(\d+(?:\.\d{1,2})?)""")
    private val MERCHANT_ARROW = Regex("""^(.*?)\s*[>›》]+\s*$""")
    private val BRANCH_SUFFIX = Regex("""([（(][^（）()]{1,12}[）)])""")
    private val TIME_LIKE = Regex("""^\d{4}[-/.]\d{1,2}[-/.]\d{1,2}.*$|^\d{1,2}:\d{2}.*$""")

    fun parse(rawText: String): ParsedBill {
        val lines = rawText.lineSequence()
            .map { it.replace('\u00A0', ' ').trim() }
            .filter { it.isNotEmpty() }
            .filter { line -> NOISE_HINTS.none { it in line } }
            .toList()

        if (lines.isEmpty()) {
            return ParsedBill(orders = emptyList(), warnings = listOf("截屏里没有识别到文字"))
        }

        parseLabeled(lines)?.let { return it }

        val merchantIndices = lines.indices.filter { index -> looksLikeMerchantLine(lines, index) }
        if (merchantIndices.isEmpty()) {
            val fallback = buildOrder(name = "", segment = lines)
            return ParsedBill(
                orders = listOf(fallback),
                warnings = listOf("没有识别到商家名，请在表单里补全"),
            )
        }

        val orders = merchantIndices.mapIndexed { position, start ->
            val end = merchantIndices.getOrNull(position + 1) ?: lines.size
            buildOrder(name = merchantNameOf(lines[start]), segment = lines.subList(start, end))
        }
        val warnings = buildList {
            if (orders.none { it.selectable }) add("这张截屏里没有可用的餐饮订单")
            if (orders.any { it.paidPriceCents == null }) add("有订单没识别到金额，请在表单里补全")
        }
        return ParsedBill(orders = orders, warnings = warnings)
    }

    /**
     * AI 识图按「商家：/ 实付：/ 品名：」标签行返回时的解析分支。
     *
     * 模型给的是结构化标签而不是票据原文，直接走原始行规则会把 `商家：X` 当成品名、
     * 把 `品名：A、B` 整行丢掉。这里按标签取值；没有任何标签时返回 null 交回原文规则。
     */
    private fun parseLabeled(lines: List<String>): ParsedBill? {
        var merchant: String? = null
        var paidYuan: String? = null
        val items = mutableListOf<String>()
        var sawLabel = false
        for (line in lines) {
            LABELED_MERCHANT.find(line)?.let {
                sawLabel = true
                merchant = cleanMerchantName(
                    it.groupValues[1].removeSuffix(">").trim().removeSuffix("...").removeSuffix("…").trim(),
                ).ifBlank { null }
                return@let
            }
            LABELED_ITEMS.find(line)?.let {
                sawLabel = true
                it.groupValues[1]
                    .split(Regex("[、，,；;/／]"))
                    .map { item -> item.trim().removeSurrounding("\"").trim() }
                    .filter { item -> item.isNotEmpty() && item.length <= 20 }
                    .forEach { item -> if (item !in items) items += item }
                return@let
            }
        }
        if (!sawLabel) return null
        paidYuan = LABELED_PAID.find(lines.joinToString("\n"))?.groupValues?.get(1)
        val name = merchant.orEmpty()
        val text = lines.joinToString("\n")
        val cancelled = lines.any { line -> CANCELLED_STATUSES.any { line == it || line.startsWith(it) } }
        val nonFood = NON_FOOD_HINTS.any { it in name }
        val warnings = buildList {
            if (name.isBlank()) add("没有识别到商家名，请在表单里补全")
            if (paidYuan == null) add("有订单没识别到金额，请在表单里补全")
        }
        return ParsedBill(
            orders = listOf(
                ParsedBillOrder(
                    merchantName = name,
                    paidPriceCents = paidYuan?.let(::yuanTextToCents),
                    couponNote = DISCOUNT.findAll(text).map { "${it.groupValues[1]}${it.groupValues[2]}" }
                        .toList().takeIf { it.isNotEmpty() }?.joinToString(" / "),
                    itemNames = items.take(5),
                    cancelled = cancelled,
                    nonFood = nonFood,
                ),
            ),
            warnings = warnings,
        )
    }

    private fun looksLikeMerchantLine(lines: List<String>, index: Int): Boolean {
        val line = lines[index]
        if (PAID_ANCHOR.containsMatchIn(line) || TOTAL_ANCHOR.containsMatchIn(line)) return false
        if (ANY_AMOUNT.matches(line)) return false
        if (MERCHANT_ARROW.matches(line) && line.length <= 40) return true
        val next = lines.getOrNull(index + 1) ?: return false
        return isStatus(next) && line.length in 2..30 && !line.any { it.isDigit() }
    }

    private fun isStatus(line: String): Boolean =
        (DONE_STATUSES + CANCELLED_STATUSES).any { line == it || line.startsWith(it) }

    private fun merchantNameOf(rawLine: String): String {
        val arrowStripped = MERCHANT_ARROW.find(rawLine)?.groupValues?.get(1) ?: rawLine
        return cleanMerchantName(arrowStripped.removePrefix("闪购").trim())
    }

    /** 清洗重复括号分店后缀：`商家X(分店A)(分店A)` → `商家X(分店A)`。 */
    fun cleanMerchantName(raw: String): String {
        var name = raw.trim()
        var guard = 0
        while (guard < 5) {
            val matches = BRANCH_SUFFIX.findAll(name).toList()
            var removed = false
            for (i in 0 until matches.size - 1) {
                val current = matches[i]
                val next = matches[i + 1]
                if (current.value == next.value && current.range.last + 1 == next.range.first) {
                    name = name.removeRange(next.range)
                    removed = true
                    break
                }
            }
            if (!removed) break
            guard += 1
        }
        return name.trim()
    }

    private fun buildOrder(name: String, segment: List<String>): ParsedBillOrder {
        val text = segment.joinToString("\n")
        val cancelled = segment.any { line -> CANCELLED_STATUSES.any { line == it || line.startsWith(it) } }
        val nonFood = NON_FOOD_HINTS.any { it in name } ||
            segment.any { line -> NON_FOOD_HINTS.any { it in line } }

        val paid = PAID_ANCHOR.find(text)?.groupValues?.get(1)
            ?: TOTAL_ANCHOR.find(text)?.groupValues?.get(1)
            ?: ANY_AMOUNT.find(text)?.groupValues?.get(1)

        val coupons = DISCOUNT.findAll(text).map { match ->
            "${match.groupValues[1]}${match.groupValues[2]}"
        }.toList()

        val items = segment
            .drop(1)
            .filter { line ->
                line.length in 1..20 &&
                    !ANY_AMOUNT.containsMatchIn(line) &&
                    !PAID_ANCHOR.containsMatchIn(line) &&
                    !TOTAL_ANCHOR.containsMatchIn(line) &&
                    !DISCOUNT.containsMatchIn(line) &&
                    !isStatus(line) &&
                    !TIME_LIKE.matches(line) &&
                    SKIP_LINES.none { hint -> line.startsWith(hint) } &&
                    line != name
            }
            .distinct()
            .take(5)

        return ParsedBillOrder(
            merchantName = name,
            paidPriceCents = paid?.let(::yuanTextToCents),
            couponNote = coupons.takeIf { it.isNotEmpty() }?.joinToString(" / "),
            itemNames = items,
            cancelled = cancelled,
            nonFood = nonFood,
        )
    }

    fun yuanTextToCents(yuan: String): Long? {
        val trimmed = yuan.trim()
        if (trimmed.isEmpty()) return null
        val parts = trimmed.split('.')
        val integer = parts[0].toLongOrNull() ?: return null
        val cents = when {
            parts.size == 1 -> 0L
            else -> {
                val fraction = parts[1].take(2).padEnd(2, '0').toLongOrNull() ?: return null
                fraction
            }
        }
        return integer * 100 + cents
    }

    /** 把分转换成 `¥12.30`，与用餐记录编辑器保持一致。 */
    fun centsText(cents: Long): String = "¥%d.%02d".format(cents / 100, cents % 100)
}
