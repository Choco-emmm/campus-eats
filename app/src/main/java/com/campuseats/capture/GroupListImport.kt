package com.campuseats.capture

import com.campuseats.storage.MerchantStance
import java.util.UUID

/**
 * 微信群列表截图识别出的会话候选（群名 / 普通会话名）；最终是否纳入、归属哪家商家、
 * 是否建为发团来源，一律以用户在预览页逐条确认为准。
 */
data class GroupListCandidate(
    val name: String,
)

/** 一次识图的整体结果：候选群名、降噪告警、原始文本与 AI 回退提示。 */
data class GroupListAnalysis(
    val candidates: List<GroupListCandidate>,
    val warnings: List<String>,
    val rawText: String,
    /** AI 不可用后回退离线识别的用户可见提示；直传成功时为空。 */
    val fallbackHint: String? = null,
)

/**
 * 预览条目：命中库内同名 / 别名商家时给出归属建议；不自动合并，用户可改选其他商家或快建。
 */
data class GroupListPreviewItem(
    val key: String,
    val name: String,
    val existingMerchantId: String? = null,
    val existingMerchantName: String? = null,
    val existingStance: MerchantStance? = null,
)

/**
 * 用户确认后的单条决定：是否纳入、修正后的会话名、归属商家、是否绑定为发团来源。
 * 未勾选 / 空名行不产生任何商家或来源记录。
 */
data class GroupListDecision(
    val item: GroupListPreviewItem,
    val selected: Boolean,
    val name: String,
    val merchantId: String?,
    val bindAsSource: Boolean,
)

/** 批量写入汇总：[bound] 为本轮新建 / 复用的发团来源数，[skipped] 为未纳入或不绑定条数。 */
data class GroupListImportSummary(
    val bound: Int,
    val skipped: Int,
)

/**
 * 微信群列表截图的离线解析：只依赖 OCR 文本行，群名抽取与微信界面噪声过滤都在本地完成。
 *
 * 解析是启发式的，最终以用户在预览页的勾选 / 改名 / 改归属为准；普通会话名也可能进入候选，
 * 由用户取消勾选剔除，不在解析层臆断群与个人的差别。
 */
object GroupListParser {

    private val CJK = Regex("[\\u4e00-\\u9fa5]")
    private val PURE_NUMBER = Regex("""^[\d\s.:：\-/%¥￥+*()（）]+$""")
    private val TIMESTAMP = Regex("""^\d{1,2}:\d{2}(\s*(上午|下午|凌晨|早上|中午|晚上|傍晚))?$""")
    private val PREVIEW_BRACKET = Regex("""^\[[^\]]*\]$""")
    private val MEMBER_COUNT = Regex("""^\d+\s*(人|位成员|成员|名成员)$""")
    private val WEEKDAY_LINE = Regex("""^(昨天|前天|星期[一二三四五六日天]|周一|周二|周三|周四|周五|周六|周日|周日)$""")

    private val NOISE_KEYWORDS = listOf(
        "微信", "通讯录", "发现", "搜索", "群聊", "聊天", "消息", "朋友圈", "扫一扫", "摇一摇",
        "新的朋友", "标签", "公众号", "服务号", "置顶", "免打扰", "已静音", "邀请",
        "群公告", "拍一拍", "撤回", "正在输入", "语音通话", "视频通话", "添加到通讯录", "投诉",
        "删除", "备注", "权限", "小程序", "最近转发", "最近收藏", "文件", "音乐", "收藏",
        "联系人", "公众号关注", "视频号", "直播", "服务", "设置",
    )

    fun parse(texts: List<String>): GroupListAnalysis {
        val warnings = mutableListOf<String>()
        if (texts.isEmpty()) {
            return GroupListAnalysis(emptyList(), listOf("没有可解析的截图文本"), "")
        }
        val candidates = LinkedHashMap<String, GroupListCandidate>()
        texts.forEach { text ->
            extractNames(text).forEach { name ->
                val key = normalizeName(name)
                if (key !in candidates) {
                    candidates[key] = GroupListCandidate(name = name)
                }
            }
        }
        if (candidates.isEmpty()) {
            warnings += "没有提取到候选会话名，可手动改名后再勾选"
        }
        return GroupListAnalysis(
            candidates = candidates.values.toList(),
            warnings = warnings,
            rawText = texts.joinToString("\n---\n"),
        )
    }

    /** 逐行抽取候选会话名，过滤时间、预览消息、人数与微信界面按钮等噪声行。 */
    fun extractNames(text: String): List<String> {
        val names = mutableListOf<String>()
        text.split('\n', '｜', '|').forEach { rawLine ->
            val cleaned = cleanLine(rawLine)
            if (isCandidateName(cleaned)) names += cleaned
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

    private fun isCandidateName(line: String): Boolean {
        if (line.length < 2 || line.length > 24) return false
        if (PURE_NUMBER.matches(line) || TIMESTAMP.matches(line)) return false
        if (PREVIEW_BRACKET.matches(line) || MEMBER_COUNT.matches(line) || WEEKDAY_LINE.matches(line)) return false
        if (NOISE_KEYWORDS.any { line.contains(it) }) return false
        val cjkCount = CJK.findAll(line).count()
        if (cjkCount < 2) return false
        // 评分 / 人数 / 距离混排的长行不是会话名。
        val digits = line.count { it.isDigit() }
        if (digits >= 4 && cjkCount <= 3) return false
        return true
    }

    /** 规范化会话名用于跨截图去重与库内同名匹配：只保留中文、字母与数字。 */
    fun normalizeName(raw: String): String =
        raw.trim().lowercase().filter { it.isLetterOrDigit() }

    internal fun candidateKey(name: String): String =
        "${normalizeName(name)}|${UUID.randomUUID()}"
}
