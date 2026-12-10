package com.campuseats.capture

import com.campuseats.storage.ChannelPlatform
import com.campuseats.storage.MerchantStance

/**
 * 收藏清单截图可识别的平台（ADR-0007）：只支持美团与淘宝闪购的离线批量导入。
 */
enum class FavoritesPlatform(
    val displayName: String,
    val channelPlatform: ChannelPlatform,
) {
    MEITUAN("美团", ChannelPlatform.MEITUAN),
    TAOBAO_SHANGOU("淘宝闪购", ChannelPlatform.TAOBAO_SHANGOU),
}

data class FavoritesCandidate(
    val name: String,
    val platform: FavoritesPlatform,
)

data class FavoritesImportAnalysis(
    val candidates: List<FavoritesCandidate>,
    val warnings: List<String>,
    val rawText: String,
    /** AI 不可用后回退离线识别的用户可见提示；直传成功时为空。 */
    val fallbackHint: String? = null,
)

/**
 * 预览条目：命中库内商家时给出「合并补充平台入口」建议。
 */
data class FavoritesImportPreviewItem(
    val key: String,
    val name: String,
    val platform: FavoritesPlatform,
    val existingMerchantId: String? = null,
    val existingMerchantName: String? = null,
    val existingStance: MerchantStance? = null,
) {
    val mergeSuggestion: Boolean get() = existingMerchantId != null
}

/**
 * 用户在预览页确认后的单条决定：勾选、改名、合并对象或新建。
 * [stance] 只作用于新建商家；命中库内同名商家合并时，原印象保持不变。
 */
data class FavoritesImportDecision(
    val item: FavoritesImportPreviewItem,
    val selected: Boolean,
    val name: String,
    val mergeIntoMerchantId: String?,
    val stance: MerchantStance = MerchantStance.TO_EXPLORE,
)

data class FavoritesImportSummary(
    val created: Int,
    val merged: Int,
    val skipped: Int,
) {
    val total: Int get() = created + merged
}

/**
 * 收藏页截图的离线解析：只依赖 OCR 文本行，平台识别 + 店名抽取 + 去噪均在本地完成。
 *
 * 解析是启发式的，最终以用户在预览页的勾选 / 改名 / 删除为准（ADR-0007）。
 */
object FavoritesImportParser {

    private val CJK = Regex("[\\u4e00-\\u9fa5]")
    private val PURE_NUMBER = Regex("""^[\d\s.:：\-/%¥￥+*()（）]+$""")
    private val RATING_ONLY = Regex("""^\d(\.\d)?\s*分?$""")
    private val SALES_LINE = Regex("""^(月售|已售|售)\s*\d+.*$""")
    private val DISTANCE_LINE = Regex("""^\d+(\.\d+)?\s*(km|m|公里|米)$""", RegexOption.IGNORE_CASE)
    private val PRICE_LINE = Regex("""^(人均|起送|配送).*$""")

    private val NOISE_KEYWORDS = listOf(
        "收藏", "已收藏", "店铺", "商家管理", "综合", "销量", "距离", "评分",
        "起送", "配送", "人均", "优惠", "红包", "神券", "淘宝", "美团", "闪购",
        "搜索", "首页", "我的", "关注", "足迹", "推荐", "全部分类", "附近",
        "全部", "筛选", "排序", "进店", "营业中", "休息中", "满减", "折扣",
        "公告", "评价", "会员", "购物车", "返回", "分享", "收藏夹", "店铺收藏",
    )

    fun detectPlatform(text: String): FavoritesPlatform? {
        val hasMeituan = text.contains("美团")
        val hasTaobao = text.contains("淘宝") || text.contains("闪购")
        return when {
            hasMeituan && !hasTaobao -> FavoritesPlatform.MEITUAN
            hasTaobao && !hasMeituan -> FavoritesPlatform.TAOBAO_SHANGOU
            hasMeituan && hasTaobao -> FavoritesPlatform.TAOBAO_SHANGOU
            else -> null
        }
    }

    fun parse(texts: List<String>, platformHint: FavoritesPlatform? = null): FavoritesImportAnalysis {
        val warnings = mutableListOf<String>()
        if (texts.isEmpty()) {
            return FavoritesImportAnalysis(emptyList(), listOf("没有可解析的截图文本"), "")
        }
        val candidates = LinkedHashMap<String, FavoritesCandidate>()
        texts.forEachIndexed { index, text ->
            val platform = platformHint ?: detectPlatform(text)
            if (platform == null) {
                warnings += "第 ${index + 1} 张截图未识别出平台，已按美团处理"
            }
            val resolvedPlatform = platform ?: FavoritesPlatform.MEITUAN
            extractNames(text).forEach { name ->
                val key = "${resolvedPlatform.name}|${normalizeName(name)}"
                if (key !in candidates) {
                    candidates[key] = FavoritesCandidate(name = name, platform = resolvedPlatform)
                }
            }
        }
        if (candidates.isEmpty()) {
            warnings += "没有提取到候选店名，可手动改名或用 AI 辅助解析兜底"
        }
        return FavoritesImportAnalysis(
            candidates = candidates.values.toList(),
            warnings = warnings,
            rawText = texts.joinToString("\n---\n"),
        )
    }

    /** 逐行抽取候选店名，过滤评分、月售、距离、按钮与平台名称等噪声行。 */
    fun extractNames(text: String): List<String> {
        val names = mutableListOf<String>()
        text.split('\n', '｜', '|').forEach { rawLine ->
            val cleaned = cleanLine(rawLine)
            if (isStoreName(cleaned)) names += cleaned
        }
        return names
    }

    private fun cleanLine(raw: String): String {
        var line = raw.trim()
        while (line.isNotEmpty() && line.first() in "·•-—*|>#") {
            line = line.drop(1).trim()
        }
        line = line.trimEnd('…', '.', '。', ',', '，')
        return line.trim()
    }

    private fun isStoreName(line: String): Boolean {
        if (line.length < 2 || line.length > 24) return false
        if (PURE_NUMBER.matches(line) || RATING_ONLY.matches(line)) return false
        if (SALES_LINE.matches(line) || DISTANCE_LINE.matches(line) || PRICE_LINE.matches(line)) return false
        if (NOISE_KEYWORDS.any { line.contains(it) }) return false
        val cjkCount = CJK.findAll(line).count()
        if (cjkCount < 2) return false
        // 评分 / 销量 / 距离混排的长行（例如「4.8 月售1200 1.2km」）不是店名。
        val digits = line.count { it.isDigit() }
        if (digits >= 4 && cjkCount <= 3) return false
        return true
    }

    /** 规范化店名用于跨平台去重与库内同名合并：只保留中文、字母与数字。 */
    fun normalizeName(raw: String): String =
        raw.trim().lowercase().filter { it.isLetterOrDigit() }
}
