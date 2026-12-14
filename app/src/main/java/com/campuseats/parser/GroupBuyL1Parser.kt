package com.campuseats.parser

import com.campuseats.core.Clock

/** 解析出的动作类型：开团 / 截单倒计时 / 未来截单预告 / 停接截单 / 中性待核实。 */
enum class CaptureAction { OPEN, COUNTDOWN_CUTOFF, FUTURE_CUTOFF, STOP_CLOSED, NEUTRAL }

/**
 * L1 离线解析结果（纯 Kotlin，零 Android 依赖）。
 *
 * @param slots 拆出的 1..N 个候选时间节点。
 * @param explicitDate 是否任一场次带明确日期表达式。
 * @param specificTime 是否任一场次带具体时刻。
 * @param candidateMerchantName 文本中提取出的候选商家名（可能为空，待三级匹配）。
 * @param matchedHit 结构化命中结果（命中词 + 来源词表 + 类别）；无命中为 null。
 */
data class L1ParseResult(
    val slots: List<ParsedSlot>,
    val action: CaptureAction,
    val explicitDate: Boolean,
    val specificTime: Boolean,
    val candidateMerchantName: String?,
    val isNoise: Boolean,
    val matchedHit: KeywordHit? = null,
    val countdownCutoffMinutes: Int? = null,
    val futureCutoff: FutureCutoffDetector.FutureCutoff? = null,
)

/**
 * 纯 Kotlin 本地规则识别主干（ADR-0002 / ADR-0003）：
 * 中文日期与相对时间、开团动作词、停接状态词、多场次拆分与噪声过滤。
 * 商家三级匹配与自动晋升门槛在编排层完成，本类只产出事实。
 *
 * [KeywordList] 由 [resolveKeywords] 产出；解析只消费这一份生效词表。
 */
class GroupBuyL1Parser {

    private val bracketName = Regex("""【([^】\n]{2,14})】""")
    private val prefixName = Regex("""^\s*([^\s:：,，]{2,12})[:：]""")

    fun parse(
        text: String,
        clock: Clock,
        keywords: KeywordList = resolveKeywords(StoredKeywordList.seed(), null),
        /** 当消息来自发团来源时，动作信号可放宽（`@所有人` / 卡片 / 链接 / 时间表达）。 */
        watchType: WatchSourceType? = null,
    ): L1ParseResult {
        val cleaned = text.trim()
        if (cleaned.isEmpty()) {
            return L1ParseResult(emptyList(), CaptureAction.NEUTRAL, false, false, null, isNoise = true)
        }
        if (keywords.hitBlock(cleaned) != null) {
            return L1ParseResult(emptyList(), CaptureAction.NEUTRAL, false, false, null, isNoise = true)
        }

        val slots = GroupBuyTimeParser.parse(cleaned, clock)
        val watchSignal = watchType != null && WatchSignals.matches(watchType, cleaned, clock, keywords)
        // 倒计时先于停接词判定：「还有 10 分钟截单」仍在接单，不算明确停接。
        val countdown = CountdownCutoffDetector.minutes(cleaned)
        val futureCutoff = FutureCutoffDetector.detect(cleaned, clock)
        val stopHit = keywords.hitStop(cleaned)
        val openHit = keywords.hitOpen(cleaned)
        // 保持既有停接优先于开团的口径；携带严格晚于当前时刻未来截单预告的纯状态停接，
        // 在编排层资格判定后改走截单更新链路，不参与关单。
        val action = when {
            countdown != null -> CaptureAction.COUNTDOWN_CUTOFF
            stopHit != null -> CaptureAction.STOP_CLOSED
            openHit != null -> CaptureAction.OPEN
            watchSignal -> CaptureAction.OPEN
            else -> CaptureAction.NEUTRAL
        }
        // 命中词跟随胜出动作：开团胜出时不把截单词记成停接类别；未来截单预告不落停接线索。
        val matchedHit = when (action) {
            CaptureAction.OPEN -> openHit
            CaptureAction.STOP_CLOSED -> stopHit
            else -> null
        }

        return L1ParseResult(
            slots = slots,
            action = action,
            explicitDate = slots.any { it.hasExplicitDate },
            specificTime = slots.any { it.hasSpecificTime },
            candidateMerchantName = extractMerchantName(cleaned, keywords),
            isNoise = false,
            matchedHit = matchedHit,
            countdownCutoffMinutes = countdown,
            futureCutoff = futureCutoff,
        )
    }

    private fun extractMerchantName(text: String, keywords: KeywordList): String? {
        bracketName.find(text)?.let { return it.groupValues[1].trim().ifBlank { null } }
        prefixName.find(text)?.let {
            val raw = it.groupValues[1].trim()
            if (raw.any { ch -> ch in '一'..'鿿' }) return raw.ifBlank { null }
        }
        // 无冒号时取开头首个中文词段作为候选名（跳过动作 / 噪声前缀）。
        val firstToken = text.trim().split(Regex("""[\s:：,，!！?？]""")).firstOrNull()
            ?.trim()?.removeSuffix("：")?.removeSuffix(":")
        if (firstToken != null && firstToken.length in 2..12 &&
            firstToken.any { ch -> ch in '一'..'鿿' } &&
            keywords.hitOpen(firstToken) == null &&
            keywords.hitStop(firstToken) == null
        ) {
            return firstToken
        }
        return null
    }
}
